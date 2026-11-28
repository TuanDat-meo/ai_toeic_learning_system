import { NextRequest, NextResponse } from "next/server";
import fs from "fs";
import path from "path";
import zlib from "zlib";

export const dynamic = "force-dynamic";

const AUDIO_EXTENSIONS = new Set([".mp3", ".wav", ".ogg", ".m4a"]);
const IMAGE_EXTENSIONS = new Set([".png", ".jpg", ".jpeg", ".webp"]);
const DATA_EXTENSIONS = new Set([".json", ".csv", ".txt"]);

function sanitizeBaseName(name: string): string {
  const base = path.basename(name, path.extname(name));
  const clean = base
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/[^a-zA-Z0-9_-]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 60);
  return clean || "media";
}

interface ZipEntryFile {
  name: string;
  data: Buffer;
}

/**
 * Giải nén bộ đệm ZIP tiêu chuẩn (hỗ trợ STORE = 0 và DEFLATE = 8) bằng thư viện chuẩn Node.js zlib
 */
function extractZipEntries(zipBuf: Buffer): ZipEntryFile[] {
  const entries: ZipEntryFile[] = [];
  // Tìm End of Central Directory (EOCD) signature 0x06054b50
  let eocdOffset = -1;
  const minEocdSearch = Math.max(0, zipBuf.length - 65557);
  for (let i = zipBuf.length - 22; i >= minEocdSearch; i--) {
    if (zipBuf.readUInt32LE(i) === 0x06054b50) {
      eocdOffset = i;
      break;
    }
  }
  if (eocdOffset === -1) {
    throw new Error("Tệp .zip không hợp lệ hoặc bị hỏng cấu trúc.");
  }

  const totalEntries = zipBuf.readUInt16LE(eocdOffset + 10);
  const cdOffset = zipBuf.readUInt32LE(eocdOffset + 16);

  let ptr = cdOffset;
  for (let i = 0; i < totalEntries; i++) {
    if (ptr + 46 > zipBuf.length || zipBuf.readUInt32LE(ptr) !== 0x02014b50) {
      break;
    }
    const compressionMethod = zipBuf.readUInt16LE(ptr + 10);
    const compressedSize = zipBuf.readUInt32LE(ptr + 20);
    const fileNameLen = zipBuf.readUInt16LE(ptr + 28);
    const extraLen = zipBuf.readUInt16LE(ptr + 30);
    const commentLen = zipBuf.readUInt16LE(ptr + 32);
    const localHeaderOffset = zipBuf.readUInt32LE(ptr + 42);

    const entryName = zipBuf.toString("utf8", ptr + 46, ptr + 46 + fileNameLen);
    ptr += 46 + fileNameLen + extraLen + commentLen;

    // Bỏ qua thư mục hoặc file ẩn của macOS
    if (
      entryName.endsWith("/") ||
      entryName.includes("__MACOSX") ||
      path.posix.basename(entryName).startsWith("._") ||
      path.posix.basename(entryName) === ".DS_Store"
    ) {
      continue;
    }

    if (localHeaderOffset + 30 > zipBuf.length || zipBuf.readUInt32LE(localHeaderOffset) !== 0x04034b50) {
      continue;
    }
    const localNameLen = zipBuf.readUInt16LE(localHeaderOffset + 26);
    const localExtraLen = zipBuf.readUInt16LE(localHeaderOffset + 28);
    const dataStart = localHeaderOffset + 30 + localNameLen + localExtraLen;
    const dataEnd = dataStart + compressedSize;
    if (dataEnd > zipBuf.length) continue;

    const rawSlice = zipBuf.subarray(dataStart, dataEnd);
    let uncompressed: Buffer;
    if (compressionMethod === 0) {
      uncompressed = Buffer.from(rawSlice);
    } else if (compressionMethod === 8) {
      uncompressed = zlib.inflateRawSync(rawSlice);
    } else {
      continue;
    }

    entries.push({
      name: entryName,
      data: uncompressed,
    });
  }

  return entries;
}

