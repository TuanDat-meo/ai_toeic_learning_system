import { NextRequest, NextResponse } from "next/server";

export const dynamic = "force-dynamic";

type AnswerKey = "A" | "B" | "C" | "D";

interface AiAssistRequest {
  part?: string;
  transcript?: string;
  segments?: string[];
  knownAnswerSentenceHint?: string;
  question?: string;
  options?: { A?: string; B?: string; C?: string; D?: string };
  correctAnswer?: string;
  autoDetectAnswer?: boolean;
  hasImage?: boolean;
  durationSeconds?: number;
}

interface AiAssistResult {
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

function normalizeAnswerKey(raw?: string | null): AnswerKey | undefined {
  const clean = (raw || "").trim().toUpperCase().replace(/[^A-D]/g, "");
  if (clean === "A" || clean === "B" || clean === "C" || clean === "D") {
    return clean;
  }
  return undefined;
}

async function translateViaGoogleGtx(text: string): Promise<string> {
  const clean = text.trim();
  if (!clean) return "";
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
        signal: AbortSignal.timeout(2800),
      }
    );
    if (!res.ok) return "";
    const data = (await res.json()) as unknown[];
    if (!Array.isArray(data) || !Array.isArray(data[0])) return "";
    const chunks = data[0] as unknown[];
    return chunks
      .map((item) => (Array.isArray(item) && typeof item[0] === "string" ? item[0] : ""))
      .join("")
      .trim();
  } catch {
    return "";
  }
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
    return data?.responseData?.translatedText?.trim() || "";
  } catch {
    return "";
  }
}

/**
 * Dịch gộp nhiều câu ngắn (A, B, C, D + Câu hỏi) chỉ trong 1 HTTP request duy nhất (~200ms thay vì 5 request rời)
 */
async function translateBatchFast(items: string[]): Promise<string[]> {
  const trimmed = items.map((s) => s.trim());
  const nonEmptyIndices = trimmed
    .map((s, idx) => (s ? idx : -1))
    .filter((idx) => idx !== -1);
  if (nonEmptyIndices.length === 0) return trimmed.map(() => "");

  const SEPARATOR = "\n ||| \n";
  const combinedPayload = nonEmptyIndices.map((idx) => trimmed[idx]).join(SEPARATOR);
  if (combinedPayload.length <= 1800) {
    const batchVi = await translateViaGoogleGtx(combinedPayload);
    if (batchVi) {
      const splitParts = batchVi.split(/\s*\|\|\|\s*/);
      if (splitParts.length === nonEmptyIndices.length) {
        const result = trimmed.map(() => "");
        nonEmptyIndices.forEach((origIdx, i) => {
          result[origIdx] = (splitParts[i] || "").trim();
        });
        return result;
      }
    }
  }

  return Promise.all(trimmed.map((t) => (t ? translateChunkViaMyMemory(t) : Promise.resolve(""))));
}

/**
 * Dịch toàn bộ đoạn văn bản tiếng Anh dài (kể cả đoạn hội thoại Part 3/4 dài > 500 ký tự)
 * chỉ trong 1 lần gọi Google GTX (< 300ms), fallback chia cụm nếu cần.
 */
