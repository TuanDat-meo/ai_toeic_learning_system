import { NextRequest, NextResponse } from "next/server";
import {
  type BatchAiAssistItem,
  runBatchListeningAiAssist,
} from "@/lib/server/listeningAiSolver";

export const dynamic = "force-dynamic";

export async function POST(request: NextRequest) {
  try {
    const body = (await request.json()) as {
      items?: BatchAiAssistItem[];
      yearHint?: string;
    };
    const items = Array.isArray(body.items) ? body.items : [];
    if (items.length === 0) {
      return NextResponse.json({ items: [], elapsedMs: 0 });
    }
    const result = await runBatchListeningAiAssist(items, body.yearHint);
    return NextResponse.json(result);
  } catch (err) {
    return NextResponse.json(
      {
        error:
          err instanceof Error
            ? err.message
            : "Không thể đồng bộ AI hàng loạt cho đề Listening lúc này.",
      },
      { status: 500 }
    );
  }
}
