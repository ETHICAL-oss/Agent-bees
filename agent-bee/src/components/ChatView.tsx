import { useState, useRef, useEffect } from "react";
import Markdown from "react-markdown";
import {
  Copy,
  Check,
  RefreshCw,
  Send,
  Square,
  Trash2,
  Plus,
  Search,
  Mic,
  WifiOff,
  PanelLeft,
  AudioLines,
  Download,
  Globe,
  CloudSun,
  ExternalLink,
} from "lucide-react";
import { ChatMessage, Conversation, GroundingSource } from "../types/agentBee";
import { BrowserCoordinates } from "../utils/location";
import { BeeLogo } from "./BeeLogo";

interface ChatViewProps {
  conversations: Conversation[];
  activeId: string | null;
  effectiveSystemPrompt: string;
  accentPreset: "NEON_GREEN" | "GOLD_AMBER";
  liveCallActive: boolean;
  webSearchEnabled: boolean;
  userLocation: BrowserCoordinates | null;
  onSelectConversation: (id: string) => void;
  onNewChat: () => void;
  onDeleteConversation: (id: string) => void;
  onUpdateMessages: (convId: string, title: string, messages: ChatMessage[]) => void;
  onLearnTurn: (userText: string, assistantText: string) => void;
  onToggleWebSearch: () => void;
  onRequestLocation: () => Promise<BrowserCoordinates | null>;
  onOpenVoice: () => void;
  onToggleLiveCall: () => void;
  onOpenModels: () => void;
}

