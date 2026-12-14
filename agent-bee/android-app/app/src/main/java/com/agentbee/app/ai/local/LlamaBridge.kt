package com.agentbee.app.ai.local

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufInspection(
    val isValid: Boolean,
    val version: Int,
    val tensorCount: Long,
    val kvCount: Long,
    val fileSizeBytes: Long,
    val estimatedRamMb: Int,
    val error: String? = null
)

sealed interface LocalModelState {
    data object Unloaded : LocalModelState
    data class Loading(val modelName: String, val progress: Float) : LocalModelState
    data class Ready(val modelName: String, val modelPath: String, val ramEstimateMb: Int) : LocalModelState
    data class Error(val message: String) : LocalModelState
}

fun interface TokenCallback {
    fun onToken(token: String)
}

class LlamaBridge(private val context: Context) {

    private val _state = MutableStateFlow<LocalModelState>(LocalModelState.Unloaded)
    val state: StateFlow<LocalModelState> = _state.asStateFlow()

    init {
        try {
            System.loadLibrary("agentbee_native")
        } catch (t: UnsatisfiedLinkError) {
            _state.value = LocalModelState.Error("Native library not loaded: ${t.message}")
        }
    }

    private external fun nativeLoadModel(modelPath: String, nCtx: Int, nThreads: Int): Boolean
    private external fun nativeUnloadModel()
    private external fun nativeCancelGeneration()
    private external fun nativeGenerateStream(prompt: String, maxTokens: Int, callback: TokenCallback): Int

    fun getAvailableRamMb(): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return (memInfo.availMem / (1024L * 1024L)).toInt()
    }

    fun getTotalRamMb(): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return (memInfo.totalMem / (1024L * 1024L)).toInt()
    }

    fun inspectGgufFile(file: File): GgufInspection {
        if (!file.exists() || file.length() < 24) {
            return GgufInspection(false, 0, 0, 0, file.length(), 0, "File missing or smaller than GGUF header")
        }
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(24)
                raf.readFully(header)
                val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val magic = buf.int
                // 'GGUF' in little-endian = 0x46554747
                if (magic != 0x46554747) {
                    return GgufInspection(false, 0, 0, 0, file.length(), 0, "Invalid GGUF magic bytes")
                }
                val version = buf.int
                val tensorCount = buf.long
                val kvCount = buf.long
                val fileMb = (file.length() / (1024L * 1024L)).toInt()
                val ramEstimateMb = (fileMb * 1.25f).toInt() + 220
                GgufInspection(true, version, tensorCount, kvCount, file.length(), ramEstimateMb)
            }
        } catch (e: Exception) {
            GgufInspection(false, 0, 0, 0, file.length(), 0, e.message)
        }
    }

    suspend fun loadModel(
        modelName: String,
        file: File,
        nCtx: Int,
        nThreads: Int,
        lowRamGuard: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        _state.value = LocalModelState.Loading(modelName, 0.15f)
        val info = inspectGgufFile(file)
        if (!info.isValid) {
            val err = info.error ?: "Invalid GGUF file"
            _state.value = LocalModelState.Error(err)
            return@withContext Result.failure(IllegalArgumentException(err))
        }

        val availMb = getAvailableRamMb()
        if (lowRamGuard && info.estimatedRamMb > availMb) {
            val err = "Insufficient free RAM (${availMb}MB free, requires ~${info.estimatedRamMb}MB). Close apps or choose a smaller Q4_K_M model."
            _state.value = LocalModelState.Error(err)
            return@withContext Result.failure(IllegalStateException(err))
        }

        _state.value = LocalModelState.Loading(modelName, 0.55f)
        val ok = nativeLoadModel(file.absolutePath, nCtx, nThreads)
        if (!ok) {
            val err = "llama.cpp failed to initialize model context"
            _state.value = LocalModelState.Error(err)
            return@withContext Result.failure(RuntimeException(err))
        }

        _state.value = LocalModelState.Ready(modelName, file.absolutePath, info.estimatedRamMb)
        Result.success(Unit)
    }

    suspend fun generateChatReply(
        systemPrompt: String,
        historyPairs: List<Pair<String, String>>,
        userMessage: String,
        maxTokens: Int = 512,
        onToken: (String) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (_state.value !is LocalModelState.Ready) {
            return@withContext Result.failure(IllegalStateException("No local GGUF model loaded"))
        }

        // ChatML prompt format compatible with Qwen2.5 Instruct GGUF models
        val prompt = buildString {
            append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n")
            for ((role, text) in historyPairs.takeLast(6)) {
                append("<|im_start|>").append(role).append("\n").append(text).append("<|im_end|>\n")
            }
            append("<|im_start|>user\n").append(userMessage).append("<|im_end|>\n")
            append("<|im_start|>assistant\n")
        }

        val count = nativeGenerateStream(prompt, maxTokens) { token ->
            onToken(token)
        }
        if (count < 0) {
            Result.failure(RuntimeException("Inference error code $count"))
        } else {
            Result.success(count)
        }
    }

    fun cancelGeneration() {
        nativeCancelGeneration()
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        nativeUnloadModel()
        _state.value = LocalModelState.Unloaded
    }
}
