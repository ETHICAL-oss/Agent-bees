import { Conversation, MemoryCategory, UserMemoryItem } from "../types/agentBee";

export function extractLocalHeuristics(
  userText: string
): Array<{ category: MemoryCategory; content: string }> {
  const text = userText.trim();
  if (text.length < 4) return [];

  const results: Array<{ category: MemoryCategory; content: string }> = [];
  const lower = text.toLowerCase();

  const likeRegex = /\b(?:i really like|i like|i love|i enjoy)\s+([^.!?\n]{3,90})/gi;
  for (const m of text.matchAll(likeRegex)) {
    results.push({ category: "LIKE", content: `Likes ${m[1].trim()}` });
  }

  const dislikeRegex =
    /\b(?:i hate|i dislike|i don't like|do not|don't ever|never|stop)\s+([^.!?\n]{3,90})/gi;
  for (const m of text.matchAll(dislikeRegex)) {
    results.push({ category: "DISLIKE", content: `Avoid / Dislikes: ${m[0].trim()}` });
  }

  const prefRegex = /\b(?:i prefer|always|please make sure|from now on)\s+([^.!?\n]{3,90})/gi;
  for (const m of text.matchAll(prefRegex)) {
    results.push({ category: "PREFERENCE", content: m[0].trim() });
  }

  const factRegex = /\b(?:my name is|i am a|i work as|my business is|call me)\s+([^.!?\n]{2,80})/gi;
  for (const m of text.matchAll(factRegex)) {
    results.push({ category: "FACT", content: m[0].trim() });
  }

  const hour = new Date().getHours();
  const period =
    hour >= 5 && hour <= 11
      ? "morning"
      : hour >= 12 && hour <= 16
        ? "afternoon"
        : hour >= 17 && hour <= 21
          ? "evening"
          : "night";

  if (
    lower.includes("whatsapp") ||
    lower.includes("facebook") ||
    lower.includes("client") ||
    lower.includes("business")
  ) {
    results.push({
      category: "BEHAVIOR",
      content: `Handles business/client communication in the ${period}`,
    });
  }

  return results;
}

export function mergeExtractedMemories(
  existing: UserMemoryItem[],
  incoming: Array<{ category: MemoryCategory; content: string }>
): UserMemoryItem[] {
  if (incoming.length === 0) return existing;
  const now = Date.now();
  const next = [...existing];

  for (const item of incoming) {
    const clean = item.content.trim();
    if (!clean) continue;
    const norm = clean.toLowerCase();

    const idx = next.findIndex(
      (m) =>
        m.category === item.category &&
        (m.content.toLowerCase() === norm ||
          m.content.toLowerCase().includes(norm) ||
          norm.includes(m.content.toLowerCase()))
    );

    if (idx >= 0) {
      next[idx] = {
        ...next[idx],
        reinforcements: next[idx].reinforcements + 1,
        lastObservedAt: now,
      };
    } else {
      next.unshift({
        id: crypto.randomUUID(),
        category: item.category,
        content: clean,
        reinforcements: 1,
        createdAt: now,
        lastObservedAt: now,
      });
    }
  }

  return next.sort(
    (a, b) => b.reinforcements - a.reinforcements || b.lastObservedAt - a.lastObservedAt
  );
}

export function buildMemorySystemPrompt(
  baseSystemPrompt: string,
  memories: UserMemoryItem[],
  conversations: Conversation[]
): string {
  const parts: string[] = [baseSystemPrompt];

  if (memories.length > 0) {
    const grouped: Record<string, UserMemoryItem[]> = {};
    for (const m of memories.slice(0, 40)) {
      grouped[m.category] = grouped[m.category] || [];
      grouped[m.category].push(m);
    }

    parts.push(
      "\n\nLEARNED USER MEMORY & CONTINUITY PROFILE (You know this user across sessions. Honor every preference, like, dislike, and boundary naturally without repeating them robotically):"
    );
    for (const [cat, items] of Object.entries(grouped)) {
      parts.push(`\n[${cat}]`);
      for (const entry of items) {
        parts.push(`- ${entry.content} (observed ${entry.reinforcements}x)`);
      }
    }
  }

  const recent = conversations.slice(0, 5).filter((c) => c.messages.length > 0);
  if (recent.length > 0) {
    parts.push("\n\nRECENT SESSION HISTORY SUMMARY (for cross-chat continuity):");
    for (const conv of recent) {
      const lastUser = [...conv.messages].reverse().find((m) => m.role === "user");
      if (lastUser) {
        parts.push(
          `- "${conv.title}" (${new Date(conv.updatedAt).toLocaleDateString()}): last asked "${lastUser.content.slice(0, 90)}"`
        );
      }
    }
  }

  return parts.join("\n");
}
