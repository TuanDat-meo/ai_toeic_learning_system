import { NextRequest, NextResponse } from "next/server";

export const dynamic = "force-dynamic";

interface AiAssistRequest {
  part?: string;
  transcript?: string;
  question?: string;
  options?: { A?: string; B?: string; C?: string; D?: string };
  correctAnswer?: string;
  durationSeconds?: number;
}

interface AiAssistResult {
  transcript?: string;
  vietnameseTranslation: string;
  question?: string;
  options?: { A: string; B: string; C: string; D: string };
  optionTranslations?: { A: string; B: string; C: string; D: string };
  correctAnswer?: "A" | "B" | "C" | "D";
  explanation: string;
  trapNote: string;
  source: string;
}

async function translateViaMyMemory(text: string): Promise<string> {
  const clean = text.trim();
  if (!clean) return "";
  try {
    const query = new URLSearchParams({
      q: clean.slice(0, 480),
      langpair: "en|vi",
    });
    const res = await fetch(`https://api.mymemory.translated.net/get?${query.toString()}`, {
      cache: "no-store",
      signal: AbortSignal.timeout(6000),
    });
    if (!res.ok) return "";
    const data = (await res.json()) as { responseData?: { translatedText?: string } };
    return data?.responseData?.translatedText?.trim() || "";
  } catch {
    return "";
  }
}

/**
 * Tự động bóc tách 4 đáp án (A) (B) (C) (D) nếu Transcript tiếng Anh của Part 1/Part 2 có dạng:
 * "(A) She's reading a book. (B) She's typing on a laptop. (C) ... (D) ..."
 */
function tryExtractOptionsFromTranscript(transcript: string): {
  questionLead?: string;
  options?: { A: string; B: string; C: string; D: string };
} {
  const clean = transcript.replace(/\r?\n/g, " ").trim();
  const matchA = clean.search(/\(\s*A\s*\)|(?:\bA\s*[\.\)]\s+)/i);
  const matchB = clean.search(/\(\s*B\s*\)|(?:\bB\s*[\.\)]\s+)/i);
  const matchC = clean.search(/\(\s*C\s*\)|(?:\bC\s*[\.\)]\s+)/i);
  if (matchA === -1 || matchB === -1 || matchC === -1 || !(matchA < matchB && matchB < matchC)) {
    return {};
  }
  const matchD = clean.search(/\(\s*D\s*\)|(?:\bD\s*[\.\)]\s+)/i);
  const lead = clean.slice(0, matchA).trim();
  const stripMarker = (s: string) => s.replace(/^\(\s*[A-D]\s*\)\s*|^[A-D]\s*[\.\)]\s*/i, "").trim();

  const optA = stripMarker(clean.slice(matchA, matchB));
  const optB = stripMarker(clean.slice(matchB, matchC));
  const optC = stripMarker(matchD > matchC ? clean.slice(matchC, matchD) : clean.slice(matchC));
  const optD = matchD > matchC ? stripMarker(clean.slice(matchD)) : "";

  return {
    questionLead: lead || undefined,
    options: { A: optA, B: optB, C: optC, D: optD },
  };
}

