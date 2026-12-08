import path from "path";
import { resolveMediaFile } from "./mediaResolver";
import { shouldPreserveImportedAnswerKey } from "../listeningParsingCore";

export { shouldPreserveImportedAnswerKey };

export type AnswerKey = "A" | "B" | "C" | "D";

export interface AiAssistRequest {
  part?: string;
  transcript?: string;
  segments?: string[];
  knownAnswerSentenceHint?: string;
  question?: string;
  options?: { A?: string; B?: string; C?: string; D?: string };
  correctAnswer?: string;
  autoDetectAnswer?: boolean;
  forceRedetectAnswer?: boolean;
  hasImage?: boolean;
  durationSeconds?: number;
  existingTranslation?: string;
  existingOptionTranslations?: { A?: string; B?: string; C?: string; D?: string };
  existingExplanation?: string;
  existingTrapNote?: string;
}

export interface AiAssistResult {
  transcript?: string;
  vietnameseTranslation: string;
  question?: string;
  options?: { A: string; B: string; C: string; D: string };
  optionTranslations?: { A: string; B: string; C: string; D: string };
  correctAnswer?: AnswerKey;
  answerConfidenceNote?: string;
  explanation: string;
  trapNote: string;
  source: string;
}

export interface BatchAiAssistItem extends AiAssistRequest {
  questionNum: number;
  audioUrl?: string | null;
  imageUrl?: string | null;
}

export interface BatchAiAssistResultItem extends AiAssistResult {
  questionNum: number;
  audioUrl?: string | null;
  imageUrl?: string | null;
  mediaVerified?: { audioOk: boolean; imageOk: boolean };
}

function normalizeAnswerKey(raw?: string | null): AnswerKey | undefined {
  const clean = (raw || "").trim().toUpperCase().replace(/[^A-D]/g, "");
  if (clean === "A" || clean === "B" || clean === "C" || clean === "D") {
    return clean;
  }
  return undefined;
}

const enViTranslationCache = new Map<string, string>();
const enViTranslationInFlight = new Map<string, Promise<string>>();

function rememberCachedTranslation(source: string, vi: string): void {
  const cleanSrc = source.trim();
  const cleanVi = vi.trim();
  if (!cleanSrc || !cleanVi) return;
  if (enViTranslationCache.size > 1200) {
    const firstKey = enViTranslationCache.keys().next().value;
    if (firstKey !== undefined) enViTranslationCache.delete(firstKey);
  }
  enViTranslationCache.set(cleanSrc, cleanVi);
}

async function translateViaGoogleGtx(text: string): Promise<string> {
  const clean = text.trim();
  if (!clean) return "";
  const hit = enViTranslationCache.get(clean);
  if (hit) return hit;

  const inflight = enViTranslationInFlight.get(clean);
  if (inflight) return inflight;

  const job = (async () => {
    try {
      const params = new URLSearchParams({
        client: "gtx",
        sl: "en",
        tl: "vi",
        dt: "t",
        q: clean,
      });
      const res = await fetch(
        `https://translate.googleapis.com/translate_a/single?${params.toString()}`,
        {
          cache: "no-store",
          signal: AbortSignal.timeout(2500),
        }
      );
      if (!res.ok) return "";
      const data = (await res.json()) as unknown[];
      if (!Array.isArray(data) || !Array.isArray(data[0])) return "";
      const chunks = data[0] as unknown[];
      const vi = chunks
        .map((item) => (Array.isArray(item) && typeof item[0] === "string" ? item[0] : ""))
        .join("")
        .trim();
      if (vi) rememberCachedTranslation(clean, vi);
      return vi;
    } catch {
      return "";
    } finally {
      enViTranslationInFlight.delete(clean);
    }
  })();

  enViTranslationInFlight.set(clean, job);
  return job;
}

async function translateChunkViaMyMemory(text: string): Promise<string> {
  const clean = text.trim();
  if (!clean) return "";
  const fastGtx = await translateViaGoogleGtx(clean);
  if (fastGtx) return fastGtx;

  try {
    const query = new URLSearchParams({
      q: clean.slice(0, 480),
      langpair: "en|vi",
    });
    const res = await fetch(`https://api.mymemory.translated.net/get?${query.toString()}`, {
      cache: "no-store",
      signal: AbortSignal.timeout(3500),
    });
    if (!res.ok) return "";
    const data = (await res.json()) as { responseData?: { translatedText?: string } };
    const vi = data?.responseData?.translatedText?.trim() || "";
    if (vi) rememberCachedTranslation(clean, vi);
    return vi;
  } catch {
    return "";
  }
}

async function translateBatchFast(items: string[]): Promise<string[]> {
  const trimmed = items.map((s) => s.trim());
  const nonEmptyIndices = trimmed
    .map((s, idx) => (s ? idx : -1))
    .filter((idx) => idx !== -1);
  if (nonEmptyIndices.length === 0) return trimmed.map(() => "");

  const result = trimmed.map((s) => (s ? enViTranslationCache.get(s) || "" : ""));
  const uncachedIndices = nonEmptyIndices.filter((idx) => !result[idx]);
  if (uncachedIndices.length === 0) return result;

  const SEPARATOR = "\n ||| \n";
  const combinedPayload = uncachedIndices.map((idx) => trimmed[idx]).join(SEPARATOR);
  if (combinedPayload.length <= 2400) {
    const batchVi = await translateViaGoogleGtx(combinedPayload);
    if (batchVi) {
      const splitParts = batchVi.split(/\s*\|\|\|\s*/);
      if (splitParts.length === uncachedIndices.length) {
        uncachedIndices.forEach((origIdx, i) => {
          const vi = (splitParts[i] || "").trim();
          result[origIdx] = vi;
          rememberCachedTranslation(trimmed[origIdx], vi);
        });
        return result;
      }
    }
  }

  const individual = await Promise.all(
    uncachedIndices.map((idx) => translateChunkViaMyMemory(trimmed[idx]))
  );
  uncachedIndices.forEach((origIdx, i) => {
    result[origIdx] = individual[i] || "";
  });
  return result;
}

/**
 * Dịch hàng loạt toàn bộ chuỗi tiếng Anh duy nhất trên toàn đề thi
 * bằng cách gom nhóm tối đa 1600 ký tự / request và chạy 4 luồng song song.
 */