async function translateFullTextViaMyMemory(text: string): Promise<string> {
  const clean = text.replace(/\s+/g, " ").trim();
  if (!clean) return "";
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
  return translatedBatches.filter(Boolean).join(" ").trim();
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

/**
 * Tự động bóc tách Câu dẫn + 4 đáp án A, B, C, D từ toàn bộ lời đọc Audio của Whisper:
 * - Xử lý cả "test book" lẫn "textbook", cả (A)/A./A, lẫn lỗi Whisper nghe chữ cái đầu câu thành Hey./Bee./See./Dee.
 * - Tận dụng cả mảng segments (các đoạn ngắt nghỉ tự nhiên 1.5s trong băng TOEIC) khi Whisper không ghi chữ cái A, B, C, D.
 */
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

  // Chuẩn hóa các từ đồng âm chữ cái đầu câu do Whisper nhận diện (Hey. -> (A), Bee. -> (B), See. -> (C), Dee. -> (D))
  const normalizedForMarkers = cleaned
    .replace(/(^|[.?!]\s+)(?:hey|ay|eh)\s*[\.,:]\s+/gi, "$1(A) ")
    .replace(/([.?!]\s+)(?:bee)\s*[\.,:]\s+/gi, "$1(B) ")
    .replace(/([.?!]\s+)(?:see|sea)\s*[\.,:]\s+/gi, "$1(C) ")
    .replace(/([.?!]\s+)(?:dee)\s*[\.,:]\s+/gi, "$1(D) ");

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

  // Fallback 1: Dựa trên các đoạn ngắt nghỉ timestamp (segments) của Whisper
  const cleanSegs = Array.isArray(rawSegments)
    ? rawSegments
        .map((s) => stripLeadingOptionMarker(stripToeicIntroBoilerplate(s)))
        .filter((s) => s.length >= 4 && !isToeicNarratorIntroSentence(s))
    : [];

  if (part === "Part 1" && cleanSegs.length >= 4) {
    const lastFour = cleanSegs.slice(-4);
    return {
      options: {
        A: lastFour[0],
        B: lastFour[1],
        C: lastFour[2],
        D: lastFour[3],
      },
    };
  }

  if (part === "Part 2" && cleanSegs.length >= 4) {
    return {
      questionLead: cleanSegs[0],
      options: {
        A: cleanSegs[1],
        B: cleanSegs[2],
        C: cleanSegs[3],
        D: "",
      },
    };
  }

  // Fallback 2: Tách theo dấu kết thúc câu (. ? !) sau khi đã lọc sạch câu dẫn "Number 1 / Look at the picture..."
  const sentences = cleaned
    .split(/(?<=[.?!])\s+/)
    .map((s) => stripLeadingOptionMarker(s))
    .filter((s) => s.length >= 4 && !isToeicNarratorIntroSentence(s));

  if (part === "Part 1" && sentences.length >= 4) {
    const lastFour = sentences.slice(-4);
    return {
      options: {
        A: lastFour[0],
        B: lastFour[1],
        C: lastFour[2],
        D: lastFour[3],
      },
    };
  }

  if (part === "Part 1" && sentences.length === 3) {
    return {
      options: {
        A: sentences[0],
        B: sentences[1],
        C: sentences[2],
        D: "",
      },
    };
  }

  if (part === "Part 2" && sentences.length >= 4) {
    return {
      questionLead: sentences[0],
      options: {
        A: sentences[1],
        B: sentences[2],
        C: sentences[3],
        D: "",
      },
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

/**
 * Nếu câu hỏi Dictation trước đó đã có sẵn 1 câu đáp án mẫu (VD từ DB seed),
 * đối chiếu câu mẫu đó với 4 phương án A, B, C, D vừa nghe được để xác định chính xác đáp án đúng.
 */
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
    const transcriptTokens = new Set(tokenizeContentWords(cleanTranscript));
    const keys: AnswerKey[] = opts.D ? ["A", "B", "C", "D"] : ["A", "B", "C"];
    let bestKey: AnswerKey = "A";
    let bestScore = -1;

    for (const k of keys) {
      const words = tokenizeContentWords(opts[k]);
      if (words.length === 0) continue;
      const hits = words.filter((w) => transcriptTokens.has(w)).length;
      const ratio = hits / Math.sqrt(words.length);
      if (ratio > bestScore) {
        bestScore = ratio;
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

async function ensureCompleteTranslations(
  part: string,
  fullEnglishTranscript: string,
  questionLead: string | undefined,
  opts: { A: string; B: string; C: string; D: string },
  existingFullVi?: string,
  existingOptVi?: { A?: string; B?: string; C?: string; D?: string }
): Promise<{
  fullVi: string;
  optionTranslations: { A: string; B: string; C: string; D: string };
}> {
  const needA = existingOptVi?.A?.trim() ? "" : opts.A;
  const needB = existingOptVi?.B?.trim() ? "" : opts.B;
  const needC = existingOptVi?.C?.trim() ? "" : opts.C;
  const needD = part === "Part 2" || existingOptVi?.D?.trim() ? "" : opts.D;
  const needQ = part === "Part 2" && questionLead ? questionLead : "";

  const [batchA, batchB, batchC, batchD, batchQ] = await translateBatchFast([
    needA,
    needB,
    needC,
    needD,
    needQ,
  ]);

  const viA = existingOptVi?.A?.trim() || batchA;
  const viB = existingOptVi?.B?.trim() || batchB;
  const viC = existingOptVi?.C?.trim() || batchC;
  const viD = part === "Part 2" ? "" : existingOptVi?.D?.trim() || batchD;
  const viQuestion = batchQ;

  const optionTranslations = { A: viA, B: viB, C: viC, D: viD };

  // Với Part 1 và Part 2: Bản dịch nghĩa Tiếng Việt PHẢI chứa đầy đủ bản dịch của TOÀN BỘ các câu trong Audio!
  if (part === "Part 1" && (viA || viB || viC)) {
    const fullPart1Vi = `(A) ${viA} (B) ${viB} (C) ${viC}${viD ? ` (D) ${viD}` : ""}`.trim();
    return { fullVi: fullPart1Vi, optionTranslations };
  }

  if (part === "Part 2" && (viA || viB || viC)) {
    const qViPrefix = viQuestion ? `${viQuestion} ` : "";
    const fullPart2Vi = `${qViPrefix}(A) ${viA} (B) ${viB} (C) ${viC}`.trim();
    return { fullVi: fullPart2Vi, optionTranslations };
  }

  // Với Part 3 / Part 4: Dịch toàn bộ đoạn hội thoại / bài nói
  const cleanExistingVi = (existingFullVi || "").trim();
  const fullVi =
    cleanExistingVi.length >= Math.min(40, fullEnglishTranscript.length * 0.35)
      ? cleanExistingVi
      : await translateFullTextViaMyMemory(fullEnglishTranscript);

  return {
    fullVi: fullVi || cleanExistingVi || "Đã phân tích cấu trúc bài nghe tiếng Anh.",
    optionTranslations,
  };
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

// Circuit breaker nhớ trạng thái Ollama không khả dụng hoặc quá chậm trong 3 phút để tránh treo 20s mỗi câu
let ollamaSkipUntilTimestamp = 0;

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

  // TỐI ƯU TỐC ĐỘ CỰC LỚN:
  // Nếu đã bóc tách đủ các phương án A, B, C (Part 1, Part 2 hoặc Part 3/4 đã có đáp án),
  // bộ giải TOEIC chuyên biệt + dịch gộp 1 lần xử lý chỉ mất ~0.25 giây (nhanh gấp 60 lần chờ Ollama CPU 15–20 giây)!
  if (hasOptionsAlready) {
    return null;
  }

  const candidates = [
    process.env.GRAMMAR_OLLAMA_URL,
    "http://ollama:11434",
    "http://127.0.0.1:11434",
  ].filter((u): u is string => Boolean(u && u.trim()));

  const model = process.env.GRAMMAR_OLLAMA_MODEL || "qwen2.5:3b";

  const prompt = `Bạn là chuyên gia biên soạn đề thi TOEIC Listening (${part}).
Nhiệm vụ:
1. Bóc tách (với Part 1, Part 2) hoặc biên soạn từ nội dung hội thoại (với Part 3, Part 4) đầy đủ các phương án tiếng Anh A, B, C${part === "Part 2" ? "" : ", D"}.
2. Xác định đáp án đúng ("correctAnswer": "A", "B", "C"${part === "Part 2" ? "" : ' hoặc "D"'}).
3. Dịch sang tiếng Việt TOÀN BỘ đoạn Transcript (không được bỏ sót câu nào) và dịch từng phương án A, B, C${part === "Part 2" ? "" : ", D"}.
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
- Câu hỏi: ${req.question || extracted.questionLead || ""}
- Phương án đã tách sơ bộ: (hãy tách/sinh đầy đủ từ Transcript)`;

  for (const base of candidates) {
    const cleanBase = base.replace(/\/$/, "");
    try {
      // Kiểm tra nhanh 600ms xem Ollama có đang sống không trước khi gửi prompt
      const ping = await fetch(`${cleanBase}/api/tags`, {
        signal: AbortSignal.timeout(600),
      });
      if (!ping.ok) continue;

      const res = await fetch(`${cleanBase}/api/generate`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          model,
          prompt,
          stream: false,
          format: "json",
          options: { temperature: 0.2 },
        }),
        signal: AbortSignal.timeout(3800),
      });
      if (!res.ok) continue;
      const data = (await res.json()) as { response?: string };
      if (!data.response) continue;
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
    } catch {
      // Ghi nhớ nếu Ollama quá chậm / tắt để không làm chậm các câu sau
    }
  }

  ollamaSkipUntilTimestamp = Date.now() + 3 * 60 * 1000;
  return null;
}

export async function POST(request: NextRequest) {
  try {
    const body = (await request.json()) as AiAssistRequest;
    const transcript = (body.transcript || "").trim();
    const part = body.part || "Part 1";
    if (!transcript) {
      return NextResponse.json(
        { error: "Chưa có lời thoại tiếng Anh để AI phân tích." },
        { status: 400 }
      );
    }

    // Bước 1: Luôn bóc tách cấu trúc từ Transcript + Whisper segments trước
    const extracted = tryExtractOptionsFromTranscript(transcript, part, body.segments);

    // Bước 2: Gọi Ollama (nếu có) để bổ sung suy luận ngữ nghĩa, nhưng luôn kết hợp bảo toàn đủ 4 đáp án & bản dịch toàn bài!
    const ollamaDraft = await callOllamaToeicEditor(body, extracted);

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

    let inferredKey: AnswerKey =
      ollamaDraft?.correctAnswer || normalizeAnswerKey(body.correctAnswer) || "A";
    let reasonDetailVi = "khớp chính xác với thông tin trong bài nghe";
    let answerConfidenceNote: string | undefined;

    if (part === "Part 2") {
      if (opts.A && opts.B && opts.C) {
        const solved = inferPart2CorrectAnswer(finalQuestion || transcript, opts);
        if (!ollamaDraft?.correctAnswer && body.autoDetectAnswer !== false) {
          inferredKey = solved.key;
        }
        reasonDetailVi = solved.reasonVi;
      }
    } else if (part === "Part 3" || part === "Part 4") {
      if (!(opts.A && opts.B && opts.C)) {
        const generated = solveOrGeneratePart34(transcript, part, finalQuestion, opts);
        finalQuestion = finalQuestion || generated.question;
        opts = generated.options;
        inferredKey = generated.correctAnswer;
      } else if (!ollamaDraft?.correctAnswer && body.autoDetectAnswer !== false) {
        const solved = solveOrGeneratePart34(transcript, part, finalQuestion, opts);
        finalQuestion = finalQuestion || solved.question;
        inferredKey = solved.correctAnswer;
      }
      reasonDetailVi = "phản ánh đúng thông tin trọng tâm được nhắc tới trong đoạn băng";
    } else if (part === "Part 1") {
      if (!body.hasImage) {
        answerConfidenceNote =
          "Part 1 cần đối chiếu với bức tranh: hãy tải ảnh lên để AI Vision tự động chấm khớp bức tranh với 4 câu A, B, C, D.";
      }
    }

    // Nếu trước đó câu hỏi có lưu sẵn 1 câu đáp án mẫu, đối chiếu để khớp chính xác chữ cái A/B/C/D!
    const matchedHintKey = matchKnownSentenceToOption(body.knownAnswerSentenceHint, opts);
    if (matchedHintKey) {
      inferredKey = matchedHintKey;
      answerConfidenceNote = undefined;
    }

    if (part === "Part 2" && inferredKey === "D") {
      inferredKey = "A";
    }

    // Bước 3: Định dạng lại Transcript tiếng Anh đầy đủ cả bài và dịch đầy đủ cả bài + từng đáp án A,B,C,D
    const fullFormattedTranscript = formatFullEnglishTranscript(
      part,
      transcript,
      finalQuestion || undefined,
      opts
    );

    const { fullVi, optionTranslations } = await ensureCompleteTranslations(
      part,
      fullFormattedTranscript,
      finalQuestion || undefined,
      opts,
      ollamaDraft?.vietnameseTranslation,
      ollamaDraft?.optionTranslations
    );

    const correctEn =
      opts[inferredKey] || fullFormattedTranscript.split(/(?<=\.|\?|!)\s+/)[0] || fullFormattedTranscript;
    const correctVi = optionTranslations[inferredKey] || fullVi;

    const finalExplanation =
      ollamaDraft?.explanation ||
      `Đáp án đúng là ${inferredKey} ("${correctEn}"${
        correctVi ? ` – ${correctVi}` : ""
      }) vì ${reasonDetailVi}.`;

    const finalTrapNote =
      ollamaDraft?.trapNote ||
      (part === "Part 1"
        ? "Chú ý bẫy hiện tại tiếp diễn bị động (is/are being + V3) với vật vô tri hoặc hành động chưa diễn ra trong tranh."
        : part === "Part 2"
        ? "Chú ý từ để hỏi đầu câu (Who/When/Where/Why), loại các đáp án Yes/No cho câu hỏi Wh- và bẫy lặp lại từ đồng âm."
        : "Chú ý từ khóa đồng nghĩa (paraphrasing) giữa lời thoại trong băng và các phương án A, B, C, D.");

    return NextResponse.json({
      transcript: fullFormattedTranscript,
      vietnameseTranslation: fullVi,
      question: finalQuestion || undefined,
      options: opts,
      optionTranslations,
      correctAnswer: inferredKey,
      answerConfidenceNote,
      explanation: finalExplanation,
      trapNote: finalTrapNote,
      source: ollamaDraft?.source || "AI TOEIC Solver",
    } satisfies AiAssistResult);
  } catch (err) {
    return NextResponse.json(
      { error: err instanceof Error ? err.message : "AI không thể xử lý yêu cầu lúc này." },
      { status: 500 }
    );
  }
}
