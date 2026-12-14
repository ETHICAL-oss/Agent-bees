package com.agentbee.app.voice

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.agentbee.app.AgentBeeApplication
import com.agentbee.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

class WhisperBridge {
    init {
        runCatching { System.loadLibrary("agentbee_native") }
    }

    external fun nativeLoadWhisper(modelPath: String): Boolean
    external fun nativeTranscribePcm(samples: FloatArray): String
    external fun nativeFreeWhisper()
}

sealed interface VoiceListenState {
    data object Idle : VoiceListenState
    data object Listening : VoiceListenState
    data object Processing : VoiceListenState
    data class Error(val reason: String) : VoiceListenState
}

class SpeechRecognitionManager(private val context: Context) {

    private val whisperBridge = WhisperBridge()
    private var whisperLoadedPath: String? = null
    private var androidRecognizer: SpeechRecognizer? = null
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<VoiceListenState>(VoiceListenState.Idle)
    val state: StateFlow<VoiceListenState> = _state.asStateFlow()

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun startAndroidRecognition(
        onPartial: (String) -> Unit,
        onResult: (String) -> Unit
    ) {
        if (!hasMicPermission()) {
            _state.value = VoiceListenState.Error("Microphone permission is required")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _state.value = VoiceListenState.Error("Android SpeechRecognizer unavailable; select an offline Whisper model")
            return
        }

        androidRecognizer?.destroy()
        androidRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = VoiceListenState.Listening
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    _state.value = VoiceListenState.Processing
                }
                override fun onError(error: Int) {
                    _state.value = VoiceListenState.Error("Speech error code $error")
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    _state.value = VoiceListenState.Idle
                    if (text.isNotBlank()) onResult(text)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) onPartial(text)
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }
        androidRecognizer?.startListening(intent)
    }

    fun startWhisperCapture(modelPath: String, onResult: (String) -> Unit) {
        if (!hasMicPermission()) {
            _state.value = VoiceListenState.Error("Microphone permission is required")
            return
        }
        captureJob?.cancel()
        captureJob = scope.launch(Dispatchers.IO) {
            if (whisperLoadedPath != modelPath) {
                val loaded = whisperBridge.nativeLoadWhisper(modelPath)
                if (!loaded) {
                    _state.value = VoiceListenState.Error("Failed to initialize Whisper model")
                    return@launch
                }
                whisperLoadedPath = modelPath
            }
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                _state.value = VoiceListenState.Error("Audio hardware buffer unavailable")
                return@launch
            }
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                (minBuf * 2).coerceAtLeast(8192)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                _state.value = VoiceListenState.Error("Unable to initialize microphone recorder")
                return@launch
            }
            audioRecord = recorder
            recorder.startRecording()
            _state.value = VoiceListenState.Listening

            val collected = ArrayList<Float>(sampleRate * 8)
            val shortBuf = ShortArray(1024)
            val deadline = System.currentTimeMillis() + 6500L
            while (isActive && System.currentTimeMillis() < deadline) {
                val read = recorder.read(shortBuf, 0, shortBuf.size)
                for (i in 0 until read) {
                    collected.add(shortBuf[i] / 32768.0f)
                }
            }
            runCatching { recorder.stop() }
            recorder.release()
            audioRecord = null
            _state.value = VoiceListenState.Processing
            val transcript = whisperBridge.nativeTranscribePcm(collected.toFloatArray()).trim()
            _state.value = VoiceListenState.Idle
            if (transcript.isNotBlank()) {
                withContext(Dispatchers.Main) { onResult(transcript) }
            }
        }
    }

    fun stopListening() {
        androidRecognizer?.stopListening()
        captureJob?.cancel()
        runCatching { audioRecord?.stop(); audioRecord?.release() }
        audioRecord = null
        _state.value = VoiceListenState.Idle
    }

    fun release() {
        stopListening()
        androidRecognizer?.destroy()
        whisperBridge.nativeFreeWhisper()
    }
}

class TextToSpeechManager(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ready = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _voices = MutableStateFlow<List<Voice>>(emptyList())
    val voices: StateFlow<List<Voice>> = _voices.asStateFlow()

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts?.language = Locale.US
            _voices.value = tts?.voices?.sortedBy { it.name }.orEmpty()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { _isSpeaking.value = true }
                override fun onDone(utteranceId: String?) { _isSpeaking.value = false }
                @Deprecated("Deprecated in API 21")
                override fun onError(utteranceId: String?) { _isSpeaking.value = false }
            })
        }
    }

    fun speak(text: String, rate: Float = 1.0f, pitch: Float = 1.0f, voiceName: String? = null) {
        if (!ready || text.isBlank()) return
        tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
        tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
        if (voiceName != null) {
            _voices.value.find { it.name == voiceName }?.let { tts?.voice = it }
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    fun stop() {
        tts?.stop()
        _isSpeaking.value = false
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
    }
}

class WakeWordForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speechManager: SpeechRecognitionManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        speechManager = SpeechRecognitionManager(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (speechManager?.hasMicPermission() != true) {
            stopSelf()
            return START_NOT_STICKY
        }

        val wakePhrase = intent?.getStringExtra(EXTRA_WAKE_PHRASE) ?: "Hey Bee"
        val notification = buildNotification(wakePhrase)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        serviceScope.launch {
            if (speechManager?.hasMicPermission() == true) {
                speechManager?.startAndroidRecognition(
                    onPartial = { partial ->
                        if (partial.contains(wakePhrase, ignoreCase = true)) {
                            launchMainAssistant()
                        }
                    },
                    onResult = { result ->
                        if (result.contains(wakePhrase, ignoreCase = true)) {
                            launchMainAssistant()
                        }
                    }
                )
            }
        }
        return START_STICKY
    }

    private fun launchMainAssistant() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("from_wake_word", true)
        }
        startActivity(openIntent)
    }

    private fun buildNotification(phrase: String): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, WakeWordForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, AgentBeeApplication.CHANNEL_WAKE_WORD)
            .setContentTitle("Agent Bee Listening")
            .setContentText("Wake word active: \"$phrase\"")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        speechManager?.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.agentbee.app.STOP_WAKE"
        const val EXTRA_WAKE_PHRASE = "wake_phrase"
        private const val NOTIF_ID = 4101
    }
}