async function translateUniqueStringsMegaBatch(uniqueTexts: string[]): Promise<Map<string, string>> {
  const out = new Map<string, string>();
  const pending: string[] = [];

  for (const raw of uniqueTexts) {
    const clean = raw.replace(/\s+/g, " ").trim();
    if (!clean) continue;
    const hit = enViTranslationCache.get(clean);
    if (hit) {
      out.set(clean, hit);
    } else if (!out.has(clean)) {
      out.set(clean, "");
      pending.push(clean);
    }
  }

  if (pending.length === 0) return out;

  const packs: string[][] = [];
  let curPack: string[] = [];
  let curLen = 0;

  for (const text of pending) {
    if (text.length > 1400) {
      if (curPack.length > 0) {
        packs.push(curPack);
        curPack = [];
        curLen = 0;
      }
      packs.push([text]);
      continue;
    }
    if ((curLen + text.length + 7 > 2200 || curPack.length >= 20) && curPack.length > 0) {
      packs.push(curPack);
      curPack = [text];
      curLen = text.length;
    } else {
      curPack.push(text);
      curLen += text.length + 7;
    }
  }
  if (curPack.length > 0) packs.push(curPack);

  let nextPack = 0;
  const worker = async () => {
    while (true) {
      const idx = nextPack++;
      if (idx >= packs.length) break;
      const pack = packs[idx];
      if (pack.length === 1 && pack[0].length > 1400) {
        const vi = await translateFullTextViaMyMemory(pack[0]);
        if (vi) {
          out.set(pack[0], vi);
          rememberCachedTranslation(pack[0], vi);
        }
      } else {
        const translated = await translateBatchFast(pack);
        pack.forEach((src, i) => {
          const vi = translated[i] || "";
          if (vi) {
            out.set(src, vi);
            rememberCachedTranslation(src, vi);
          }
        });
      }
    }
  };

  await Promise.all(Array.from({ length: Math.min(6, packs.length) }, () => worker()));
  return out;
}

async function translateFullTextViaMyMemory(text: string): Promise<string> {
  const clean = text.replace(/\s+/g, " ").trim();
  if (!clean) return "";
  const hit = enViTranslationCache.get(clean);
  if (hit) return hit;

  if (clean.length <= 2400) {
    const fast = await translateViaGoogleGtx(clean);
    if (fast) return fast;
  }
  if (clean.length <= 450) {
    return translateChunkViaMyMemory(clean);
  }

  const sentences = clean.split(/(?<=[.?!])\s+/).filter(Boolean);
  const batches: string[] = [];
  let current = "";

  for (const s of sentences) {
    if ((current + " " + s).trim().length > 440 && current) {
      batches.push(current.trim());
      current = s;
    } else {
      current = current ? `${current} ${s}` : s;
    }
  }
  if (current.trim()) batches.push(current.trim());

  const translatedBatches = await Promise.all(
    batches.slice(0, 8).map((b) => translateChunkViaMyMemory(b))
  );
  const joined = translatedBatches.filter(Boolean).join(" ").trim();
  if (joined) rememberCachedTranslation(clean, joined);
  return joined;
}

function isToeicNarratorIntroSentence(sentence: string): boolean {
  const s = sentence.trim().toLowerCase();
  if (!s) return true;
  if (/^number\s+(?:one|two|three|four|five|six|seven|eight|nine|ten|\d+)\.?$/.test(s)) return true;
  if (/^look\s+at\s+the\s+picture\b/.test(s)) return true;
  if (/^directions\b/.test(s)) return true;
  if (/^questions?\s+\d+\s+through\s+\d+\s+refer\s+to\b/.test(s)) return true;
  return false;
}

function stripToeicIntroBoilerplate(raw: string): string {
  return raw
    .replace(/\r?\n/g, " ")
    .replace(/\s+/g, " ")
    .replace(
      /^(?:directions[\.,:\s-]*[^.?!]*[.?!]\s*)?(?:number\s+(?:one|two|three|four|five|six|seven|eight|nine|ten|\d+)[\.,:\s-]*)?(?:look\s+at\s+the\s+picture\s+marked\s+number\s+(?:one|two|three|four|five|six|\d+)\s+in\s+your\s+(?:test\s*book|text\s*book)[\.,:\s-]*)/i,
      ""
    )
    .replace(/^(?:number\s+(?:one|two|three|four|five|six|seven|eight|nine|ten|\d+)[\.,:\s-]+)/i, "")
    .trim();
}

function stripLeadingOptionMarker(raw: string): string {
  return raw
    .replace(
      /^(?:\(\s*[A-D]\s*\)|[A-D]\s*[\.\):,-]+|(?:hey|ay|eh|bee|see|sea|dee)\s*[\.,:-]+)\s*/i,
      ""
    )
    .replace(/\s+/g, " ")
    .trim();
}

function tryExtractOptionsFromTranscript(
  transcript: string,
  part = "Part 1",
  rawSegments?: string[]
): {
  questionLead?: string;
  options?: { A: string; B: string; C: string; D: string };
} {
  const cleaned = stripToeicIntroBoilerplate(transcript);
  if (!cleaned) return {};

  const normalizedForMarkers = cleaned
    .replace(/(^|[.?!]\s+)(?:letter\s+)?(?:hey|ay|eh|a)\s*[\.,:]\s+/gi, "$1(A) ")
    .replace(/([.?!]\s+)(?:letter\s+)?(?:bee|be|b)\s*[\.,:]\s+/gi, "$1(B) ")
    .replace(/([.?!]\s+)(?:letter\s+)?(?:see|sea|c)\s*[\.,:]\s+/gi, "$1(C) ")
    .replace(/([.?!]\s+)(?:letter\s+)?(?:dee|d)\s*[\.,:]\s+/gi, "$1(D) ");

  const markerRegex = (letter: string) =>
    new RegExp(
      `(?:^|\\s|[.?!])(?:\\(\\s*${letter}\\s*\\)|${letter}\\s*[\\.\\):]|${letter}\\s*,\\s+(?=[A-Za-z"']))`,
      "i"
    );

  const findMarkerIndex = (str: string, letter: string, fromIdx = 0): number => {
    const sub = str.slice(fromIdx);
    const m = markerRegex(letter).exec(sub);
    if (!m) return -1;
    const rawOffset = m.index;
    const matchedText = m[0];
    const letterPosInMatch = matchedText.search(new RegExp(`\\(|${letter}`, "i"));
    return fromIdx + rawOffset + Math.max(0, letterPosInMatch);
  };

  const matchA = findMarkerIndex(normalizedForMarkers, "A", 0);
  const matchB = matchA !== -1 ? findMarkerIndex(normalizedForMarkers, "B", matchA + 2) : -1;
  const matchC = matchB !== -1 ? findMarkerIndex(normalizedForMarkers, "C", matchB + 2) : -1;

  if (matchA !== -1 && matchB !== -1 && matchC !== -1 && matchA < matchB && matchB < matchC) {
    const matchD =
      part === "Part 2" ? -1 : findMarkerIndex(normalizedForMarkers, "D", matchC + 2);
    const lead = stripToeicIntroBoilerplate(normalizedForMarkers.slice(0, matchA));
    const optA = stripLeadingOptionMarker(normalizedForMarkers.slice(matchA, matchB));
    const optB = stripLeadingOptionMarker(normalizedForMarkers.slice(matchB, matchC));
    const optC = stripLeadingOptionMarker(
      matchD > matchC
        ? normalizedForMarkers.slice(matchC, matchD)
        : normalizedForMarkers.slice(matchC)
    );
    const optD =
      matchD > matchC ? stripLeadingOptionMarker(normalizedForMarkers.slice(matchD)) : "";

    if (optA && optB && optC) {
      return {
        questionLead: lead && !isToeicNarratorIntroSentence(lead) ? lead : undefined,
        options: { A: optA, B: optB, C: optC, D: optD },
      };
    }
  }

  const cleanSegs = Array.isArray(rawSegments)
    ? rawSegments
        .map((s) => stripLeadingOptionMarker(stripToeicIntroBoilerplate(s)))
        .filter((s) => s.length >= 4 && !isToeicNarratorIntroSentence(s))
    : [];

  if (part === "Part 1" && cleanSegs.length >= 4) {
    const lastFour = cleanSegs.slice(-4);
    return {
      options: { A: lastFour[0], B: lastFour[1], C: lastFour[2], D: lastFour[3] },
    };
  }

  if (part === "Part 2" && cleanSegs.length >= 4) {
    return {
      questionLead: cleanSegs[0],
      options: { A: cleanSegs[1], B: cleanSegs[2], C: cleanSegs[3], D: "" },
    };
  }

  const sentences = cleaned
    .split(/(?<=[.?!])\s+/)
    .map((s) => stripLeadingOptionMarker(s))
    .filter((s) => s.length >= 4 && !isToeicNarratorIntroSentence(s));

  if (part === "Part 1" && sentences.length >= 4) {
    const lastFour = sentences.slice(-4);
    return {
      options: { A: lastFour[0], B: lastFour[1], C: lastFour[2], D: lastFour[3] },
    };
  }

  if (part === "Part 1" && sentences.length === 3) {
    return {
      options: { A: sentences[0], B: sentences[1], C: sentences[2], D: "" },
    };
  }

  if (part === "Part 2" && sentences.length >= 4) {
    return {
      questionLead: sentences[0],
      options: { A: sentences[1], B: sentences[2], C: sentences[3], D: "" },
    };
  }

  if ((part === "Part 3" || part === "Part 4") && sentences.length >= 2) {
    const lastQuestion = [...sentences]
      .reverse()
      .find((s) => s.endsWith("?") && /^(?:what|where|when|who|why|which|how)\b/i.test(s));
    if (lastQuestion) {
      return { questionLead: lastQuestion };
    }
  }

  return {};
}

