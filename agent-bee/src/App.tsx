import { useEffect, useRef, useState } from "react";
import {
  AppSettings,
  ChatMessage,
  Conversation,
  MemoryCategory,
  UserMemoryItem,
} from "./types/agentBee";
import { SplashScreen } from "./components/SplashScreen";
import { ChatView } from "./components/ChatView";
import { VoiceView } from "./components/VoiceView";
import { MemoryView } from "./components/MemoryView";
import { ModelManagerView } from "./components/ModelManagerView";
import { AndroidStudioView } from "./components/AndroidStudioView";
import { SettingsView } from "./components/SettingsView";
import { FloatingBeeWidget } from "./components/FloatingBeeWidget";
import { LiveCallOverlay } from "./components/LiveCallOverlay";
import {
  buildMemorySystemPrompt,
  extractLocalHeuristics,
  mergeExtractedMemories,
} from "./utils/userMemory";
import { BrowserCoordinates, requestBrowserCoordinates } from "./utils/location";

type NavSection = "chat" | "voice" | "memory" | "models" | "android" | "settings";

const STORAGE_CONVS_KEY = "agent_bee_conversations_v1";
const STORAGE_SETTINGS_KEY = "agent_bee_settings_v1";
const STORAGE_MEMORY_KEY = "agent_bee_user_memory_v1";

const DEFAULT_SETTINGS: AppSettings = {
  accentPreset: "NEON_GREEN",
  systemPrompt:
    "You are AGENT BEE, an advanced, concise AI personal assistant.",
  autoSpeakReplies: false,
  ttsRate: 1.0,
  ttsPitch: 1.0,
  ttsVolume: 1.0,
  selectedVoiceURI: "",
  wakeWordPhrase: "Hey Bee",
  lowRamMode: true,
  contextTokens: 2048,
  showSplashOnBoot: true,
  webSearchEnabled: true,
};

