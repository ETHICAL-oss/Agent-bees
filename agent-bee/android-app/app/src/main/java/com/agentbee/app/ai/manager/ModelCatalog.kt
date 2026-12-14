package com.agentbee.app.ai.manager

enum class AssetCategory(val dirName: String, val dbCategory: String) {
    LLM_GGUF("llm", "LLM_GGUF"),
    STT_WHISPER("stt", "STT_WHISPER"),
    TTS_PIPER("tts", "TTS_PIPER")
}

data class CatalogModelItem(
    val id: String,
    val name: String,
    val category: AssetCategory,
    val fileName: String,
    val downloadUrl: String,
    val companionFileName: String? = null,
    val companionDownloadUrl: String? = null,
    val approxSizeMb: Int,
    val ramRequiredMb: Int,
    val architecture: String,
    val engineLabel: String,
    val description: String
)

object ModelCatalog {
    val entries: List<CatalogModelItem> = listOf(
        // AI Brain (GGUF for llama.cpp)
        CatalogModelItem(
            id = "qwen25-1.5b-q4km",
            name = "Qwen2.5 1.5B Instruct (Q4_K_M)",
            category = AssetCategory.LLM_GGUF,
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            approxSizeMb = 1120,
            ramRequiredMb = 1850,
            architecture = "Qwen2 · Q4_K_M",
            engineLabel = "llama.cpp JNI",
            description = "Recommended offline assistant brain for 4GB+ RAM Android phones."
        ),
        CatalogModelItem(
            id = "qwen25-0.5b-q4km",
            name = "Qwen2.5 0.5B Instruct (Q4_K_M)",
            category = AssetCategory.LLM_GGUF,
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            approxSizeMb = 415,
            ramRequiredMb = 820,
            architecture = "Qwen2 · Q4_K_M",
            engineLabel = "llama.cpp JNI",
            description = "Ultra-lightweight GGUF optimized for 2GB–3GB low-RAM Android devices."
        ),
        CatalogModelItem(
            id = "smollm2-360m-q8",
            name = "SmolLM2 360M Instruct (Q8_0)",
            category = AssetCategory.LLM_GGUF,
            fileName = "smollm2-360m-instruct-q8_0.gguf",
            downloadUrl = "https://huggingface.co/HuggingFaceTB/SmolLM2-360M-Instruct-GGUF/resolve/main/smollm2-360m-instruct-q8_0.gguf",
            approxSizeMb = 386,
            ramRequiredMb = 720,
            architecture = "Llama · Q8_0",
            engineLabel = "llama.cpp JNI",
            description = "Fast compact model with instant loading and minimal thermal throttling."
        ),
        // Speech Recognition (Whisper GGML)
        CatalogModelItem(
            id = "whisper-tiny-en",
            name = "Whisper Tiny English (ggml)",
            category = AssetCategory.STT_WHISPER,
            fileName = "ggml-tiny.en.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en.bin",
            approxSizeMb = 75,
            ramRequiredMb = 260,
            architecture = "Whisper Tiny · FP16",
            engineLabel = "whisper.cpp JNI",
            description = "Fast offline speech recognition model for English voice commands."
        ),
        CatalogModelItem(
            id = "whisper-base-en",
            name = "Whisper Base English (ggml)",
            category = AssetCategory.STT_WHISPER,
            fileName = "ggml-base.en.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin",
            approxSizeMb = 142,
            ramRequiredMb = 390,
            architecture = "Whisper Base · FP16",
            engineLabel = "whisper.cpp JNI",
            description = "Higher accuracy offline English transcription with moderate RAM footprint."
        ),
        // Text-to-Speech (Piper ONNX + JSON config)
        CatalogModelItem(
            id = "piper-amy-low",
            name = "Piper Amy (US English · Low)",
            category = AssetCategory.TTS_PIPER,
            fileName = "en_US-amy-low.onnx",
            downloadUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/low/en_US-amy-low.onnx",
            companionFileName = "en_US-amy-low.onnx.json",
            companionDownloadUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/low/en_US-amy-low.onnx.json",
            approxSizeMb = 61,
            ramRequiredMb = 180,
            architecture = "Piper VITS · ONNX",
            engineLabel = "Piper ONNX",
            description = "Compact offline neural voice including required .onnx.json phonemizer config."
        ),
        CatalogModelItem(
            id = "piper-lessac-medium",
            name = "Piper Lessac (US English · Medium)",
            category = AssetCategory.TTS_PIPER,
            fileName = "en_US-lessac-medium.onnx",
            downloadUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/lessac/medium/en_US-lessac-medium.onnx",
            companionFileName = "en_US-lessac-medium.onnx.json",
            companionDownloadUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/lessac/medium/en_US-lessac-medium.onnx.json",
            approxSizeMb = 64,
            ramRequiredMb = 210,
            architecture = "Piper VITS · ONNX",
            engineLabel = "Piper ONNX",
            description = "Clear studio-grade English neural voice with companion JSON metadata."
        )
    )
}