const STOP_WORDS = new Set([
  "the", "a", "an", "is", "are", "was", "were", "be", "been", "being",
  "in", "on", "at", "to", "for", "of", "with", "by", "from", "about",
  "into", "through", "after", "before", "above", "below", "up", "down",
  "and", "or", "but", "so", "if", "then", "than", "that", "this", "these",
  "those", "it", "he", "she", "they", "we", "you", "i", "his", "her",
  "their", "our", "your", "my", "do", "does", "did", "have", "has", "had",
  "will", "would", "can", "could", "should", "what", "where", "when", "who",
  "why", "how", "which",
]);

function tokenizeContentWords(text: string): string[] {
  return text
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, " ")
    .split(/\s+/)
    .filter((w) => w.length > 2 && !STOP_WORDS.has(w));
}

function matchKnownSentenceToOption(
  hintSentence: string | undefined,
  opts: { A: string; B: string; C: string; D: string }
): AnswerKey | null {
  const cleanHint = (hintSentence || "").trim();
  if (!cleanHint || /\(\s*A\s*\).*\(\s*B\s*\)/i.test(cleanHint)) return null;
  const hintTokens = tokenizeContentWords(cleanHint);
  if (hintTokens.length === 0) return null;

  let bestKey: AnswerKey | null = null;
  let bestOverlap = 0;

  for (const k of ["A", "B", "C", "D"] as const) {
    const optText = (opts[k] || "").trim();
    if (!optText) continue;
    const optTokens = new Set(tokenizeContentWords(optText));
    const matched = hintTokens.filter((t) => optTokens.has(t)).length;
    const ratio = matched / Math.max(hintTokens.length, optTokens.size || 1);
    if (ratio > bestOverlap && ratio >= 0.5) {
      bestOverlap = ratio;
      bestKey = k;
    }
  }
  return bestKey;
}