/**
 * Đọc dữ liệu từ file Excel .xlsx (vốn cũng là một file ZIP chứa xl/sharedStrings.xml và xl/worksheets/sheet1.xml)
 */
function parseXlsxBufferToRows(xlsxBuf: Buffer): Array<Record<string, string>> {
  const entries = extractZipEntries(xlsxBuf);
  const sharedStringsEntry = entries.find((e) => e.name.toLowerCase().endsWith("sharedstrings.xml"));
  const sheetEntry =
    entries.find((e) => e.name.toLowerCase().endsWith("worksheets/sheet1.xml")) ||
    entries.find((e) => e.name.toLowerCase().includes("worksheets/sheet"));

  if (!sheetEntry) return [];

  const decodeXmlEntities = (str: string) =>
    str
      .replace(/&lt;/g, "<")
      .replace(/&gt;/g, ">")
      .replace(/&quot;/g, '"')
      .replace(/&apos;/g, "'")
      .replace(/&amp;/g, "&");

  const sharedStrings: string[] = [];
  if (sharedStringsEntry) {
    const xml = sharedStringsEntry.data.toString("utf8");
    const siMatches = xml.match(/<si[\s\S]*?<\/si>/gi) || [];
    for (const si of siMatches) {
      const tMatches = si.match(/<t(?:\s[^>]*)?>([\s\S]*?)<\/t>/gi) || [];
      const combined = tMatches
        .map((t) => decodeXmlEntities(t.replace(/<\/?t(?:\s[^>]*)?>/gi, "")))
        .join("");
      sharedStrings.push(combined);
    }
  }

  const sheetXml = sheetEntry.data.toString("utf8");
  const rowMatches = sheetXml.match(/<row[\s\S]*?<\/row>/gi) || [];
  const matrix: string[][] = [];

  const colLettersToIndex = (letters: string): number => {
    let idx = 0;
    for (let i = 0; i < letters.length; i++) {
      idx = idx * 26 + (letters.charCodeAt(i) - 64);
    }
    return Math.max(0, idx - 1);
  };

  for (const rowXml of rowMatches) {
    const cellMatches = rowXml.match(/<c\b[\s\S]*?(?:\/>|<\/c>)/gi) || [];
    const rowCells: string[] = [];
    for (const cellXml of cellMatches) {
      const refMatch = cellXml.match(/\br="([A-Z]+)\d+"/i);
      const colIdx = refMatch ? colLettersToIndex(refMatch[1].toUpperCase()) : rowCells.length;
      const typeMatch = cellXml.match(/\bt="([^"]+)"/i);
      const cellType = typeMatch ? typeMatch[1] : "";

      let val = "";
      if (cellType === "s") {
        const vMatch = cellXml.match(/<v>(\d+)<\/v>/i);
        const sIdx = vMatch ? Number(vMatch[1]) : -1;
        val = sIdx >= 0 && sIdx < sharedStrings.length ? sharedStrings[sIdx] : "";
      } else if (cellType === "inlineStr") {
        const tMatch = cellXml.match(/<t(?:\s[^>]*)?>([\s\S]*?)<\/t>/i);
        val = tMatch ? decodeXmlEntities(tMatch[1]) : "";
      } else {
        const vMatch = cellXml.match(/<v>([\s\S]*?)<\/v>/i);
        val = vMatch ? decodeXmlEntities(vMatch[1]) : "";
      }
      while (rowCells.length <= colIdx) rowCells.push("");
      rowCells[colIdx] = val.trim();
    }
    if (rowCells.some((c) => c !== "")) {
      matrix.push(rowCells);
    }
  }

  if (matrix.length < 2) return [];
  const headers = matrix[0].map((h) => h.trim());
  const records: Array<Record<string, string>> = [];
  for (let r = 1; r < matrix.length; r++) {
    const row = matrix[r];
    const obj: Record<string, string> = {};
    headers.forEach((h, idx) => {
      if (h) obj[h] = row[idx] ?? "";
    });
    if (Object.values(obj).some((v) => v !== "")) {
      records.push(obj);
    }
  }
  return records;
}