async function callOllamaToeicEditor(req: AiAssistRequest): Promise<AiAssistResult | null> {
  const candidates = [
    process.env.GRAMMAR_OLLAMA_URL,
    "http://ollama:11434",
    "http://127.0.0.1:11434",
  ].filter((u): u is string => Boolean(u && u.trim()));

  const model = process.env.GRAMMAR_OLLAMA_MODEL || "qwen2.5:3b";
  const extracted = tryExtractOptionsFromTranscript(req.transcript || "");
  const effectiveOpts = {
    A: req.options?.A || extracted.options?.A || "",
    B: req.options?.B || extracted.options?.B || "",
    C: req.options?.C || extracted.options?.C || "",
    D: req.options?.D || extracted.options?.D || "",
  };

  const prompt = `Bạn là chuyên gia biên soạn đề thi TOEIC Listening (${req.part || "Part 1"}).
Dựa vào dữ liệu tiếng Anh dưới đây, hãy trả về DUY NHẤT một JSON hợp lệ (không markdown) với các trường:
{
  "vietnameseTranslation": "Bản dịch tiếng Việt chuẩn xác, tự nhiên của toàn bộ đoạn transcript",
  "optionTranslations": {
    "A": "Dịch tiếng Việt đáp án A",
    "B": "Dịch tiếng Việt đáp án B",
    "C": "Dịch tiếng Việt đáp án C",
    "D": "Dịch tiếng Việt đáp án D"
  },
  "explanation": "Giải thích chi tiết bằng tiếng Việt vì sao đáp án ${req.correctAnswer || "A"} là đúng dựa theo lời thoại",
  "trapNote": "Phân tích bẫy âm thanh TOEIC (từ đồng âm, gần âm, bẫy thì hoặc chủ ngữ) trong câu này"
}

DỮ LIỆU ĐẦU VÀO:
- Transcript tiếng Anh: ${req.transcript || ""}
- Câu hỏi: ${req.question || extracted.questionLead || ""}
- Đáp án A: ${effectiveOpts.A}
- Đáp án B: ${effectiveOpts.B}
- Đáp án C: ${effectiveOpts.C}
- Đáp án D: ${effectiveOpts.D}
- Đáp án đúng: ${req.correctAnswer || "A"}`;

  for (const base of candidates) {
    try {
      const res = await fetch(`${base.replace(/\/$/, "")}/api/generate`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          model,
          prompt,
          stream: false,
          format: "json",
          options: { temperature: 0.2 },
        }),
        signal: AbortSignal.timeout(18000),
      });
      if (!res.ok) continue;
      const data = (await res.json()) as { response?: string };
      if (!data.response) continue;
      const parsed = JSON.parse(data.response) as Partial<AiAssistResult>;
      if (parsed.vietnameseTranslation) {
        return {
          vietnameseTranslation: parsed.vietnameseTranslation,
          question: req.question || extracted.questionLead,
          options: extracted.options,
          optionTranslations: {
            A: parsed.optionTranslations?.A || "",
            B: parsed.optionTranslations?.B || "",
            C: parsed.optionTranslations?.C || "",
            D: parsed.optionTranslations?.D || "",
          },
          explanation:
            parsed.explanation ||
            `Đáp án đúng là ${req.correctAnswer || "A"} vì khớp trực tiếp với thông tin trong đoạn băng.`,
          trapNote:
            parsed.trapNote ||
            "Chú ý bẫy từ gần âm (similar-sounding words) và bẫy sai hành động/tân ngữ trong TOEIC Listening.",
          source: `Ollama AI (${model})`,
        };
      }
    } catch {
      // Thử endpoint tiếp theo
    }
  }
  return null;
}

export async function POST(request: NextRequest) {
  try {
    const body = (await request.json()) as AiAssistRequest;
    const transcript = (body.transcript || "").trim();
    if (!transcript) {
      return NextResponse.json(
        { error: "Chưa có lời thoại tiếng Anh để AI phân tích." },
        { status: 400 }
      );
    }

    // 1. Ưu tiên gọi Ollama LLM nội bộ để dịch thuật & phân tích giải thích TOEIC
    const ollamaResult = await callOllamaToeicEditor(body);
    if (ollamaResult) {
      return NextResponse.json(ollamaResult);
    }

    // 2. Fallback thông minh: Tự tách đáp án (A)(B)(C)(D) + Dịch tự động qua MyMemory API + Sinh giải thích chuẩn TOEIC
    const extracted = tryExtractOptionsFromTranscript(transcript);
    const opts = {
      A: body.options?.A || extracted.options?.A || "",
      B: body.options?.B || extracted.options?.B || "",
      C: body.options?.C || extracted.options?.C || "",
      D: body.options?.D || extracted.options?.D || "",
    };

    const [fullVi, viA, viB, viC, viD] = await Promise.all([
      translateViaMyMemory(transcript),
      opts.A ? translateViaMyMemory(opts.A) : Promise.resolve(""),
      opts.B ? translateViaMyMemory(opts.B) : Promise.resolve(""),
      opts.C ? translateViaMyMemory(opts.C) : Promise.resolve(""),
      opts.D ? translateViaMyMemory(opts.D) : Promise.resolve(""),
    ]);

    const correctKey = (body.correctAnswer as "A" | "B" | "C" | "D") || "A";
    const correctEn = opts[correctKey] || transcript.split(/(?<=\.|\?|!)\s+/)[0] || transcript;
    const correctVi = { A: viA, B: viB, C: viC, D: viD }[correctKey] || fullVi;

    return NextResponse.json({
      vietnameseTranslation: fullVi || "Đã phân tích cấu trúc câu tiếng Anh.",
      question: body.question || extracted.questionLead,
      options: extracted.options,
      optionTranslations: { A: viA, B: viB, C: viC, D: viD },
      explanation: `Đáp án ${correctKey} ("${correctEn}" – ${correctVi || "khớp ngữ cảnh"}) mô tả chính xác nội dung chính của đoạn nghe.`,
      trapNote:
        body.part === "Part 1"
          ? "Chú ý bẫy hiện tại tiếp diễn bị động (is/are being + V3) với các vật vô tri trong tranh."
          : body.part === "Part 2"
          ? "Chú ý từ để hỏi đầu câu (Who/When/Where/Why) và loại các đáp án lặp lại từ đồng âm."
          : "Chú ý từ khóa đồng nghĩa (paraphrasing) giữa lời thoại trong băng và các phương án A, B, C, D.",
      source: "AI TOEIC Assistant",
    } satisfies AiAssistResult);
  } catch (err) {
    return NextResponse.json(
      { error: err instanceof Error ? err.message : "AI không thể xử lý yêu cầu lúc này." },
      { status: 500 }
    );
  }
}

