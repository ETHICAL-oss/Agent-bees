import { useRef, useState } from "react";
import { X, Minus, Send, Mic } from "lucide-react";
import { BrowserCoordinates } from "../utils/location";
import { BeeLogo } from "./BeeLogo";

interface FloatingBeeWidgetProps {
  accentPreset: "NEON_GREEN" | "GOLD_AMBER";
  effectiveSystemPrompt: string;
  webSearchEnabled: boolean;
  userLocation: BrowserCoordinates | null;
  onLearnTurn: (userText: string, assistantText: string) => void;
  onClose: () => void;
  onOpenVoice: () => void;
}

export function FloatingBeeWidget({
  accentPreset,
  effectiveSystemPrompt,
  webSearchEnabled,
  userLocation,
  onLearnTurn,
  onClose,
  onOpenVoice,
}: FloatingBeeWidgetProps) {
  const [pos, setPos] = useState({ x: 24, y: 120 });
  const [expanded, setExpanded] = useState(true);
  const [prompt, setPrompt] = useState("");
  const [reply, setReply] = useState("Ready. Drag the Bee icon or ask a quick question.");
  const [busy, setBusy] = useState(false);

  const dragRef = useRef<{ startX: number; startY: number; origX: number; origY: number; moved: boolean } | null>(null);

  function handlePointerDown(e: React.PointerEvent) {
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    dragRef.current = {
      startX: e.clientX,
      startY: e.clientY,
      origX: pos.x,
      origY: pos.y,
      moved: false,
    };
  }

  function handlePointerMove(e: React.PointerEvent) {
    if (!dragRef.current) return;
    const dx = e.clientX - dragRef.current.startX;
    const dy = e.clientY - dragRef.current.startY;
    if (Math.abs(dx) + Math.abs(dy) > 6) dragRef.current.moved = true;
    setPos({
      x: Math.max(8, Math.min(window.innerWidth - 72, dragRef.current.origX + dx)),
      y: Math.max(64, Math.min(window.innerHeight - 72, dragRef.current.origY + dy)),
    });
  }

  function handlePointerUp() {
    if (dragRef.current && !dragRef.current.moved) {
      setExpanded((v) => !v);
    }
    dragRef.current = null;
  }

  async function runQuickAsk(text: string) {
    const q = text.trim();
    if (!q || busy) return;
    setBusy(true);
    setPrompt("");
    setReply("Thinking...");
    try {
      const res = await fetch("/api/chat", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          systemPrompt: `${effectiveSystemPrompt}\n\nBe extremely concise (1-2 sentences).`,
          webSearchEnabled,
          location: userLocation,
          messages: [{ role: "user", content: q }],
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
          const p = JSON.parse(line.slice(5).trim()) as { token?: string; error?: string };
          if (p.error) throw new Error(p.error);
          if (p.token) {
            full += p.token;
            setReply(full);
          }
        }
      }
      if (full.trim()) {
        onLearnTurn(q, full.trim());
      }
    } catch (err) {
      setReply(err instanceof Error ? err.message : "Error");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div
      className="fixed z-40 flex flex-col items-start gap-2 select-none"
      style={{ left: pos.x, top: pos.y }}
    >
      <div
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerUp}
        className="cursor-grab active:cursor-grabbing rounded-full p-1 bg-[#0D1217] border border-[#39FF14]/60 shadow-lg"
        title="Drag or tap to toggle compact window"
      >
        <BeeLogo size={46} state={busy ? "thinking" : "idle"} accentPreset={accentPreset} />
      </div>

      {expanded && (
        <div className="w-80 rounded-2xl border border-[#24303C] bg-[#0D1217]/95 backdrop-blur p-3.5 shadow-2xl space-y-2.5">
          <div className="flex items-center justify-between">
            <span className="text-xs font-semibold text-[#FFB800]">
              Floating Agent Bee
            </span>
            <div className="flex items-center gap-1">
              <button
                type="button"
                onClick={() => setExpanded(false)}
                className="p-1 rounded text-[#94A3B8] hover:text-[#F1F5F9]"
                title="Minimize"
              >
                <Minus className="w-3.5 h-3.5" />
              </button>
              <button
                type="button"
                onClick={onClose}
                className="p-1 rounded text-[#94A3B8] hover:text-red-400"
                title="Close Floating Assistant"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>

          <div className="rounded-lg border border-[#1E2731] bg-[#11171E] p-2.5 text-xs text-[#E2E8F0] max-h-32 overflow-y-auto leading-relaxed">
            {reply}
          </div>

          <div className="flex flex-wrap gap-1.5">
            {["Summarize my day", "Android GGUF tips"].map((cmd) => (
              <button
                key={cmd}
                type="button"
                onClick={() => runQuickAsk(cmd)}
                className="px-2.5 py-1 rounded-md text-[11px] bg-[#161E27] text-[#CBD5E1] hover:text-[#39FF14]"
              >
                {cmd}
              </button>
            ))}
          </div>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              runQuickAsk(prompt);
            }}
            className="flex items-center gap-1.5"
          >
            <button
              type="button"
              onClick={onOpenVoice}
              className="p-2 rounded-lg bg-[#161E27] text-[#FFB800] hover:bg-[#1E2833]"
              title="Voice"
            >
              <Mic className="w-3.5 h-3.5" />
            </button>
            <input
              type="text"
              value={prompt}
              onChange={(e) => setPrompt(e.target.value)}
              placeholder="Quick ask..."
              className="flex-1 rounded-lg border border-[#232C36] bg-[#12171D] px-2.5 py-1.5 text-xs text-[#F1F5F9] focus:outline-none focus:border-[#39FF14]"
            />
            <button
              type="submit"
              disabled={busy || !prompt.trim()}
              className="p-2 rounded-lg bg-[#39FF14] text-[#080A0C] disabled:opacity-40"
            >
              <Send className="w-3.5 h-3.5" />
            </button>
          </form>
        </div>
      )}
    </div>
  );
}