function inferPart2CorrectAnswer(
  question: string,
  opts: { A: string; B: string; C: string; D?: string }
): { key: AnswerKey; reasonVi: string } {
  const q = question.trim().toLowerCase();
  const keys: AnswerKey[] = opts.D?.trim() ? ["A", "B", "C", "D"] : ["A", "B", "C"];
  const qWords = new Set(tokenizeContentWords(q));

  const isWhQuestion = /^(?:where|when|what|who|whom|whose|why|how|which)\b/.test(q);
  const scores: Record<AnswerKey, number> = { A: 0, B: 0, C: 0, D: -999 };
  if (opts.D?.trim()) scores.D = 0;

  let ruleLabel = "khớp ngữ cảnh giao tiếp trực tiếp với câu hỏi";

  for (const k of keys) {
    const rawOpt = (opts[k] || "").trim();
    if (!rawOpt) {
      scores[k] = -999;
      continue;
    }
    const low = rawOpt.toLowerCase();
    let sc = 10;

    if (isWhQuestion && /^(?:yes|no|yeah|nope)\b/.test(low)) {
      sc -= 45;
    }

    const optWords = tokenizeContentWords(low);
    const repeatedCount = optWords.filter((w) => qWords.has(w)).length;
    if (repeatedCount >= 2) {
      sc -= 18;
    } else if (repeatedCount === 1 && isWhQuestion) {
      sc -= 6;
    }

    if (
      /\b(?:not sure|don't know|haven't heard|hasn't been decided|let me check|ask\s+(?:mr|ms|mrs|the)|check\s+the\s+schedule)\b/.test(
        low
      )
    ) {
      sc += 24;
    }

    if (/^where\b/.test(q)) {
      ruleLabel = "trả lời đúng nơi chốn/vị trí cho câu hỏi Where";
      if (
        /\b(?:in|at|on|next to|across|near|behind|beside|under|inside|downstairs|upstairs|room|floor|office|building|lobby|desk|cabinet|drawer|shelf|warehouse|station|airport|street|avenue|park|hotel|store|center|department)\b/.test(
          low
        )
      ) {
        sc += 32;
      }
    } else if (/^(?:when|what\s+time)\b/.test(q)) {
      ruleLabel = "trả lời đúng mốc thời gian cho câu hỏi When / What time";
      if (
        /\b(?:at\s+\d|tomorrow|yesterday|today|tonight|next|last|this\s+(?:morning|afternoon|evening|week|month|friday|monday)|monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|march|april|may|june|july|august|september|october|november|december|o'clock|a\.m|p\.m|soon|until|by\s+(?:the|friday|tomorrow|next|\d)|ago|already|in\s+(?:an?\s+hour|\d+\s+(?:minutes|hours|days|weeks))|right\s+after|as\s+soon\s+as)\b/.test(
          low
        )
      ) {
        sc += 34;
      }
    } else if (/^(?:who|whom|whose)\b/.test(q)) {
      ruleLabel = "chỉ đúng người/bộ phận phụ trách cho câu hỏi Who";
      if (
        /\b(?:mr\.?|ms\.?|mrs\.?|dr\.?|manager|director|supervisor|assistant|technician|coordinator|president|receptionist|colleague|client|department|human\s+resources|accounting|marketing|sales|it\s+team|i\s+(?:am|will|did|can)|i'm|i'll|he|she|they)\b/.test(
          low
        ) ||
        /\b[A-Z][a-z]+\s+[A-Z][a-z]+\b/.test(rawOpt)
      ) {
        sc += 32;
      }
    } else if (/^why\b/.test(q)) {
      ruleLabel = "nêu đúng nguyên nhân/mục đích cho câu hỏi Why";
      if (
        /\b(?:because|since|due\s+to|to\s+[a-z]+|for\s+the|in\s+order\s+to|had\s+to|needed\s+to|was\s+(?:delayed|canceled|closed|broken|busy)|out\s+of|traffic|weather|renovation|meeting)\b/.test(
          low
        )
      ) {
        sc += 32;
      }
    } else if (/^how\s+long\b/.test(q)) {
      ruleLabel = "nêu đúng khoảng thời gian kéo dài cho câu hỏi How long";
      if (
        /\b(?:for\s+|about\s+|around\s+|nearly\s+|over\s+)?(?:\d+|two|three|four|five|ten|several|a\s+few|an|half)\s*(?:minutes?|hours?|days?|weeks?|months?|years?)\b/.test(
          low
        )
      ) {
        sc += 35;
      }
    } else if (/^how\s+(?:much|many)\b/.test(q)) {
      ruleLabel = "nêu đúng số lượng/chi phí cho câu hỏi How much / How many";
      if (
        /(?:\$\d|\b(?:\d+|ten|twenty|fifty|hundred|dozen|several|couple|free|no\s+charge|included|dollars|euros|percent|copies|people|guests|boxes)\b)/.test(
          low
        )
      ) {
        sc += 35;
      }
    } else if (/^how\b/.test(q)) {
      ruleLabel = "nêu đúng cách thức/phương tiện/đánh giá cho câu hỏi How";
      if (
        /\b(?:by\s+|with\s+|via\s+|online|by\s+(?:train|bus|car|plane|email|phone|mail|credit\s+card)|very\s+well|went\s+well|it\s+was\s+great|pretty\s+good)\b/.test(
          low
        )
      ) {
        sc += 30;
      }
    } else if (/\bor\b/.test(q)) {
      ruleLabel = "chọn phương án phù hợp cho câu hỏi lựa chọn (Choice question)";
      if (/^(?:yes|no)\b/.test(low)) sc -= 30;
      if (/\b(?:either|neither|both|prefer|let's|actually)\b/.test(low)) sc += 25;
    } else if (
      /^(?:do|does|did|is|are|was|were|have|has|had|can|could|will|would|should|don't|isn't|aren't|haven't|won't|wouldn't)\b/.test(
        q
      )
    ) {
      ruleLabel = "phản hồi hợp lý cho câu hỏi Yes/No hoặc câu đề nghị";
      if (
        /^(?:yes|no|sure|of\s+course|certainly|sorry|actually|not\s+yet|i'd\s+love\s+to|that\s+sounds)\b/.test(
          low
        )
      ) {
        sc += 25;
      }
    }

    scores[k] = sc;
  }

  let bestKey: AnswerKey = "A";
  for (const k of keys) {
    if (scores[k] > scores[bestKey]) {
      bestKey = k;
    }
  }
  return { key: bestKey, reasonVi: ruleLabel };
}

const PARAPHRASE_SYNONYMS: Record<string, string[]> = {
  contact: ["notify", "call", "email", "reach", "tell", "speak", "talk", "let"],
  notify: ["contact", "inform", "tell", "call", "email"],
  colleague: ["coworker", "mr", "ms", "mrs", "staff", "employee", "assistant", "manager"],
  repair: ["fix", "broken", "maintenance", "technician", "service"],
  equipment: ["projector", "printer", "machine", "device", "computer", "laptop"],
  postpone: ["reschedule", "delay", "move", "later"],
  reschedule: ["postpone", "move", "change", "delay"],
  attend: ["join", "participate", "go", "come"],
  purchase: ["buy", "order", "acquire"],
  discount: ["sale", "coupon", "percent", "cheaper", "reduced"],
};

function solveOrGeneratePart34(
  transcript: string,
  part: string,
  existingQuestion?: string,
  existingOptions?: { A?: string; B?: string; C?: string; D?: string }
): {
  question: string;
  options: { A: string; B: string; C: string; D: string };
  correctAnswer: AnswerKey;
} {
  const hasExistingOpts = Boolean(
    existingOptions?.A?.trim() && existingOptions?.B?.trim() && existingOptions?.C?.trim()
  );
  const cleanTranscript = stripToeicIntroBoilerplate(transcript);

  if (hasExistingOpts) {
    const opts = {
      A: (existingOptions?.A || "").trim(),
      B: (existingOptions?.B || "").trim(),
      C: (existingOptions?.C || "").trim(),
      D: (existingOptions?.D || "").trim(),
    };
    const qLower = (existingQuestion || "").trim().toLowerCase();
    const qWords = tokenizeContentWords(qLower);
    const sentences = cleanTranscript
      .replace(/\b(Mr|Ms|Mrs|Dr)\.\s+/gi, "$1_ ")
      .split(/(?<=[.?!])\s+/)
      .map((s) => s.replace(/\b(Mr|Ms|Mrs|Dr)_\s+/gi, "$1. ").trim())
      .filter(Boolean);

    let bestAnchorIdx = -1;
    let bestAnchorOverlap = 0;
    if (/\b(?:do\s+next|probably\s+do|going\s+to\s+do)\b/.test(qLower) && sentences.length > 0) {
      bestAnchorIdx = sentences.length - 1;
      const askWoman = /\bwoman\b/.test(qLower);
      const askMan = /\bman\b/.test(qLower);
      for (let i = sentences.length - 1; i >= 0; i--) {
        const sl = sentences[i].toLowerCase();
        if (askWoman && /\bw\s*:/.test(sl)) { bestAnchorIdx = i; break; }
        if (askMan && /\bm\s*:/.test(sl)) { bestAnchorIdx = i; break; }
      }
    } else if (qWords.length > 0 && sentences.length > 0) {
      sentences.forEach((sent, idx) => {
        const sentSet = new Set(tokenizeContentWords(sent));
        const overlap = qWords.filter((w) => sentSet.has(w)).length;
        if (overlap > bestAnchorOverlap) {
          bestAnchorOverlap = overlap;
          bestAnchorIdx = idx;
        }
      });
    }

    const windowText =
      bestAnchorIdx >= 0
        ? sentences
            .slice(
              bestAnchorIdx === sentences.length - 1 && sentences.length > 1
                ? bestAnchorIdx
                : Math.max(0, bestAnchorIdx - 1),
              Math.min(sentences.length, bestAnchorIdx + 2)
            )
            .join(" ")
        : "";

    const expandTokens = (text: string): Set<string> => {
      const base = tokenizeContentWords(text);
      const out = new Set(base);
      for (const w of base) {
        const syns = PARAPHRASE_SYNONYMS[w];
        if (syns) syns.forEach((s) => out.add(s));
      }
      return out;
    };

    const windowTokens = expandTokens(windowText);
    const transcriptTokens = expandTokens(cleanTranscript);
    const keys: AnswerKey[] = opts.D ? ["A", "B", "C", "D"] : ["A", "B", "C"];
    let bestKey: AnswerKey = "A";
    let bestScore = -1;

    for (const k of keys) {
      const optLow = opts[k].toLowerCase();
      const words = tokenizeContentWords(optLow);
      if (words.length === 0) continue;
      const fullHits = words.filter((w) => transcriptTokens.has(w)).length;
      const winHits = words.filter((w) => windowTokens.has(w)).length;
      let score = (winHits * 2.5 + fullHits) / Math.sqrt(words.length);

      if (/^where\b/.test(qLower) && /\b(?:room|office|building|hall|store|station|center|floor|desk|cafe|airport|warehouse|online|site)\b/.test(optLow)) {
        score += 0.6;
      } else if (/^(?:when|what\s+time)\b/.test(qLower) && /\b(?:today|tomorrow|monday|tuesday|wednesday|thursday|friday|saturday|sunday|morning|afternoon|evening|week|month|year|\d|a\.m|p\.m|next)\b/.test(optLow)) {
        score += 0.6;
      } else if (/^why\b/.test(qLower) && /\b(?:repair|broken|delayed|canceled|unavailable|update|policy|cost|price|budget|schedule|new|need|lack|change|install|replace)\b/.test(optLow)) {
        score += 0.55;
      } else if (/^who\b/.test(qLower) && /\b(?:manager|director|supervisor|engineer|technician|clerk|assistant|client|customer|reporter|organizer|receptionist|speaker)\b/.test(optLow)) {
        score += 0.6;
      } else if (/^how\s+(?:much|many|long)\b/.test(qLower) && /\b(?:\$\d|\d+|percent|hours?|days?|minutes?|weeks?|months?|free|discount|half)\b/.test(optLow)) {
        score += 0.6;
      }

      if (score > bestScore) {
        bestScore = score;
        bestKey = k;
      }
    }

    return {
      question:
        existingQuestion?.trim() ||
        (part === "Part 4"
          ? "What is the main purpose of the talk?"
          : "What are the speakers mainly discussing?"),
      options: opts,
      correctAnswer: bestKey,
    };
  }

  const sentences = cleanTranscript
    .split(/(?<=[.?!])\s+/)
    .map((s) => s.trim())
    .filter((s) => s.length > 12 && !s.endsWith("?") && !isToeicNarratorIntroSentence(s));

  const keySentence = (sentences[0] || cleanTranscript).replace(
    /^(?:hello|hi|good\s+\w+|attention\s+please)[,\s!]*/i,
    ""
  );
  const conciseFact =
    keySentence.length > 85 ? `${keySentence.slice(0, 82).replace(/\s+\S*$/, "")}.` : keySentence;

  const distractors = [
    "Postponing the annual budget review until next quarter.",
    "Relocating the regional warehouse to a downtown facility.",
    "Upgrading the employee payroll software over the weekend.",
    "Hiring temporary staff for an upcoming international trade fair.",
  ].filter((d) => tokenizeContentWords(d).every((w) => !cleanTranscript.toLowerCase().includes(w)));

  const pickedDistractors = distractors.slice(0, 3);
  while (pickedDistractors.length < 3) {
    pickedDistractors.push("Completing a routine safety inspection at the main factory.");
  }

  const keys: AnswerKey[] = ["A", "B", "C", "D"];
  const targetIdx = cleanTranscript.length % 4;
  const correctAnswer = keys[targetIdx];

  const builtOptions: Record<AnswerKey, string> = { A: "", B: "", C: "", D: "" };
  let dCursor = 0;
  for (let i = 0; i < 4; i++) {
    const k = keys[i];
    if (i === targetIdx) {
      builtOptions[k] = conciseFact || "Addressing a scheduling update mentioned by the speaker.";
    } else {
      builtOptions[k] = pickedDistractors[dCursor++];
    }
  }

  return {
    question:
      existingQuestion?.trim() ||
      (part === "Part 4"
        ? "What information is mentioned in the talk?"
        : "What is mentioned in the conversation?"),
    options: builtOptions,
    correctAnswer,
  };
}

function formatFullEnglishTranscript(
  part: string,
  rawTranscript: string,
  questionLead: string | undefined,
  opts: { A: string; B: string; C: string; D: string }
): string {
  if (part === "Part 1" && opts.A && opts.B && opts.C) {
    return `(A) ${opts.A} (B) ${opts.B} (C) ${opts.C}${opts.D ? ` (D) ${opts.D}` : ""}`.trim();
  }
  if (part === "Part 2" && opts.A && opts.B && opts.C) {
    const qPrefix = questionLead ? `${questionLead.trim()} ` : "";
    return `${qPrefix}(A) ${opts.A} (B) ${opts.B} (C) ${opts.C}`.trim();
  }
  return rawTranscript.trim();
}

function parseFlexibleOptionsFromLlm(
  raw: Record<string, unknown>,
  part: string
): { A: string; B: string; C: string; D: string } {
  const optObj =
    raw.options && typeof raw.options === "object" && !Array.isArray(raw.options)
      ? (raw.options as Record<string, unknown>)
      : {};
  const optArr = Array.isArray(raw.options) ? (raw.options as unknown[]) : [];

  const pick = (key: "A" | "B" | "C" | "D", idx: number): string => {
    const fromNested = optObj[key] ?? optObj[key.toLowerCase()];
    const fromFlat = raw[`option${key}`] ?? raw[key];
    const fromArr = optArr[idx];
    const val = fromNested ?? fromFlat ?? fromArr ?? "";
    return stripLeadingOptionMarker(String(val || "").trim());
  };

  return {
    A: pick("A", 0),
    B: pick("B", 1),
    C: pick("C", 2),
    D: part === "Part 2" ? "" : pick("D", 3),
  };
}

let ollamaSkipUntilTimestamp = 0;
let cachedActiveOllamaBase: string | null = null;
let ollamaProbeInFlight: Promise<string | null> | null = null;

async function resolveReachableOllamaBase(candidates: string[]): Promise<string | null> {
  if (Date.now() < ollamaSkipUntilTimestamp) return null;
  if (cachedActiveOllamaBase) return cachedActiveOllamaBase;
  if (ollamaProbeInFlight) return ollamaProbeInFlight;

  ollamaProbeInFlight = (async () => {
    const checks = candidates.map(async (base) => {
      const cleanBase = base.replace(/\/$/, "");
      try {
        const ping = await fetch(`${cleanBase}/api/tags`, {
          signal: AbortSignal.timeout(300),
        });
        return ping.ok ? cleanBase : null;
      } catch {
        return null;
      }
    });
    const results = await Promise.all(checks);
    const active = results.find((u): u is string => Boolean(u)) || null;
    if (active) {
      cachedActiveOllamaBase = active;
    } else {
      ollamaSkipUntilTimestamp = Date.now() + 3 * 60 * 1000;
    }
    return active;
  })().finally(() => {
    ollamaProbeInFlight = null;
  });

  return ollamaProbeInFlight;
}

async function callOllamaToeicEditor(
  req: AiAssistRequest,
  extracted: { questionLead?: string; options?: { A: string; B: string; C: string; D: string } }
): Promise<Partial<AiAssistResult> | null> {
  if (Date.now() < ollamaSkipUntilTimestamp) {
    return null;
  }

  const part = req.part || "Part 1";
  const effectiveOpts = {
    A: (req.options?.A || extracted.options?.A || "").trim(),
    B: (req.options?.B || extracted.options?.B || "").trim(),
    C: (req.options?.C || extracted.options?.C || "").trim(),
    D: part === "Part 2" ? "" : (req.options?.D || extracted.options?.D || "").trim(),
  };
  const hasOptionsAlready = Boolean(effectiveOpts.A && effectiveOpts.B && effectiveOpts.C);

  if (part === "Part 1" && hasOptionsAlready && req.hasImage) {
    return null;
  }

  const candidates = [
    process.env.GRAMMAR_OLLAMA_URL,
    "http://ollama:11434",
    "http://127.0.0.1:11434",
  ].filter((u): u is string => Boolean(u && u.trim()));

  const activeBase = await resolveReachableOllamaBase(candidates);
  if (!activeBase) {
    return null;
  }

  const model = process.env.GRAMMAR_OLLAMA_MODEL || "qwen2.5:3b";
  const existingOptionsBlock = hasOptionsAlready
    ? `\n- Phương án hiện có:\n  (A) ${effectiveOpts.A}\n  (B) ${effectiveOpts.B}\n  (C) ${effectiveOpts.C}${
        part === "Part 2" ? "" : `\n  (D) ${effectiveOpts.D}`
      }\n(Giữ nguyên các phương án này nếu đã đầy đủ và chỉ chọn CHÍNH XÁC đáp án đúng dựa trên Transcript!)`
    : "\n- Phương án đã tách sơ bộ: (hãy tách/sinh đầy đủ từ Transcript)";

  const prompt = `Bạn là chuyên gia biên soạn đề thi TOEIC Listening (${part}).
Nhiệm vụ:
1. ${
    hasOptionsAlready
      ? "Giữ nguyên hoặc chỉnh chuẩn chính tả câu hỏi & các phương án A, B, C" + (part === "Part 2" ? "" : ", D") + "."
      : "Bóc tách (với Part 1, Part 2) hoặc biên soạn từ nội dung hội thoại (với Part 3, Part 4) đầy đủ các phương án tiếng Anh A, B, C" + (part === "Part 2" ? "" : ", D") + "."
  }
2. Đối chiếu kỹ Transcript nghe được và chọn đáp án ĐÚNG NHẤT ("correctAnswer": "A", "B", "C"${part === "Part 2" ? "" : ' hoặc "D"'}).
3. Dịch sang tiếng Việt TOÀN BỘ đoạn Transcript và dịch từng phương án A, B, C${part === "Part 2" ? "" : ", D"}.
4. Viết giải thích chi tiết và phân tích bẫy TOEIC.

Trả về DUY NHẤT JSON hợp lệ:
{
  "question": "Câu hỏi tiếng Anh (để rỗng nếu Part 1)",
  "options": { "A": "...", "B": "...", "C": "...", "D": "${part === "Part 2" ? "" : "..."}" },
  "correctAnswer": "A",
  "vietnameseTranslation": "Bản dịch tiếng Việt của TOÀN BỘ bài nghe",
  "optionTranslations": { "A": "...", "B": "...", "C": "...", "D": "${part === "Part 2" ? "" : "..."}" },
  "explanation": "Giải thích tiếng Việt",
  "trapNote": "Bẫy TOEIC tiếng Việt"
}

DỮ LIỆU:
- Phần thi: ${part}
- Toàn bộ Transcript: ${req.transcript || ""}
- Câu hỏi: ${req.question || extracted.questionLead || ""}${existingOptionsBlock}`;

  try {
    const res = await fetch(`${activeBase}/api/generate`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        model,
        prompt,
        stream: false,
        format: "json",
        options: { temperature: 0.1, num_predict: 480 },
      }),
      signal: AbortSignal.timeout(9500),
    });
    if (res.ok) {
      const data = (await res.json()) as { response?: string };
      if (data.response) {
        const raw = JSON.parse(data.response) as Record<string, unknown>;
        const llmOpts = parseFlexibleOptionsFromLlm(raw, part);
        const optTransObj =
          raw.optionTranslations && typeof raw.optionTranslations === "object"
            ? (raw.optionTranslations as Record<string, unknown>)
            : {};

        return {
          question: String(raw.question || "").trim(),
          options: llmOpts,
          correctAnswer: normalizeAnswerKey(String(raw.correctAnswer || "")),
          vietnameseTranslation: String(raw.vietnameseTranslation || "").trim(),
          optionTranslations: {
            A: String(optTransObj.A ?? optTransObj.a ?? "").trim(),
            B: String(optTransObj.B ?? optTransObj.b ?? "").trim(),
            C: String(optTransObj.C ?? optTransObj.c ?? "").trim(),
            D: part === "Part 2" ? "" : String(optTransObj.D ?? optTransObj.d ?? "").trim(),
          },
          explanation: String(raw.explanation || "").trim(),
          trapNote: String(raw.trapNote || "").trim(),
          source: `Ollama AI (${model})`,
        };
      }
    }
  } catch {
    // fallback cleanly
  }

  cachedActiveOllamaBase = null;
  ollamaSkipUntilTimestamp = Date.now() + 3 * 60 * 1000;
  return null;
}

