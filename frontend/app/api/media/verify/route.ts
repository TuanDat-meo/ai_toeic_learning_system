import { NextRequest, NextResponse } from "next/server";
import { verifyMediaUrlExistsOnServer } from "@/lib/server/mediaResolver";

export const dynamic = "force-dynamic";

interface VerifyRequestItem {
  url: string;
  year?: string;
}

export async function POST(request: NextRequest) {
  try {
    const body = (await request.json().catch(() => ({}))) as {
      urls?: string[];
      year?: string;
      items?: VerifyRequestItem[];
    };

    const brokenSet = new Set<string>();

    if (Array.isArray(body.items)) {
      for (const item of body.items.slice(0, 2000)) {
        const clean = (item?.url || "").trim().split("#")[0].trim();
        if (!clean) continue;
        if (!verifyMediaUrlExistsOnServer(clean, item.year || body.year || null)) {
          brokenSet.add(clean);
        }
      }
    }

    if (Array.isArray(body.urls)) {
      for (const raw of body.urls.slice(0, 2000)) {
        const clean = (raw || "").trim().split("#")[0].trim();
        if (!clean) continue;
        if (!verifyMediaUrlExistsOnServer(clean, body.year || null)) {
          brokenSet.add(clean);
        }
      }
    }

    return NextResponse.json({
      brokenUrls: Array.from(brokenSet),
    });
  } catch (error) {
    console.error("Error verifying media URLs:", error);
    return NextResponse.json({ brokenUrls: [] }, { status: 200 });
  }
}

