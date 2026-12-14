package com.agentbee.app.voice

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.agentbee.app.AgentBeeApplication
import com.agentbee.app.MainActivity
import com.agentbee.app.device.DeviceActionResult
import com.agentbee.app.device.IntentToolRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LiveVoiceCallService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var timerJob: Job? = null
    private var speechManager: SpeechRecognitionManager? = null
    private var windowManager: WindowManager? = null
    private var orbView: TextView? = null
    private var elapsedSeconds = 0
    private var isMuted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        speechManager = SpeechRecognitionManager(this)
        if (Settings.canDrawOverlays(this)) {
            showFloatingVoiceOrb()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END_CALL -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_MUTE -> {
                isMuted = !isMuted
                if (isMuted) speechManager?.stopListening() else startListeningTurn()
                updateNotification()
                return START_STICKY
            }
        }

        if (speechManager?.hasMicPermission() != true) {
            stopSelf()
            return START_NOT_STICKY
        }

        _isCallActive.value = true
        val notif = buildCallNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        startCallTimer()
        if (!isMuted) startListeningTurn()
        return START_STICKY
    }

    private fun startCallTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                elapsedSeconds++
                _callDurationSec.value = elapsedSeconds
                updateNotification()
            }
        }
    }

    private fun startListeningTurn() {
        val sm = speechManager ?: return
        if (isMuted || !sm.hasMicPermission()) return
        sm.startAndroidRecognition(
            onPartial = { orbView?.text = "..." },
            onResult = { spoken ->
                orbView?.text = "AI"
                handleVoiceTurn(spoken)
            }
        )
    }

    private fun handleVoiceTurn(spoken: String) {
        val app = application as AgentBeeApplication
        val router = IntentToolRouter(app.container.deviceControl)

        val actionRes = router.tryExecuteCommand(spoken)
        if (actionRes != null) {
            val reply = when (actionRes) {
                is DeviceActionResult.Success -> actionRes.message
                is DeviceActionResult.PermissionRequired -> actionRes.reason
                is DeviceActionResult.AppNotInstalled -> if (actionRes.isOnline) {
                    "${actionRes.appQuery} is not installed. Say install ${actionRes.appQuery} to open Google Play Store."
                } else {
                    "${actionRes.appQuery} is not installed and you are offline."
                }
                is DeviceActionResult.Unsupported -> actionRes.reason
            }
            app.container.ttsManager.speak(reply)
            scope.launch {
                delay(2200L)
                if (!isMuted) startListeningTurn()
            }
            return
        }

        scope.launch {
            val sb = StringBuilder()
            app.container.llamaBridge.generateChatReply(
                systemPrompt = "You are AGENT BEE on a live voice call. Reply concisely and clearly.",
                historyPairs = emptyList(),
                userMessage = spoken,
                maxTokens = 160
            ) { tok -> sb.append(tok) }

            val reply = sb.toString().ifBlank { "Local model not loaded. Open Agent Bee to activate a GGUF brain." }
            app.container.ttsManager.speak(reply)
            delay(2500L)
            if (!isMuted) startListeningTurn()
        }
    }

    private fun showFloatingVoiceOrb() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 36
            y = 180
        }

        val orb = TextView(this).apply {
            text = "LIVE"
            textSize = 12f
            setTextColor(Color.parseColor("#080A0C"))
            setPadding(34, 34, 34, 34)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#39FF14"))
                setStroke(4, Color.parseColor("#FFB800"))
            }
        }

        var ix = 0
        var iy = 0
        var tx = 0f
        var ty = 0f
        orb.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    ix = params.x; iy = params.y; tx = ev.rawX; ty = ev.rawY; true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = ix - (ev.rawX - tx).toInt()
                    params.y = iy + (ev.rawY - ty).toInt()
                    windowManager?.updateViewLayout(orb, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (kotlin.math.abs(ev.rawX - tx) + kotlin.math.abs(ev.rawY - ty) < 15f) {
                        val open = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(open)
                    }
                    true
                }
                else -> false
            }
        }

        orbView = orb
        windowManager?.addView(orb, params)
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIF_ID, buildCallNotification())
    }

    private fun buildCallNotification(): Notification {
        val mins = elapsedSeconds / 60
        val secs = elapsedSeconds % 60
        val timerLabel = "%02d:%02d".format(mins, secs)

        val openPending = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val mutePending = PendingIntent.getService(
            this, 11,
            Intent(this, LiveVoiceCallService::class.java).setAction(ACTION_TOGGLE_MUTE),
            PendingIntent.FLAG_IMMUTABLE
        )
        val endPending = PendingIntent.getService(
            this, 12,
            Intent(this, LiveVoiceCallService::class.java).setAction(ACTION_END_CALL),
            PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, AgentBeeApplication.CHANNEL_LIVE_CALL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("AGENT BEE · Live Voice Call ($timerLabel)")
            .setContentText(if (isMuted) "Microphone muted · Tap to resume" else "Talking hands-free in background")
            .setOngoing(true)
            .setUsesChronometer(true)
            .setContentIntent(openPending)
            .addAction(0, if (isMuted) "Unmute" else "Mute", mutePending)
            .addAction(0, "End Call", endPending)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val caller = Person.Builder().setName("Agent Bee AI").setImportant(true).build()
            val nativeBuilder = Notification.Builder(this, AgentBeeApplication.CHANNEL_LIVE_CALL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setCategory(Notification.CATEGORY_CALL)
                .setContentIntent(openPending)
                .setOngoing(true)
                .setUsesChronometer(true)
                .setStyle(
                    Notification.CallStyle.forOngoingCall(caller, endPending)
                )
            return nativeBuilder.build()
        }
        return builder.build()
    }

    override fun onDestroy() {
        _isCallActive.value = false
        _callDurationSec.value = 0
        timerJob?.cancel()
        speechManager?.release()
        orbView?.let { runCatching { windowManager?.removeView(it) } }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_END_CALL = "com.agentbee.app.END_LIVE_CALL"
        const val ACTION_TOGGLE_MUTE = "com.agentbee.app.MUTE_LIVE_CALL"
        private const val NOTIF_ID = 4301

        private val _isCallActive = MutableStateFlow(false)
        val isCallActive: StateFlow<Boolean> = _isCallActive.asStateFlow()

        private val _callDurationSec = MutableStateFlow(0)
        val callDurationSec: StateFlow<Int> = _callDurationSec.asStateFlow()
    }
}
