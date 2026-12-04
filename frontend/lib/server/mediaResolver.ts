import fs from "fs";
import path from "path";

export const ALLOWED_MEDIA_ROOTS = [
  path.resolve("E:/data trong dự án forntend"),
  path.resolve("e:/ai_toeic_learning_system/data"),
  path.resolve(process.cwd(), "data"),
  path.resolve(process.cwd(), "../data"),
  path.resolve("E:/Data"),
  process.env.MEDIA_ROOT ? path.resolve(process.env.MEDIA_ROOT) : null,
  process.env.MEDIA_DIR ? path.resolve(process.env.MEDIA_DIR) : null,
  path.resolve(process.cwd(), "public"),
].filter((p): p is string => {
  try {
    return Boolean(p && fs.existsSync(p) && fs.statSync(p).isDirectory());
  } catch {
    return false;
  }
});

export const MEDIA_MIME_MAP: Record<string, string> = {
  ".mp3": "audio/mpeg",
  ".wav": "audio/wav",
  ".ogg": "audio/ogg",
  ".m4a": "audio/mp4",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".png": "image/png",
  ".webp": "image/webp",
  ".svg": "image/svg+xml",
  ".json": "application/json",
  ".pdf": "application/pdf",
};

export function isExistingMediaFile(filePath: string): boolean {
  try {
    return fs.existsSync(filePath) && fs.statSync(filePath).isFile();
  } catch {
    return false;
  }
}