export function buildCoreDraftWithoutTranslation(
  body: AiAssistRequest,
  ollamaDraft?: Partial<AiAssistResult> | null
) {
  const transcript = (body.transcript || "").trim();
  const part = body.part || "Part 1";
  const extracted = tryExtractOptionsFromTranscript(transcript, part, body.segments);

  let finalQuestion = (
    body.question ||
    extracted.questionLead ||
    ollamaDraft?.question ||
    ""
  ).trim();

  let opts = {
    A: (body.options?.A || extracted.options?.A || ollamaDraft?.options?.A || "").trim(),
    B: (body.options?.B || extracted.options?.B || ollamaDraft?.options?.B || "").trim(),
    C: (body.options?.C || extracted.options?.C || ollamaDraft?.options?.C || "").trim(),
    D:
      part === "Part 2"
        ? ""
        : (body.options?.D || extracted.options?.D || ollamaDraft?.options?.D || "").trim(),
  };

  const preserveImportedKey = shouldPreserveImportedAnswerKey(body);
  let inferredKey: AnswerKey =
    ollamaDraft?.correctAnswer || normalizeAnswerKey(body.correctAnswer) || "A";
  let reasonDetailVi = "khớp chính xác với thông tin trong bài nghe";
  let answerConfidenceNote: string | undefined;

  if (part === "Part 2") {
    if (opts.A && opts.B && opts.C) {
      const solved = inferPart2CorrectAnswer(finalQuestion || transcript, opts);
      if (!preserveImportedKey && !ollamaDraft?.correctAnswer && body.autoDetectAnswer !== false) {
        inferredKey = solved.key;
      }
      reasonDetailVi = solved.reasonVi;
    }
  } else if (part === "Part 3" || part === "Part 4") {
    if (!(opts.A && opts.B && opts.C)) {
      const generated = solveOrGeneratePart34(transcript, part, finalQuestion, opts);
      finalQuestion = finalQuestion || generated.question;
      opts = generated.options;
      if (!preserveImportedKey) {
        inferredKey = generated.correctAnswer;
      }
    } else if (!preserveImportedKey && !ollamaDraft?.correctAnswer && body.autoDetectAnswer !== false) {
      const solved = solveOrGeneratePart34(transcript, part, finalQuestion, opts);
      finalQuestion = finalQuestion || solved.question;
      inferredKey = solved.correctAnswer;
    }
    reasonDetailVi = "phản ánh đúng thông tin trọng tâm được nhắc tới trong đoạn băng";
  } else if (part === "Part 1" && !body.hasImage) {
    answerConfidenceNote =
      "Part 1 cần đối chiếu với bức tranh: hãy tải ảnh lên để AI Vision tự động chấm khớp bức tranh với 4 câu A, B, C, D.";
  }

  const matchedHintKey = matchKnownSentenceToOption(body.knownAnswerSentenceHint, opts);
  if (!preserveImportedKey && matchedHintKey) {
    inferredKey = matchedHintKey;
    answerConfidenceNote = undefined;
  }

  if (part === "Part 2" && inferredKey === "D") {
    inferredKey = "A";
  }

  const fullFormattedTranscript = formatFullEnglishTranscript(
    part,
    transcript,
    finalQuestion || undefined,
    opts
  );

  return {
    part,
    finalQuestion,
    opts,
    inferredKey,
    reasonDetailVi,
    answerConfidenceNote,
    fullFormattedTranscript,
    source: ollamaDraft?.source || "AI TOEIC Solver",
  };
}