export function ChatView({
  conversations,
  activeId,
  effectiveSystemPrompt,
  accentPreset,
  liveCallActive,
  webSearchEnabled,
  userLocation,
  onSelectConversation,
  onNewChat,
  onDeleteConversation,
  onUpdateMessages,
  onLearnTurn,
  onToggleWebSearch,
  onRequestLocation,
  onOpenVoice,
  onToggleLiveCall,
  onOpenModels,
}: ChatViewProps) {
  const [input, setInput] = useState("");
  const [search, setSearch] = useState("");
  const [sidebarOpen, setSidebarOpen] = useState(true);
  const [isStreaming, setIsStreaming] = useState(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);
  const scrollRef = useRef<HTMLDivElement | null>(null);

  const activeConv = conversations.find((c) => c.id === activeId) ?? null;
  const messages = activeConv?.messages ?? [];

  const filteredConversations = conversations.filter((c) =>
    c.title.toLowerCase().includes(search.trim().toLowerCase())
  );

  useEffect(() => {
    scrollRef.current?.scrollTo({
      top: scrollRef.current.scrollHeight,
      behavior: "smooth",
    });
  }, [messages.length, isStreaming]);

  async function sendMessage(promptText: string, existingMessages?: ChatMessage[], targetConvId?: string) {
    const trimmed = promptText.trim();
    if (!trimmed || isStreaming) return;

    if (!navigator.onLine) {
      setErrorMsg(
        "Internet access is required for Online AI mode in the browser. On Android, Agent Bee continues offline using your imported Qwen2.5 GGUF model."
      );
      return;
    }

    setErrorMsg(null);
    const convId = targetConvId ?? activeConv?.id ?? crypto.randomUUID();
    const baseMessages = existingMessages ?? messages;
    const userMsg: ChatMessage = {
      id: crypto.randomUUID(),
      role: "user",
      content: trimmed,
      timestamp: Date.now(),
      engineTag: "User",
    };

    const assistantId = crypto.randomUUID();
    const assistantPlaceholder: ChatMessage = {
      id: assistantId,
      role: "assistant",
      content: "",
      timestamp: Date.now(),
      engineTag: "Online AI",
    };

    const title =
      activeConv?.title && existingMessages === undefined
        ? activeConv.title
        : trimmed.slice(0, 42);

    const nextMessages = [...baseMessages, userMsg, assistantPlaceholder];
    onUpdateMessages(convId, title, nextMessages);
    setInput("");
    setIsStreaming(true);

    const controller = new AbortController();
    abortRef.current = controller;

    try {
      let coords = userLocation;
      const lower = trimmed.toLowerCase();
      if (!coords && (lower.includes("weather") || lower.includes("near me") || lower.includes("my location"))) {
        coords = await onRequestLocation();
      }

      const response = await fetch("/api/chat", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        signal: controller.signal,
        body: JSON.stringify({
          systemPrompt: effectiveSystemPrompt,
          webSearchEnabled,
          location: coords,
          messages: [...baseMessages, userMsg].map((m) => ({
            role: m.role,
            content: m.content,
          })),
        }),
      });

      if (!response.ok || !response.body) {
        const errData = await response.json().catch(() => ({ error: `HTTP ${response.status}` }));
        throw new Error(errData.error || `Request failed (${response.status})`);
      }

      const reader = response.body.getReader();
      const decoder = new TextDecoder();
      let accumulated = "";
      let sources: GroundingSource[] = [];
      let buffer = "";

      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });
        const lines = buffer.split("\n");
        buffer = lines.pop() || "";

        for (const line of lines) {
          if (!line.startsWith("data:")) continue;
          const payload = line.slice(5).trim();
          if (!payload) continue;
          const parsed = JSON.parse(payload) as {
            token?: string;
            sources?: GroundingSource[];
            error?: string;
            done?: boolean;
          };
          if (parsed.error) throw new Error(parsed.error);
          if (parsed.token) {
            accumulated += parsed.token;
            const updated = nextMessages.map((m) =>
              m.id === assistantId ? { ...m, content: accumulated, sources } : m
            );
            onUpdateMessages(convId, title, updated);
          }
          if (parsed.sources && parsed.sources.length > 0) {
            sources = parsed.sources;
            const updated = nextMessages.map((m) =>
              m.id === assistantId ? { ...m, content: accumulated, sources } : m
            );
            onUpdateMessages(convId, title, updated);
          }
        }
      }

      if (accumulated.trim()) {
        onLearnTurn(trimmed, accumulated.trim());
      }
    } catch (err: unknown) {
      if ((err as Error).name !== "AbortError") {
        const msg = err instanceof Error ? err.message : "Streaming error";
        setErrorMsg(msg);
        const updated = nextMessages.map((m) =>
          m.id === assistantId
            ? { ...m, content: m.content || `Error: ${msg}`, engineTag: "Error" }
            : m
        );
        onUpdateMessages(convId, title, updated);
      }
    } finally {
      setIsStreaming(false);
      abortRef.current = null;
    }
  }

  async function handleQuickWeather() {
    if (isStreaming) return;
    if (!navigator.onLine) {
      setErrorMsg("Internet access is required for quick weather search.");
      return;
    }
    setErrorMsg(null);
    const coords = userLocation ?? (await onRequestLocation());
    const convId = activeConv?.id ?? crypto.randomUUID();
    const userMsg: ChatMessage = {
      id: crypto.randomUUID(),
      role: "user",
      content: coords ? "Quick weather check for my current location" : "Quick weather check",
      timestamp: Date.now(),
      engineTag: "Quick Weather",
    };
    const assistantId = crypto.randomUUID();
    const title = activeConv?.title ?? "Live Weather Check";
    const base = [...messages, userMsg];
    onUpdateMessages(convId, title, [
      ...base,
      { id: assistantId, role: "assistant", content: "Checking live weather...", timestamp: Date.now(), engineTag: "Weather Search" },
    ]);
    setIsStreaming(true);

    try {
      const res = await fetch("/api/search", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          mode: "weather",
          query: coords ? "" : "current local weather",
          location: coords,
        }),
      });
      const data = (await res.json()) as { answer?: string; sources?: GroundingSource[]; error?: string };
      if (!res.ok) throw new Error(data.error || "Weather search failed");
      const answerText = data.answer || "No weather summary returned.";
      onUpdateMessages(convId, title, [
        ...base,
        {
          id: assistantId,
          role: "assistant",
          content: answerText,
          timestamp: Date.now(),
          engineTag: "Live Weather",
          sources: data.sources,
        },
      ]);
      onLearnTurn(userMsg.content, answerText);
    } catch (err) {
      const msg = err instanceof Error ? err.message : "Weather search failed";
      setErrorMsg(msg);
      onUpdateMessages(convId, title, [
        ...base,
        { id: assistantId, role: "assistant", content: msg, timestamp: Date.now(), engineTag: "Notice" },
      ]);
    } finally {
      setIsStreaming(false);
    }
  }

  function handleRegenerate(assistantMsgIndex: number) {
    if (!activeConv || isStreaming) return;
    const preceding = activeConv.messages.slice(0, assistantMsgIndex);
    const lastUserIdx = [...preceding].reverse().findIndex((m) => m.role === "user");
    if (lastUserIdx === -1) return;
    const userMsg = preceding[preceding.length - 1 - lastUserIdx];
    const truncated = preceding.slice(0, preceding.length - 1 - lastUserIdx);
    sendMessage(userMsg.content, truncated, activeConv.id);
  }

  function copyMessage(id: string, text: string) {
    navigator.clipboard.writeText(text);
    setCopiedId(id);
    window.setTimeout(() => setCopiedId(null), 1500);
  }

  const accentText = accentPreset === "NEON_GREEN" ? "text-[#39FF14]" : "text-[#FFB800]";
  const accentBg = accentPreset === "NEON_GREEN" ? "bg-[#39FF14] text-[#080A0C]" : "bg-[#FFB800] text-[#080A0C]";

  return (
    <div className={`flex ${liveCallActive ? "h-[calc(100vh-6.5rem)]" : "h-[calc(100vh-4rem)]"} bg-[#080A0C]`}>
      {/* Collapsible ChatGPT-Style Sidebar */}
      {sidebarOpen && (
        <aside className="hidden md:flex w-72 flex-col border-r border-[#1F2730] bg-[#0B0E12] p-4 shrink-0">
        <button
          type="button"
          onClick={onNewChat}
          className={`flex items-center justify-center gap-2 w-full py-2.5 px-4 rounded-lg text-sm font-semibold transition-opacity hover:opacity-90 whitespace-nowrap ${accentBg}`}
        >
          <Plus className="w-4 h-4" />
          <span>New Conversation</span>
        </button>

        <div className="relative mt-3">
          <Search className="w-4 h-4 text-[#64748B] absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search history..."
            className="w-full bg-[#12171D] border border-[#232C36] rounded-lg pl-9 pr-3 py-2 text-xs text-[#F1F5F9] placeholder-[#64748B] focus:outline-none focus:border-[#39FF14]"
          />
        </div>

        <div className="mt-4 flex-1 overflow-y-auto space-y-1.5">
          {filteredConversations.length === 0 ? (
            <p className="text-xs text-[#64748B] py-6 text-center">
              {conversations.length === 0 ? "No saved chats yet." : "No matching chats."}
            </p>
          ) : (
            filteredConversations.map((conv) => {
              const isSelected = conv.id === activeId;
              return (
                <div
                  key={conv.id}
                  className={`group flex items-center justify-between rounded-lg px-3 py-2.5 text-sm cursor-pointer transition-colors ${
                    isSelected
                      ? "bg-[#161D25] text-[#F1F5F9] border border-[#2A3542]"
                      : "text-[#94A3B8] hover:bg-[#12171D] hover:text-[#F1F5F9]"
                  }`}
                  onClick={() => onSelectConversation(conv.id)}
                >
                  <div className="min-w-0 flex-1 pr-2">
                    <p className="truncate font-medium text-xs">{conv.title}</p>
                    <p className="text-[11px] text-[#64748B] font-mono tabular-nums mt-0.5">
                      {conv.messages.length} msgs · {new Date(conv.updatedAt).toLocaleDateString()}
                    </p>
                  </div>
                  <button
                    type="button"
                    aria-label="Delete conversation"
                    onClick={(e) => {
                      e.stopPropagation();
                      onDeleteConversation(conv.id);
                    }}
                    className="opacity-0 group-hover:opacity-100 p-1 text-[#64748B] hover:text-red-400 transition-opacity"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              );
            })
          )}
        </div>
      </aside>
      )}

      {/* Main Conversation Stream */}
      <section className="flex-1 flex flex-col min-w-0">
        <div className="flex items-center justify-between px-4 md:px-6 py-3 border-b border-[#1F2730] bg-[#0B0E12]">
          <div className="flex items-center gap-3 min-w-0">
            <button
              type="button"
              onClick={() => setSidebarOpen((v) => !v)}
              className="hidden md:inline-flex p-1.5 rounded-lg text-[#94A3B8] hover:text-[#F1F5F9] hover:bg-[#161D25]"
              title="Toggle sidebar"
            >
              <PanelLeft className="w-4 h-4" />
            </button>
            <span className={`text-xs font-semibold ${accentText}`}>Agent Bee Chat</span>
            <span className="text-[#475569]">·</span>
            <span className="text-xs text-[#94A3B8] truncate">
              {activeConv ? activeConv.title : "New Chat"}
            </span>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={onToggleWebSearch}
              className={`inline-flex items-center gap-1.5 text-xs px-2.5 py-1.5 border rounded-lg whitespace-nowrap transition-colors ${
                webSearchEnabled
                  ? "border-[#39FF14]/50 bg-[#121A16] text-[#39FF14]"
                  : "border-[#232C36] text-[#94A3B8] hover:text-[#F1F5F9]"
              }`}
              title="Toggle live Google Search grounding"
            >
              <Globe className="w-3.5 h-3.5" />
              <span className="hidden sm:inline">{webSearchEnabled ? "Web Search On" : "Web Search Off"}</span>
            </button>
            <button
              type="button"
              onClick={handleQuickWeather}
              disabled={isStreaming}
              className="inline-flex items-center gap-1.5 text-xs text-[#CBD5E1] hover:text-[#F1F5F9] px-2.5 py-1.5 border border-[#232C36] rounded-lg whitespace-nowrap disabled:opacity-40"
              title="Check live weather using location access"
            >
              <CloudSun className="w-3.5 h-3.5 text-[#FFB800]" />
              <span className="hidden sm:inline">Weather</span>
            </button>
            <button
              type="button"
              onClick={onOpenModels}
              className="hidden md:inline-flex items-center gap-1.5 text-xs text-[#CBD5E1] hover:text-[#F1F5F9] px-2.5 py-1.5 border border-[#232C36] rounded-lg whitespace-nowrap"
            >
              <Download className="w-3.5 h-3.5 text-[#FFB800]" />
              <span>Models &amp; TTS/STT</span>
            </button>
            <button
              type="button"
              onClick={onNewChat}
              className="md:hidden text-xs text-[#94A3B8] hover:text-[#F1F5F9] px-2.5 py-1.5 border border-[#232C36] rounded-lg whitespace-nowrap"
            >
              New Chat
            </button>
            {isStreaming && (
              <button
                type="button"
                onClick={() => abortRef.current?.abort()}
                className="flex items-center gap-1.5 text-xs font-medium text-red-400 border border-red-500/30 bg-red-500/10 px-3 py-1.5 rounded-lg hover:bg-red-500/20 whitespace-nowrap"
              >
                <Square className="w-3 h-3 fill-current" />
                <span>Stop</span>
              </button>
            )}
          </div>
        </div>

        {errorMsg && (
          <div className="mx-6 mt-4 flex items-center gap-2.5 rounded-lg border border-amber-500/30 bg-amber-500/10 px-4 py-3 text-xs text-amber-200">
            <WifiOff className="w-4 h-4 shrink-0 text-[#FFB800]" />
            <span>{errorMsg}</span>
          </div>
        )}

        <div ref={scrollRef} className="flex-1 overflow-y-auto px-4 md:px-10 py-6 space-y-6">
          {messages.length === 0 ? (
            <div className="max-w-2xl mx-auto pt-12 text-center">
              <BeeLogo size={76} state="idle" accentPreset={accentPreset} />
              <h2 className="mt-5 text-2xl font-semibold text-[#F1F5F9]">
                How can Agent Bee help?
              </h2>
              <p className="mt-2 text-sm text-[#94A3B8] max-w-lg mx-auto">
                Chat live with Google Search grounding and location-aware weather, manage real GGUF/Whisper/Piper models, or export the native Android Studio APK project.
              </p>
              <div className="mt-6 grid grid-cols-1 sm:grid-cols-2 gap-3 text-left">
                {[
                  "What is the weather at my location today?",
                  "Search the web for the top Android productivity apps this year",
                  "A client called while I was away — draft a polite business WhatsApp follow-up",
                  "List all Android voice commands for opening apps, Play Store install, GPS, brightness & isolation mode",
                ].map((prompt) => (
                  <button
                    key={prompt}
                    type="button"
                    onClick={() => sendMessage(prompt)}
                    className="p-3.5 rounded-xl border border-[#232C36] bg-[#101419] hover:border-[#39FF14]/50 text-xs text-[#CBD5E1] transition-colors text-left"
                  >
                    {prompt}
                  </button>
                ))}
              </div>
            </div>
          ) : (
            <div className="max-w-3xl mx-auto space-y-5">
              {messages.map((msg, idx) => {
                const isUser = msg.role === "user";
                return (
                  <div
                    key={msg.id}
                    className={`rounded-xl border p-4 md:p-5 ${
                      isUser
                        ? "bg-[#141A22] border-[#FFB800]/30 ml-6 md:ml-14"
                        : "bg-[#0E1318] border-[#222B35] mr-2 md:mr-8"
                    }`}
                  >
                    <div className="flex items-center justify-between gap-4 mb-2">
                      <div className="flex items-center gap-2 text-xs">
                        <span className={`font-semibold ${isUser ? "text-[#FFB800]" : accentText}`}>
                          {isUser ? "You" : "Agent Bee"}
                        </span>
                        <span className="text-[#475569]">·</span>
                        <span className="text-[#64748B] font-mono tabular-nums">
                          {msg.engineTag}
                        </span>
                      </div>
                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => copyMessage(msg.id, msg.content)}
                          className="p-1.5 rounded text-[#64748B] hover:text-[#F1F5F9] hover:bg-[#1A222C]"
                          title="Copy message"
                        >
                          {copiedId === msg.id ? (
                            <Check className="w-3.5 h-3.5 text-[#39FF14]" />
                          ) : (
                            <Copy className="w-3.5 h-3.5" />
                          )}
                        </button>
                        {!isUser && (
                          <button
                            type="button"
                            onClick={() => handleRegenerate(idx)}
                            disabled={isStreaming}
                            className="p-1.5 rounded text-[#64748B] hover:text-[#F1F5F9] hover:bg-[#1A222C] disabled:opacity-40"
                            title="Regenerate response"
                          >
                            <RefreshCw className="w-3.5 h-3.5" />
                          </button>
                        )}
                      </div>
                    </div>

                    <div className="prose prose-invert prose-sm max-w-none text-[#E2E8F0] leading-relaxed break-words">
                      {msg.content ? (
                        <Markdown>{msg.content}</Markdown>
                      ) : (
                        <span className="text-[#64748B]">Generating...</span>
                      )}
                    </div>

                    {msg.sources && msg.sources.length > 0 && (
                      <div className="mt-3 pt-2.5 border-t border-[#1D2630] flex flex-wrap gap-x-4 gap-y-1.5">
                        {msg.sources.map((src) => (
                          <a
                            key={src.uri}
                            href={src.uri}
                            target="_blank"
                            rel="noreferrer"
                            className="inline-flex items-center gap-1 text-[11px] text-[#39FF14] hover:underline"
                          >
                            <ExternalLink className="w-3 h-3 shrink-0" />
                            <span className="truncate max-w-[220px]">{src.title}</span>
                          </a>
                        ))}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>

        {/* Composer */}
        <div className="border-t border-[#1F2730] bg-[#0B0E12] px-4 md:px-10 py-3.5">
          <form
            onSubmit={(e) => {
              e.preventDefault();
              sendMessage(input);
            }}
            className="max-w-3xl mx-auto flex items-end gap-2.5"
          >
            <button
              type="button"
              onClick={onOpenVoice}
              className="p-3 rounded-xl border border-[#232C36] bg-[#12171D] text-[#FFB800] hover:border-[#FFB800]/60 transition-colors shrink-0"
              title="Open Voice Assistant"
            >
              <Mic className="w-4 h-4" />
            </button>
            <textarea
              rows={1}
              value={input}
              onChange={(e) => setInput(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === "Enter" && !e.shiftKey) {
                  e.preventDefault();
                  sendMessage(input);
                }
              }}
              placeholder="Message Agent Bee..."
              className="flex-1 resize-none rounded-xl border border-[#232C36] bg-[#12171D] px-4 py-2.5 text-sm text-[#F1F5F9] placeholder-[#64748B] focus:outline-none focus:border-[#39FF14]"
            />
            <button
              type="submit"
              disabled={!input.trim() || isStreaming}
              className={`px-4 py-2.5 rounded-xl font-semibold text-sm flex items-center gap-1.5 disabled:opacity-40 transition-opacity whitespace-nowrap shrink-0 ${accentBg}`}
            >
              <Send className="w-4 h-4" />
              <span>Send</span>
            </button>
            <button
              type="button"
              onClick={onToggleLiveCall}
              className={`px-3.5 py-2.5 rounded-xl font-semibold text-sm flex items-center gap-1.5 transition-colors whitespace-nowrap shrink-0 ${
                liveCallActive
                  ? "bg-red-600 text-white hover:bg-red-500"
                  : "border border-[#39FF14]/40 bg-[#121A16] text-[#39FF14] hover:bg-[#192820]"
              }`}
              title="Start GPT-style floating background voice call"
            >
              <AudioLines className="w-4 h-4" />
              <span className="hidden sm:inline">{liveCallActive ? "End Call" : "Live Voice"}</span>
            </button>
          </form>
        </div>
      </section>
    </div>
  );
}
