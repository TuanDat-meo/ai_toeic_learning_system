import { NextRequest, NextResponse } from "next/server";
import {
  type AiAssistRequest,
  runSingleListeningAiAssist,
} from "@/lib/server/listeningAiSolver";

export const dynamic = "force-dynamic";

export async function POST(request: NextRequest) {
  try {
    const body = (await request.json()) as AiAssistRequest;
    const hasOpts = Boolean(
      body.options?.A?.trim() && body.options?.B?.trim() && body.options?.C?.trim()
    );
    if (!(body.transcript || "").trim() && !(body.question || "").trim() && !hasOpts) {
      return NextResponse.json(
        { error: "Chưa có lời thoại tiếng Anh hoặc câu hỏi/phương án để AI phân tích." },
        { status: 400 }
      );
    }

    const result = await runSingleListeningAiAssist(body);
    return NextResponse.json(result);
  } catch (err) {
    return NextResponse.json(
      { error: err instanceof Error ? err.message : "AI không thể phân tích nội dung lúc này." },
      { status: 500 }
    );
  }
}