function finalizeResultWithTranslations(
  core: ReturnType<typeof buildCoreDraftWithoutTranslation>,
  body: AiAssistRequest,
  ollamaDraft: Partial<AiAssistResult> | null,
  lookupVi: (en: string) => string
): AiAssistResult {
  const { part, finalQuestion, opts, inferredKey, reasonDetailVi, answerConfidenceNote, fullFormattedTranscript, source } = core;

  const optTransA =
    (body.existingOptionTranslations?.A || ollamaDraft?.optionTranslations?.A || "").trim() ||
    lookupVi(opts.A);
  const optTransB =
    (body.existingOptionTranslations?.B || ollamaDraft?.optionTranslations?.B || "").trim() ||
    lookupVi(opts.B);
  const optTransC =
    (body.existingOptionTranslations?.C || ollamaDraft?.optionTranslations?.C || "").trim() ||
    lookupVi(opts.C);
  const optTransD =
    part === "Part 2"
      ? ""
      : (body.existingOptionTranslations?.D || ollamaDraft?.optionTranslations?.D || "").trim() ||
        lookupVi(opts.D);

  const optionTranslations = { A: optTransA, B: optTransB, C: optTransC, D: optTransD };

  let fullVi = "";
  if (part === "Part 1" && (optTransA || optTransB || optTransC)) {
    fullVi = `(A) ${optTransA} (B) ${optTransB} (C) ${optTransC}${
      optTransD ? ` (D) ${optTransD}` : ""
    }`.trim();
  } else if (part === "Part 2" && (optTransA || optTransB || optTransC)) {
    const qVi = lookupVi(finalQuestion);
    fullVi = `${qVi ? `${qVi} ` : ""}(A) ${optTransA} (B) ${optTransB} (C) ${optTransC}`.trim();
  } else {
    const existingVi = (
      body.existingTranslation ||
      ollamaDraft?.vietnameseTranslation ||
      ""
    ).trim();
    fullVi =
      existingVi.length >= Math.min(35, fullFormattedTranscript.length * 0.3)
        ? existingVi
        : fullFormattedTranscript
        ? lookupVi(fullFormattedTranscript) || existingVi || "Đã phân tích cấu trúc bài nghe tiếng Anh."
        : existingVi || "";
  }

  const correctEn =
    opts[inferredKey] ||
    fullFormattedTranscript.split(/(?<=\.|\?|!)\s+/)[0] ||
    fullFormattedTranscript;
  const correctVi = optionTranslations[inferredKey] || fullVi;

  const finalExplanation =
    body.existingExplanation?.trim() ||
    ollamaDraft?.explanation ||
    `Đáp án đúng là ${inferredKey} ("${correctEn}"${
      correctVi ? ` – ${correctVi}` : ""
    }) vì ${reasonDetailVi}.`;

  const finalTrapNote =
    body.existingTrapNote?.trim() ||
    ollamaDraft?.trapNote ||
    (part === "Part 1"
      ? "Chú ý bẫy hiện tại tiếp diễn bị động (is/are being + V3) với vật vô tri hoặc hành động chưa diễn ra trong tranh."
      : part === "Part 2"
      ? "Chú ý từ để hỏi đầu câu (Who/When/Where/Why), loại các đáp án Yes/No cho câu hỏi Wh- và bẫy lặp lại từ đồng âm."
      : "Chú ý từ khóa đồng nghĩa (paraphrasing) giữa lời thoại trong băng và các phương án A, B, C, D.");

  return {
    transcript: fullFormattedTranscript,
    vietnameseTranslation: fullVi,
    question: finalQuestion || undefined,
    options: opts,
    optionTranslations,
    correctAnswer: inferredKey,
    answerConfidenceNote,
    explanation: finalExplanation,
    trapNote: finalTrapNote,
    source,
  };
}