async function verifyAdminOrTeacherSession(req: NextRequest): Promise<{ ok: boolean; status: number; message?: string }> {
  const cookieHeader = req.headers.get("cookie") || "";
  if (!cookieHeader.trim()) {
    return { ok: false, status: 401, message: "Vui lòng đăng nhập tài khoản Quản trị viên hoặc Giảng viên." };
  }
  const candidates = [
    process.env.BACKEND_INTERNAL_URL,
    process.env.NEXT_PUBLIC_API_BASE_URL,
    "http://backend:8080",
    "http://127.0.0.1:8080",
  ].filter((u): u is string => Boolean(u && u.trim()));

  for (const base of candidates) {
    try {
      const res = await fetch(`${base.replace(/\/$/, "")}/api/auth/me`, {
        method: "GET",
        headers: { cookie: cookieHeader, accept: "application/json" },
        cache: "no-store",
      });
      if (res.status === 401 || res.status === 403) {
        return { ok: false, status: res.status, message: "Phiên đăng nhập không hợp lệ hoặc đã hết hạn." };
      }
      if (res.ok) {
        const user = (await res.json()) as { role?: string; roles?: string[] };
        const roleStr = String(user.role || (Array.isArray(user.roles) ? user.roles.join(",") : "")).toUpperCase();
        if (roleStr.includes("ADMIN") || roleStr.includes("TEACHER")) {
          return { ok: true, status: 200 };
        }
        return { ok: false, status: 403, message: "Chỉ Quản trị viên hoặc Giảng viên mới có quyền tải gói dữ liệu." };
      }
    } catch {
      // Thử endpoint tiếp theo
    }
  }
  return { ok: false, status: 401, message: "Không thể xác thực quyền tải tệp với máy chủ." };
}

