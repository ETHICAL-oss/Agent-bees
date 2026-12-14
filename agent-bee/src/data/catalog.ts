import { CatalogModel } from "../types/agentBee";

export const MODEL_CATALOG: CatalogModel[] = [
  {
    id: "qwen25-1.5b-q4km",
    name: "Qwen2.5 1.5B Instruct (Q4_K_M)",
    category: "LLM_GGUF",
    fileName: "qwen2.5-1.5b-instruct-q4_k_m.gguf",
    downloadUrl:
      "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
    approxSizeMb: 1120,
    ramRequiredMb: 1850,
    architecture: "Qwen2 · Q4_K_M",
    engineLabel: "llama.cpp JNI",
    description:
      "Primary offline Android assistant brain for 4GB+ RAM devices. Supports ChatML instruction format.",
  },
  {
    id: "qwen25-0.5b-q4km",
    name: "Qwen2.5 0.5B Instruct (Q4_K_M)",
    category: "LLM_GGUF",
    fileName: "qwen2.5-0.5b-instruct-q4_k_m.gguf",
    downloadUrl:
      "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
    approxSizeMb: 415,
    ramRequiredMb: 820,
    architecture: "Qwen2 · Q4_K_M",
    engineLabel: "llama.cpp JNI",
    description:
      "Compact GGUF variant designed for entry-level 2GB–3GB RAM Android phones.",
  },
  {
    id: "smollm2-360m-q8",
    name: "SmolLM2 360M Instruct (Q8_0)",
    category: "LLM_GGUF",
    fileName: "smollm2-360m-instruct-q8_0.gguf",
    downloadUrl:
      "https://huggingface.co/HuggingFaceTB/SmolLM2-360M-Instruct-GGUF/resolve/main/smollm2-360m-instruct-q8_0.gguf",
    approxSizeMb: 386,
    ramRequiredMb: 720,
    architecture: "Llama · Q8_0",
    engineLabel: "llama.cpp JNI",
    description:
      "Ultra-fast compact model for low-latency offline queries and minimal battery drain.",
  },
  {
    id: "whisper-tiny-en",
    name: "Whisper Tiny English (ggml)",
    category: "STT_WHISPER",
    fileName: "ggml-tiny.en.bin",
    downloadUrl:
      "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en.bin",
    approxSizeMb: 75,
    ramRequiredMb: 260,
    architecture: "Whisper Tiny · FP16",
    engineLabel: "whisper.cpp JNI",
    description:
      "Lightweight offline speech-to-text model ideal for fast voice command transcription.",
  },
  {
    id: "whisper-base-en",
    name: "Whisper Base English (ggml)",
    category: "STT_WHISPER",
    fileName: "ggml-base.en.bin",
    downloadUrl:
      "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin",
    approxSizeMb: 142,
    ramRequiredMb: 390,
    architecture: "Whisper Base · FP16",
    engineLabel: "whisper.cpp JNI",
    description:
      "Balanced offline English speech recognition with stronger noisy-environment accuracy.",
  },
  {
    id: "piper-amy-low",
    name: "Piper Amy (US English · Low)",
    category: "TTS_PIPER",
    fileName: "en_US-amy-low.onnx",
    downloadUrl:
      "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/low/en_US-amy-low.onnx",
    companionFileName: "en_US-amy-low.onnx.json",
    companionDownloadUrl:
      "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/low/en_US-amy-low.onnx.json",
    approxSizeMb: 61,
    ramRequiredMb: 180,
    architecture: "Piper VITS · ONNX",
    engineLabel: "Piper ONNX",
    description:
      "Compact neural offline voice including its required .onnx.json phonemizer config.",
  },
  {
    id: "piper-lessac-medium",
    name: "Piper Lessac (US English · Medium)",
    category: "TTS_PIPER",
    fileName: "en_US-lessac-medium.onnx",
    downloadUrl:
      "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/lessac/medium/en_US-lessac-medium.onnx",
    companionFileName: "en_US-lessac-medium.onnx.json",
    companionDownloadUrl:
      "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/lessac/medium/en_US-lessac-medium.onnx.json",
    approxSizeMb: 64,
    ramRequiredMb: 210,
    architecture: "Piper VITS · ONNX",
    engineLabel: "Piper ONNX",
    description:
      "Studio-clarity neural English voice with companion JSON metadata.",
  },
];
