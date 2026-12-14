import { useEffect, useState } from "react";
import { Download, Copy, Check, FileCode2, FolderGit2, Terminal } from "lucide-react";
import { AndroidProjectFile } from "../types/agentBee";

export function AndroidStudioView() {
  const [files, setFiles] = useState<AndroidProjectFile[]>([]);
  const [selectedPath, setSelectedPath] = useState<string>("");
  const [loading, setLoading] = useState(true);
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    fetch("/api/android-project/files")
      .then((r) => r.json())
      .then((data: { files: AndroidProjectFile[] }) => {
        setFiles(data.files || []);
        if (data.files?.length > 0) {
          setSelectedPath(data.files[0].path);
        }
      })
      .finally(() => setLoading(false));
  }, []);

  const activeFile = files.find((f) => f.path === selectedPath) ?? null;

  function copyCode() {
    if (!activeFile) return;
    navigator.clipboard.writeText(activeFile.content);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1500);
  }

  return (
    <div className="max-w-7xl mx-auto px-6 py-8 space-y-6">
      <div className="flex flex-col md:flex-row md:items-center justify-between gap-4 border-b border-[#1F2730] pb-6">
        <div>
          <h2 className="text-2xl font-semibold text-[#F1F5F9]">
            Native Android Studio Project (Kotlin + Jetpack Compose)
          </h2>
          <p className="mt-1.5 text-xs text-[#94A3B8] max-w-3xl leading-relaxed">
            This browser container runs Node.js/Vite without an Android SDK or JDK, so APK compilation happens locally in Android Studio or Gradle. Every real Kotlin, Jetpack Compose, C++ JNI (<span className="font-mono">llama.cpp</span> / <span className="font-mono">whisper.cpp</span>), WorkManager, Overlay, and Device Control file is included below.
          </p>
        </div>

        <a
          href="/api/android-project/zip"
          download="agent-bee-android-studio.zip"
          className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl text-xs font-semibold bg-[#39FF14] text-[#080A0C] hover:bg-[#55FF38] transition-colors whitespace-nowrap shrink-0"
        >
          <Download className="w-4 h-4" />
          <span>Download Android Project (.zip)</span>
        </a>
      </div>

      {/* Build steps */}
      <div className="grid grid-cols-1 md:grid-cols-3 gap-4 text-xs">
        <div className="rounded-xl border border-[#222B35] bg-[#0D1116] p-4">
          <p className="font-semibold text-[#FFB800] flex items-center gap-1.5">
            <FolderGit2 className="w-4 h-4" />
            <span>01. Open in Android Studio or GitHub</span>
          </p>
          <p className="mt-1.5 text-[#94A3B8] leading-relaxed">
            Unzip <span className="font-mono text-[#CBD5E1]">agent-bee-android-studio.zip</span> (includes Gradle Wrapper 8.9, AGP 8.7.3, launcher icons, and <span className="font-mono text-[#CBD5E1]">.github/workflows/build-debug-apk.yml</span>).
          </p>
        </div>
        <div className="rounded-xl border border-[#222B35] bg-[#0D1116] p-4">
          <p className="font-semibold text-[#39FF14] flex items-center gap-1.5">
            <Terminal className="w-4 h-4" />
            <span>02. Native CMake &amp; JNI Sync</span>
          </p>
          <p className="mt-1.5 text-[#94A3B8] leading-relaxed">
            Gradle &amp; CMake 3.22.1 fetch <span className="font-mono text-[#CBD5E1]">llama.cpp</span> (<span className="font-mono">b4900</span>) + <span className="font-mono text-[#CBD5E1]">whisper.cpp</span> (<span className="font-mono">v1.7.4</span>) and compile <span className="font-mono">libagentbee_native.so</span> for <span className="font-mono">arm64-v8a</span> &amp; <span className="font-mono">armeabi-v7a</span>.
          </p>
        </div>
        <div className="rounded-xl border border-[#222B35] bg-[#0D1116] p-4">
          <p className="font-semibold text-[#F1F5F9] flex items-center gap-1.5">
            <Download className="w-4 h-4 text-[#FFB800]" />
            <span>03. Build Installable Debug APK</span>
          </p>
          <p className="mt-1.5 text-[#94A3B8] leading-relaxed">
            Run <span className="font-mono text-[#CBD5E1]">./gradlew assembleDebug</span> (or push to GitHub Actions) to build <span className="font-mono text-[#CBD5E1]">app/build/outputs/apk/debug/app-debug.apk</span> for Android 10+.
          </p>
        </div>
      </div>

      {/* File Tree + Code Viewer */}
      <div className="grid grid-cols-1 lg:grid-cols-12 rounded-2xl border border-[#1F2730] bg-[#0B0E12] overflow-hidden min-h-[540px]">
        <aside className="lg:col-span-4 border-b lg:border-b-0 lg:border-r border-[#1F2730] p-3 overflow-y-auto max-h-[580px]">
          <p className="px-2 pb-2 text-xs font-semibold text-[#94A3B8]">
            Project Files ({files.length})
          </p>
          {loading ? (
            <p className="px-2 py-4 text-xs text-[#64748B]">Loading Android source tree...</p>
          ) : (
            <div className="space-y-1">
              {files.map((f) => (
                <button
                  key={f.path}
                  type="button"
                  onClick={() => setSelectedPath(f.path)}
                  className={`w-full flex items-center justify-between gap-2 px-2.5 py-2 rounded-lg text-left text-xs transition-colors ${
                    f.path === selectedPath
                      ? "bg-[#161E27] text-[#39FF14]"
                      : "text-[#CBD5E1] hover:bg-[#12171D]"
                  }`}
                >
                  <span className="flex items-center gap-2 min-w-0">
                    <FileCode2 className="w-3.5 h-3.5 shrink-0 text-[#FFB800]" />
                    <span className="truncate font-mono text-[11px]">{f.path}</span>
                  </span>
                  <span className="text-[10px] text-[#64748B] font-mono tabular-nums shrink-0">
                    {(f.size / 1024).toFixed(1)}KB
                  </span>
                </button>
              ))}
            </div>
          )}
        </aside>

        <div className="lg:col-span-8 flex flex-col min-w-0 max-h-[580px]">
          {activeFile ? (
            <>
              <div className="flex items-center justify-between px-4 py-2.5 border-b border-[#1F2730] bg-[#0F141A]">
                <span className="font-mono text-xs text-[#FFB800] truncate">
                  {activeFile.path}
                </span>
                <button
                  type="button"
                  onClick={copyCode}
                  className="flex items-center gap-1.5 text-xs text-[#94A3B8] hover:text-[#F1F5F9] px-2.5 py-1 rounded border border-[#232C36] whitespace-nowrap"
                >
                  {copied ? <Check className="w-3.5 h-3.5 text-[#39FF14]" /> : <Copy className="w-3.5 h-3.5" />}
                  <span>{copied ? "Copied" : "Copy"}</span>
                </button>
              </div>
              <pre className="flex-1 overflow-auto p-4 text-xs leading-relaxed font-mono text-[#E2E8F0]">
                <code>{activeFile.content}</code>
              </pre>
            </>
          ) : (
            <div className="flex-1 flex items-center justify-center text-xs text-[#64748B]">
              Select a source file to inspect.
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
