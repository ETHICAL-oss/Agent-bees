import { useEffect, useRef, useState } from "react";
import { Mic, MicOff, Volume2, VolumeX, Play } from "lucide-react";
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

interface VoiceViewProps {
  settings: AppSettings;
  effectiveSystemPrompt: string;
  userLocation: BrowserCoordinates | null;
  onUpdateSettings: (patch: Partial<AppSettings>) => void;
  onAppendVoiceTurn: (userText: string, assistantText: string) => void;
  onLearnTurn: (userText: string, assistantText: string) => void;
  onRequestLocation: () => Promise<BrowserCoordinates | null>;
}

export function VoiceView({
  settings,
  effectiveSystemPrompt,
  userLocation,
  onUpdateSettings,
  onAppendVoiceTurn,
  onLearnTurn,
  onRequestLocation,
}: VoiceViewProps) {
  const [listening, setListening] = useState(false);
  const [speaking, setSpeaking] = useState(false);
  const [transcript, setTranscript] = useState("");
  const [reply, setReply] = useState("");
  const [micError, setMicError] = useState<string | null>(null);
  const [voices, setVoices] = useState<SpeechSynthesisVoice[]>([]);
  const [audioLevel, setAudioLevel] = useState(0);

  const recognitionRef = useRef<SpeechRecognitionInstance | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const rafRef = useRef<number | null>(null);

  useEffect(() => {
    const loadVoices = () => {
      if ("speechSynthesis" in window) {
        setVoices(window.speechSynthesis.getVoices());
      }
    };
    loadVoices();
    if ("speechSynthesis" in window) {
      window.speechSynthesis.onvoiceschanged = loadVoices;
    }
    return () => {
      stopListening();
      if ("speechSynthesis" in window) {
        window.speechSynthesis.cancel();
      }
    };
  }, []);

  async function startMicMeter() {
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      streamRef.current = stream;
      const ctx = new AudioContext();
      const src = ctx.createMediaStreamSource(stream);
      const analyser = ctx.createAnalyser();
      analyser.fftSize = 64;
      src.connect(analyser);
      const data = new Uint8Array(analyser.frequencyBinCount);

      const tick = () => {
        analyser.getByteFrequencyData(data);
        const avg = data.reduce((acc, v) => acc + v, 0) / data.length;
        setAudioLevel(Math.min(100, Math.round((avg / 128) * 100)));
        rafRef.current = requestAnimationFrame(tick);
      };
      tick();
    } catch {
      // Permission or hardware unavailable
    }
  }

  function stopMicMeter() {
    if (rafRef.current) cancelAnimationFrame(rafRef.current);
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;
    setAudioLevel(0);
  }

  function startListening() {
    setMicError(null);
    const ctor =
      (window as unknown as { SpeechRecognition?: new () => SpeechRecognitionInstance })
        .SpeechRecognition ||
      (window as unknown as { webkitSpeechRecognition?: new () => SpeechRecognitionInstance })
        .webkitSpeechRecognition;

    if (!ctor) {
      setMicError(
        "Browser SpeechRecognition is not available in this browser. On Android, Agent Bee uses native SpeechRecognizer or offline Whisper JNI."
      );
      return;
    }

    const rec = new ctor();
    rec.continuous = false;
    rec.interimResults = true;
    rec.lang = "en-US";

    rec.onresult = (event) => {
      let text = "";
      let isFinal = false;
      for (let i = 0; i < event.results.length; i++) {
        text += event.results[i][0].transcript;
        if (event.results[i].isFinal) isFinal = true;
      }
      setTranscript(text);
      if (isFinal && text.trim()) {
        stopListening();
        askAndSpeak(text.trim());
      }
    };

    rec.onerror = (ev) => {
      setMicError(`Microphone error: ${ev.error}`);
      stopListening();
    };

    rec.onend = () => {
      setListening(false);
      stopMicMeter();
    };

    recognitionRef.current = rec;
    try {
      rec.start();
      setListening(true);
      startMicMeter();
    } catch (err) {
      setMicError(err instanceof Error ? err.message : "Could not start voice recognition");
      recognitionRef.current = null;
    }
  }

  function stopListening() {
    recognitionRef.current?.stop();
    recognitionRef.current = null;
    setListening(false);
    stopMicMeter();
  }

  async function askAndSpeak(userText: string) {
    setReply("Thinking...");
    try {
      let coords = userLocation;
      const lower = userText.toLowerCase();
      if (!coords && (lower.includes("weather") || lower.includes("near me") || lower.includes("my location"))) {
        coords = await onRequestLocation();
      }
      const res = await fetch("/api/chat", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          systemPrompt: effectiveSystemPrompt + " Keep spoken voice replies concise.",
          webSearchEnabled: settings.webSearchEnabled,
          location: coords,
          messages: [{ role: "user", content: userText }],
        }),
      });
      if (!res.body) throw new Error("No stream");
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
          const payload = JSON.parse(line.slice(5).trim()) as { token?: string; error?: string };
          if (payload.error) throw new Error(payload.error);
          if (payload.token) {
            full += payload.token;
            setReply(full);
          }
        }
      }
      const clean = full.trim();
      if (clean) {
        onAppendVoiceTurn(userText, clean);
        onLearnTurn(userText, clean);
        speakText(clean);
      }
    } catch (err) {
      setReply(err instanceof Error ? err.message : "Voice query failed");
    }
  }

  function speakText(text: string) {
    if (!("speechSynthesis" in window)) return;
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    utter.rate = settings.ttsRate;
    utter.pitch = settings.ttsPitch;
    utter.volume = settings.ttsVolume;
    const match = voices.find(
      (v, idx) =>
        `${v.voiceURI}::${v.name}::${v.lang}::${idx}` === settings.selectedVoiceURI ||
        v.voiceURI === settings.selectedVoiceURI
    );
    if (match) utter.voice = match;
    utter.onstart = () => setSpeaking(true);
    utter.onend = () => setSpeaking(false);
    utter.onerror = () => setSpeaking(false);
    window.speechSynthesis.speak(utter);
  }

  function stopSpeaking() {
    if ("speechSynthesis" in window) {
      window.speechSynthesis.cancel();
    }
    setSpeaking(false);
  }

  const beeState = speaking ? "speaking" : listening ? "listening" : "idle";

  return (
    <div className="max-w-5xl mx-auto px-6 py-8 grid grid-cols-1 lg:grid-cols-12 gap-8">
      {/* Left Interactive Voice Stage */}
      <div className="lg:col-span-7 rounded-2xl border border-[#1F2730] bg-[#0E1318] p-8 flex flex-col items-center justify-between min-h-[440px]">
        <div className="text-center">
          <h2 className="text-2xl font-semibold text-[#F1F5F9]">Voice Assistant</h2>
          <p className="mt-1 text-xs text-[#94A3B8]">
            Configured Wake Phrase: <span className="text-[#FFB800] font-medium">{settings.wakeWordPhrase}</span>
          </p>
        </div>

        <div className="my-8 flex flex-col items-center">
          <BeeLogo size={136} state={beeState} accentPreset={settings.accentPreset} />
          <div className="mt-6 w-56 h-2 rounded-full bg-[#182028] overflow-hidden">
            <div
              className="h-full bg-[#39FF14] transition-all duration-75"
              style={{ width: `${listening ? Math.max(8, audioLevel) : speaking ? 65 : 0}%` }}
            />
          </div>
          <p className="mt-3 text-xs font-medium text-[#39FF14]">
            {speaking
              ? "Speaking response..."
              : listening
                ? "Listening via microphone..."
                : "Tap microphone to speak"}
          </p>
        </div>

        {micError && (
          <p className="mb-4 text-xs text-amber-300 text-center max-w-md">{micError}</p>
        )}

        {(transcript || reply) && (
          <div className="w-full rounded-xl border border-[#232C36] bg-[#12171D] p-4 mb-5 space-y-2 text-xs">
            {transcript && (
              <p className="text-[#FFB800]">
                <span className="font-semibold">You:</span> {transcript}
              </p>
            )}
            {reply && (
              <p className="text-[#E2E8F0] leading-relaxed">
                <span className="font-semibold text-[#39FF14]">Agent Bee:</span> {reply}
              </p>
            )}
          </div>
        )}

        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={listening ? stopListening : startListening}
            className={`flex items-center gap-2 px-5 py-2.5 rounded-xl text-sm font-semibold transition-colors whitespace-nowrap ${
              listening
                ? "bg-red-500 text-white hover:bg-red-600"
                : "bg-[#39FF14] text-[#080A0C] hover:bg-[#55FF38]"
            }`}
          >
            {listening ? <MicOff className="w-4 h-4" /> : <Mic className="w-4 h-4" />}
            <span>{listening ? "Stop Listening" : "Activate Microphone"}</span>
          </button>

          {speaking && (
            <button
              type="button"
              onClick={stopSpeaking}
              className="flex items-center gap-2 px-4 py-2.5 rounded-xl text-sm font-semibold bg-[#FFB800] text-[#080A0C] whitespace-nowrap"
            >
              <VolumeX className="w-4 h-4" />
              <span>Stop Speaking</span>
            </button>
          )}
        </div>
      </div>

      {/* Right Voice Customization Panel */}
      <div className="lg:col-span-5 rounded-2xl border border-[#1F2730] bg-[#0E1318] p-6 space-y-5">
        <div className="flex items-center justify-between">
          <h3 className="text-base font-semibold text-[#F1F5F9]">Voice Customization</h3>
          <button
            type="button"
            onClick={() => speakText("Agent Bee voice synthesis is calibrated and ready.")}
            className="flex items-center gap-1.5 text-xs font-medium text-[#FFB800] border border-[#FFB800]/30 px-3 py-1.5 rounded-lg hover:bg-[#FFB800]/10 whitespace-nowrap"
          >
            <Play className="w-3.5 h-3.5" />
            <span>Preview Voice</span>
          </button>
        </div>

        <div>
          <label className="block text-xs font-medium text-[#94A3B8] mb-1.5">
            System Speech Voice
          </label>
          <select
            value={settings.selectedVoiceURI}
            onChange={(e) => onUpdateSettings({ selectedVoiceURI: e.target.value })}
            className="w-full rounded-lg border border-[#232C36] bg-[#12171D] px-3 py-2 text-xs text-[#F1F5F9]"
          >
            <option value="">Browser Default Voice</option>
            {voices.map((v, idx) => {
              const voiceKey = `${v.voiceURI}::${v.name}::${v.lang}::${idx}`;
              return (
                <option key={voiceKey} value={voiceKey}>
                  {v.name} ({v.lang})
                </option>
              );
            })}
          </select>
        </div>

        <div>
          <div className="flex justify-between text-xs mb-1">
            <span className="text-[#94A3B8]">Speaking Speed</span>
            <span className="font-mono tabular-nums text-[#F1F5F9]">{settings.ttsRate.toFixed(2)}x</span>
          </div>
          <input
            type="range"
            min="0.6"
            max="1.8"
            step="0.05"
            value={settings.ttsRate}
            onChange={(e) => onUpdateSettings({ ttsRate: Number(e.target.value) })}
            className="w-full accent-[#39FF14]"
          />
        </div>

        <div>
          <div className="flex justify-between text-xs mb-1">
            <span className="text-[#94A3B8]">Pitch</span>
            <span className="font-mono tabular-nums text-[#F1F5F9]">{settings.ttsPitch.toFixed(2)}</span>
          </div>
          <input
            type="range"
            min="0.6"
            max="1.5"
            step="0.05"
            value={settings.ttsPitch}
            onChange={(e) => onUpdateSettings({ ttsPitch: Number(e.target.value) })}
            className="w-full accent-[#39FF14]"
          />
        </div>

        <div>
          <div className="flex justify-between text-xs mb-1">
            <span className="text-[#94A3B8]">Volume</span>
            <span className="font-mono tabular-nums text-[#F1F5F9]">{Math.round(settings.ttsVolume * 100)}%</span>
          </div>
          <input
            type="range"
            min="0.1"
            max="1.0"
            step="0.05"
            value={settings.ttsVolume}
            onChange={(e) => onUpdateSettings({ ttsVolume: Number(e.target.value) })}
            className="w-full accent-[#FFB800]"
          />
        </div>

        <div className="pt-3 border-t border-[#1F2730] text-xs text-[#94A3B8] space-y-2 leading-relaxed">
          <p className="flex items-center gap-1.5 text-[#F1F5F9] font-medium">
            <Volume2 className="w-3.5 h-3.5 text-[#39FF14]" />
            <span>Android Native Voice Architecture</span>
          </p>
          <p>
            In the Android APK (<span className="font-mono text-[#CBD5E1]">VoiceEngines.kt</span>), Agent Bee pairs <span className="font-mono">whisper.cpp</span> offline transcription and Piper ONNX voices with a persistent <span className="font-mono">WakeWordForegroundService</span> supporting battery optimization exemptions.
          </p>
        </div>
      </div>
    </div>
  );
}