export async function POST(req: NextRequest) {
  try {
    const authCheck = await verifyAdminOrTeacherSession(req);
    if (!authCheck.ok) {
      return NextResponse.json({ error: authCheck.message || "Không có quyền truy cập." }, { status: authCheck.status });
    }

    const formData = await req.formData();
    const fileEntry = formData.get("file");
    const rawFolder = String(formData.get("folder") || "").trim();
    const cleanFolder = rawFolder ? sanitizeBaseName(rawFolder).toLowerCase() : "";

    if (!fileEntry || !(fileEntry instanceof File)) {
      return NextResponse.json({ error: "Vui lòng chọn tệp .zip hoặc .xlsx để tải lên." }, { status: 400 });
    }

    const originalExt = path.extname(fileEntry.name || "").toLowerCase();
    const fileBuf = Buffer.from(await fileEntry.arrayBuffer());

    // Trường hợp người dùng chọn trực tiếp 1 file Excel .xlsx để đọc danh sách câu hỏi vào form
    if (originalExt === ".xlsx") {
      const rows = parseXlsxBufferToRows(fileBuf);
      return NextResponse.json({
        mode: "xlsx",
        mediaItems: [],
        structuredRows: rows,
      });
    }

    if (originalExt !== ".zip") {
      return NextResponse.json(
        { error: "Chỉ hỗ trợ gói nén .zip (chứa Đề + Audio + Ảnh) hoặc bảng Excel .xlsx." },
        { status: 400 }
      );
    }

    const entries = extractZipEntries(fileBuf);
    const basePublicRoot =
      process.env.MEDIA_ROOT
        ? path.resolve(process.env.MEDIA_ROOT)
        : process.env.MEDIA_DIR
        ? path.resolve(process.env.MEDIA_DIR)
        : path.resolve(process.cwd(), "public");

    const mediaItems: Array<{
      url: string;
      fileName: string;
      mediaType: "audio" | "image";
      sizeBytes: number;
    }> = [];
    let structuredRows: Array<Record<string, unknown>> = [];
    let rawTextContent = "";

    for (const entry of entries) {
      const baseName = path.posix.basename(entry.name);
      const ext = path.posix.extname(baseName).toLowerCase();
      const isAudio = AUDIO_EXTENSIONS.has(ext);
      const isImage = IMAGE_EXTENSIONS.has(ext);

      if (isAudio || isImage) {
        const subFolder = isAudio ? "audio" : "images";
        const cleanBase = sanitizeBaseName(baseName);
        const safeName = cleanFolder ? `${cleanBase}${ext}` : `${Date.now()}-${cleanBase}${ext}`;
        const uploadDir = cleanFolder
          ? path.join(basePublicRoot, "ets_2024_lc", cleanFolder, subFolder)
          : path.join(basePublicRoot, "ets_2024_lc", "uploads", subFolder);
        await fs.promises.mkdir(uploadDir, { recursive: true });
        await fs.promises.writeFile(path.join(uploadDir, safeName), entry.data);

        const publicUrl = cleanFolder
          ? `/ets_2024_lc/${cleanFolder}/${subFolder}/${safeName}`
          : `/ets_2024_lc/uploads/${subFolder}/${safeName}`;

        mediaItems.push({
          url: publicUrl,
          fileName: baseName,
          mediaType: isAudio ? "audio" : "image",
          sizeBytes: entry.data.length,
        });
      } else if (ext === ".xlsx" && structuredRows.length === 0) {
        structuredRows = parseXlsxBufferToRows(entry.data);
      } else if (DATA_EXTENSIONS.has(ext) && structuredRows.length === 0) {
        const text = entry.data.toString("utf8").trim();
        if (ext === ".json") {
          try {
            const parsed = JSON.parse(text);
            const extractFromArray = (arr: Array<Record<string, unknown>>): Array<Record<string, unknown>> => {
              const hasNestedQuestions = arr.some((item) => item && Array.isArray(item.questions));
              if (!hasNestedQuestions) return arr;
              // Nếu file có cả bản ghi DICTATION và UNIT (như ets_2024_test_01_listening.json), chỉ lấy DICTATION để tránh nhân đôi 100 câu
              const hasDictation = arr.some(
                (item) => String(item?.recordType || "").toUpperCase() === "DICTATION"
              );
              const filteredCards = hasDictation
                ? arr.filter((item) => String(item?.recordType || "").toUpperCase() === "DICTATION")
                : arr;
              const flattened: Array<Record<string, unknown>> = [];
              for (const card of filteredCards) {
                if (card && Array.isArray(card.questions)) {
                  const cardPart = card.part;
                  for (const q of card.questions as Array<Record<string, unknown>>) {
                    flattened.push({
                      ...q,
                      part: q.part || cardPart,
                    });
                  }
                }
              }
              return flattened.length > 0 ? flattened : arr;
            };

            if (Array.isArray(parsed)) {
              structuredRows = extractFromArray(parsed as Array<Record<string, unknown>>);
            } else if (parsed && Array.isArray(parsed.questions)) {
              structuredRows = parsed.questions;
            } else if (parsed && Array.isArray(parsed.items)) {
              structuredRows = extractFromArray(parsed.items as Array<Record<string, unknown>>);
            }
          } catch {
            // ignore invalid json
          }
        } else {
          rawTextContent = text;
        }
      }
    }

    return NextResponse.json({
      mode: "zip",
      mediaItems,
      structuredRows,
      rawTextContent,
    });
  } catch (err) {
    return NextResponse.json(
      {
        error: err instanceof Error ? err.message : "Không thể xử lý gói .zip hoặc tệp .xlsx.",
      },
      { status: 500 }
    );
  }
}

