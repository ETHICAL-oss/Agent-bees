import "dotenv/config";
import express from "express";
import fs from "fs";
import path from "path";
import { fileURLToPath } from "url";
import { Readable } from "stream";
import JSZip from "jszip";
import { GoogleGenAI, GenerateContentResponse, ThinkingLevel, Type } from "@google/genai";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const app = express();
app.use(express.json({ limit: "2mb" }));

const ai = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  httpOptions: {
    headers: {
      "User-Agent": "aistudio-build",
    },
  },
});

interface ChatMessageInput {
  role: "user" | "assistant";
  content: string;
}

function extractSources(response: GenerateContentResponse): Array<{ title: string; uri: string }> {
  const chunks = response.candidates?.[0]?.groundingMetadata?.groundingChunks ?? [];
  const seen = new Set<string>();
  const out: Array<{ title: string; uri: string }> = [];
  for (const ch of chunks) {
    const uri = ch?.web?.uri;
    if (uri && !seen.has(uri)) {
      seen.add(uri);
      out.push({ title: ch.web?.title || uri, uri });
    }
  }
  return out;
}

function shouldUseSearch(text: string, explicitToggle?: boolean): boolean {
  if (explicitToggle) return true;
  const q = text.toLowerCase();
  return (
    q.includes("weather") ||
    q.includes("forecast") ||
    q.includes("search the web") ||
    q.includes("search web") ||
    q.includes("google ") ||
    q.includes("latest news") ||
    q.includes("play store")
  );
}

function formatGeminiError(err: unknown): string {
  const raw = err instanceof Error ? err.message : "Failed to generate response";
  try {
    const parsed = JSON.parse(raw) as { error?: { code?: number; message?: string; status?: string } };
    if (parsed?.error) {
      if (parsed.error.code === 429) {
        return "AI quota limit reached (HTTP 429). Please check Settings > Secrets or your API billing plan.";
      }
      if (parsed.error.code === 403 || parsed.error.code === 400) {
        return `API configuration error (${parsed.error.code}): Check your key in Settings > Secrets.`;
      }
      if (parsed.error.message) return parsed.error.message;
    }
  } catch {
    // Plain text error
  }
  return raw;
}

function describeWmoWeatherCode(code: number): string {
  if (code === 0) return "Clear sky";
  if (code === 1 || code === 2) return "Partly cloudy";
  if (code === 3) return "Overcast";
  if (code === 45 || code === 48) return "Foggy";
  if (code >= 51 && code <= 55) return "Drizzle";
  if (code >= 61 && code <= 65) return "Rain";
  if (code >= 71 && code <= 75) return "Snow";
  if (code >= 80 && code <= 82) return "Rain showers";
  if (code >= 95) return "Thunderstorm";
  return "Mixed conditions";
}

