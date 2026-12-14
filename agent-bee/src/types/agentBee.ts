export type AssetCategory = "LLM_GGUF" | "STT_WHISPER" | "TTS_PIPER";

export interface CatalogModel {
  id: string;
  name: string;
  category: AssetCategory;
  fileName: string;
  downloadUrl: string;
  companionFileName?: string;
  companionDownloadUrl?: string;
  approxSizeMb: number;
  ramRequiredMb: number;
  architecture: string;
  engineLabel: string;
  description: string;
}

export interface StoredAsset {
  id: string;
  name: string;
  category: AssetCategory;
  sizeBytes: number;
  sha256: string;
  ramEstimateMb: number;
  architecture: string;
  headerSummary: string;
  companionName?: string;
  isActive: boolean;
  installedAt: number;
  blob?: Blob;
}

export interface PartialDownload {
  id: string;
  chunks: Blob[];
  bytesDownloaded: number;
  totalBytes: number;
  updatedAt: number;
}

export interface GroundingSource {
  title: string;
  uri: string;
}

export interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  content: string;
  timestamp: number;
  engineTag: string;
  sources?: GroundingSource[];
}

export interface Conversation {
  id: string;
  title: string;
  createdAt: number;
  updatedAt: number;
  messages: ChatMessage[];
}

export interface AppSettings {
  accentPreset: "NEON_GREEN" | "GOLD_AMBER";
  systemPrompt: string;
  autoSpeakReplies: boolean;
  ttsRate: number;
  ttsPitch: number;
  ttsVolume: number;
  selectedVoiceURI: string;
  wakeWordPhrase: string;
  lowRamMode: boolean;
  contextTokens: number;
  showSplashOnBoot: boolean;
  webSearchEnabled: boolean;
}

export interface AndroidProjectFile {
  path: string;
  size: number;
  content: string;
}

export type MemoryCategory = "LIKE" | "DISLIKE" | "BEHAVIOR" | "PREFERENCE" | "FACT";

export interface UserMemoryItem {
  id: string;
  category: MemoryCategory;
  content: string;
  reinforcements: number;
  createdAt: number;
  lastObservedAt: number;
}
