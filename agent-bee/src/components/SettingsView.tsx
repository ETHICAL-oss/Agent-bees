import { AppSettings } from "../types/agentBee";
import { BrowserCoordinates } from "../utils/location";

interface SettingsViewProps {
  settings: AppSettings;
  liveCallActive: boolean;
  userLocation: BrowserCoordinates | null;
  onUpdateSettings: (patch: Partial<AppSettings>) => void;
  onRequestLocation: () => Promise<BrowserCoordinates | null>;
  onClearChatHistory: () => void;
  onOpenModels: () => void;
  onToggleLiveCall: () => void;
}

export function SettingsView({
  settings,
  liveCallActive,
  userLocation,
  onUpdateSettings,
  onRequestLocation,
  onClearChatHistory,
  onOpenModels,
  onToggleLiveCall,
}: SettingsViewProps) {
  return (
    <div className="max-w-5xl mx-auto px-6 py-8 space-y-6">
      <div>
        <h2 className="text-2xl font-semibold text-[#F1F5F9]">Settings</h2>
        <p className="mt-1 text-xs text-[#94A3B8]">
          Organized 12-module configuration for the Web Companion and native Android APK runtime.
        </p>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
        {/* 1. AI Brain, Downloads & Model Loading */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-3">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            01. AI Brain, Model Downloads &amp; Uploads
          </h3>
          <label className="flex items-center justify-between text-xs text-[#CBD5E1]">
            <span>Low-RAM Memory Guard (Android)</span>
            <input
              type="checkbox"
              checked={settings.lowRamMode}
              onChange={(e) => onUpdateSettings({ lowRamMode: e.target.checked })}
              className="accent-[#39FF14]"
            />
          </label>
          <div>
            <div className="flex justify-between text-xs text-[#94A3B8] mb-1">
              <span>GGUF Context Window</span>
              <span className="font-mono tabular-nums text-[#F1F5F9]">{settings.contextTokens} tokens</span>
            </div>
            <input
              type="range"
              min={512}
              max={4096}
              step={256}
              value={settings.contextTokens}
              onChange={(e) => onUpdateSettings({ contextTokens: Number(e.target.value) })}
              className="w-full accent-[#39FF14]"
            />
          </div>
          <button
            type="button"
            onClick={onOpenModels}
            className="w-full py-2 px-3 rounded-lg text-xs font-semibold bg-[#39FF14] text-[#080A0C] hover:bg-[#52FF33] transition-colors"
          >
            Download or Upload GGUF, Whisper STT &amp; Piper TTS
          </button>
        </section>

        {/* 2, 3, 4. Voice Engine, Live Call, STT & TTS */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-3">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            02–04. Live Voice Call, STT &amp; Text-to-Speech
          </h3>
          <label className="flex items-center justify-between text-xs text-[#CBD5E1]">
            <span>GPT-Style Floating Live Call Mode</span>
            <input
              type="checkbox"
              checked={liveCallActive}
              onChange={onToggleLiveCall}
              className="accent-[#39FF14]"
            />
          </label>
          <label className="flex items-center justify-between text-xs text-[#CBD5E1]">
            <span>Auto-Speak Voice Responses</span>
            <input
              type="checkbox"
              checked={settings.autoSpeakReplies}
              onChange={(e) => onUpdateSettings({ autoSpeakReplies: e.target.checked })}
              className="accent-[#39FF14]"
            />
          </label>
          <div className="grid grid-cols-2 gap-3 pt-1">
            <div>
              <div className="flex justify-between text-[11px] text-[#94A3B8] mb-1">
                <span>TTS Speed</span>
                <span className="font-mono tabular-nums text-[#F1F5F9]">{settings.ttsRate.toFixed(2)}x</span>
              </div>
              <input
                type="range"
                min={0.6}
                max={1.8}
                step={0.05}
                value={settings.ttsRate}
                onChange={(e) => onUpdateSettings({ ttsRate: Number(e.target.value) })}
                className="w-full accent-[#39FF14]"
              />
            </div>
            <div>
              <div className="flex justify-between text-[11px] text-[#94A3B8] mb-1">
                <span>TTS Pitch</span>
                <span className="font-mono tabular-nums text-[#F1F5F9]">{settings.ttsPitch.toFixed(2)}</span>
              </div>
              <input
                type="range"
                min={0.6}
                max={1.5}
                step={0.05}
                value={settings.ttsPitch}
                onChange={(e) => onUpdateSettings({ ttsPitch: Number(e.target.value) })}
                className="w-full accent-[#FFB800]"
              />
            </div>
          </div>
          <p className="text-xs text-[#94A3B8] leading-relaxed">
            Native Android APK supports Android SpeechRecognizer, offline <span className="font-mono text-[#CBD5E1]">whisper.cpp</span>, and Piper ONNX neural voices.
          </p>
        </section>

        {/* 5. Wake Word */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-3">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            05. Wake Word
          </h3>
          <div>
            <label className="block text-xs text-[#94A3B8] mb-1">Wake Phrase</label>
            <input
              type="text"
              value={settings.wakeWordPhrase}
              onChange={(e) => onUpdateSettings({ wakeWordPhrase: e.target.value })}
              className="w-full rounded-lg border border-[#232C36] bg-[#12171D] px-3 py-2 text-xs text-[#F1F5F9]"
            />
          </div>
          <p className="text-xs text-[#94A3B8] leading-relaxed">
            Android background &amp; screen-off wake word requires <span className="font-mono text-[#CBD5E1]">RECORD_AUDIO</span>, a microphone foreground service, and battery optimization exemption in Android Settings.
          </p>
        </section>

        {/* 6. Android Permissions & Device Actions */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-2.5">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            06. Android App Launcher, Play Store &amp; Internal Controls
          </h3>
          <ul className="text-xs text-[#94A3B8] space-y-1.5 leading-relaxed">
            <li>• <span className="text-[#F1F5F9]">Open All Installed Apps + Play Store Fallback</span>: Launches any installed app; if missing on device and online, offers direct Google Play Store install or web search</li>
            <li>• <span className="text-[#F1F5F9]">Accessibility UI Automation</span>: Type inside open apps, tap controls, scroll up/down, navigate Back/Home/Recents, and read visible screen text</li>
            <li>• <span className="text-[#F1F5F9]">Notification &amp; Call Screening</span>: Read &amp; reply to WhatsApp/Facebook messages and advise on missed business calls</li>
            <li>• <span className="text-[#F1F5F9]">Location &amp; All Internal Controls</span>: GPS location access, Wi-Fi, Bluetooth, Mobile Data, Airplane Mode, Brightness/Auto-Brightness, Flashlight, Volume/Vibrate/Silent, Isolation/DND, Battery, Storage, Timers &amp; Reminders</li>
          </ul>
        </section>

        {/* 7. Online AI, Web Search & Location */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-3">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            07. Online AI, Web Search &amp; Location Access
          </h3>
          <label className="flex items-center justify-between text-xs text-[#CBD5E1]">
            <span>Enable Live Web Search Grounding (Google Search)</span>
            <input
              type="checkbox"
              checked={settings.webSearchEnabled}
              onChange={(e) => onUpdateSettings({ webSearchEnabled: e.target.checked })}
              className="accent-[#39FF14]"
            />
          </label>
          <div className="flex items-center justify-between gap-3">
            <span className="text-xs text-[#94A3B8]">
              {userLocation
                ? `GPS Active: ${userLocation.latitude.toFixed(3)}, ${userLocation.longitude.toFixed(3)}`
                : "Browser location not shared yet (used for local weather)"}
            </span>
            <button
              type="button"
              onClick={() => void onRequestLocation()}
              className="px-3 py-1.5 rounded-lg text-xs font-medium border border-[#39FF14]/40 text-[#39FF14] hover:bg-[#39FF14]/10 whitespace-nowrap"
            >
              {userLocation ? "Refresh Location" : "Allow Location"}
            </button>
          </div>
          <p className="text-xs text-[#94A3B8] leading-relaxed">
            In the Android APK (<span className="font-mono text-[#CBD5E1]">OnlineSearchClient.kt</span> &amp; <span className="font-mono text-[#CBD5E1]">SettingsRepository.kt</span>), online weather uses device GPS or city lookup and custom AI keys stay in AES-256 <span className="font-mono text-[#CBD5E1]">EncryptedSharedPreferences</span>.
          </p>
        </section>

        {/* 8. Theme Customization */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-3">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            08. Theme Customization
          </h3>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => onUpdateSettings({ accentPreset: "NEON_GREEN" })}
              className={`px-3.5 py-2 rounded-lg text-xs font-semibold border transition-colors ${
                settings.accentPreset === "NEON_GREEN"
                  ? "bg-[#39FF14] text-[#080A0C] border-[#39FF14]"
                  : "border-[#232C36] text-[#94A3B8]"
              }`}
            >
              Neon Green Primary
            </button>
            <button
              type="button"
              onClick={() => onUpdateSettings({ accentPreset: "GOLD_AMBER" })}
              className={`px-3.5 py-2 rounded-lg text-xs font-semibold border transition-colors ${
                settings.accentPreset === "GOLD_AMBER"
                  ? "bg-[#FFB800] text-[#080A0C] border-[#FFB800]"
                  : "border-[#232C36] text-[#94A3B8]"
              }`}
            >
              Gold Amber Primary
            </button>
          </div>
          <label className="flex items-center justify-between text-xs text-[#CBD5E1] pt-1">
            <span>Show Splash Screen on Startup</span>
            <input
              type="checkbox"
              checked={settings.showSplashOnBoot}
              onChange={(e) => onUpdateSettings({ showSplashOnBoot: e.target.checked })}
              className="accent-[#39FF14]"
            />
          </label>
        </section>

        {/* 9. Chat Customization */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-3">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            09. Chat Customization
          </h3>
          <div>
            <label className="block text-xs text-[#94A3B8] mb-1">Assistant System Prompt</label>
            <textarea
              rows={3}
              value={settings.systemPrompt}
              onChange={(e) => onUpdateSettings({ systemPrompt: e.target.value })}
              className="w-full rounded-lg border border-[#232C36] bg-[#12171D] px-3 py-2 text-xs text-[#F1F5F9]"
            />
          </div>
        </section>

        {/* 10, 11, 12. Storage, Privacy & About */}
        <section className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-5 space-y-3">
          <h3 className="text-sm font-semibold text-[#FFB800]">
            10–12. Storage, Privacy &amp; About Agent Bee
          </h3>
          <p className="text-xs text-[#94A3B8] leading-relaxed">
            Conversations stay in local browser storage; downloaded models stay in IndexedDB. Zero telemetry or hidden tracking.
          </p>
          <button
            type="button"
            onClick={onClearChatHistory}
            className="px-3.5 py-2 rounded-lg text-xs font-medium text-red-400 border border-red-500/30 hover:bg-red-500/10"
          >
            Clear All Local Chat History
          </button>
          <p className="text-[11px] font-mono text-[#64748B] pt-1">
            AGENT BEE · Kotlin + Jetpack Compose + llama.cpp + whisper.cpp
          </p>
        </section>
      </div>
    </div>
  );
}
