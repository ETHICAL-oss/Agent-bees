import { useState } from "react";
import { Brain, Plus, Trash2 } from "lucide-react";
import { MemoryCategory, UserMemoryItem } from "../types/agentBee";

interface MemoryViewProps {
  memories: UserMemoryItem[];
  onAddMemory: (category: MemoryCategory, content: string) => void;
  onDeleteMemory: (id: string) => void;
  onClearAll: () => void;
}

const CATEGORIES: Array<{ id: "ALL" | MemoryCategory; label: string }> = [
  { id: "ALL", label: "All Learned" },
  { id: "LIKE", label: "Likes" },
  { id: "DISLIKE", label: "Dislikes & Boundaries" },
  { id: "BEHAVIOR", label: "Behaviors" },
  { id: "PREFERENCE", label: "Preferences" },
  { id: "FACT", label: "Facts & Business" },
];

export function MemoryView({
  memories,
  onAddMemory,
  onDeleteMemory,
  onClearAll,
}: MemoryViewProps) {
  const [filter, setFilter] = useState<"ALL" | MemoryCategory>("ALL");
  const [newCategory, setNewCategory] = useState<MemoryCategory>("PREFERENCE");
  const [newContent, setNewContent] = useState("");

  const visible =
    filter === "ALL" ? memories : memories.filter((m) => m.category === filter);

  function handleAdd(e: React.FormEvent) {
    e.preventDefault();
    const trimmed = newContent.trim();
    if (!trimmed) return;
    onAddMemory(newCategory, trimmed);
    setNewContent("");
  }

  return (
    <div className="max-w-5xl mx-auto px-6 py-8 space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h2 className="text-2xl font-semibold text-[#F1F5F9] flex items-center gap-2.5">
            <Brain className="w-6 h-6 text-[#39FF14]" />
            <span>Adaptive Memory &amp; Continuity</span>
          </h2>
          <p className="mt-1 text-xs text-[#94A3B8]">
            Agent Bee automatically learns your likes, dislikes, boundaries, habits, and business context from every chat and voice session, carrying them across all conversations.
          </p>
        </div>

        {memories.length > 0 && (
          <button
            type="button"
            onClick={onClearAll}
            className="px-4 py-2 rounded-lg text-xs font-medium text-red-400 border border-red-500/30 hover:bg-red-500/10 whitespace-nowrap shrink-0"
          >
            Clear All Memory
          </button>
        )}
      </div>

      {/* Teach Agent Bee Manually */}
      <form
        onSubmit={handleAdd}
        className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-4 flex flex-col sm:flex-row gap-3"
      >
        <select
          value={newCategory}
          onChange={(e) => setNewCategory(e.target.value as MemoryCategory)}
          className="rounded-lg border border-[#232C36] bg-[#12171D] px-3 py-2 text-xs text-[#F1F5F9]"
        >
          <option value="LIKE">Like</option>
          <option value="DISLIKE">Dislike / Don&apos;t Do</option>
          <option value="BEHAVIOR">Behavior / Routine</option>
          <option value="PREFERENCE">Preference</option>
          <option value="FACT">Fact / Business</option>
        </select>
        <input
          type="text"
          value={newContent}
          onChange={(e) => setNewContent(e.target.value)}
          placeholder="Teach Agent Bee directly (e.g. 'Never reply casually to business clients', 'I like short bullet replies')..."
          className="flex-1 rounded-lg border border-[#232C36] bg-[#12171D] px-3 py-2 text-xs text-[#F1F5F9] placeholder-[#64748B] focus:outline-none focus:border-[#39FF14]"
        />
        <button
          type="submit"
          disabled={!newContent.trim()}
          className="flex items-center justify-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold bg-[#39FF14] text-[#080A0C] disabled:opacity-40 whitespace-nowrap"
        >
          <Plus className="w-3.5 h-3.5" />
          <span>Save Rule</span>
        </button>
      </form>

      {/* Filter Tabs */}
      <div className="flex flex-wrap items-center gap-1 p-1 rounded-xl border border-[#1F2730] bg-[#0D1116] w-fit">
        {CATEGORIES.map((c) => (
          <button
            key={c.id}
            type="button"
            onClick={() => setFilter(c.id)}
            className={`px-3 py-1.5 rounded-lg text-xs font-medium transition-colors whitespace-nowrap ${
              filter === c.id
                ? "bg-[#19212B] text-[#39FF14]"
                : "text-[#94A3B8] hover:text-[#F1F5F9]"
            }`}
          >
            {c.label}
          </button>
        ))}
      </div>

      {/* Memory Cards */}
      {visible.length === 0 ? (
        <div className="rounded-xl border border-[#1F2730] bg-[#0D1116] p-8 text-center text-xs text-[#64748B]">
          No entries in this category yet. Keep chatting or talking with Agent Bee—your preferences, likes, dislikes, and habits are learned automatically.
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5">
          {visible.map((mem) => (
            <div
              key={mem.id}
              className="rounded-xl border border-[#222B35] bg-[#10151B] p-4 flex items-start justify-between gap-3"
            >
              <div className="min-w-0 space-y-1">
                <div className="flex items-center gap-2 text-[11px] font-mono">
                  <span
                    className={
                      mem.category === "DISLIKE"
                        ? "text-red-400 font-semibold"
                        : mem.category === "LIKE"
                          ? "text-[#39FF14] font-semibold"
                          : "text-[#FFB800] font-semibold"
                    }
                  >
                    {mem.category}
                  </span>
                  <span className="text-[#475569]">·</span>
                  <span className="text-[#94A3B8] tabular-nums">
                    Observed {mem.reinforcements}x
                  </span>
                  <span className="text-[#475569]">·</span>
                  <span className="text-[#64748B] tabular-nums">
                    {new Date(mem.lastObservedAt).toLocaleDateString()}
                  </span>
                </div>
                <p className="text-sm text-[#F1F5F9] leading-relaxed">{mem.content}</p>
              </div>
              <button
                type="button"
                onClick={() => onDeleteMemory(mem.id)}
                className="p-1.5 rounded text-[#64748B] hover:text-red-400 hover:bg-[#1A222C] shrink-0"
                title="Forget this memory"
              >
                <Trash2 className="w-4 h-4" />
              </button>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
