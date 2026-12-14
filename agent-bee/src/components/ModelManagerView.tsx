import { useEffect, useRef, useState } from "react";
import {
  Download,
  Upload,
  Pause,
  Play,
  X,
  Trash2,
  CheckCircle2,
  HardDrive,
  AlertCircle,
} from "lucide-react";
import { MODEL_CATALOG } from "../data/catalog";
import { AssetCategory, CatalogModel, StoredAsset } from "../types/agentBee";
import { computeBlobSha256, inspectModelBlob } from "../utils/ggufParser";
import {
  deletePartialDownload,
  deleteStoredAsset,
  getPartialDownload,
  listStoredAssets,
  savePartialDownload,
  saveStoredAsset,
  setActiveStoredAsset,
} from "../utils/modelDb";

interface DownloadState {
  status: "downloading" | "paused" | "verifying" | "error";
  bytesDownloaded: number;
  totalBytes: number;
  error?: string;
}

export function ModelManagerView() {
  const [tab, setTab] = useState<AssetCategory>("LLM_GGUF");
  const [installed, setInstalled] = useState<StoredAsset[]>([]);
  const [downloads, setDownloads] = useState<Record<string, DownloadState>>({});
  const [storageInfo, setStorageInfo] = useState<{ usedMb: number; quotaMb: number } | null>(null);
  const [uploadNotice, setUploadNotice] = useState<{ ok: boolean; text: string } | null>(null);

  const controllersRef = useRef<Record<string, AbortController>>({});
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  async function refreshAssets() {
    const list = await listStoredAssets();
    setInstalled(list);
    if ("storage" in navigator && navigator.storage.estimate) {
      const est = await navigator.storage.estimate();
      setStorageInfo({
        usedMb: Math.round((est.usage ?? 0) / (1024 * 1024)),
        quotaMb: Math.round((est.quota ?? 0) / (1024 * 1024)),
      });
    }
  }

  useEffect(() => {
    refreshAssets();
    // Restore any paused downloads from IndexedDB
    (async () => {
      const restored: Record<string, DownloadState> = {};
      for (const item of MODEL_CATALOG) {
        const part = await getPartialDownload(item.id);
        if (part && part.bytesDownloaded > 0) {
          restored[item.id] = {
            status: "paused",
            bytesDownloaded: part.bytesDownloaded,
            totalBytes: part.totalBytes,
          };
        }
      }
      if (Object.keys(restored).length > 0) {
        setDownloads((prev) => ({ ...restored, ...prev }));
      }
    })();
  }, []);

  async function startOrResumeDownload(item: CatalogModel) {
    const existing = await getPartialDownload(item.id);
    const resumeOffset = existing?.bytesDownloaded ?? 0;
    const chunks: Blob[] = existing?.chunks ? [...existing.chunks] : [];
    let bytesDownloaded = resumeOffset;
    let totalBytes = existing?.totalBytes ?? item.approxSizeMb * 1024 * 1024;

    const controller = new AbortController();
    controllersRef.current[item.id] = controller;

    setDownloads((prev) => ({
      ...prev,
      [item.id]: { status: "downloading", bytesDownloaded, totalBytes },
    }));

    try {
      const proxyUrl = `/api/models/proxy?url=${encodeURIComponent(item.downloadUrl)}`;
      const headers: Record<string, string> = {};
      if (resumeOffset > 0) {
        headers["Range"] = `bytes=${resumeOffset}-`;
      }

      const resp = await fetch(proxyUrl, { headers, signal: controller.signal });
      if (!resp.ok && resp.status !== 206) {
        throw new Error(`HTTP ${resp.status} downloading ${item.fileName}`);
      }

      const isPartial = resp.status === 206;
      const contentLen = Number(resp.headers.get("content-length") || 0);
      if (isPartial && contentLen > 0) {
        totalBytes = resumeOffset + contentLen;
      } else if (contentLen > 0) {
        totalBytes = contentLen;
        if (!isPartial && resumeOffset > 0) {
          chunks.length = 0;
          bytesDownloaded = 0;
        }
      }

      const reader = resp.body?.getReader();
      if (!reader) throw new Error("Streaming reader unavailable");

      let lastSave = Date.now();
      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        if (value) {
          chunks.push(new Blob([value]));
          bytesDownloaded += value.byteLength;
          setDownloads((prev) => ({
            ...prev,
            [item.id]: { status: "downloading", bytesDownloaded, totalBytes },
          }));

          if (Date.now() - lastSave > 1500) {
            lastSave = Date.now();
            await savePartialDownload({
              id: item.id,
              chunks,
              bytesDownloaded,
              totalBytes,
              updatedAt: Date.now(),
            });
          }
        }
      }

      setDownloads((prev) => ({
        ...prev,
        [item.id]: { status: "verifying", bytesDownloaded, totalBytes },
      }));

      const finalBlob = new Blob(chunks);
      const inspection = await inspectModelBlob(item.fileName, finalBlob);
      if (!inspection.valid) {
        throw new Error(inspection.error || "Downloaded file failed header verification");
      }

      // Download companion .onnx.json if Piper TTS
      let companionName: string | undefined;
      if (item.companionDownloadUrl && item.companionFileName) {
        const compRes = await fetch(
          `/api/models/proxy?url=${encodeURIComponent(item.companionDownloadUrl)}`
        );
        if (!compRes.ok) {
          throw new Error(`Missing required companion file ${item.companionFileName}`);
        }
        await compRes.text();
        companionName = item.companionFileName;
      }

      const sha256 = await computeBlobSha256(finalBlob);
      await saveStoredAsset({
        id: item.id,
        name: item.name,
        category: item.category,
        sizeBytes: finalBlob.size,
        sha256,
        ramEstimateMb: inspection.ramEstimateMb,
        architecture: inspection.architecture,
        headerSummary: inspection.summary,
        companionName,
        isActive: false,
        installedAt: Date.now(),
        blob: finalBlob,
      });

      await deletePartialDownload(item.id);
      setDownloads((prev) => {
        const copy = { ...prev };
        delete copy[item.id];
        return copy;
      });
      await refreshAssets();
    } catch (err: unknown) {
      if ((err as Error).name === "AbortError") {
        await savePartialDownload({
          id: item.id,
          chunks,
          bytesDownloaded,
          totalBytes,
          updatedAt: Date.now(),
        });
        setDownloads((prev) => ({
          ...prev,
          [item.id]: { status: "paused", bytesDownloaded, totalBytes },
        }));
      } else {
        setDownloads((prev) => ({
          ...prev,
          [item.id]: {
            status: "error",
            bytesDownloaded,
            totalBytes,
            error: err instanceof Error ? err.message : "Download failed",
          },
        }));
      }
    } finally {
      delete controllersRef.current[item.id];
    }
  }

  function pauseDownload(itemId: string) {
    controllersRef.current[itemId]?.abort();
  }

  async function cancelDownload(itemId: string) {
    controllersRef.current[itemId]?.abort();
    await deletePartialDownload(itemId);
    setDownloads((prev) => {
      const copy = { ...prev };
      delete copy[itemId];
      return copy;
    });
  }

  async function handleFileUpload(files: FileList | null) {
    if (!files || files.length === 0) return;
    setUploadNotice(null);

    const fileArray = Array.from(files);
    const primary = fileArray.find(
      (f) =>
        f.name.toLowerCase().endsWith(".gguf") ||
        f.name.toLowerCase().endsWith(".bin") ||
        f.name.toLowerCase().endsWith(".onnx")
    );

    if (!primary) {
      setUploadNotice({
        ok: false,
        text: "Please upload a .gguf model, Whisper .bin file, or Piper .onnx voice (with optional .onnx.json).",
      });
      return;
    }

    const inspection = await inspectModelBlob(primary.name, primary);
    if (!inspection.valid) {
      setUploadNotice({
        ok: false,
        text: inspection.error || "File signature check failed.",
      });
      return;
    }

    let companionName: string | undefined;
    if (inspection.category === "TTS_PIPER") {
      const jsonFile = fileArray.find((f) => f.name.toLowerCase().endsWith(".onnx.json"));
      if (!jsonFile) {
        setUploadNotice({
          ok: false,
          text: `Piper voice '${primary.name}' requires selecting its companion '${primary.name}.json' file at the same time.`,
        });
        return;
      }
      companionName = jsonFile.name;
    }

    const sha256 = await computeBlobSha256(primary);
    await saveStoredAsset({
      id: `local-${primary.name}-${Date.now()}`,
      name: primary.name,
      category: inspection.category,
      sizeBytes: primary.size,
      sha256,
      ramEstimateMb: inspection.ramEstimateMb,
      architecture: inspection.architecture,
      headerSummary: inspection.summary,
      companionName,
      isActive: false,
      installedAt: Date.now(),
      blob: primary,
    });

    setTab(inspection.category);
    setUploadNotice({
      ok: true,
      text: `Verified & stored ${primary.name} (${inspection.summary}).`,
    });
    await refreshAssets();
  }

  const catalogItems = MODEL_CATALOG.filter((m) => m.category === tab);
  const installedItems = installed.filter((a) => a.category === tab);

  return (
    <div className="max-w-6xl mx-auto px-6 py-8 space-y-6">
      <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
        <div>
          <h2 className="text-2xl font-semibold text-[#F1F5F9]">
            Model &amp; Voice Manager
          </h2>
          <p className="mt-1 text-xs text-[#94A3B8]">
            Real HTTP Range-resumable downloads from Hugging Face, binary header verification, and local file import stored in browser IndexedDB.
          </p>
        </div>

        <div className="flex items-center gap-3 shrink-0">
          {storageInfo && (
            <div className="flex items-center gap-2 text-xs text-[#94A3B8] font-mono tabular-nums">
              <HardDrive className="w-4 h-4 text-[#FFB800]" />
              <span>
                {storageInfo.usedMb} MB used / {storageInfo.quotaMb} MB quota
              </span>
            </div>
          )}
          <input
            ref={fileInputRef}
            type="file"
            multiple
            accept=".gguf,.bin,.onnx,.json"
            className="hidden"
            onChange={(e) => handleFileUpload(e.target.files)}
          />
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="flex items-center gap-2 px-4 py-2 rounded-lg text-xs font-semibold bg-[#FFB800] text-[#080A0C] hover:bg-[#FFC933] transition-colors whitespace-nowrap"
          >
            <Upload className="w-3.5 h-3.5" />
            <span>Upload Local Model</span>
          </button>
        </div>
      </div>

      {uploadNotice && (
        <div
          className={`flex items-center gap-2.5 rounded-xl border px-4 py-3 text-xs ${
            uploadNotice.ok
              ? "border-[#39FF14]/30 bg-[#39FF14]/10 text-[#39FF14]"
              : "border-red-500/30 bg-red-500/10 text-red-300"
          }`}
        >
          {uploadNotice.ok ? (
            <CheckCircle2 className="w-4 h-4 shrink-0" />
          ) : (
            <AlertCircle className="w-4 h-4 shrink-0" />
          )}
          <span>{uploadNotice.text}</span>
        </div>
      )}

      {/* Segmented Category Tabs */}
      <div className="inline-flex items-center gap-1 p-1 rounded-xl border border-[#1F2730] bg-[#0D1116]">
        {(
          [
            { id: "LLM_GGUF", label: "AI Brain (GGUF)" },
            { id: "STT_WHISPER", label: "Speech Recognition (Whisper)" },
            { id: "TTS_PIPER", label: "Text-to-Speech (Piper)" },
          ] as const
        ).map((item) => (
          <button
            key={item.id}
            type="button"
            onClick={() => setTab(item.id)}
            className={`px-4 py-2 rounded-lg text-xs font-medium transition-colors whitespace-nowrap ${
              tab === item.id
                ? "bg-[#19212B] text-[#39FF14]"
                : "text-[#94A3B8] hover:text-[#F1F5F9]"
            }`}
          >
            {item.label}
          </button>
        ))}
      </div>

      {/* Installed Models Section */}
      <div className="space-y-3">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            Installed Locally ({installedItems.length})
          </h3>
          {installedItems.some((i) => i.isActive) && (
            <button
              type="button"
              onClick={async () => {
                await setActiveStoredAsset(tab, null);
                await refreshAssets();
              }}
              className="text-xs text-[#94A3B8] hover:text-[#F1F5F9]"
            >
              Deactivate / Use System Default
            </button>
          )}
        </div>

        {installedItems.length === 0 ? (
          <div className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-6 text-xs text-[#64748B]">
            No local files stored for this category yet. Download from the catalog below or upload a verified file from disk.
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            {installedItems.map((asset) => (
              <div
                key={asset.id}
                className={`rounded-xl border p-4 bg-[#10151B] ${
                  asset.isActive ? "border-[#39FF14]/60" : "border-[#222B35]"
                }`}
              >
                <div className="flex items-start justify-between gap-3">
                  <div className="min-w-0">
                    <p className="text-sm font-semibold text-[#F1F5F9] truncate">
                      {asset.name}
                    </p>
                    <p className="mt-1 text-xs text-[#94A3B8] font-mono tabular-nums">
                      {asset.headerSummary} · {(asset.sizeBytes / (1024 * 1024)).toFixed(1)} MB · ~{asset.ramEstimateMb} MB RAM
                    </p>
                    <p className="mt-1 text-[11px] text-[#64748B] font-mono truncate">
                      SHA-256: {asset.sha256.slice(0, 20)}...
                      {asset.companionName ? ` · Config: ${asset.companionName}` : ""}
                    </p>
                  </div>
                </div>
                <div className="mt-4 flex items-center gap-2.5">
                  <button
                    type="button"
                    onClick={async () => {
                      await setActiveStoredAsset(
                        asset.category,
                        asset.isActive ? null : asset.id
                      );
                      await refreshAssets();
                    }}
                    className={`px-3.5 py-1.5 rounded-lg text-xs font-semibold transition-colors whitespace-nowrap ${
                      asset.isActive
                        ? "bg-[#FFB800] text-[#080A0C]"
                        : "bg-[#39FF14] text-[#080A0C]"
                    }`}
                  >
                    {asset.isActive ? "Active (Deactivate)" : "Activate"}
                  </button>
                  <button
                    type="button"
                    onClick={async () => {
                      await deleteStoredAsset(asset.id);
                      await refreshAssets();
                    }}
                    className="flex items-center gap-1 px-3 py-1.5 rounded-lg text-xs text-red-400 border border-red-500/20 hover:bg-red-500/10 whitespace-nowrap"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                    <span>Delete</span>
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Trusted Repository Catalog */}
      <div className="space-y-3 pt-2">
        <h3 className="text-sm font-semibold text-[#39FF14]">
          Trusted Hugging Face Catalog
        </h3>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {catalogItems.map((item) => {
            const dl = downloads[item.id];
            const isInstalled = installed.some((a) => a.id === item.id);
            const pct =
              dl && dl.totalBytes > 0
                ? Math.min(100, Math.round((dl.bytesDownloaded / dl.totalBytes) * 100))
                : 0;

            return (
              <div
                key={item.id}
                className="rounded-xl border border-[#222B35] bg-[#0D1116] p-5 flex flex-col justify-between"
              >
                <div>
                  <div className="flex items-start justify-between gap-2">
                    <h4 className="text-sm font-semibold text-[#F1F5F9]">{item.name}</h4>
                    <span className="text-xs font-mono text-[#FFB800] shrink-0">
                      {item.engineLabel}
                    </span>
                  </div>
                  <p className="mt-1 text-xs text-[#94A3B8] font-mono tabular-nums">
                    {item.architecture} · {item.approxSizeMb} MB · RAM ~{item.ramRequiredMb} MB
                  </p>
                  <p className="mt-2.5 text-xs text-[#CBD5E1] leading-relaxed">
                    {item.description}
                  </p>
                  {item.companionFileName && (
                    <p className="mt-1.5 text-[11px] text-[#64748B] font-mono">
                      Includes companion: {item.companionFileName}
                    </p>
                  )}
                </div>

                <div className="mt-4 pt-3 border-t border-[#1B222A]">
                  {dl ? (
                    <div className="space-y-2">
                      <div className="flex justify-between text-xs font-mono tabular-nums">
                        <span className="text-[#39FF14]">
                          {dl.status === "verifying"
                            ? "Verifying SHA-256 & headers..."
                            : dl.status === "paused"
                              ? `Paused at ${pct}%`
                              : dl.status === "error"
                                ? dl.error
                                : `Downloading ${pct}%`}
                        </span>
                        <span className="text-[#94A3B8]">
                          {(dl.bytesDownloaded / (1024 * 1024)).toFixed(1)} /{" "}
                          {(dl.totalBytes / (1024 * 1024)).toFixed(1)} MB
                        </span>
                      </div>
                      <div className="w-full h-1.5 rounded-full bg-[#1C242D] overflow-hidden">
                        <div
                          className="h-full bg-[#39FF14] transition-all"
                          style={{ width: `${pct}%` }}
                        />
                      </div>
                      <div className="flex items-center gap-2 pt-1">
                        {dl.status === "downloading" ? (
                          <button
                            type="button"
                            onClick={() => pauseDownload(item.id)}
                            className="flex items-center gap-1 px-3 py-1.5 rounded-lg text-xs border border-[#2A3542] text-[#F1F5F9] hover:bg-[#171E26]"
                          >
                            <Pause className="w-3 h-3" />
                            <span>Pause</span>
                          </button>
                        ) : (
                          <button
                            type="button"
                            onClick={() => startOrResumeDownload(item)}
                            className="flex items-center gap-1 px-3 py-1.5 rounded-lg text-xs bg-[#39FF14] text-[#080A0C] font-semibold"
                          >
                            <Play className="w-3 h-3" />
                            <span>{dl.status === "error" ? "Retry" : "Resume"}</span>
                          </button>
                        )}
                        <button
                          type="button"
                          onClick={() => cancelDownload(item.id)}
                          className="flex items-center gap-1 px-3 py-1.5 rounded-lg text-xs text-red-400 hover:bg-red-500/10"
                        >
                          <X className="w-3 h-3" />
                          <span>Cancel</span>
                        </button>
                      </div>
                    </div>
                  ) : (
                    <button
                      type="button"
                      onClick={() => startOrResumeDownload(item)}
                      className="flex items-center gap-2 px-4 py-2 rounded-lg text-xs font-semibold bg-[#182029] text-[#39FF14] border border-[#39FF14]/30 hover:bg-[#39FF14] hover:text-[#080A0C] transition-colors whitespace-nowrap"
                    >
                      <Download className="w-3.5 h-3.5" />
                      <span>
                        {isInstalled ? "Re-Download" : `Download (${item.approxSizeMb} MB)`}
                      </span>
                    </button>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
