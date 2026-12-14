import { useEffect, useRef, useState } from "react";
import { Mic, MicOff, PhoneOff, Volume2, Minimize2, Maximize2 } from "lucide-react";
import { AppSettings } from "../types/agentBee";
import { BrowserCoordinates } from "../utils/location";
import { BeeLogo } from "./BeeLogo";

interface SpeechRecognitionInstance {
  continuous: boolean;
  interimResults: boolean;
  lang: string;
  onresult: ((event: SpeechRecognitionResultEvent) => void) | null;
  onerror: ((event: { error: string }) => void) | null;
  onend: (() => void) | null;
  start(): void;
  stop(): void;
}

interface SpeechRecognitionResultEvent {
  results: {
    length: number;
    [index: number]: {
      isFinal: boolean;
      [index: number]: { transcript: string };
    };
  };
}

interface LiveCallOverlayProps {
  active: boolean;
  settings: AppSettings;
  effectiveSystemPrompt: string;
  userLocation: BrowserCoordinates | null;
  onEndCall: () => void;
  onAppendVoiceTurn: (userText: string, assistantText: string) => void;
  onLearnTurn: (userText: string, assistantText: string) => void;
  onJumpToChat: () => void;
}

export function LiveCallOverlay({
  active,
  settings,
  effectiveSystemPrompt,
  userLocation,
  onEndCall,
  onAppendVoiceTurn,
  onLearnTurn,
  onJumpToChat,
}: LiveCallOverlayProps) {
  const [seconds, setSeconds] = useState(0);
  const [muted, setMuted] = useState(false);
  const [phase, setPhase] = useState<"listening" | "thinking" | "speaking" | "paused">("listening");
  const [liveUserText, setLiveUserText] = useState("");
  const [liveBotText, setLiveBotText] = useState("Listening... speak naturally.");
  const [micError, setMicError] = useState<string | null>(null);
  const [audioLevel, setAudioLevel] = useState(0);
  const [orbExpanded, setOrbExpanded] = useState(true);
  const [pos, setPos] = useState({ x: 24, y: 128 });

  const activeRef = useRef(active);
  const mutedRef = useRef(muted);
  const promptRef = useRef(effectiveSystemPrompt);
  const learnRef = useRef(onLearnTurn);
  const locationRef = useRef(userLocation);
  const webSearchRef = useRef(settings.webSearchEnabled);
  const recognitionRef = useRef<SpeechRecognitionInstance | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const rafRef = useRef<number | null>(null);
  const dragRef = useRef<{
    startX: number;
    startY: number;
    origX: number;
    origY: number;
    moved: boolean;
  } | null>(null);

  activeRef.current = active;
  mutedRef.current = muted;
  promptRef.current = effectiveSystemPrompt;
  learnRef.current = onLearnTurn;
  locationRef.current = userLocation;
  webSearchRef.current = settings.webSearchEnabled;

  useEffect(() => {
    if (!active) {
      cleanupAudioAndSpeech();
      setSeconds(0);
      setMuted(false);
      return;
    }

    const timer = window.setInterval(() => {
      setSeconds((s) => s + 1);
    }, 1000);

    startMicMeter();
    startNextListeningTurn();

    return () => {
      window.clearInterval(timer);
      cleanupAudioAndSpeech();
    };
  }, [active]);

  useEffect(() => {
    if (!active) return;
    if (muted) {
      recognitionRef.current?.stop();
      if ("speechSynthesis" in window) window.speechSynthesis.cancel();
      setPhase("paused");
    } else {
      setPhase("listening");
      startNextListeningTurn();
    }
  }, [muted]);

  function cleanupAudioAndSpeech() {
    if (rafRef.current) cancelAnimationFrame(rafRef.current);
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;
    recognitionRef.current?.stop();
    recognitionRef.current = null;
    if ("speechSynthesis" in window) window.speechSynthesis.cancel();
    setAudioLevel(0);
  }

  async function startMicMeter() {
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      streamRef.current = stream;
      const ctx = new AudioContext();
      const src = ctx.createMediaStreamSource(stream);
      const analyser = ctx.createAnalyser();
      analyser.fftSize = 64;
      src.connect(analyser);
      const buf = new Uint8Array(analyser.frequencyBinCount);
      const tick = () => {
        if (!activeRef.current) return;
        analyser.getByteFrequencyData(buf);
        const avg = buf.reduce((a, b) => a + b, 0) / buf.length;
        setAudioLevel(Math.min(100, Math.round((avg / 128) * 100)));
        rafRef.current = requestAnimationFrame(tick);
      };
      tick();
    } catch {
      // Hardware or permission blocked
    }
  }

  function startNextListeningTurn() {
    if (!activeRef.current || mutedRef.current) return;
    const ctor =
      (window as unknown as { SpeechRecognition?: new () => SpeechRecognitionInstance })
        .SpeechRecognition ||
      (window as unknown as { webkitSpeechRecognition?: new () => SpeechRecognitionInstance })
        .webkitSpeechRecognition;

    if (!ctor) {
      setMicError("Live SpeechRecognition unavailable in this browser.");
      setPhase("paused");
      return;
    }

    try {
      recognitionRef.current?.stop();
    } catch {
      // ignore
    }

    const rec = new ctor();
    rec.continuous = false;
    rec.interimResults = true;
    rec.lang = "en-US";
    setPhase("listening");
    setMicError(null);

    let finalized = false;

    rec.onresult = (event) => {
      let text = "";
      let isFinal = false;
      for (let i = 0; i < event.results.length; i++) {
        text += event.results[i][0].transcript;
        if (event.results[i].isFinal) isFinal = true;
      }
      setLiveUserText(text);
      if (isFinal && text.trim()) {
        finalized = true;
        rec.stop();
        processTurn(text.trim());
      }
    };

    rec.onerror = (ev) => {
      if (ev.error !== "no-speech" && ev.error !== "aborted") {
        setMicError(`Mic: ${ev.error}`);
      }
    };

    rec.onend = () => {
      if (!finalized && activeRef.current && !mutedRef.current) {
        window.setTimeout(() => startNextListeningTurn(), 350);
      }
    };

    recognitionRef.current = rec;
    try {
      rec.start();
    } catch {
      // already started
    }
  }

  async function processTurn(userText: string) {
    if (!activeRef.current) return;
    setPhase("thinking");
    setLiveBotText("Thinking...");

    try {
      const res = await fetch("/api/chat", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          systemPrompt:
            promptRef.current +
            " You are on a live hands-free voice call. Keep answers crisp, conversational, and natural.",
          webSearchEnabled: webSearchRef.current,
          location: locationRef.current,
          messages: [{ role: "user", content: userText }],
        }),
      });
      if (!res.body) throw new Error("Stream unavailable");

      const reader = res.body.getReader();
      const decoder = new TextDecoder();
      let full = "";
      let buf = "";

      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        buf += decoder.decode(value, { stream: true });
        const lines = buf.split("\n");
        buf = lines.pop() || "";
        for (const line of lines) {
          if (!line.startsWith("data:")) continue;
          const p = JSON.parse(line.slice(5).trim()) as { token?: string; error?: string };
          if (p.error) throw new Error(p.error);
          if (p.token) {
            full += p.token;
            setLiveBotText(full);
          }
        }
      }

      const cleanReply = full.trim();
      if (cleanReply) {
        onAppendVoiceTurn(userText, cleanReply);
        learnRef.current(userText, cleanReply);
        speakAndResume(cleanReply);
      } else {
        startNextListeningTurn();
      }
    } catch (err) {
      setLiveBotText(err instanceof Error ? err.message : "Voice turn failed");
      window.setTimeout(() => startNextListeningTurn(), 1500);
    }
  }

  function speakAndResume(text: string) {
    if (!activeRef.current || mutedRef.current) return;
    if (!("speechSynthesis" in window)) {
      startNextListeningTurn();
      return;
    }
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    utter.rate = settings.ttsRate;
    utter.pitch = settings.ttsPitch;
    utter.volume = settings.ttsVolume;

    const voices = window.speechSynthesis.getVoices();
    const match = voices.find(
      (v, idx) =>
        `${v.voiceURI}::${v.name}::${v.lang}::${idx}` === settings.selectedVoiceURI ||
        v.voiceURI === settings.selectedVoiceURI
    );
    if (match) utter.voice = match;

    setPhase("speaking");
    utter.onend = () => {
      if (activeRef.current && !mutedRef.current) {
        startNextListeningTurn();
      }
    };
    utter.onerror = () => {
      if (activeRef.current && !mutedRef.current) {
        startNextListeningTurn();
      }
    };
    window.speechSynthesis.speak(utter);
  }

  if (!active) return null;

  const mins = String(Math.floor(seconds / 60)).padStart(2, "0");
  const secs = String(seconds % 60).padStart(2, "0");

  return (
    <>
      {/* Ongoing Top Call Bar (like active phone call when navigating away) */}
      <div className="bg-[#0F2A16] border-b border-[#39FF14]/40 px-4 md:px-6 py-2 flex items-center justify-between gap-4 text-xs">
        <button
          type="button"
          onClick={onJumpToChat}
          className="flex items-center gap-3 text-left min-w-0"
        >
          <span className="inline-flex items-center justify-center w-2.5 h-2.5 rounded-full bg-[#39FF14] shrink-0" />
          <span className="font-semibold text-[#F1F5F9] whitespace-nowrap">
            AGENT BEE · Live Voice Call
          </span>
          <span className="font-mono tabular-nums text-[#39FF14] shrink-0">
            {mins}:{secs}
          </span>
          <span className="hidden sm:inline text-[#CBD5E1] truncate">
            {phase === "speaking"
              ? "Speaking reply..."
              : phase === "thinking"
                ? "Thinking..."
                : muted
                  ? "Microphone muted"
                  : "Listening & typing in background"}
          </span>
        </button>

        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={() => setMuted((m) => !m)}
            className={`flex items-center gap-1.5 px-3 py-1 rounded-md font-medium transition-colors whitespace-nowrap ${
              muted
                ? "bg-[#FFB800] text-[#080A0C]"
                : "bg-[#173D20] text-[#F1F5F9] hover:bg-[#1E4D29]"
            }`}
          >
            {muted ? <MicOff className="w-3.5 h-3.5" /> : <Mic className="w-3.5 h-3.5" />}
            <span>{muted ? "Unmute" : "Mute"}</span>
          </button>

          <button
            type="button"
            onClick={onEndCall}
            className="flex items-center gap-1.5 px-3 py-1 rounded-md font-semibold bg-red-600 text-white hover:bg-red-500 transition-colors whitespace-nowrap"
          >
            <PhoneOff className="w-3.5 h-3.5" />
            <span>End Call</span>
          </button>
        </div>
      </div>

      {/* Floating Draggable GPT-Style Voice Orb */}
      <div
        className="fixed z-40 select-none"
        style={{ left: pos.x, top: pos.y }}
      >
        <div className="flex flex-col items-start gap-2">
          <div
            onPointerDown={(e) => {
              (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
              dragRef.current = {
                startX: e.clientX,
                startY: e.clientY,
                origX: pos.x,
                origY: pos.y,
                moved: false,
              };
            }}
            onPointerMove={(e) => {
              if (!dragRef.current) return;
              const dx = e.clientX - dragRef.current.startX;
              const dy = e.clientY - dragRef.current.startY;
              if (Math.abs(dx) + Math.abs(dy) > 6) dragRef.current.moved = true;
              setPos({
                x: Math.max(8, Math.min(window.innerWidth - 84, dragRef.current.origX + dx)),
                y: Math.max(96, Math.min(window.innerHeight - 84, dragRef.current.origY + dy)),
              });
            }}
            onPointerUp={() => {
              if (dragRef.current && !dragRef.current.moved) {
                setOrbExpanded((v) => !v);
              }
              dragRef.current = null;
            }}
            className="cursor-grab active:cursor-grabbing rounded-full p-1.5 bg-[#080A0C] border-2 border-[#39FF14] shadow-2xl"
            style={{
              transform: `scale(${1 + (phase === "listening" ? audioLevel * 0.0018 : 0)})`,
            }}
            title="Drag floating voice orb or tap to expand/collapse"
          >
            <BeeLogo
              size={50}
              state={phase === "paused" ? "idle" : phase}
              accentPreset={settings.accentPreset}
            />
          </div>

          {orbExpanded && (
            <div className="w-80 rounded-2xl border border-[#24303C] bg-[#0B0F14]/95 backdrop-blur p-3.5 shadow-2xl space-y-2.5">
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2 text-xs">
                  <Volume2 className="w-3.5 h-3.5 text-[#39FF14]" />
                  <span className="font-semibold text-[#F1F5F9]">
                    Live Voice Orb
                  </span>
                  <span className="font-mono tabular-nums text-[#FFB800]">
                    {mins}:{secs}
                  </span>
                </div>
                <button
                  type="button"
                  onClick={() => setOrbExpanded(false)}
                  className="p-1 text-[#94A3B8] hover:text-[#F1F5F9]"
                  title="Collapse"
                >
                  {orbExpanded ? <Minimize2 className="w-3.5 h-3.5" /> : <Maximize2 className="w-3.5 h-3.5" />}
                </button>
              </div>

              {micError && <p className="text-[11px] text-amber-300">{micError}</p>}

              <div className="rounded-lg border border-[#1E2731] bg-[#10151C] p-2.5 text-xs space-y-1.5 max-h-36 overflow-y-auto">
                {liveUserText && (
                  <p className="text-[#FFB800]">
                    <span className="font-semibold">You:</span> {liveUserText}
                  </p>
                )}
                <p className="text-[#E2E8F0] leading-relaxed">
                  <span className="font-semibold text-[#39FF14]">Bee:</span> {liveBotText}
                </p>
              </div>

              <div className="flex items-center justify-between gap-2">
                <button
                  type="button"
                  onClick={() => setMuted((m) => !m)}
                  className="flex-1 py-1.5 rounded-lg text-xs font-medium bg-[#161E27] text-[#F1F5F9] hover:bg-[#1D2733]"
                >
                  {muted ? "Resume Mic" : "Mute Mic"}
                </button>
                <button
                  type="button"
                  onClick={onEndCall}
                  className="px-3 py-1.5 rounded-lg text-xs font-semibold bg-red-600 text-white hover:bg-red-500"
                >
                  End
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </>
  );
}