export default function App() {
  const [settings, setSettings] = useState<AppSettings>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_SETTINGS_KEY);
      return raw ? { ...DEFAULT_SETTINGS, ...JSON.parse(raw) } : DEFAULT_SETTINGS;
    } catch {
      return DEFAULT_SETTINGS;
    }
  });

  const [conversations, setConversations] = useState<Conversation[]>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_CONVS_KEY);
      return raw ? (JSON.parse(raw) as Conversation[]) : [];
    } catch {
      return [];
    }
  });

  const [memories, setMemories] = useState<UserMemoryItem[]>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_MEMORY_KEY);
      return raw ? (JSON.parse(raw) as UserMemoryItem[]) : [];
    } catch {
      return [];
    }
  });
  const memoriesRef = useRef<UserMemoryItem[]>(memories);
  memoriesRef.current = memories;

  const [showSplash, setShowSplash] = useState<boolean>(settings.showSplashOnBoot);
  const [section, setSection] = useState<NavSection>("chat");
  const [activeConvId, setActiveConvId] = useState<string | null>(
    conversations[0]?.id ?? null
  );
  const [floatingOpen, setFloatingOpen] = useState(false);
  const [liveCallActive, setLiveCallActive] = useState(false);
  const [userLocation, setUserLocation] = useState<BrowserCoordinates | null>(null);

  async function handleRequestLocation(): Promise<BrowserCoordinates | null> {
    const coords = await requestBrowserCoordinates();
    if (coords) setUserLocation(coords);
    return coords;
  }

  useEffect(() => {
    localStorage.setItem(STORAGE_SETTINGS_KEY, JSON.stringify(settings));
  }, [settings]);

  useEffect(() => {
    localStorage.setItem(STORAGE_CONVS_KEY, JSON.stringify(conversations));
  }, [conversations]);

  useEffect(() => {
    localStorage.setItem(STORAGE_MEMORY_KEY, JSON.stringify(memories));
  }, [memories]);

  const effectiveSystemPrompt = buildMemorySystemPrompt(
    settings.systemPrompt,
    memories,
    conversations
  );

  function learnFromTurn(userText: string, assistantText: string) {
    const localItems = extractLocalHeuristics(userText);
    if (localItems.length > 0) {
      setMemories((prev) => mergeExtractedMemories(prev, localItems));
    }

    if (navigator.onLine && userText.trim().length >= 4) {
      fetch("/api/memory/extract", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          userText,
          assistantText,
          existingMemories: memoriesRef.current.slice(0, 40).map((m) => ({
            category: m.category,
            content: m.content,
          })),
        }),
      })
        .then((res) => (res.ok ? res.json() : null))
        .then((data: { memories?: Array<{ category: MemoryCategory; content: string }> } | null) => {
          if (data?.memories && data.memories.length > 0) {
            setMemories((prev) => mergeExtractedMemories(prev, data.memories!));
          }
        })
        .catch(() => {
          // Best-effort adaptive extraction
        });
    }
  }

  function handleAddManualMemory(category: MemoryCategory, content: string) {
    setMemories((prev) => mergeExtractedMemories(prev, [{ category, content }]));
  }

  function handleDeleteMemory(id: string) {
    setMemories((prev) => prev.filter((m) => m.id !== id));
  }

  function updateSettings(patch: Partial<AppSettings>) {
    setSettings((prev) => ({ ...prev, ...patch }));
  }

  function handleUpdateMessages(
    convId: string,
    title: string,
    messages: ChatMessage[]
  ) {
    setActiveConvId(convId);
    setConversations((prev) => {
      const exists = prev.some((c) => c.id === convId);
      const now = Date.now();
      if (exists) {
        return prev
          .map((c) =>
            c.id === convId ? { ...c, title, messages, updatedAt: now } : c
          )
          .sort((a, b) => b.updatedAt - a.updatedAt);
      }
      return [
        { id: convId, title, createdAt: now, updatedAt: now, messages },
        ...prev,
      ];
    });
  }

  function handleAppendVoiceTurn(userText: string, assistantText: string) {
    const convId = activeConvId ?? crypto.randomUUID();
    const existing = conversations.find((c) => c.id === convId);
    const base = existing?.messages ?? [];
    const now = Date.now();
    const updated: ChatMessage[] = [
      ...base,
      {
        id: crypto.randomUUID(),
        role: "user",
        content: userText,
        timestamp: now,
        engineTag: "Live Voice",
      },
      {
        id: crypto.randomUUID(),
        role: "assistant",
        content: assistantText,
        timestamp: now + 1,
        engineTag: "Live Call AI",
      },
    ];
    handleUpdateMessages(
      convId,
      existing?.title || userText.slice(0, 42),
      updated
    );
  }

  function handleDeleteConversation(id: string) {
    setConversations((prev) => prev.filter((c) => c.id !== id));
    if (activeConvId === id) {
      setActiveConvId(null);
    }
  }

  const navItems: { id: NavSection; label: string }[] = [
    { id: "chat", label: "Chat" },
    { id: "voice", label: "Voice" },
    { id: "memory", label: "Memory" },
    { id: "models", label: "Models" },
    { id: "android", label: "Android Project" },
    { id: "settings", label: "Settings" },
  ];

  const primaryBtnClass =
    settings.accentPreset === "NEON_GREEN"
      ? "bg-[#39FF14] text-[#080A0C] hover:bg-[#52FF33]"
      : "bg-[#FFB800] text-[#080A0C] hover:bg-[#FFC933]";

  return (
    <div className="min-h-screen bg-[#080A0C] text-[#F1F5F9] flex flex-col">
      {showSplash && (
        <SplashScreen
          accentPreset={settings.accentPreset}
          onFinish={() => setShowSplash(false)}
        />
      )}

      {/* Three-Zone Top Bar */}
      <header className="h-16 border-b border-[#1F2730] bg-[#0B0E12] px-6 flex items-center justify-between gap-8 shrink-0">
        <a
          href="#chat"
          onClick={(e) => {
            e.preventDefault();
            setSection("chat");
          }}
          className="font-display text-lg font-bold tracking-tight text-[#F1F5F9] whitespace-nowrap shrink-0"
        >
          AGENT BEE
        </a>

        <nav className="flex items-center gap-5 md:gap-7 overflow-x-auto">
          {navItems.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => setSection(item.id)}
              className={`text-sm font-medium transition-colors whitespace-nowrap shrink-0 pb-0.5 ${
                section === item.id
                  ? settings.accentPreset === "NEON_GREEN"
                    ? "text-[#39FF14] border-b border-[#39FF14]"
                    : "text-[#FFB800] border-b border-[#FFB800]"
                  : "text-[#94A3B8] hover:text-[#F1F5F9]"
              }`}
            >
              {item.label}
            </button>
          ))}
        </nav>

        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={() => setLiveCallActive((v) => !v)}
            className={`px-3.5 py-2 rounded-lg text-xs font-semibold transition-colors whitespace-nowrap shrink-0 ${
              liveCallActive
                ? "bg-red-600 text-white hover:bg-red-500"
                : "border border-[#39FF14]/40 text-[#39FF14] hover:bg-[#39FF14]/10"
            }`}
          >
            {liveCallActive ? "End Live Call" : "Live Voice Call"}
          </button>
          <button
            type="button"
            onClick={() => setFloatingOpen((v) => !v)}
            className={`px-4 py-2 rounded-lg text-xs font-semibold transition-colors whitespace-nowrap shrink-0 ${primaryBtnClass}`}
          >
            {floatingOpen ? "Hide Floating" : "Floating Bee"}
          </button>
        </div>
      </header>

      <LiveCallOverlay
        active={liveCallActive}
        settings={settings}
        effectiveSystemPrompt={effectiveSystemPrompt}
        userLocation={userLocation}
        onEndCall={() => setLiveCallActive(false)}
        onAppendVoiceTurn={handleAppendVoiceTurn}
        onLearnTurn={learnFromTurn}
        onJumpToChat={() => setSection("chat")}
      />

      <main className="flex-1">
        {section === "chat" && (
          <ChatView
            conversations={conversations}
            activeId={activeConvId}
            effectiveSystemPrompt={effectiveSystemPrompt}
            accentPreset={settings.accentPreset}
            liveCallActive={liveCallActive}
            webSearchEnabled={settings.webSearchEnabled}
            userLocation={userLocation}
            onSelectConversation={(id) => setActiveConvId(id)}
            onNewChat={() => setActiveConvId(null)}
            onDeleteConversation={handleDeleteConversation}
            onUpdateMessages={handleUpdateMessages}
            onLearnTurn={learnFromTurn}
            onToggleWebSearch={() =>
              updateSettings({ webSearchEnabled: !settings.webSearchEnabled })
            }
            onRequestLocation={handleRequestLocation}
            onOpenVoice={() => setSection("voice")}
            onToggleLiveCall={() => setLiveCallActive((v) => !v)}
            onOpenModels={() => setSection("models")}
          />
        )}

        {section === "voice" && (
          <VoiceView
            settings={settings}
            effectiveSystemPrompt={effectiveSystemPrompt}
            userLocation={userLocation}
            onUpdateSettings={updateSettings}
            onAppendVoiceTurn={handleAppendVoiceTurn}
            onLearnTurn={learnFromTurn}
            onRequestLocation={handleRequestLocation}
          />
        )}

        {section === "memory" && (
          <MemoryView
            memories={memories}
            onAddMemory={handleAddManualMemory}
            onDeleteMemory={handleDeleteMemory}
            onClearAll={() => setMemories([])}
          />
        )}

        {section === "models" && <ModelManagerView />}

        {section === "android" && <AndroidStudioView />}

        {section === "settings" && (
          <SettingsView
            settings={settings}
            liveCallActive={liveCallActive}
            userLocation={userLocation}
            onUpdateSettings={updateSettings}
            onRequestLocation={handleRequestLocation}
            onClearChatHistory={() => {
              setConversations([]);
              setActiveConvId(null);
            }}
            onOpenModels={() => setSection("models")}
            onToggleLiveCall={() => setLiveCallActive((v) => !v)}
          />
        )}
      </main>

      {floatingOpen && (
        <FloatingBeeWidget
          accentPreset={settings.accentPreset}
          effectiveSystemPrompt={effectiveSystemPrompt}
          webSearchEnabled={settings.webSearchEnabled}
          userLocation={userLocation}
          onLearnTurn={learnFromTurn}
          onClose={() => setFloatingOpen(false)}
          onOpenVoice={() => {
            setFloatingOpen(false);
            setSection("voice");
          }}
        />
      )}
    </div>
  );
}
