import { NextRequest, NextResponse } from "next/server";
import fs from "fs";
import path from "path";
import { Readable } from "stream";
import {
  MEDIA_MIME_MAP,
  isExistingMediaFile,
  resolveMediaFile,
} from "@/lib/server/mediaResolver";

export const dynamic = "force-dynamic";

function resolveFromRequest(request: NextRequest, rawSegments: string[]): string | null {
  if (rawSegments.length === 0) return null;
  const decodedSegments = rawSegments.map((s) => decodeURIComponent(s));
  const relativePath = decodedSegments.join("/");

  const referer = request.headers.get("referer") || "";
  const queryYear =
    request.nextUrl.searchParams.get("year") || request.nextUrl.searchParams.get("examYear");
  let contextYear = queryYear;
  if (!contextYear) {
    if (referer.includes("2022")) contextYear = "2022";
    else if (referer.includes("2023")) contextYear = "2023";
    else if (referer.includes("2024")) contextYear = "2024";
  }

  const fullPath = resolveMediaFile(relativePath, contextYear);
  return fullPath && isExistingMediaFile(fullPath) ? fullPath : null;
}

export async function HEAD(
  request: NextRequest,
  context: { params: Promise<{ path: string[] }> }
) {
  try {
    const resolvedParams = await context.params;
    const fullPath = resolveFromRequest(request, resolvedParams.path || []);
    if (!fullPath) {
      return new NextResponse(null, { status: 404 });
    }
    const stat = fs.statSync(fullPath);
    const ext = path.extname(fullPath).toLowerCase();
    const contentType = MEDIA_MIME_MAP[ext] || "application/octet-stream";
    return new NextResponse(null, {
      status: 200,
      headers: {
        "Content-Length": stat.size.toString(),
        "Content-Type": contentType,
        "Accept-Ranges": "bytes",
      },
    });
  } catch {
    return new NextResponse(null, { status: 500 });
  }
}

export async function GET(
  request: NextRequest,
  context: { params: Promise<{ path: string[] }> }
) {
  try {
    const resolvedParams = await context.params;
    const fullPath = resolveFromRequest(request, resolvedParams.path || []);
    if (!fullPath) {
      return new NextResponse("File Not Found", { status: 404 });
    }

    const stat = fs.statSync(fullPath);
    const ext = path.extname(fullPath).toLowerCase();
    const contentType = MEDIA_MIME_MAP[ext] || "application/octet-stream";
    const fileSize = stat.size;

    const rangeHeader = request.headers.get("range");

    if (rangeHeader && ext.match(/\.(mp3|wav|ogg|m4a)$/)) {
      const parts = rangeHeader.replace(/bytes=/, "").split("-");
      const start = parseInt(parts[0], 10);
      const end = parts[1] ? parseInt(parts[1], 10) : fileSize - 1;

      if (start >= fileSize || end >= fileSize || start > end) {
        return new NextResponse("Requested Range Not Satisfiable", {
          status: 416,
          headers: {
            "Content-Range": `bytes */${fileSize}`,
          },
        });
      }

      const chunkLength = end - start + 1;
      const fileStream = fs.createReadStream(fullPath, { start, end });
      const webStream = Readable.toWeb(fileStream);

      return new Response(webStream as unknown as BodyInit, {
        status: 206,
        headers: {
          "Content-Range": `bytes ${start}-${end}/${fileSize}`,
          "Accept-Ranges": "bytes",
          "Content-Length": chunkLength.toString(),
          "Content-Type": contentType,
          "Cache-Control": "public, max-age=31536000, immutable",
        },
      });
    }

    const fileStream = fs.createReadStream(fullPath);
    const webStream = Readable.toWeb(fileStream);

    return new Response(webStream as unknown as BodyInit, {
      status: 200,
      headers: {
        "Content-Length": fileSize.toString(),
        "Content-Type": contentType,
        "Accept-Ranges": "bytes",
        "Cache-Control": "public, max-age=31536000, immutable",
      },
    });
  } catch (error) {
    console.error("Error serving media file:", error);
    return new NextResponse("Internal Server Error", { status: 500 });
  }
}