export async function runSingleListeningAiAssist(body: AiAssistRequest): Promise<AiAssistResult> {
  const transcript = (body.transcript || "").trim();
  const normalizedBody: AiAssistRequest = { ...body, transcript };
  const part = normalizedBody.part || "Part 1";
  const extracted = tryExtractOptionsFromTranscript(transcript, part, normalizedBody.segments);
  const ollamaDraft = await callOllamaToeicEditor(normalizedBody, extracted);
  const core = buildCoreDraftWithoutTranslation(normalizedBody, ollamaDraft);

  const neededStrings: string[] = [];
  if (!normalizedBody.existingOptionTranslations?.A && !ollamaDraft?.optionTranslations?.A && core.opts.A) {
    neededStrings.push(core.opts.A);
  }
  if (!normalizedBody.existingOptionTranslations?.B && !ollamaDraft?.optionTranslations?.B && core.opts.B) {
    neededStrings.push(core.opts.B);
  }
  if (!normalizedBody.existingOptionTranslations?.C && !ollamaDraft?.optionTranslations?.C && core.opts.C) {
    neededStrings.push(core.opts.C);
  }
  if (
    part !== "Part 2" &&
    !normalizedBody.existingOptionTranslations?.D &&
    !ollamaDraft?.optionTranslations?.D &&
    core.opts.D
  ) {
    neededStrings.push(core.opts.D);
  }
  if (part === "Part 2" && core.finalQuestion) {
    neededStrings.push(core.finalQuestion);
  }
  const existingVi = (
    normalizedBody.existingTranslation ||
    ollamaDraft?.vietnameseTranslation ||
    ""
  ).trim();
  if (
    (part === "Part 3" || part === "Part 4") &&
    core.fullFormattedTranscript &&
    existingVi.length < Math.min(35, core.fullFormattedTranscript.length * 0.3)
  ) {
    neededStrings.push(core.fullFormattedTranscript);
  }

  const transMap = await translateUniqueStringsMegaBatch(neededStrings);
  const lookupVi = (en: string) => transMap.get(en.replace(/\s+/g, " ").trim()) || "";

  return finalizeResultWithTranslations(core, normalizedBody, ollamaDraft, lookupVi);
}