function extractWeatherCity(query: string): string {
  const cleaned = query
    .replace(/current local weather/i, "")
    .replace(/[?!.]+$/g, "")
    .trim();
  const match = cleaned.match(/(?:weather|forecast|temperature)\s+(?:in|for|at|around|of)\s+(.+?)(?:\s+(?:today|now|tonight|tomorrow|right now))?$/i);
  if (match && match[1]) {
    return match[1].trim();
  }
  const stripped = cleaned
    .replace(/^(?:what(?:'s| is) the\s+)?(?:current\s+)?(?:weather|forecast)\s*(?:today|now)?\s*/i, "")
    .trim();
  return stripped;
}

async function fetchOpenMeteoWeather(
  cityQuery: string,
  location?: { latitude: number; longitude: number } | null
): Promise<{ answer: string; sources: Array<{ title: string; uri: string }> }> {
  let lat = location?.latitude;
  let lon = location?.longitude;
  let placeLabel = "Your Current Location";

  const cleanCity = extractWeatherCity(cityQuery);
  if (cleanCity) {
    const geoRes = await fetch(
      `https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(cleanCity)}&count=1&language=en&format=json`
    );
    if (geoRes.ok) {
      const geoData = (await geoRes.json()) as {
        results?: Array<{ latitude: number; longitude: number; name: string; country?: string }>;
      };
      const first = geoData.results?.[0];
      if (first) {
        lat = first.latitude;
        lon = first.longitude;
        placeLabel = first.country ? `${first.name}, ${first.country}` : first.name;
      }
    }
  }

  if (typeof lat !== "number" || typeof lon !== "number") {
    throw new Error("Allow browser location access or specify a city name for live weather.");
  }

  const wRes = await fetch(
    `https://api.open-meteo.com/v1/forecast?latitude=${lat}&longitude=${lon}&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1`
  );
  if (!wRes.ok) {
    throw new Error(`Weather API HTTP ${wRes.status}`);
  }
  const data = (await wRes.json()) as {
    current: {
      temperature_2m: number;
      apparent_temperature: number;
      relative_humidity_2m: number;
      wind_speed_10m: number;
      weather_code: number;
    };
    daily?: {
      temperature_2m_max?: number[];
      temperature_2m_min?: number[];
      precipitation_probability_max?: number[];
    };
  };

  const c = data.current;
  const maxT = data.daily?.temperature_2m_max?.[0];
  const minT = data.daily?.temperature_2m_min?.[0];
  const rain = data.daily?.precipitation_probability_max?.[0];

  const lines = [
    `**Weather for ${placeLabel}**`,
    `- **Condition:** ${describeWmoWeatherCode(c.weather_code)}`,
    `- **Temperature:** ${c.temperature_2m}°C (Feels like ${c.apparent_temperature}°C)`,
    `- **Humidity & Wind:** ${c.relative_humidity_2m}% · ${c.wind_speed_10m} km/h`,
  ];
  if (typeof minT === "number" && typeof maxT === "number") {
    lines.push(`- **Today's Range:** ${minT}°C – ${maxT}°C${typeof rain === "number" ? ` · **Rain Chance:** ${rain}%` : ""}`);
  }

  return {
    answer: lines.join("\n"),
    sources: [{ title: "Open-Meteo Live Weather", uri: "https://open-meteo.com/" }],
  };
}

async function fetchDuckDuckGoSummary(
  query: string
): Promise<{ text: string; sources: Array<{ title: string; uri: string }> }> {
  try {
    const url = `https://api.duckduckgo.com/?q=${encodeURIComponent(query)}&format=json&no_html=1&skip_disambig=1`;
    const res = await fetch(url, { headers: { "User-Agent": "AgentBee/1.0" } });
    if (!res.ok) return { text: "", sources: [] };
    const raw = await res.text();
    if (!raw || !raw.trim()) return { text: "", sources: [] };
    const data = JSON.parse(raw) as {
      Heading?: string;
      AbstractText?: string;
      AbstractURL?: string;
    };
    const abstract = (data.AbstractText || "").trim();
    const heading = (data.Heading || "").trim();
    const srcUrl = (data.AbstractURL || "").trim();
    const text = abstract ? (heading ? `${heading}: ${abstract}` : abstract) : "";
    const sources = srcUrl ? [{ title: heading || srcUrl, uri: srcUrl }] : [];
    return { text, sources };
  } catch {
    return { text: "", sources: [] };
  }
}

app.post("/api/chat", async (req, res) => {
  const { messages, systemPrompt, webSearchEnabled, location } = req.body as {
    messages?: ChatMessageInput[];
    systemPrompt?: string;
    webSearchEnabled?: boolean;
    location?: { latitude: number; longitude: number } | null;
  };

  if (!Array.isArray(messages) || messages.length === 0) {
    res.status(400).json({ error: "Messages array is required" });
    return;
  }

  if (!process.env.GEMINI_API_KEY) {
    res.status(503).json({
      error: "Online AI key is not configured in environment secrets.",
    });
    return;
  }

  res.setHeader("Content-Type", "text/event-stream");
  res.setHeader("Cache-Control", "no-cache, no-transform");
  res.setHeader("Connection", "keep-alive");

  try {
    const contents = messages.slice(-16).map((m) => ({
      role: m.role === "assistant" ? "model" : "user",
      parts: [{ text: String(m.content || "") }],
    }));

    const latestUserText = [...messages].reverse().find((m) => m.role === "user")?.content || "";
    const enableSearch = shouldUseSearch(latestUserText, webSearchEnabled);
    const locationNote =
      location && typeof location.latitude === "number" && typeof location.longitude === "number"
        ? `\nUser's current device GPS coordinates (when relevant for local weather or nearby search): latitude ${location.latitude.toFixed(4)}, longitude ${location.longitude.toFixed(4)}.`
        : "";
    const baseSystemInstruction =
      (systemPrompt ||
        "You are AGENT BEE, a concise, helpful AI personal assistant. You can format replies cleanly with Markdown.") +
      locationNote;

    const streamAndEmit = async (useGoogleSearchTool: boolean, extraContext = "") => {
      const effectiveContents = extraContext
        ? [
            ...contents.slice(0, -1),
            {
              role: "user",
              parts: [{ text: `${latestUserText}\n\n[Live Web/Weather Context]\n${extraContext}` }],
            },
          ]
        : contents;

      const stream = await ai.models.generateContentStream({
        model: "gemini-4-hydrogen",
        contents: effectiveContents,
        config: {
          systemInstruction: baseSystemInstruction,
          ...(useGoogleSearchTool ? { tools: [{ googleSearch: {} }] } : {}),
        },
      });

      const collectedSources = new Map<string, string>();
      for await (const chunk of stream) {
        const c = chunk as GenerateContentResponse;
        if (c.text) {
          res.write(`data: ${JSON.stringify({ token: c.text })}\n\n`);
        }
        for (const s of extractSources(c)) {
          if (!collectedSources.has(s.uri)) {
            collectedSources.set(s.uri, s.title);
          }
        }
      }
      return collectedSources;
    };

    let collectedSources = new Map<string, string>();
    try {
      collectedSources = await streamAndEmit(enableSearch);
    } catch (searchErr: unknown) {
      if (!enableSearch) throw searchErr;

      // Grounded search quota/tool failed: fall back to Open-Meteo for weather or direct model
      const lower = latestUserText.toLowerCase();
      if (lower.includes("weather") || lower.includes("forecast")) {
        try {
          const meteo = await fetchOpenMeteoWeather(latestUserText, location);
          res.write(`data: ${JSON.stringify({ token: meteo.answer })}\n\n`);
          res.write(`data: ${JSON.stringify({ sources: meteo.sources })}\n\n`);
          res.write(`data: ${JSON.stringify({ done: true })}\n\n`);
          res.end();
          return;
        } catch {
          // Continue to standard model fallback
        }
      }

      const ddg = await fetchDuckDuckGoSummary(latestUserText).catch(() => ({ text: "", sources: [] }));
      collectedSources = await streamAndEmit(false, ddg.text);
      for (const s of ddg.sources) {
        if (!collectedSources.has(s.uri)) collectedSources.set(s.uri, s.title);
      }
    }

    if (collectedSources.size > 0) {
      const sources = Array.from(collectedSources.entries()).map(([uri, title]) => ({
        title,
        uri,
      }));
      res.write(`data: ${JSON.stringify({ sources })}\n\n`);
    }
    res.write(`data: ${JSON.stringify({ done: true })}\n\n`);
    res.end();
  } catch (err: unknown) {
    res.write(`data: ${JSON.stringify({ error: formatGeminiError(err) })}\n\n`);
    res.end();
  }
});

app.post("/api/search", async (req, res) => {
  const { query, mode, location } = req.body as {
    query?: string;
    mode?: "weather" | "web";
    location?: { latitude: number; longitude: number } | null;
  };

  const cleanQuery = (query || "").trim();
  const hasCoords =
    location && typeof location.latitude === "number" && typeof location.longitude === "number";

  if (!cleanQuery && !hasCoords) {
    res.status(400).json({ error: "Provide a search query or enable device location." });
    return;
  }

  if (mode === "weather") {
    try {
      const meteo = await fetchOpenMeteoWeather(cleanQuery, location);
      res.json(meteo);
      return;
    } catch (meteoErr: unknown) {
      if (!process.env.GEMINI_API_KEY) {
        res.status(502).json({ error: meteoErr instanceof Error ? meteoErr.message : "Weather lookup failed" });
        return;
      }
    }
  }

  if (!process.env.GEMINI_API_KEY) {
    res.status(503).json({ error: "Online AI key is not configured in environment secrets." });
    return;
  }

  try {
    const promptText =
      mode === "weather"
        ? cleanQuery
          ? `Give a concise current weather report and today's forecast for ${cleanQuery}. Include temperature, conditions, feels-like, wind, and rain chance.`
          : `Give a concise current weather report and today's forecast for the location at latitude ${location!.latitude.toFixed(4)}, longitude ${location!.longitude.toFixed(4)}. Include city name, temperature, conditions, wind, and rain chance.`
        : `Search the web and give a clear, accurate summary with key facts for: ${cleanQuery}${
            hasCoords
              ? ` (User coordinates if relevant: ${location!.latitude.toFixed(4)}, ${location!.longitude.toFixed(4)})`
              : ""
          }`;

    const response = await ai.models.generateContent({
      model: "gemini-4-hydrogen",
      contents: promptText,
      config: {
        tools: [{ googleSearch: {} }],
      },
    });

    res.json({
      answer: (response.text ?? "").trim(),
      sources: extractSources(response),
    });
  } catch (err: unknown) {
    if (mode === "weather") {
      try {
        const meteo = await fetchOpenMeteoWeather(cleanQuery, location);
        res.json(meteo);
        return;
      } catch (weatherErr: unknown) {
        const fallbackMsg =
          weatherErr instanceof Error ? weatherErr.message : formatGeminiError(err);
        res.status(502).json({ error: fallbackMsg });
        return;
      }
    }
    try {
      const ddg = await fetchDuckDuckGoSummary(cleanQuery);
      const fallback = await ai.models.generateContent({
        model: "gemini-4-hydrogen",
        contents: ddg.text
          ? `Summarize key facts for "${cleanQuery}" using this context:\n${ddg.text}`
          : `Provide a clear, accurate summary with key facts for: ${cleanQuery}`,
      });
      res.json({
        answer: (fallback.text ?? "").trim(),
        sources: ddg.sources,
      });
    } catch (fallbackErr: unknown) {
      res.status(502).json({ error: formatGeminiError(fallbackErr) });
    }
  }
});

app.post("/api/memory/extract", async (req, res) => {
  const { userText, assistantText, existingMemories } = req.body as {
    userText?: string;
    assistantText?: string;
    existingMemories?: Array<{ category: string; content: string }>;
  };

  if (!userText || !process.env.GEMINI_API_KEY) {
    res.json({ memories: [] });
    return;
  }

  try {
    const existingList = (existingMemories ?? [])
      .slice(0, 30)
      .map((m) => `[${m.category}] ${m.content}`)
      .join("\n");

    const result = await ai.models.generateContent({
      model: "gemini-4-hydrogen",
      contents: `Analyze this latest conversation turn and extract durable facts about the user's likes, dislikes, boundaries (what the assistant should NOT do), habits/behaviors, preferences, or business/personal context. Only extract genuinely clear, useful personal signals; return an empty array if none exist.

Existing memories (avoid exact duplicates, or return matching phrasing if reinforced):
${existingList || "(none yet)"}

User said: ${userText}
Assistant replied: ${assistantText || ""}`,
      config: {
        thinkingConfig: { thinkingLevel: ThinkingLevel.LOW },
        responseMimeType: "application/json",
        responseSchema: {
          type: Type.ARRAY,
          items: {
            type: Type.OBJECT,
            properties: {
              category: {
                type: Type.STRING,
                description: "One of: LIKE, DISLIKE, BEHAVIOR, PREFERENCE, FACT",
              },
              content: {
                type: Type.STRING,
                description: "Concise statement of the learned trait, preference, boundary, or behavior",
              },
            },
          },
        },
      },
    });

    const parsed = JSON.parse((result.text ?? "[]").trim()) as Array<{
      category?: string;
      content?: string;
    }>;
    const validCategories = new Set(["LIKE", "DISLIKE", "BEHAVIOR", "PREFERENCE", "FACT"]);
    const cleaned = Array.isArray(parsed)
      ? parsed
          .filter((item) => item?.content && item.content.trim().length >= 3)
          .map((item) => ({
            category: validCategories.has(String(item.category).toUpperCase())
              ? String(item.category).toUpperCase()
              : "PREFERENCE",
            content: String(item.content).trim(),
          }))
      : [];

    res.json({ memories: cleaned });
  } catch {
    res.json({ memories: [] });
  }
});

interface AndroidSourceFile {
  path: string;
  size: number;
  content: string;
}

interface AndroidDiskEntry {
  path: string;
  fullPath: string;
  size: number;
  isBinary: boolean;
}

const BINARY_ANDROID_EXTS = new Set([
  ".jar",
  ".png",
  ".webp",
  ".jpg",
  ".jpeg",
  ".ico",
  ".so",
  ".a",
  ".ttf",
  ".otf",
]);

function collectAndroidDiskEntries(dir: string, baseDir: string): AndroidDiskEntry[] {
  if (!fs.existsSync(dir)) return [];
  const entries = fs.readdirSync(dir, { withFileTypes: true });
  const results: AndroidDiskEntry[] = [];

  for (const entry of entries) {
    const fullPath = path.join(dir, entry.name);
    const relPath = path.relative(baseDir, fullPath).replace(/\\/g, "/");
    if (entry.isDirectory()) {
      results.push(...collectAndroidDiskEntries(fullPath, baseDir));
    } else if (entry.isFile()) {
      const stat = fs.statSync(fullPath);
      const ext = path.extname(entry.name).toLowerCase();
      results.push({
        path: relPath,
        fullPath,
        size: stat.size,
        isBinary: BINARY_ANDROID_EXTS.has(ext),
      });
    }
  }
  return results.sort((a, b) => a.path.localeCompare(b.path));
}

function collectAndroidFiles(dir: string, baseDir: string): AndroidSourceFile[] {
  return collectAndroidDiskEntries(dir, baseDir).map((entry) => ({
    path: entry.path,
    size: entry.size,
    content: entry.isBinary
      ? `[Binary asset (${(entry.size / 1024).toFixed(1)} KB) — included raw in downloadable ZIP archive]`
      : fs.readFileSync(entry.fullPath, "utf8"),
  }));
}

app.get("/api/android-project/files", (_req, res) => {
  const androidRoot = path.resolve(__dirname, "android-app");
  const files = collectAndroidFiles(androidRoot, androidRoot);
  res.json({
    root: "agent-bee-android",
    count: files.length,
    files,
  });
});

app.get("/api/android-project/zip", async (_req, res) => {
  try {
    const androidRoot = path.resolve(__dirname, "android-app");
    const entries = collectAndroidDiskEntries(androidRoot, androidRoot);
    const zip = new JSZip();
    const folder = zip.folder("agent-bee-android");
    if (!folder) {
      res.status(500).json({ error: "Could not initialize ZIP archive" });
      return;
    }
    for (const entry of entries) {
      const rawBuffer = fs.readFileSync(entry.fullPath);
      const isExecutable = entry.path === "gradlew";
      folder.file(entry.path, rawBuffer, {
        binary: true,
        unixPermissions: isExecutable ? "755" : "644",
      });
    }
    const buffer = await zip.generateAsync({
      type: "nodebuffer",
      compression: "DEFLATE",
      platform: "UNIX",
    });
    res.setHeader("Content-Type", "application/zip");
    res.setHeader("Content-Disposition", 'attachment; filename="agent-bee-android-studio.zip"');
    res.setHeader("Content-Length", String(buffer.length));
    res.send(buffer);
  } catch (err: unknown) {
    const msg = err instanceof Error ? err.message : "ZIP generation failed";
    res.status(500).json({ error: msg });
  }
});

// Strict allowlisted Hugging Face download proxy supporting Range resume for browser Model & Voice Manager
app.get("/api/models/proxy", async (req, res) => {
  const rawUrl = String(req.query.url || "");
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    res.status(400).json({ error: "Invalid download URL" });
    return;
  }

  if (parsed.protocol !== "https:" || parsed.hostname !== "huggingface.co") {
    res.status(403).json({ error: "Only trusted https://huggingface.co/ repositories are permitted" });
    return;
  }

  const headers: Record<string, string> = {};
  if (typeof req.headers.range === "string") {
    headers["Range"] = req.headers.range;
  }

  const controller = new AbortController();
  req.on("close", () => controller.abort());

  try {
    const upstream = await fetch(parsed.toString(), {
      headers,
      redirect: "follow",
      signal: controller.signal,
    });

    if (!upstream.ok && upstream.status !== 206) {
      res.status(upstream.status).json({ error: `Upstream HTTP ${upstream.status}` });
      return;
    }

    res.status(upstream.status);
    for (const h of ["content-length", "content-range", "accept-ranges", "content-type"]) {
      const val = upstream.headers.get(h);
      if (val) res.setHeader(h, val);
    }

    if (!upstream.body) {
      res.end();
      return;
    }

    const nodeStream = Readable.fromWeb(upstream.body as unknown as import("stream/web").ReadableStream);
    nodeStream.pipe(res);
  } catch (err: unknown) {
    if (!res.headersSent) {
      const msg = err instanceof Error ? err.message : "Proxy download interrupted";
      res.status(502).json({ error: msg });
    }
  }
});

async function startServer() {
  if (process.env.NODE_ENV !== "production") {
    const { createServer: createViteServer } = await import("vite");
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: "spa",
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, "dist");
    app.use(express.static(distDir));
    app.get("*", (_req, res) => {
      res.sendFile(path.join(distDir, "index.html"));
    });
  }

  const port = Number(process.env.PORT || 3000);
  app.listen(port, "0.0.0.0", () => {
    console.log(`Agent Bee server listening on http://0.0.0.0:${port}`);
  });
}

startServer();
