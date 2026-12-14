import { AssetCategory } from "../types/agentBee";

export interface ParsedHeaderResult {
  valid: boolean;
  category: AssetCategory;
  architecture: string;
  summary: string;
  ramEstimateMb: number;
  error?: string;
}

export async function inspectModelBlob(
  fileName: string,
  blob: Blob
): Promise<ParsedHeaderResult> {
  const lower = fileName.toLowerCase();
  const sizeMb = Math.max(1, Math.round(blob.size / (1024 * 1024)));

  if (lower.endsWith(".gguf")) {
    if (blob.size < 24) {
      return {
        valid: false,
        category: "LLM_GGUF",
        architecture: "Invalid",
        summary: "File smaller than 24-byte GGUF header",
        ramEstimateMb: 0,
        error: "Corrupted or truncated GGUF file.",
      };
    }
    const headerBuf = await blob.slice(0, 24).arrayBuffer();
    const view = new DataView(headerBuf);
    const magic = view.getUint32(0, true);
    // 'GGUF' = 0x46554747 little-endian
    if (magic !== 0x46554747) {
      return {
        valid: false,
        category: "LLM_GGUF",
        architecture: "Unknown",
        summary: `Invalid magic 0x${magic.toString(16)}`,
        ramEstimateMb: 0,
        error: "File does not contain valid GGUF magic bytes.",
      };
    }
    const version = view.getUint32(4, true);
    const tensorCount = Number(view.getBigUint64(8, true));
    const kvCount = Number(view.getBigUint64(16, true));
    const ramEstimateMb = Math.round(sizeMb * 1.25) + 220;

    return {
      valid: true,
      category: "LLM_GGUF",
      architecture: `GGUF v${version}`,
      summary: `GGUF v${version} · ${tensorCount} tensors · ${kvCount} metadata keys`,
      ramEstimateMb,
    };
  }

  if (lower.endsWith(".bin")) {
    if (blob.size < 16) {
      return {
        valid: false,
        category: "STT_WHISPER",
        architecture: "Invalid",
        summary: "File too small",
        ramEstimateMb: 0,
        error: "Truncated Whisper binary file.",
      };
    }
    const headerBuf = await blob.slice(0, 8).arrayBuffer();
    const view = new DataView(headerBuf);
    const magic = view.getUint32(0, true);
    const isGgml =
      magic === 0x67676d6c || magic === 0x67676d66 || magic === 0x67676d74;
    if (!isGgml) {
      return {
        valid: false,
        category: "STT_WHISPER",
        architecture: "Unknown .bin",
        summary: `Magic 0x${magic.toString(16)}`,
        ramEstimateMb: 0,
        error: "Expected Whisper GGML magic header (ggml / ggmf / ggjt).",
      };
    }
    return {
      valid: true,
      category: "STT_WHISPER",
      architecture: "Whisper GGML",
      summary: `Valid Whisper GGML binary (${sizeMb} MB)`,
      ramEstimateMb: sizeMb + 180,
    };
  }

  if (lower.endsWith(".onnx")) {
    if (blob.size < 1024) {
      return {
        valid: false,
        category: "TTS_PIPER",
        architecture: "Invalid ONNX",
        summary: "File too small",
        ramEstimateMb: 0,
        error: "Invalid Piper ONNX voice file.",
      };
    }
    return {
      valid: true,
      category: "TTS_PIPER",
      architecture: "Piper ONNX",
      summary: `Piper VITS ONNX graph (${sizeMb} MB)`,
      ramEstimateMb: sizeMb + 120,
    };
  }

  return {
    valid: false,
    category: "LLM_GGUF",
    architecture: "Unsupported",
    summary: "Unsupported extension",
    ramEstimateMb: 0,
    error: "Select a .gguf model, Whisper ggml .bin file, or Piper .onnx voice.",
  };
}

export async function computeBlobSha256(blob: Blob): Promise<string> {
  // Hash first 16MB + tail for multi-GB browser responsiveness while staying deterministic,
  // or full blob if <= 64MB
  const target =
    blob.size <= 64 * 1024 * 1024
      ? await blob.arrayBuffer()
      : await new Blob([
          blob.slice(0, 16 * 1024 * 1024),
          blob.slice(blob.size - 4 * 1024 * 1024),
        ]).arrayBuffer();
  const hashBuffer = await crypto.subtle.digest("SHA-256", target);
  return Array.from(new Uint8Array(hashBuffer))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}