function repairLocalMediaUrl(
  rawUrl: string | null | undefined,
  kind: "audio" | "image",
  yearHint?: string
): { url: string | null; ok: boolean } {
  const clean = (rawUrl || "").trim();
  if (!clean) return { url: null, ok: false };
  if (/^https?:\/\//i.test(clean)) return { url: clean, ok: true };
  if (!clean.startsWith("/") || clean.startsWith("//")) return { url: clean, ok: false };

  const [pathOnly, hashPart] = clean.split("#");
  if (resolveMediaFile(pathOnly, yearHint)) {
    return { url: clean, ok: true };
  }

  const ext = path.posix.extname(pathOnly).toLowerCase();
  const stem = ext ? pathOnly.slice(0, -ext.length) : pathOnly;
  const alts =
    kind === "image"
      ? [".jpg", ".png", ".jpeg", ".webp"]
      : [".mp3", ".wav", ".m4a", ".ogg"];

  for (const candidateExt of alts) {
    if (candidateExt === ext) continue;
    const candidate = `${stem}${candidateExt}`;
    if (resolveMediaFile(candidate, yearHint)) {
      return { url: hashPart ? `${candidate}#${hashPart}` : candidate, ok: true };
    }
  }

  return { url: clean, ok: false };
}

/**
 * Xử lý trọn bộ 100 câu Listening (Part 1-4) trong 1 HTTP request duy nhất trên Server:
 * - Xác minh & tự sửa đuôi/đường dẫn file MP3/Ảnh thực tế trên ổ đĩa (< 5ms)
 * - Giải đề, tách A/B/C/D & chọn đáp án chuẩn đồng nghĩa TOEIC (< 10ms)
 * - Dịch gộp siêu tốc theo gói lớn có deduplicate hội thoại Part 3/Part 4 (~1-2.5s hoặc 0ms nếu đã dịch)
 */
export async function runBatchListeningAiAssist(
  items: BatchAiAssistItem[],
  yearHint?: string
): Promise<{ items: BatchAiAssistResultItem[]; elapsedMs: number }> {
  const startedAt = Date.now();
  const neededStrings: string[] = [];

  const prepared = items.map((item) => {
    const audioRes = repairLocalMediaUrl(item.audioUrl, "audio", yearHint);
    const imageRes = repairLocalMediaUrl(item.imageUrl, "image", yearHint);
    const partLabel = item.part || "Part 1";
    const transcript = (item.transcript || "").trim();

    const enrichedBody: AiAssistRequest = {
      ...item,
      part: partLabel,
      transcript,
      hasImage: Boolean(imageRes.url),
    };

    const core = buildCoreDraftWithoutTranslation(enrichedBody, null);

    if (!item.existingOptionTranslations?.A && core.opts.A) neededStrings.push(core.opts.A);
    if (!item.existingOptionTranslations?.B && core.opts.B) neededStrings.push(core.opts.B);
    if (!item.existingOptionTranslations?.C && core.opts.C) neededStrings.push(core.opts.C);
    if (partLabel !== "Part 2" && !item.existingOptionTranslations?.D && core.opts.D) {
      neededStrings.push(core.opts.D);
    }
    if (partLabel === "Part 2" && core.finalQuestion) {
      neededStrings.push(core.finalQuestion);
    }
    const existingVi = (item.existingTranslation || "").trim();
    if (
      (partLabel === "Part 3" || partLabel === "Part 4") &&
      existingVi.length < Math.min(35, core.fullFormattedTranscript.length * 0.3) &&
      core.fullFormattedTranscript
    ) {
      neededStrings.push(core.fullFormattedTranscript);
    }

    return { item, enrichedBody, core, audioRes, imageRes };
  });

  const transMap = await translateUniqueStringsMegaBatch(neededStrings);
  const lookupVi = (en: string) => transMap.get(en.replace(/\s+/g, " ").trim()) || "";

  const outItems: BatchAiAssistResultItem[] = prepared.map(
    ({ item, enrichedBody, core, audioRes, imageRes }) => {
      const result = finalizeResultWithTranslations(core, enrichedBody, null, lookupVi);
      return {
        ...result,
        questionNum: item.questionNum,
        audioUrl: audioRes.url,
        imageUrl: imageRes.url,
        mediaVerified: {
          audioOk: audioRes.ok,
          imageOk: imageRes.ok,
        },
      };
    }
  );

  return {
    items: outItems,
    elapsedMs: Date.now() - startedAt,
  };
}