export function resolveMediaFile(relativePath: string, contextYear?: string | null): string | null {
  let cleaned = relativePath.replace(/^(\/|\\)+/, "").replace(/\\/g, "/");
  cleaned = cleaned.replace(/^ets_(\d{4})_lc\//i, "ets_$1/");

  let detectedYear: string | null = null;
  if (contextYear) {
    if (contextYear.includes("2022")) detectedYear = "2022";
    else if (contextYear.includes("2023")) detectedYear = "2023";
    else if (contextYear.includes("2024")) detectedYear = "2024";
  }

  if (!detectedYear) {
    if (cleaned.includes("2022")) detectedYear = "2022";
    else if (cleaned.includes("2023")) detectedYear = "2023";
    else if (cleaned.includes("2024")) detectedYear = "2024";
  }

  const testMatch = cleaned.match(/test[_\s-]*0?(\d+)/i);
  let testFolder = "Test_01";
  let testNum = 1;
  if (testMatch) {
    testNum = parseInt(testMatch[1], 10);
    testFolder = `Test_${String(testNum).padStart(2, "0")}`;
  }

  const filename = path.basename(cleaned);
  if (!filename) return null;

  const candidateNames = new Set<string>([filename]);
  const talkMatch = filename.match(/^talk(\d+)\.mp3$/i);
  if (talkMatch) {
    const tNum = parseInt(talkMatch[1], 10);
    candidateNames.add(`p4_t${tNum}.mp3`);
    const qStart = 71 + (tNum - 1) * 3;
    candidateNames.add(`q${qStart}_${qStart + 2}.mp3`);
  }
  const p4Match = filename.match(/^p4_t(\d+)\.mp3$/i);
  if (p4Match) {
    const tNum = parseInt(p4Match[1], 10);
    candidateNames.add(`talk${tNum}.mp3`);
    const qStart = 71 + (tNum - 1) * 3;
    candidateNames.add(`q${qStart}_${qStart + 2}.mp3`);
  }
  const qMatch = filename.match(/^q(\d+)_(\d+)\.(mp3|jpg|png)$/i);
  if (qMatch) {
    const qStart = parseInt(qMatch[1], 10);
    const qEnd = parseInt(qMatch[2], 10);
    const ext = qMatch[3].toLowerCase();
    if (ext === "mp3") {
      if (qStart >= 71) {
        const tNum = Math.floor((qStart - 71) / 3) + 1;
        candidateNames.add(`p4_t${tNum}.mp3`);
        candidateNames.add(`talk${tNum}.mp3`);
      } else if (qStart >= 32) {
        const cNum = Math.floor((qStart - 32) / 3) + 1;
        candidateNames.add(`c${cNum}.mp3`);
      }
    } else {
      candidateNames.add(`g${qStart}_${qEnd}.${ext}`);
    }
  }
  const cMatch = filename.match(/^c(\d+)\.mp3$/i);
  if (cMatch) {
    const cNum = parseInt(cMatch[1], 10);
    const qStart = 32 + (cNum - 1) * 3;
    candidateNames.add(`q${qStart}_${qStart + 2}.mp3`);
  }
  if (filename.toLowerCase().includes("part1_test")) {
    candidateNames.add("q1.mp3");
  }

  const candidateNamesList = Array.from(candidateNames);

  const candidateYearFolders: string[] = [];
  if (detectedYear) {
    candidateYearFolders.push(`ets_${detectedYear}`, `ETS ${detectedYear}`);
  } else {
    candidateYearFolders.push("ets_2024", "ETS 2024", "ets_2023", "ETS 2023", "ets_2022", "ETS 2022");
  }

  for (const root of ALLOWED_MEDIA_ROOTS) {
    const pDirect = path.resolve(root, cleaned);
    if (isExistingMediaFile(pDirect)) {
      return pDirect;
    }

    for (const yrFolder of candidateYearFolders) {
      for (const fn of candidateNamesList) {
        const searchPaths = [
          path.resolve(root, yrFolder, "Audio_Cat_Tung_Cau", testFolder, fn),
          path.resolve(root, yrFolder, "Audio_Cat_Tung_Cau", `test_${testNum}`, fn),
          path.resolve(root, yrFolder, "audio", fn),
          path.resolve(root, yrFolder, "AUDIO", fn),
          path.resolve(root, yrFolder, testFolder, fn),
          path.resolve(root, yrFolder, `test_${testNum}`, fn),
        ];

        for (const sp of searchPaths) {
          if (isExistingMediaFile(sp)) return sp;
        }

        const testDir = path.resolve(root, yrFolder, "Audio_Cat_Tung_Cau", testFolder);
        if (fs.existsSync(testDir) && fs.statSync(testDir).isDirectory()) {
          try {
            const files = fs.readdirSync(testDir);
            const lowerName = fn.toLowerCase();
            const found = files.find((f) => f.toLowerCase() === lowerName);
            if (found) {
              const finalPath = path.resolve(testDir, found);
              if (isExistingMediaFile(finalPath)) return finalPath;
            }
          } catch {}
        }
      }
    }
  }

  const publicRoot = path.resolve(process.cwd(), "public");
  const publicSearchDirs = [
    path.resolve(publicRoot, "ets_2024_lc", `test_${testNum}`),
    path.resolve(publicRoot, "ets_2024_lc", `test_${testNum}`, "audio"),
    path.resolve(publicRoot, "ets_2024_lc", `test_${testNum}`, "images"),
    path.resolve(publicRoot, "ets_2024_lc", "uploads", "audio"),
    path.resolve(publicRoot, "ets_2024_lc", "uploads", "images"),
    path.resolve(publicRoot, "ets_2024_lc", "audio"),
    path.resolve(publicRoot, "audio"),
  ];

  for (const dir of publicSearchDirs) {
    for (const fn of candidateNamesList) {
      const candidatePath = path.resolve(dir, fn);
      if (isExistingMediaFile(candidatePath)) {
        return candidatePath;
      }
    }
  }

  return null;
}

export function verifyMediaUrlExistsOnServer(rawUrl: string, contextYear?: string | null): boolean {
  const base = (rawUrl || "").trim().split("#")[0].split("?")[0].trim();
  if (!base) return false;

  if (/^(blob:|data:|https?:\/\/)/i.test(base)) {
    return true;
  }

  // Relative paths without leading slash (e.g., "gfhgf" or un-uploaded "q1.mp3") cannot resolve on pages
  if (!base.startsWith("/")) {
    return false;
  }

  let decoded = base;
  try {
    decoded = decodeURIComponent(base);
  } catch {
    decoded = base;
  }

  // Prevent path traversal
  if (decoded.includes("..")) {
    return false;
  }

  const publicDirect = path.resolve(process.cwd(), "public", decoded.replace(/^\/+/, ""));
  if (isExistingMediaFile(publicDirect)) {
    return true;
  }

  const mediaRelative = decoded.replace(/^\/api\/media\//i, "").replace(/^\/+/, "");
  const resolved = resolveMediaFile(mediaRelative, contextYear);
  return Boolean(resolved && isExistingMediaFile(resolved));
}

