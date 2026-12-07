import { apiRequest, writeAuthRequest } from './client';
import type {
  DictationCardData,
  DictationQuestion,
  LevelCategoryCardData,
  TranscriptSegment,
} from '@/app/admin/content/listening/types';

export async function fetchListeningCards(): Promise<DictationCardData[]> {
  const cards = await apiRequest<DictationCardData[]>('/api/listening/cards');
  if (!Array.isArray(cards)) throw new Error('Dữ liệu bài nghe từ máy chủ không hợp lệ.');
  return cards;
}

export async function fetchAdminListeningCards(): Promise<DictationCardData[]> {
  const cards = await apiRequest<DictationCardData[]>('/api/admin/listening/cards');
  if (!Array.isArray(cards)) throw new Error('Dữ liệu bài nghe từ máy chủ không hợp lệ.');
  return cards;
}

export async function fetchListeningCard(cardId: string): Promise<DictationCardData> {
  return apiRequest<DictationCardData>(`/api/listening/cards/${cardId}`);
}

export async function fetchListeningUnits(): Promise<LevelCategoryCardData[]> {
  const units = await apiRequest<LevelCategoryCardData[]>('/api/listening/units');
  if (!Array.isArray(units)) throw new Error('Dữ liệu chủ điểm nghe từ máy chủ không hợp lệ.');
  return units;
}

export async function fetchAdminListeningUnits(): Promise<LevelCategoryCardData[]> {
  const units = await apiRequest<LevelCategoryCardData[]>('/api/admin/listening/units');
  if (!Array.isArray(units)) throw new Error('Dữ liệu chủ điểm nghe từ máy chủ không hợp lệ.');
  return units;
}

export type ListeningCardRequest = {
  title: string;
  testNumber: number;
  part: DictationCardData['part'];
  year: DictationCardData['year'];
  totalQuestions: number;
  audioUrl: string;
  fullTranscript: string;
  vietnameseTranslation: string;
  questions?: DictationQuestion[];
  contentStatus?: 'DRAFT' | 'PUBLISHED';
};

export async function createListeningCard(request: ListeningCardRequest): Promise<DictationCardData> {
  return writeAuthRequest<DictationCardData>('POST', '/api/admin/listening/cards', request);
}

export async function updateListeningCard(cardId: string, request: ListeningCardRequest): Promise<DictationCardData> {
  return writeAuthRequest<DictationCardData>('PUT', `/api/admin/listening/cards/${cardId}`, request);
}

export async function updateListeningCardStatus(
  cardId: string,
  contentStatus: 'DRAFT' | 'PUBLISHED'
): Promise<DictationCardData> {
  return writeAuthRequest<DictationCardData>('PATCH', `/api/admin/listening/cards/${cardId}/status`, {
    contentStatus,
  });
}

export async function deleteListeningCard(cardId: string): Promise<void> {
  await writeAuthRequest<void>('DELETE', `/api/admin/listening/cards/${cardId}`);
}

export type ListeningUnitRequest = Pick<LevelCategoryCardData,
  'part' | 'type' | 'title' | 'totalQuestions' | 'theorySummary' | 'rules' | 'vocabBag' | 'questions'
> & { targetLevel?: string; contentStatus?: 'DRAFT' | 'PUBLISHED' };

export async function createListeningUnit(request: ListeningUnitRequest): Promise<LevelCategoryCardData> {
  return writeAuthRequest<LevelCategoryCardData>('POST', '/api/admin/listening/units', request);
}

export async function updateListeningUnit(unitId: string, request: ListeningUnitRequest): Promise<LevelCategoryCardData> {
  return writeAuthRequest<LevelCategoryCardData>('PUT', `/api/admin/listening/units/${unitId}`, request);
}

export async function updateListeningUnitStatus(
  unitId: string,
  contentStatus: 'DRAFT' | 'PUBLISHED'
): Promise<LevelCategoryCardData> {
  return writeAuthRequest<LevelCategoryCardData>('PATCH', `/api/admin/listening/units/${unitId}/status`, {
    contentStatus,
  });
}

export async function deleteListeningUnit(unitId: string): Promise<void> {
  await writeAuthRequest<void>('DELETE', `/api/admin/listening/units/${unitId}`);
}

export interface UploadedMediaItem {
  url: string;
  fileName: string;
  mediaType: 'audio' | 'image';
  sizeBytes: number;
}

export async function uploadListeningMediaFile(
  file: File,
  options?: { folder?: string; keepCleanName?: boolean }
): Promise<UploadedMediaItem> {
  const formData = new FormData();
  formData.append('file', file);
  if (options?.folder) formData.append('folder', options.folder);
  if (options?.keepCleanName) formData.append('keepCleanName', 'true');
  const res = await fetch('/api/media/upload', {
    method: 'POST',
    body: formData,
  });
  const payload = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(payload?.error || 'Không thể tải tệp media lên máy chủ.');
  }
  return payload;
}

export async function uploadListeningMediaBatch(
  files: File[],
  options?: { folder?: string; keepCleanName?: boolean }
): Promise<UploadedMediaItem[]> {
  if (files.length === 0) return [];
  const formData = new FormData();
  for (const f of files) {
    formData.append('files', f);
  }
  if (options?.folder) formData.append('folder', options.folder);
  if (options?.keepCleanName) formData.append('keepCleanName', 'true');
  const res = await fetch('/api/media/upload', {
    method: 'POST',
    body: formData,
  });
  const payload = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(payload?.error || 'Không thể tải danh sách tệp media lên máy chủ.');
  }
  if (Array.isArray(payload?.items)) {
    return payload.items as UploadedMediaItem[];
  }
  if (payload?.url) {
    return [payload as UploadedMediaItem];
  }
  return [];
}

/**
 * Đọc tổng thời lượng (giây) của file Audio bằng thẻ HTML5 <audio> (không giải mã toàn bộ PCM vào RAM),
 * hoạt động cực nhanh kể cả với file MP3 dài 45–90 phút hoặc mã hóa VBR/header đặc biệt.
 */
function getAudioDurationViaHtmlElement(file: File): Promise<number> {
  return new Promise((resolve, reject) => {
    if (typeof window === 'undefined') {
      reject(new Error('Không thể đọc thời lượng âm thanh ngoài trình duyệt.'));
      return;
    }
    const objectUrl = URL.createObjectURL(file);
    const audio = new Audio();
    audio.preload = 'metadata';
    const cleanup = () => {
      URL.revokeObjectURL(objectUrl);
      audio.onloadedmetadata = null;
      audio.onerror = null;
    };
    const timer = window.setTimeout(() => {
      cleanup();
      reject(new Error('Hết thời gian đọc thời lượng tệp âm thanh.'));
    }, 10000);

    audio.onloadedmetadata = () => {
      window.clearTimeout(timer);
      const dur = audio.duration;
      cleanup();
      if (Number.isFinite(dur) && dur > 0) {
        resolve(dur);
      } else {
        reject(new Error('Không xác định được thời lượng của tệp âm thanh này.'));
      }
    };
    audio.onerror = () => {
      window.clearTimeout(timer);
      cleanup();
      reject(new Error('Trình duyệt không thể phát định dạng âm thanh này. Hãy kiểm tra lại tệp .mp3/.wav.'));
    };
    audio.src = objectUrl;
  });
}

function buildEvenAudioSlices(totalDuration: number, count: number): Array<{ startTime: number; endTime: number }> {
  const safeDur = Math.max(1, totalDuration);
  const slices: Array<{ startTime: number; endTime: number }> = [];
  for (let i = 0; i < count; i++) {
    const s = Math.round(((safeDur * i) / count) * 10) / 10;
    const e = Math.round(Math.max(s + 0.5, (safeDur * (i + 1)) / count) * 10) / 10;
    slices.push({ startTime: s, endTime: e });
  }
  return slices;
}

/**
 * Tự động phân tích 1 file Audio dài chưa cắt trên trình duyệt (Web Audio API)
 * để tìm các khoảng lặng giữa các câu / đoạn hội thoại và chia thành targetSlices đoạn (startTime, endTime).
 * Tự động fallback sang đọc thời lượng HTML5 <audio> khi file quá lớn (>20MB) hoặc MP3 VBR không giải mã được PCM.
 */
export async function detectAudioSlicesInBrowser(
  file: File,
  targetSlices: number
): Promise<Array<{ startTime: number; endTime: number }>> {
  const count = Math.max(1, targetSlices);
  const MAX_PCM_DECODE_BYTES = 20 * 1024 * 1024; // >20MB dễ tràn RAM khi decodeAudioData thành Float32 PCM

  // Với file rất lớn (>20MB, VD cả đề TOEIC 45 phút), dùng thẳng HTML5 <audio> lấy thời lượng và chia đều tức thì
  if (file.size > MAX_PCM_DECODE_BYTES) {
    const dur = await getAudioDurationViaHtmlElement(file);
    return buildEvenAudioSlices(dur, count);
  }

  const AudioCtx =
    typeof window !== 'undefined'
      ? window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext
      : undefined;

  if (!AudioCtx) {
    const dur = await getAudioDurationViaHtmlElement(file);
    return buildEvenAudioSlices(dur, count);
  }

  const arrayBuffer = await file.arrayBuffer();
  const ctx = new AudioCtx();
  try {
    let audioBuffer: AudioBuffer;
    try {
      audioBuffer = await ctx.decodeAudioData(arrayBuffer.slice(0));
    } catch {
      // Fallback an toàn khi gặp MP3 VBR / header ID3 lạ khiến decodeAudioData báo "Unable to decode audio data"
      const dur = await getAudioDurationViaHtmlElement(file);
      return buildEvenAudioSlices(dur, count);
    }

    const totalDuration = Math.max(1, audioBuffer.duration);
    if (count === 1) {
      return [{ startTime: 0, endTime: Math.round(totalDuration * 10) / 10 }];
    }

    const sampleRate = audioBuffer.sampleRate;
    const channelData = audioBuffer.getChannelData(0);
    const windowSec = 0.1; // 100ms
    const windowSamples = Math.max(1, Math.floor(sampleRate * windowSec));
    const numWindows = Math.floor(channelData.length / windowSamples);

    const rmsList: number[] = new Array(numWindows);
    let maxRms = 0.0001;
    for (let w = 0; w < numWindows; w++) {
      let sumSq = 0;
      const offset = w * windowSamples;
      for (let i = 0; i < windowSamples; i += 4) {
        const s = channelData[offset + i] || 0;
        sumSq += s * s;
      }
      const rms = Math.sqrt(sumSq / Math.max(1, Math.ceil(windowSamples / 4)));
      rmsList[w] = rms;
      if (rms > maxRms) maxRms = rms;
    }

    const silenceThreshold = maxRms * 0.075;
    // Bỏ qua khoảng lặng ở 2s đầu và 2s cuối file
    const minWindow = Math.floor(2.0 / windowSec);
    const maxWindow = Math.max(minWindow + 1, numWindows - Math.floor(2.0 / windowSec));

    interface SilenceGap {
      startSec: number;
      endSec: number;
      midSec: number;
      durationSec: number;
    }
    const gaps: SilenceGap[] = [];
    let gapStart = -1;
    for (let w = minWindow; w < maxWindow; w++) {
      if (rmsList[w] <= silenceThreshold) {
        if (gapStart === -1) gapStart = w;
      } else if (gapStart !== -1) {
        const durWindows = w - gapStart;
        const durSec = durWindows * windowSec;
        if (durSec >= 0.9) {
          const sSec = gapStart * windowSec;
          const eSec = w * windowSec;
          gaps.push({
            startSec: sSec,
            endSec: eSec,
            midSec: (sSec + eSec) / 2,
            durationSec: durSec,
          });
        }
        gapStart = -1;
      }
    }

    const neededSplits = count - 1;
    let splitPoints: number[] = [];

    if (gaps.length >= neededSplits) {
      // Chọn các khoảng lặng dài nhất nhưng cách nhau tối thiểu (totalDuration / count) * 0.35 giây
      const minSpacing = Math.max(2.5, (totalDuration / count) * 0.35);
      const sortedByDuration = [...gaps].sort((a, b) => b.durationSec - a.durationSec);
      const chosen: SilenceGap[] = [];
      for (const candidate of sortedByDuration) {
        if (chosen.length >= neededSplits) break;
        const tooClose = chosen.some((c) => Math.abs(c.midSec - candidate.midSec) < minSpacing);
        if (!tooClose) {
          chosen.push(candidate);
        }
      }
      if (chosen.length === neededSplits) {
        splitPoints = chosen.map((c) => c.midSec).sort((a, b) => a - b);
      }
    }

    // Fallback: nếu file có nhạc nền hoặc không đủ khoảng lặng rõ rệt, chia đều hoặc bám điểm lặng gần nhất với mốc chia đều
    if (splitPoints.length !== neededSplits) {
      splitPoints = [];
      for (let i = 1; i <= neededSplits; i++) {
        const idealSec = (totalDuration * i) / count;
        const nearbyGap = gaps.find((g) => Math.abs(g.midSec - idealSec) <= (totalDuration / count) * 0.25);
        splitPoints.push(nearbyGap ? nearbyGap.midSec : idealSec);
      }
      splitPoints.sort((a, b) => a - b);
    }

    const bounds = [0, ...splitPoints, totalDuration];
    const slices: Array<{ startTime: number; endTime: number }> = [];
    for (let i = 0; i < count; i++) {
      const s = Math.round(bounds[i] * 10) / 10;
      const e = Math.round(Math.max(s + 0.5, bounds[i + 1]) * 10) / 10;
      slices.push({ startTime: s, endTime: e });
    }
    return slices;
  } finally {
    void ctx.close().catch(() => {});
  }
}

export interface ImportedPackageResponse {
  mode: 'zip' | 'xlsx';
  mediaItems: UploadedMediaItem[];
  structuredRows: Array<Record<string, unknown>>;
  rawTextContent?: string;
}

export async function uploadListeningPackageOrExcel(
  file: File,
  folder?: string
): Promise<ImportedPackageResponse> {
  const formData = new FormData();
  formData.append('file', file);
  if (folder) formData.append('folder', folder);
  const res = await fetch('/api/media/import-package', {
    method: 'POST',
    body: formData,
  });
  const payload = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(payload?.error || 'Không thể xử lý gói .zip hoặc tệp Excel .xlsx.');
  }
  return payload as ImportedPackageResponse;
}

export interface AiListeningAssistResponse {
  transcript?: string;
  vietnameseTranslation: string;
  question?: string;
  options?: { A: string; B: string; C: string; D: string };
  optionTranslations?: { A: string; B: string; C: string; D: string };
  correctAnswer?: 'A' | 'B' | 'C' | 'D';
  answerConfidenceNote?: string;
  explanation: string;
  trapNote: string;
  source: string;
}

export async function requestAiListeningAssist(req: {
  part: string;
  transcript: string;
  segments?: string[];
  knownAnswerSentenceHint?: string;
  question?: string;
  options?: { A?: string; B?: string; C?: string; D?: string };
  correctAnswer?: string;
  autoDetectAnswer?: boolean;
  hasImage?: boolean;
}): Promise<AiListeningAssistResponse> {
  const res = await fetch('/api/listening/ai-assist', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(req),
  });
  const payload = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(payload?.error || 'AI không thể phân tích nội dung lúc này.');
  }
  return payload as AiListeningAssistResponse;
}

let cachedClipClassifierPromise: Promise<
  (
    image: string,
    candidateLabels: string[]
  ) => Promise<Array<{ label: string; score: number }>>
> | null = null;
let isClipClassifierReady = false;

export function isPart1VisionModelReady(): boolean {
  return isClipClassifierReady;
}

/**
 * Dùng mô hình AI Vision (CLIP zero-shot) ngay trên trình duyệt để đối chiếu bức tranh Part 1
 * với 4 câu mô tả A, B, C, D và chọn ra đáp án khớp hình ảnh nhất (0đ token).
 */
export async function predictPart1AnswerFromImageInBrowser(
  imageUrl: string,
  options: { A?: string; B?: string; C?: string; D?: string },
  onProgress?: (statusText: string) => void
): Promise<{ bestKey: 'A' | 'B' | 'C' | 'D'; confidencePercent: number } | null> {
  if (typeof window === 'undefined') return null;
  const cleanImg = (imageUrl || '').trim().split('#')[0].trim();
  if (!cleanImg || !isSyntacticallyValidMediaUrl(cleanImg)) return null;

  const entries = (['A', 'B', 'C', 'D'] as const)
    .map((k) => ({ key: k, text: (options[k] || '').trim() }))
    .filter((item) => item.text.length > 0);
  if (entries.length < 2) return null;

  try {
    onProgress?.('Đang tải AI Vision (CLIP) để nhìn bức tranh Part 1 và chấm đáp án A/B/C/D...');
    if (!cachedClipClassifierPromise) {
      const transformersUrl = 'https://cdn.jsdelivr.net/npm/@xenova/transformers@2.17.2';
      cachedClipClassifierPromise = import(/* webpackIgnore: true */ transformersUrl).then(
        async (mod: {
          pipeline: (
            task: string,
            model: string,
            opts?: Record<string, unknown>
          ) => Promise<
            (
              image: string,
              candidateLabels: string[]
            ) => Promise<Array<{ label: string; score: number }>>
          >;
          env: { allowLocalModels: boolean; useBrowserCache: boolean };
        }) => {
          mod.env.allowLocalModels = false;
          mod.env.useBrowserCache = true;
          const loaded = await mod.pipeline(
            'zero-shot-image-classification',
            'Xenova/clip-vit-base-patch32',
            { quantized: true }
          );
          isClipClassifierReady = true;
          return loaded;
        }
      );
    }

    const classifier = await cachedClipClassifierPromise;
    const fullImgUrl = cleanImg.startsWith('/')
      ? `${window.location.origin}${cleanImg}`
      : cleanImg;

    onProgress?.('AI Vision đang đối chiếu chi tiết trong tranh với 4 phương án A, B, C, D...');
    const results = await classifier(
      fullImgUrl,
      entries.map((e) => e.text)
    );
    if (!Array.isArray(results) || results.length === 0) return null;

    const top = results[0];
    const matched = entries.find((e) => e.text === top.label);
    if (!matched) return null;

    return {
      bestKey: matched.key,
      confidencePercent: Math.round((top.score || 0) * 100),
    };
  } catch (err) {
    console.warn('CLIP Vision Part 1 matching skipped:', err);
    cachedClipClassifierPromise = null;
    return null;
  }
}

function getAudioDurationFromUrl(url: string): Promise<number> {
  return new Promise((resolve, reject) => {
    if (typeof window === 'undefined') {
      reject(new Error('Không thể đọc thời lượng ngoài trình duyệt.'));
      return;
    }
    const audio = new Audio();
    audio.preload = 'metadata';
    const timer = window.setTimeout(() => {
      audio.onloadedmetadata = null;
      audio.onerror = null;
      reject(new Error('Hết thời gian đọc thời lượng tệp âm thanh.'));
    }, 10000);
    audio.onloadedmetadata = () => {
      window.clearTimeout(timer);
      const d = audio.duration;
      audio.onloadedmetadata = null;
      audio.onerror = null;
      if (Number.isFinite(d) && d > 0) resolve(d);
      else reject(new Error('Không xác định được thời lượng tệp âm thanh.'));
    };
    audio.onerror = () => {
      window.clearTimeout(timer);
      audio.onloadedmetadata = null;
      audio.onerror = null;
      reject(new Error('Không thể tải metadata của tệp âm thanh.'));
    };
    audio.src = url;
  });
}

/**
 * Tìm vị trí frame MP3 hợp lệ đầu tiên (bỏ qua thẻ ID3v2 hoặc byte rác ở đầu file khiến decodeAudioData lỗi)
 */
function stripLeadingId3OrFindMp3Sync(buf: ArrayBuffer): ArrayBuffer {
  const bytes = new Uint8Array(buf);
  let startOffset = 0;
  // Kiểm tra ID3v2 header ("ID3")
  if (bytes.length > 10 && bytes[0] === 0x49 && bytes[1] === 0x44 && bytes[2] === 0x33) {
    const id3Size =
      ((bytes[6] & 0x7f) << 21) |
      ((bytes[7] & 0x7f) << 14) |
      ((bytes[8] & 0x7f) << 7) |
      (bytes[9] & 0x7f);
    startOffset = Math.min(bytes.length, 10 + id3Size);
  }
  // Quét tìm frame sync MP3 (0xFF followed by 0xE0..0xFF)
  const searchLimit = Math.min(bytes.length - 1, startOffset + 65536);
  for (let i = startOffset; i < searchLimit; i++) {
    if (bytes[i] === 0xff && (bytes[i + 1] & 0xe0) === 0xe0) {
      return buf.slice(i);
    }
  }
  return startOffset > 0 && startOffset < bytes.length ? buf.slice(startOffset) : buf;
}

type WhisperTranscriberFn = (
  audio: Float32Array,
  params?: Record<string, unknown>
) => Promise<{
  text?: string;
  chunks?: Array<{ text?: string; timestamp?: [number, number | null] }>;
}>;

let cachedWhisperTranscriberPromise: Promise<WhisperTranscriberFn> | null = null;
const whisperResultMemoryCache = new Map<
  string,
  { fullTranscript: string; durationSeconds: number; segments: TranscriptSegment[] }
>();

function getOrLoadWhisperTranscriber(): Promise<WhisperTranscriberFn> {
  if (!cachedWhisperTranscriberPromise) {
    const transformersUrl = 'https://cdn.jsdelivr.net/npm/@xenova/transformers@2.17.2';
    cachedWhisperTranscriberPromise = import(/* webpackIgnore: true */ transformersUrl)
      .then(
        async (transformers: {
          pipeline: (
            task: string,
            model: string,
            opts?: Record<string, unknown>
          ) => Promise<WhisperTranscriberFn>;
          env: {
            allowLocalModels: boolean;
            useBrowserCache: boolean;
            backends?: {
              onnx?: { wasm?: { simd?: boolean; numThreads?: number } };
            };
          };
        }) => {
          transformers.env.allowLocalModels = false;
          transformers.env.useBrowserCache = true;
          if (transformers.env.backends?.onnx?.wasm) {
            transformers.env.backends.onnx.wasm.simd = true;
            if (typeof window !== 'undefined' && window.crossOriginIsolated) {
              transformers.env.backends.onnx.wasm.numThreads = Math.min(
                4,
                navigator.hardwareConcurrency || 2
              );
            }
          }
          return transformers.pipeline('automatic-speech-recognition', 'Xenova/whisper-tiny.en', {
            quantized: true,
          });
        }
      )
      .catch((err) => {
        cachedWhisperTranscriberPromise = null;
        throw err;
      });
  }
  return cachedWhisperTranscriberPromise;
}

/**
 * Khởi động ngầm mô hình Whisper ngay khi Admin mở cửa sổ Tạo/Sửa bài nghe,
 * giúp lần bấm nút AI đầu tiên phản hồi tức thì (không mất 4–6 giây nạp lại ONNX).
 */
export function warmupWhisperModelInBrowser(): void {
  if (typeof window === 'undefined' || cachedWhisperTranscriberPromise) return;
  const trigger = () => {
    void getOrLoadWhisperTranscriber().catch(() => {});
  };
  if ('requestIdleCallback' in window) {
    (window as Window & { requestIdleCallback: (cb: () => void) => number }).requestIdleCallback(
      trigger
    );
  } else {
    setTimeout(trigger, 500);
  }
}

/**
 * Nhận diện giọng nói tiếng Anh trực tiếp từ URL Audio hoặc File Audio bằng mô hình Whisper (Transformers.js WebAssembly)
 * và trả về cả toàn bộ Transcript lẫn từng đoạn Timestamp (segments).
 */
export async function transcribeAudioWithWhisperInBrowser(
  audioSource: File | string,
  onProgress?: (statusText: string) => void
): Promise<{
  fullTranscript: string;
  durationSeconds: number;
  segments: TranscriptSegment[];
}> {
  if (typeof audioSource === 'string') {
    const cacheKey = audioSource.trim();
    const cachedHit = whisperResultMemoryCache.get(cacheKey);
    if (cachedHit) {
      onProgress?.('Đã lấy ngay lời thoại từ bộ nhớ đệm Audio siêu tốc!');
      return cachedHit;
    }
  }

  onProgress?.('Đang giải mã sóng âm 16kHz & nạp bộ nhớ AI Whisper...');
  let clipStart: number | undefined;
  let clipEnd: number | undefined;
  let cleanUrl = '';
  let arrayBuffer: ArrayBuffer;

  if (typeof audioSource === 'string') {
    const hashIdx = audioSource.indexOf('#');
    cleanUrl = hashIdx === -1 ? audioSource.trim() : audioSource.slice(0, hashIdx).trim();
    if (hashIdx !== -1) {
      const frag = audioSource.slice(hashIdx + 1);
      const m = frag.match(/^t=(\d+(?:\.\d+)?)(?:,(\d+(?:\.\d+)?))?/i);
      if (m) {
        clipStart = Math.max(0, Number(m[1]) || 0);
        if (m[2] !== undefined) {
          const parsedEnd = Number(m[2]);
          if (Number.isFinite(parsedEnd) && parsedEnd > clipStart) clipEnd = parsedEnd;
        }
      }
    }

    const res = await fetch(cleanUrl);
    if (!res.ok) {
      throw new Error('Không thể tải tệp âm thanh từ máy chủ để AI nhận diện giọng nói.');
    }
    const contentType = (res.headers.get('content-type') || '').toLowerCase();
    if (contentType.includes('text/html') || contentType.includes('application/json')) {
      throw new Error('Đường dẫn Audio URL không trỏ đến tệp âm thanh hợp lệ (máy chủ trả về HTML/JSON).');
    }
    arrayBuffer = await res.arrayBuffer();
  } else {
    arrayBuffer = await audioSource.arrayBuffer();
  }

  // Nếu file dài (>15MB) và có mốc #t=start,end, cắt sẵn đúng vùng byte của đoạn câu trước khi decodeAudioData
  const MAX_DIRECT_DECODE_BYTES = 15 * 1024 * 1024;
  let alreadyByteSliced = false;
  if (arrayBuffer.byteLength > MAX_DIRECT_DECODE_BYTES) {
    if (clipStart !== undefined && clipEnd !== undefined && clipEnd > clipStart) {
      const sliceDuration = clipEnd - clipStart;
      if (sliceDuration > 300) {
        throw new Error(
          `Đoạn âm thanh cần AI nghe đang dài ${Math.round(sliceDuration / 60)} phút (quá lớn để giải mã trên trình duyệt). Hãy chỉnh mốc #t=start,end dưới 5 phút hoặc dùng file âm thanh đã cắt theo từng câu.`
        );
      }
      const totalDur = cleanUrl
        ? await getAudioDurationFromUrl(cleanUrl).catch(() => 0)
        : 0;
      if (totalDur > 0) {
        const startRatio = Math.max(0, (clipStart - 0.5) / totalDur);
        const endRatio = Math.min(1, (clipEnd + 0.5) / totalDur);
        const startByte = Math.floor(arrayBuffer.byteLength * startRatio);
        const endByte = Math.min(arrayBuffer.byteLength, Math.ceil(arrayBuffer.byteLength * endRatio));
        arrayBuffer = stripLeadingId3OrFindMp3Sync(arrayBuffer.slice(startByte, endByte));
        alreadyByteSliced = true;
      }
    } else {
      throw new Error(
        `Tệp âm thanh quá lớn (${(arrayBuffer.byteLength / (1024 * 1024)).toFixed(1)} MB) để AI tự nghe toàn bộ trong 1 lần trên trình duyệt. Hãy dùng file từng câu (<15 MB) hoặc chia mốc #t=start,end ngắn hơn cho từng câu trước khi bấm AI.`
      );
    }
  }

  // Giải mã về PCM 16000Hz mono cho mô hình Whisper
  const OfflineCtx =
    typeof window !== 'undefined'
      ? window.OfflineAudioContext ||
        (window as unknown as { webkitOfflineAudioContext: typeof OfflineAudioContext }).webkitOfflineAudioContext
      : undefined;
  const AudioCtx =
    typeof window !== 'undefined'
      ? window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext
      : undefined;

  if (!AudioCtx || !OfflineCtx) {
    throw new Error('Trình duyệt không hỗ trợ Web Audio API để giải mã âm thanh.');
  }

  const tempCtx = new AudioCtx();
  let decoded: AudioBuffer;
  try {
    try {
      decoded = await tempCtx.decodeAudioData(arrayBuffer.slice(0));
    } catch {
      // Thử lại lần 2 sau khi loại bỏ thẻ ID3v2 / byte thừa ở đầu file MP3
      const cleanedBuffer = stripLeadingId3OrFindMp3Sync(arrayBuffer);
      try {
        decoded = await tempCtx.decodeAudioData(cleanedBuffer.slice(0));
      } catch {
        throw new Error(
          'Trình duyệt không giải mã được tệp âm thanh này sang sóng âm (file quá dài hoặc mã hóa MP3 VBR không chuẩn). Hãy thử với file từng câu (.mp3/.wav chuẩn) hoặc dán sẵn Transcript tiếng Anh rồi bấm nút AI để tự dịch & giải thích.'
        );
      }
    }
  } finally {
    void tempCtx.close().catch(() => {});
  }

  // Nếu file chưa bị cắt byte nhưng có mốc #t=start,end -> chỉ lấy đúng đoạn [clipStart, clipEnd] để AI Whisper nghe
  const sliceStartSec = !alreadyByteSliced && clipStart !== undefined ? Math.min(decoded.duration, clipStart) : 0;
  const sliceEndSec =
    !alreadyByteSliced && clipEnd !== undefined
      ? Math.min(decoded.duration, Math.max(sliceStartSec + 0.5, clipEnd))
      : decoded.duration;
  const effectiveDurSec = Math.max(0.5, sliceEndSec - sliceStartSec);

  const durationSeconds = Math.round(effectiveDurSec * 10) / 10;
  const targetSampleRate = 16000;
  const offlineCtx = new OfflineCtx(1, Math.max(1, Math.ceil(effectiveDurSec * targetSampleRate)), targetSampleRate);
  const sourceNode = offlineCtx.createBufferSource();
  sourceNode.buffer = decoded;
  sourceNode.connect(offlineCtx.destination);
  sourceNode.start(0, sliceStartSec, effectiveDurSec);
  const renderedBuffer = await offlineCtx.startRendering();
  const pcmData = renderedBuffer.getChannelData(0);

  onProgress?.('AI Whisper đang nghe và chép lời thoại kèm mốc thời gian...');
  const transcriber = await getOrLoadWhisperTranscriber();
  const output = await transcriber(
    pcmData,
    durationSeconds > 28
      ? {
          chunk_length_s: 30,
          stride_length_s: 4,
          return_timestamps: true,
        }
      : {
          return_timestamps: true,
        }
  );

  const fullTranscript = (output?.text || '').trim();
  const rawChunks = Array.isArray(output?.chunks) ? output.chunks : [];
  const segments: TranscriptSegment[] = rawChunks
    .map((c, idx) => {
      const start = Math.round((c.timestamp?.[0] ?? 0) * 10) / 10;
      const rawEnd = c.timestamp?.[1] ?? durationSeconds;
      const end = Math.round(Math.max(start + 0.8, rawEnd) * 10) / 10;
      return {
        id: idx + 1,
        startTime: start,
        endTime: end,
        text: (c.text || '').trim(),
        translation: '',
      };
    })
    .filter((s) => Boolean(s.text));

  const finalResult = {
    fullTranscript,
    durationSeconds,
    segments:
      segments.length > 0
        ? segments
        : buildTranscriptSegmentsFromText(fullTranscript, '', durationSeconds),
  };

  if (typeof audioSource === 'string' && fullTranscript) {
    whisperResultMemoryCache.set(audioSource.trim(), finalResult);
  }

  return finalResult;
}

/**
 * Suy luận Part chuẩn của đề thi TOEIC 100 câu theo số thứ tự câu (1-based):
 * Câu 1–6: Part 1 | Câu 7–31: Part 2 | Câu 32–70: Part 3 | Câu 71+: Part 4
 */
export function inferToeicPartByQuestionNumber(qNum1Based: number): DictationQuestion['part'] {
  if (qNum1Based <= 6) return 'Part 1';
  if (qNum1Based <= 31) return 'Part 2';
  if (qNum1Based <= 70) return 'Part 3';
  return 'Part 4';
}

export function resolveQuestionPart(
  rawPart: string | undefined,
  idxZeroBased: number,
  totalCount: number,
  defaultPart: DictationQuestion['part'] | 'ALL'
): DictationQuestion['part'] {
  const cleaned = (rawPart || '').trim().toUpperCase();
  if (cleaned === 'PART 1' || cleaned === 'PART_1' || cleaned === 'P1' || cleaned === '1') return 'Part 1';
  if (cleaned === 'PART 2' || cleaned === 'PART_2' || cleaned === 'P2' || cleaned === '2') return 'Part 2';
  if (cleaned === 'PART 3' || cleaned === 'PART_3' || cleaned === 'P3' || cleaned === '3') return 'Part 3';
  if (cleaned === 'PART 4' || cleaned === 'PART_4' || cleaned === 'P4' || cleaned === '4') return 'Part 4';

  if (defaultPart === 'ALL' || totalCount >= 45) {
    return inferToeicPartByQuestionNumber(idxZeroBased + 1);
  }
  return defaultPart;
}

/**
 * Phân tích văn bản dán nhanh (Quick Paste từ Word / PDF / Bảng Excel TSV) thành danh sách câu hỏi Listening
 */
export function parseQuickPastedListeningQuestions(
  rawText: string,
  part: DictationQuestion['part'] | 'ALL',
  isDictation: boolean
): DictationQuestion[] {
  const trimmed = rawText.trim();
  if (!trimmed) return [];

  // 1. Trường hợp copy từ bảng Excel / Google Sheets (ngăn cách bởi dấu Tab \t)
  const lines = trimmed.split(/\r?\n/).filter((l) => l.trim().length > 0);
  const tabLines = lines.filter((l) => l.includes('\t'));
  if (tabLines.length >= 1) {
    const rows = lines.map((l) => l.split('\t').map((cell) => cell.trim()));
    // Kiểm tra xem dòng đầu có phải dòng tiêu đề không
    const firstRowLower = rows[0].map((c) => c.toLowerCase());
    const hasHeader = firstRowLower.some((c) =>
      ['part', 'phần', 'transcript', 'question', 'audiourl', 'optiona', 'correctanswer', 'lời thoại', 'câu hỏi', 'đáp án'].includes(c)
    );
    const hasPartCol = hasHeader && (firstRowLower[0] === 'part' || firstRowLower[0] === 'phần' || firstRowLower[0] === 'phần thi');
    const dataRows = hasHeader ? rows.slice(1) : rows;
    if (dataRows.length > 0) {
      return dataRows.map((rawCols, idx): DictationQuestion => {
        const rowPart = resolveQuestionPart(
          hasPartCol ? rawCols[0] : undefined,
          idx,
          dataRows.length,
          part
        );
        const cols = hasPartCol ? rawCols.slice(1) : rawCols;
        if (isDictation) {
          // Cột cho Dictation: [Transcript, Bản dịch TV, AudioUrl?, ImageUrl?]
          return {
            id: idx + 1,
            part: rowPart,
            fullTranscript: cols[0] || '',
            vietnameseTranslation: cols[1] || '',
            audioUrl: cols[2] || '',
            imageUrl: cols[3] || '',
            explanation: '',
            segments: buildTranscriptSegmentsFromText(cols[0] || '', cols[1] || ''),
          };
        }
        // Cột cho Luyện nghe: [Câu hỏi/Transcript, Đáp án A, B, C, D, Đáp án đúng, Dịch TV/Giải thích, AudioUrl?, ImageUrl?]
        const qText = cols[0] || '';
        const optA = cols[1] || '';
        const optB = cols[2] || '';
        const optC = cols[3] || '';
        const optD = cols[4] || '';
        const ansRaw = (cols[5] || 'A').toUpperCase().trim();
        const correctAnswer: 'A' | 'B' | 'C' | 'D' = ['A', 'B', 'C', 'D'].includes(ansRaw)
          ? (ansRaw as 'A' | 'B' | 'C' | 'D')
          : 'A';
        const translationOrExp = cols[6] || '';
        const fullTranscript =
          cols[7] || `(${optA ? 'A' : ''}) ${optA} (B) ${optB} (C) ${optC}${optD ? ` (D) ${optD}` : ''}`.trim();
        return {
          id: idx + 1,
          part: rowPart,
          question: qText,
          options: { A: optA, B: optB, C: optC, D: optD },
          optionTranslations: { A: '', B: '', C: '', D: '' },
          correctAnswer,
          fullTranscript,
          vietnameseTranslation: translationOrExp,
          explanation: translationOrExp,
          audioUrl: cols[8] || '',
          imageUrl: cols[9] || '',
        };
      });
    }
  }

  // 2. Trường hợp copy đoạn văn bản từ Word / PDF (chia khối theo Câu 1, Question 1, 1., hoặc dòng trống đôi)
  const blocks = trimmed
    .split(/\n(?=(?:Câu|Question|Q)\s*\d+[\.:\)]|\d{1,3}[\.\)]\s+)/i)
    .map((b) => b.trim())
    .filter(Boolean);

  const effectiveBlocks = blocks.length > 1 ? blocks : trimmed.split(/\r?\n\s*\r?\n+/).map((b) => b.trim()).filter(Boolean);

  return effectiveBlocks.map((block, idx) => {
    const blockLines = block.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    let questionText = '';
    const opts: { A: string; B: string; C: string; D: string } = { A: '', B: '', C: '', D: '' };
    let correctAnswer: 'A' | 'B' | 'C' | 'D' = 'A';
    let transcript = '';
    let translation = '';
    let explanation = '';

    for (const line of blockLines) {
      const optMatch = line.match(/^(?:\(\s*([A-D])\s*\)|([A-D])[\.\)])\s*(.+)$/i);
      const ansMatch = line.match(/^(?:Answer|Correct|Đáp án|Key)\s*[:\-]?\s*\(?([A-D])\)?/i);
      const transMatch = line.match(/^(?:Transcript|Script|Lời thoại)\s*[:\-]\s*(.+)$/i);
      const viMatch = line.match(/^(?:Translation|Dịch|Nghĩa)\s*[:\-]\s*(.+)$/i);
      const expMatch = line.match(/^(?:Explanation|Giải thích)\s*[:\-]\s*(.+)$/i);

      if (ansMatch) {
        correctAnswer = ansMatch[1].toUpperCase() as 'A' | 'B' | 'C' | 'D';
      } else if (transMatch) {
        transcript = transMatch[1].trim();
      } else if (viMatch) {
        translation = viMatch[1].trim();
      } else if (expMatch) {
        explanation = expMatch[1].trim();
      } else if (optMatch) {
        const key = (optMatch[1] || optMatch[2]).toUpperCase() as 'A' | 'B' | 'C' | 'D';
        opts[key] = optMatch[3].trim();
      } else if (!questionText) {
        questionText = line.replace(/^(?:(?:Câu|Question|Q)\s*\d+[\.:\)]|\d{1,3}[\.\)])\s*/i, '').trim();
      } else {
        transcript = transcript ? `${transcript} ${line}` : line;
      }
    }

    if (!transcript) {
      if (opts.A || opts.B || opts.C) {
        transcript = `(A) ${opts.A} (B) ${opts.B} (C) ${opts.C}${opts.D ? ` (D) ${opts.D}` : ''}`.trim();
      } else {
        transcript = questionText;
      }
    }

    const hasOpts = Boolean(opts.A || opts.B || opts.C || opts.D);
    const resolvedBlockPart = resolveQuestionPart(undefined, idx, effectiveBlocks.length, part);
    return {
      id: idx + 1,
      part: resolvedBlockPart,
      audioUrl: '',
      question: isDictation && !hasOpts ? undefined : questionText,
      options: isDictation && !hasOpts ? undefined : opts,
      optionTranslations: isDictation && !hasOpts ? undefined : { A: '', B: '', C: '', D: '' },
      correctAnswer: isDictation && !hasOpts ? undefined : correctAnswer,
      fullTranscript: transcript,
      vietnameseTranslation: translation,
      explanation,
      segments: isDictation ? buildTranscriptSegmentsFromText(transcript, translation) : undefined,
    };
  });
}

/**
 * Chuyển đổi các dòng từ file Excel (.xlsx) hoặc JSON trong gói .zip thành danh sách DictationQuestion
 */
export function mapStructuredRowsToQuestions(
  rows: Array<Record<string, unknown>>,
  part: DictationQuestion['part'] | 'ALL',
  isDictation: boolean
): DictationQuestion[] {
  return rows.map((row, idx) => {
    const getStr = (...keys: string[]): string => {
      for (const k of keys) {
        const foundKey = Object.keys(row).find((rk) => rk.toLowerCase() === k.toLowerCase());
        if (foundKey && row[foundKey] !== undefined && row[foundKey] !== null) {
          return String(row[foundKey]).trim();
        }
      }
      return '';
    };

    const rowPart = resolveQuestionPart(
      getStr('part', 'phan', 'phanThi'),
      idx,
      rows.length,
      part
    );

    const rawOptions = row.options as Record<string, string> | undefined;
    const optA = rawOptions?.A || getStr('optionA', 'A', 'dapAnA');
    const optB = rawOptions?.B || getStr('optionB', 'B', 'dapAnB');
    const optC = rawOptions?.C || getStr('optionC', 'C', 'dapAnC');
    const optD = rawOptions?.D || getStr('optionD', 'D', 'dapAnD');
    const ansRaw = (getStr('correctAnswer', 'answer', 'dapAnDung') || 'A').toUpperCase();
    const correctAnswer: 'A' | 'B' | 'C' | 'D' = ['A', 'B', 'C', 'D'].includes(ansRaw)
      ? (ansRaw as 'A' | 'B' | 'C' | 'D')
      : 'A';

    const transcript =
      getStr('transcript', 'fullTranscript', 'script', 'loiThoai') ||
      (optA || optB ? `(A) ${optA} (B) ${optB} (C) ${optC}${optD ? ` (D) ${optD}` : ''}`.trim() : '');
    const translation = getStr('vietnameseTranslation', 'translation', 'dichNghia');

    // Giữ đáp án A/B/C/D cho cả bài Nghe chép (học viên vừa chép vừa chọn đáp án) nếu file có dữ liệu đáp án
    const hasOptions = Boolean(optA || optB || optC || optD);
    const rawOptTrans = row.optionTranslations as Record<string, string> | undefined;
    return {
      id: idx + 1,
      part: rowPart,
      audioUrl: getStr('audioUrl', 'audio'),
      imageUrl: getStr('imageUrl', 'image'),
      question: getStr('question', 'questionText', 'cauHoi'),
      options: isDictation && !hasOptions ? undefined : { A: optA, B: optB, C: optC, D: optD },
      optionTranslations:
        isDictation && !hasOptions
          ? undefined
          : {
              A: rawOptTrans?.A || getStr('optionTranslationA', 'dichA'),
              B: rawOptTrans?.B || getStr('optionTranslationB', 'dichB'),
              C: rawOptTrans?.C || getStr('optionTranslationC', 'dichC'),
              D: rawOptTrans?.D || getStr('optionTranslationD', 'dichD'),
            },
      correctAnswer: isDictation && !hasOptions ? undefined : correctAnswer,
      fullTranscript: transcript,
      vietnameseTranslation: translation,
      explanation: getStr('explanation', 'giaiThich'),
      trapNote: getStr('trapNote', 'bayDeThi'),
      segments: isDictation ? buildTranscriptSegmentsFromText(transcript, translation) : undefined,
    };
  });
}

/**
 * Tạo bộ đệm file Excel (.xlsx) chuẩn OpenXML ngay trên trình duyệt để giảng viên tải file mẫu .xlsx về điền
 */
export function buildSampleExcelXlsxBlob(headers: string[], rowValues: string[]): Blob {
  const escapeXml = (s: string) =>
    s
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&apos;');

  const colIndexToLetter = (idx: number): string => {
    let n = idx + 1;
    let letters = '';
    while (n > 0) {
      const rem = (n - 1) % 26;
      letters = String.fromCharCode(65 + rem) + letters;
      n = Math.floor((n - 1) / 26);
    }
    return letters;
  };

  const buildRowXml = (cells: string[], rowNum: number) =>
    `<row r="${rowNum}">${cells
      .map(
        (val, cIdx) =>
          `<c r="${colIndexToLetter(cIdx)}${rowNum}" t="inlineStr"><is><t>${escapeXml(val)}</t></is></c>`
      )
      .join('')}</row>`;

  const sheetXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>
    ${buildRowXml(headers, 1)}
    ${buildRowXml(rowValues, 2)}
  </sheetData>
</worksheet>`;

  const workbookXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="TOEIC_Import" sheetId="1" r:id="rId1"/></sheets>
</workbook>`;

  const workbookRelsXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>`;

  const rootRelsXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>`;

  const contentTypesXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>`;

  const encoder = new TextEncoder();
  const files: Array<{ name: string; data: Uint8Array }> = [
    { name: '[Content_Types].xml', data: encoder.encode(contentTypesXml) },
    { name: '_rels/.rels', data: encoder.encode(rootRelsXml) },
    { name: 'xl/workbook.xml', data: encoder.encode(workbookXml) },
    { name: 'xl/_rels/workbook.xml.rels', data: encoder.encode(workbookRelsXml) },
    { name: 'xl/worksheets/sheet1.xml', data: encoder.encode(sheetXml) },
  ];

  // CRC32 table cho định dạng ZIP STORE
  const crcTable = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) {
      c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    crcTable[n] = c >>> 0;
  }
  const crc32 = (buf: Uint8Array): number => {
    let c = 0xffffffff;
    for (let i = 0; i < buf.length; i++) {
      c = crcTable[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
    }
    return (c ^ 0xffffffff) >>> 0;
  };

  const localParts: Uint8Array[] = [];
  const centralParts: Uint8Array[] = [];
  let offset = 0;

  for (const f of files) {
    const nameBytes = encoder.encode(f.name);
    const crc = crc32(f.data);
    const size = f.data.length;

    const localHeader = new Uint8Array(30 + nameBytes.length);
    const lv = new DataView(localHeader.buffer);
    lv.setUint32(0, 0x04034b50, true);
    lv.setUint16(4, 20, true);
    lv.setUint16(6, 0, true);
    lv.setUint16(8, 0, true);
    lv.setUint16(10, 0, true);
    lv.setUint16(12, 0, true);
    lv.setUint32(14, crc, true);
    lv.setUint32(18, size, true);
    lv.setUint32(22, size, true);
    lv.setUint16(26, nameBytes.length, true);
    lv.setUint16(28, 0, true);
    localHeader.set(nameBytes, 30);

    const centralHeader = new Uint8Array(46 + nameBytes.length);
    const cv = new DataView(centralHeader.buffer);
    cv.setUint32(0, 0x02014b50, true);
    cv.setUint16(4, 20, true);
    cv.setUint16(6, 20, true);
    cv.setUint16(8, 0, true);
    cv.setUint16(10, 0, true);
    cv.setUint16(12, 0, true);
    cv.setUint16(14, 0, true);
    cv.setUint32(16, crc, true);
    cv.setUint32(20, size, true);
    cv.setUint32(24, size, true);
    cv.setUint16(28, nameBytes.length, true);
    cv.setUint16(30, 0, true);
    cv.setUint16(32, 0, true);
    cv.setUint16(34, 0, true);
    cv.setUint16(36, 0, true);
    cv.setUint32(38, 0, true);
    cv.setUint32(42, offset, true);
    centralHeader.set(nameBytes, 46);

    localParts.push(localHeader, f.data);
    centralParts.push(centralHeader);
    offset += localHeader.length + size;
  }

  const cdSize = centralParts.reduce((acc, p) => acc + p.length, 0);
  const eocd = new Uint8Array(22);
  const ev = new DataView(eocd.buffer);
  ev.setUint32(0, 0x06054b50, true);
  ev.setUint16(4, 0, true);
  ev.setUint16(6, 0, true);
  ev.setUint16(8, files.length, true);
  ev.setUint16(10, files.length, true);
  ev.setUint32(12, cdSize, true);
  ev.setUint32(16, offset, true);
  ev.setUint16(20, 0, true);

  const totalLen = offset + cdSize + eocd.length;
  const combined = new Uint8Array(totalLen);
  let pos = 0;
  for (const part of [...localParts, ...centralParts, eocd]) {
    combined.set(part, pos);
    pos += part.length;
  }

  return new Blob([combined.buffer], {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  });
}

function tryParseInlineOptionsFromText(text: string): Record<string, string> | undefined {
  const clean = (text || '').replace(/\r?\n/g, ' ').trim();
  const mA = clean.search(/\(\s*A\s*\)/i);
  const mB = clean.search(/\(\s*B\s*\)/i);
  const mC = clean.search(/\(\s*C\s*\)/i);
  if (mA === -1 || mB === -1 || mC === -1 || !(mA < mB && mB < mC)) return undefined;
  const mD = clean.search(/\(\s*D\s*\)/i);
  const strip = (s: string) => s.replace(/^\(\s*[A-D]\s*\)\s*/i, '').trim();
  const out: Record<string, string> = {
    A: strip(clean.slice(mA, mB)),
    B: strip(clean.slice(mB, mC)),
    C: strip(mD > mC ? clean.slice(mC, mD) : clean.slice(mC)),
  };
  if (mD > mC) out.D = strip(clean.slice(mD));
  return out;
}

export function inferRelativeMediaUrlFromLocalPath(
  localFileOrUnitId: string,
  year: string,
  testNum: number,
  folderSlug?: string
): { audioUrl?: string; imageUrl?: string } {
  const cleanYear = /^\d{4}$/.test(year) ? year : '2024';
  const basePrefix = folderSlug?.trim()
    ? `/ets_2024_lc/${folderSlug.trim()}`
    : `/ets_${cleanYear}_lc/test_${testNum}`;

  const norm = (localFileOrUnitId || '').replace(/\\/g, '/').trim();
  if (!norm) return {};

  // Nếu đã là URL hợp lệ (/... hoặc http...)
  if (/^https?:\/\//i.test(norm) || (norm.startsWith('/') && !norm.startsWith('//'))) {
    return { audioUrl: norm };
  }

  // Nếu là đường dẫn local dạng "Audio_Cat_Tung_Cau/Test_01/q1.mp3" hoặc "q1.mp3"
  const baseName = norm.split('/').pop() || '';
  if (/\.(mp3|wav|ogg|m4a)$/i.test(baseName)) {
    const q1Match = baseName.match(/^q([1-6])\./i);
    return {
      audioUrl: `${basePrefix}/${baseName}`,
      imageUrl: q1Match ? `${basePrefix}/q${q1Match[1]}.jpg` : undefined,
    };
  }

  // Suy từ mã unitId dạng ETS_2024_T01_P1_Q01, P2_Q07, P3_C01, P4_T01
  const p12Match = norm.match(/P([12])[_-]Q0?(\d{1,2})/i);
  if (p12Match) {
    const pNum = Number(p12Match[1]);
    const qNum = Number(p12Match[2]);
    return {
      audioUrl: `${basePrefix}/q${qNum}.mp3`,
      imageUrl: pNum === 1 && qNum >= 1 && qNum <= 6 ? `${basePrefix}/q${qNum}.jpg` : undefined,
    };
  }
  const p3Match = norm.match(/P3[_-]C0?(\d{1,2})/i);
  if (p3Match) {
    return { audioUrl: `${basePrefix}/c${Number(p3Match[1])}.mp3` };
  }
  const p4Match = norm.match(/P4[_-]T0?(\d{1,2})/i);
  if (p4Match) {
    return { audioUrl: `${basePrefix}/talk${Number(p4Match[1])}.mp3` };
  }
  return {};
}

export function matchUploadedMediaForQuestion(
  qGlobalNum1Based: number,
  part: DictationQuestion['part'],
  uploadedMedia: UploadedMediaItem[],
  longAudioSliceUrl?: string
): { audioUrl?: string; imageUrl?: string } {
  const audios = uploadedMedia.filter((m) => m.mediaType === 'audio');
  const images = uploadedMedia.filter((m) => m.mediaType === 'image');

  let matchedAudio: string | undefined = longAudioSliceUrl;
  let matchedImage: string | undefined;

  const findByNumber = (items: UploadedMediaItem[], isAudioFile: boolean): string | undefined => {
    for (const item of items) {
      const base = item.fileName.replace(/\.[^.]+$/, '').toLowerCase();
      // Range match: g62_64, q32_34, 32-34
      const rangeM = base.match(/(?:q|g|c|cau|_|-|^)(\d{1,3})[_-](\d{1,3})$/i);
      if (rangeM) {
        const s = Number(rangeM[1]);
        const e = Number(rangeM[2]);
        if (qGlobalNum1Based >= s && qGlobalNum1Based <= e) return item.url;
      }
      // Part 3 conversation c1..c13 -> câu 32..70
      if (isAudioFile && part === 'Part 3') {
        const convM = base.match(/(?:^|[_-])(?:c|conv)(\d{1,2})$/i);
        if (convM) {
          const cNum = Number(convM[1]);
          const expectedConv = qGlobalNum1Based >= 32 ? Math.floor((qGlobalNum1Based - 32) / 3) + 1 : Math.floor((qGlobalNum1Based - 1) / 3) + 1;
          if (cNum === expectedConv) return item.url;
        }
      }
      // Part 4 talk1..talk10 / p4_t1..10 -> câu 71..100
      if (isAudioFile && part === 'Part 4') {
        const talkM = base.match(/(?:^|[_-])(?:talk|p4_t)(\d{1,2})$/i);
        if (talkM) {
          const tNum = Number(talkM[1]);
          const expectedTalk = qGlobalNum1Based >= 71 ? Math.floor((qGlobalNum1Based - 71) / 3) + 1 : Math.floor((qGlobalNum1Based - 1) / 3) + 1;
          if (tNum === expectedTalk) return item.url;
        }
      }
      // Direct question match: q1, cau1, test1_q1, 01
      const singleM = base.match(/(?:q|cau|question|_)0*(\d{1,3})$/i) || base.match(/^0*(\d{1,3})$/);
      if (singleM && Number(singleM[1]) === qGlobalNum1Based) {
        return item.url;
      }
    }
    return undefined;
  };

  if (!matchedAudio && audios.length > 0) {
    matchedAudio = findByNumber(audios, true) || audios[Math.min(audios.length - 1, qGlobalNum1Based - 1)]?.url;
  }
  if (images.length > 0) {
    matchedImage = findByNumber(images, false);
  }
  return { audioUrl: matchedAudio, imageUrl: matchedImage };
}

export interface BulkListeningPrepareResult {
  preparedFile: File;
  autoBoundAudioCount: number;
  convertedRawFormat: boolean;
}

/**
 * Tiền xử lý thông minh file JSON / XLSX tải trên mạng về (kể cả khi KHÔNG CÓ audioUrl hoặc là file OCR thô 54 cụm audioUnits):
 * - Tự động ghép các file Audio/Ảnh người dùng chọn kèm (hoặc 1 file Audio dài cắt mốc #t=start,end)
 * - Tự động chuyển đường dẫn cục bộ (audioFile / unitId) sang đường dẫn chuẩn /ets_2024_lc/...
 * - Tự động gom nhóm thành 4 bài chuẩn Part 1, Part 2, Part 3, Part 4 thay vì 54 bài lẻ
 */
export async function prepareBulkListeningImportFile(
  rawFile: File,
  options?: {
    uploadedMedia?: UploadedMediaItem[];
    longAudioBaseUrl?: string;
    longAudioFile?: File;
    folderSlug?: string;
  }
): Promise<BulkListeningPrepareResult> {
  const uploadedMedia = options?.uploadedMedia || [];
  const folderSlug = options?.folderSlug?.trim() || '';
  const ext = (rawFile.name.split('.').pop() || '').toLowerCase();

  let autoBoundAudioCount = 0;
  let convertedRawFormat = false;

  // Nếu là file .xlsx và người dùng có đính kèm media / thư mục, đọc các dòng qua API import-package
  if (ext === 'xlsx' && (uploadedMedia.length > 0 || options?.longAudioBaseUrl || folderSlug)) {
    const pkg = await uploadListeningPackageOrExcel(rawFile, folderSlug || undefined);
    if (pkg.structuredRows.length > 0) {
      const mapped = mapStructuredRowsToQuestions(pkg.structuredRows, 'ALL', true);
      const slices =
        options?.longAudioFile && options?.longAudioBaseUrl
          ? await detectAudioSlicesInBrowser(options.longAudioFile, mapped.length)
          : [];
      const enriched = mapped.map((q, idx) => {
        const sliceUrl =
          options?.longAudioBaseUrl && slices[idx]
            ? `${options.longAudioBaseUrl}#t=${slices[idx].startTime},${slices[idx].endTime}`
            : undefined;
        const matched = matchUploadedMediaForQuestion(idx + 1, q.part, uploadedMedia, sliceUrl);
        const inferred = !q.audioUrl && folderSlug
          ? inferRelativeMediaUrlFromLocalPath(`q${idx + 1}.mp3`, '2024', 1, folderSlug)
          : {};
        const finalAudio = matched.audioUrl || q.audioUrl || inferred.audioUrl || '';
        const finalImage = matched.imageUrl || q.imageUrl || inferred.imageUrl || '';
        if (!q.audioUrl && finalAudio) autoBoundAudioCount++;
        return { ...q, audioUrl: finalAudio, imageUrl: finalImage || undefined };
      });

      const partOrder: DictationQuestion['part'][] = ['Part 1', 'Part 2', 'Part 3', 'Part 4'];
      const baseTitle = rawFile.name.replace(/\.[^.]+$/, '').replace(/[_-]+/g, ' ').trim();
      const cards = partOrder
        .map((p) => {
          const qs = enriched.filter((q) => q.part === p).map((q, i) => ({ ...q, id: i + 1 }));
          if (qs.length === 0) return null;
          return {
            recordType: 'DICTATION',
            title: `${baseTitle} - ${p}`,
            part: p,
            testNumber: 1,
            year: '2024',
            totalQuestions: qs.length,
            audioUrl: qs[0]?.audioUrl || '',
            transcript: qs[0]?.fullTranscript || '',
            vietnameseTranslation: qs[0]?.vietnameseTranslation || '',
            questions: qs,
          };
        })
        .filter(Boolean);

      const jsonBlob = new File([JSON.stringify(cards, null, 2)], `${baseTitle}-prepared.json`, {
        type: 'application/json',
      });
      return { preparedFile: jsonBlob, autoBoundAudioCount, convertedRawFormat: true };
    }
  }

  if (ext !== 'json') {
    return { preparedFile: rawFile, autoBoundAudioCount: 0, convertedRawFormat: false };
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(await rawFile.text());
  } catch {
    return { preparedFile: rawFile, autoBoundAudioCount: 0, convertedRawFormat: false };
  }

  if (!parsed || typeof parsed !== 'object') {
    return { preparedFile: rawFile, autoBoundAudioCount: 0, convertedRawFormat: false };
  }

  const rootObj = parsed as Record<string, unknown>;

  // TRƯỜNG HỢP 1: File JSON thô tải về dạng { audioUnits: [...] } hoặc { listening: { audioContentUnits / part1..4 } }
  const listeningNode = (rootObj.listening || {}) as Record<string, unknown>;
  let rawUnits: Array<Record<string, unknown>> | null = null;
  if (Array.isArray(rootObj.audioUnits)) {
    rawUnits = rootObj.audioUnits as Array<Record<string, unknown>>;
  } else if (Array.isArray(listeningNode.audioContentUnits)) {
    rawUnits = listeningNode.audioContentUnits as Array<Record<string, unknown>>;
  } else if (
    Array.isArray(listeningNode.part1) ||
    Array.isArray(listeningNode.part2) ||
    Array.isArray(listeningNode.part3) ||
    Array.isArray(listeningNode.part4)
  ) {
    rawUnits = [
      ...((listeningNode.part1 as Array<Record<string, unknown>>) || []),
      ...((listeningNode.part2 as Array<Record<string, unknown>>) || []),
      ...((listeningNode.part3 as Array<Record<string, unknown>>) || []),
      ...((listeningNode.part4 as Array<Record<string, unknown>>) || []),
    ];
  }

  if (rawUnits && rawUnits.length > 0) {
    convertedRawFormat = true;
    const rootTestCode = String(rootObj.testCode || rawUnits[0]?.testCode || rawFile.name.replace(/\.[^.]+$/, '')).trim();
    const yearMatch = rootTestCode.match(/\b(202\d)\b/);
    const year = yearMatch ? yearMatch[1] : '2024';
    const testMatch = rootTestCode.match(/(?:test|t)[_\s-]*0?(\d+)/i);
    const testNumber = testMatch ? Math.max(1, Number(testMatch[1])) : 1;

    const slices =
      options?.longAudioFile && options?.longAudioBaseUrl
        ? await detectAudioSlicesInBrowser(options.longAudioFile, rawUnits.length)
        : [];

    const partBuckets: Record<DictationQuestion['part'], DictationQuestion[]> = {
      'Part 1': [],
      'Part 2': [],
      'Part 3': [],
      'Part 4': [],
    };

    rawUnits.forEach((u, uIdx) => {
      const pRaw = String(u.partNumber ?? u.part ?? '');
      const part = resolveQuestionPart(pRaw, uIdx, rawUnits!.length, 'ALL');
      const unitId = String(u.unitId || u.questionNumber || '');
      const qNumMatch = unitId.match(/Q0?(\d{1,3})/i);
      const approxGlobalQ = qNumMatch
        ? Number(qNumMatch[1])
        : part === 'Part 3'
        ? 32 + partBuckets['Part 3'].length
        : part === 'Part 4'
        ? 71 + partBuckets['Part 4'].length
        : uIdx + 1;

      const sliceUrl =
        options?.longAudioBaseUrl && slices[uIdx]
          ? `${options.longAudioBaseUrl}#t=${slices[uIdx].startTime},${slices[uIdx].endTime}`
          : undefined;
      const matchedUploaded = matchUploadedMediaForQuestion(approxGlobalQ, part, uploadedMedia, sliceUrl);
      const rawAudioField = String(u.audioUrl || u.audioURL || '').trim();
      const inferred = inferRelativeMediaUrlFromLocalPath(
        rawAudioField || String(u.audioFile || '') || unitId,
        year,
        testNumber,
        folderSlug || undefined
      );

      const finalAudioUrl = matchedUploaded.audioUrl || inferred.audioUrl || '';
      const finalImageUrl = matchedUploaded.imageUrl || String(u.imageUrl || '').trim() || inferred.imageUrl || '';
      if (!rawAudioField && finalAudioUrl) autoBoundAudioCount++;

      const transcript = String(u.transcriptEn || u.transcript || u.fullTranscript || '').trim();
      const translation = String(u.transcriptVi || u.vietnameseTranslation || u.translation || '').trim();
      const inlineOpts = tryParseInlineOptionsFromText(transcript);

      // Nếu unit chứa mảng câu hỏi con (Part 3 / Part 4)
      if (Array.isArray(u.questions) && u.questions.length > 0) {
        for (const subQ of u.questions as Array<Record<string, unknown>>) {
          const subOpts = (subQ.options as Record<string, string>) || inlineOpts;
          partBuckets[part].push({
            id: partBuckets[part].length + 1,
            part,
            audioUrl: finalAudioUrl,
            imageUrl: finalImageUrl || undefined,
            question: String(subQ.questionEn || subQ.question || subQ.questionText || ''),
            fullTranscript: transcript || String(subQ.questionEn || subQ.question || ''),
            vietnameseTranslation: translation,
            options: subOpts,
            correctAnswer: (String(subQ.correctAnswer || 'A').toUpperCase() as 'A' | 'B' | 'C' | 'D'),
            explanation: String(subQ.explanation || ''),
          });
        }
      } else {
        partBuckets[part].push({
          id: partBuckets[part].length + 1,
          part,
          audioUrl: finalAudioUrl,
          imageUrl: finalImageUrl || undefined,
          fullTranscript: transcript,
          vietnameseTranslation: translation,
          options: inlineOpts,
          correctAnswer: (String(u.correctAnswer || 'A').toUpperCase() as 'A' | 'B' | 'C' | 'D'),
          explanation: String(u.explanation || ''),
        });
      }
    });

    const cleanBaseTitle = rootTestCode.replace(/_/g, ' ');
    const cards = (['Part 1', 'Part 2', 'Part 3', 'Part 4'] as const)
      .filter((p) => partBuckets[p].length > 0)
      .map((p) => {
        const qs = partBuckets[p];
        return {
          recordType: 'DICTATION',
          title: `${cleanBaseTitle} - ${p}`,
          part: p,
          testNumber,
          year,
          totalQuestions: qs.length,
          audioUrl: qs[0]?.audioUrl || '',
          transcript: qs[0]?.fullTranscript || '',
          vietnameseTranslation: qs[0]?.vietnameseTranslation || '',
          questions: qs,
        };
      });

    const outFile = new File(
      [JSON.stringify(cards, null, 2)],
      `${rawFile.name.replace(/\.[^.]+$/, '')}-normalized.json`,
      { type: 'application/json' }
    );
    return { preparedFile: outFile, autoBoundAudioCount, convertedRawFormat };
  }

  // TRƯỜNG HỢP 2: Mảng các thẻ hoặc mảng câu hỏi phẳng trong JSON
  const arr = Array.isArray(parsed)
    ? (parsed as Array<Record<string, unknown>>)
    : Array.isArray(rootObj.questions)
    ? (rootObj.questions as Array<Record<string, unknown>>)
    : null;

  if (arr && arr.length > 0) {
    const isCardArray = arr.some((item) => Array.isArray(item.questions));
    if (isCardArray) {
      let globalQCounter = 0;
      const totalQs = arr.reduce(
        (acc, c) => acc + (Array.isArray(c.questions) ? c.questions.length : 1),
        0
      );
      const slices =
        options?.longAudioFile && options?.longAudioBaseUrl
          ? await detectAudioSlicesInBrowser(options.longAudioFile, Math.max(1, totalQs))
          : [];

      const updatedCards = arr.map((card) => {
        const cardPart = resolveQuestionPart(String(card.part || ''), 0, 1, 'Part 1');
        const year = String(card.year || '2024');
        const testNum = Number(card.testNumber || 1) || 1;
        const rawQs = (card.questions as Array<Record<string, unknown>>) || [];
        const updatedQs = rawQs.map((q) => {
          globalQCounter++;
          const sliceUrl =
            options?.longAudioBaseUrl && slices[globalQCounter - 1]
              ? `${options.longAudioBaseUrl}#t=${slices[globalQCounter - 1].startTime},${slices[globalQCounter - 1].endTime}`
              : undefined;
          const matched = matchUploadedMediaForQuestion(globalQCounter, cardPart, uploadedMedia, sliceUrl);
          const existingAudio = String(q.audioUrl || '').trim();
          const inferred = !existingAudio
            ? inferRelativeMediaUrlFromLocalPath(
                String(q.audioFile || q.audio || `q${globalQCounter}.mp3`),
                year,
                testNum,
                folderSlug || undefined
              )
            : {};
          const nextAudio =
            matched.audioUrl ||
            existingAudio ||
            (folderSlug ? inferred.audioUrl : '') ||
            '';
          const nextImage =
            matched.imageUrl ||
            String(q.imageUrl || '').trim() ||
            (folderSlug ? inferred.imageUrl : '') ||
            '';
          if (!existingAudio && nextAudio) autoBoundAudioCount++;
          return {
            ...q,
            audioUrl: nextAudio || q.audioUrl,
            ...(nextImage ? { imageUrl: nextImage } : {}),
          };
        });
        const cardAudio =
          String(card.audioUrl || '').trim() ||
          String(updatedQs[0]?.audioUrl || '').trim();
        if (!card.audioUrl && cardAudio) autoBoundAudioCount++;
        return {
          ...card,
          audioUrl: cardAudio,
          questions: updatedQs,
        };
      });

      if (autoBoundAudioCount > 0 || uploadedMedia.length > 0 || options?.longAudioBaseUrl) {
        const outFile = new File(
          [JSON.stringify(updatedCards, null, 2)],
          `${rawFile.name.replace(/\.[^.]+$/, '')}-bound.json`,
          { type: 'application/json' }
        );
        return { preparedFile: outFile, autoBoundAudioCount, convertedRawFormat: false };
      }
      return { preparedFile: rawFile, autoBoundAudioCount: 0, convertedRawFormat: false };
    }

    // Mảng câu hỏi phẳng không có thẻ cha (VD questions.json tải trên mạng về không có audioUrl)
    convertedRawFormat = true;
    const mapped = mapStructuredRowsToQuestions(arr, 'ALL', true);
    const slices =
      options?.longAudioFile && options?.longAudioBaseUrl
        ? await detectAudioSlicesInBrowser(options.longAudioFile, mapped.length)
        : [];
    const enriched = mapped.map((q, idx) => {
      const sliceUrl =
        options?.longAudioBaseUrl && slices[idx]
          ? `${options.longAudioBaseUrl}#t=${slices[idx].startTime},${slices[idx].endTime}`
          : undefined;
      const matched = matchUploadedMediaForQuestion(idx + 1, q.part, uploadedMedia, sliceUrl);
      const rawRow = arr[idx] || {};
      const localHint = String(rawRow.audioFile || rawRow.audio || (folderSlug ? `q${idx + 1}.mp3` : ''));
      const inferred = !q.audioUrl && localHint
        ? inferRelativeMediaUrlFromLocalPath(localHint, '2024', 1, folderSlug || undefined)
        : {};
      const finalAudio = matched.audioUrl || q.audioUrl || inferred.audioUrl || '';
      const finalImage = matched.imageUrl || q.imageUrl || inferred.imageUrl || '';
      if (!q.audioUrl && finalAudio) autoBoundAudioCount++;
      return {
        ...q,
        audioUrl: finalAudio,
        imageUrl: finalImage || undefined,
      };
    });

    const baseTitle = String(rootObj.testCode || rootObj.title || rawFile.name.replace(/\.[^.]+$/, '')).replace(/[_-]+/g, ' ');
    const cards = (['Part 1', 'Part 2', 'Part 3', 'Part 4'] as const)
      .map((p) => {
        const qs = enriched.filter((q) => q.part === p).map((q, i) => ({ ...q, id: i + 1 }));
        if (qs.length === 0) return null;
        return {
          recordType: 'DICTATION',
          title: `${baseTitle} - ${p}`,
          part: p,
          testNumber: 1,
          year: '2024',
          totalQuestions: qs.length,
          audioUrl: qs[0]?.audioUrl || '',
          transcript: qs[0]?.fullTranscript || '',
          vietnameseTranslation: qs[0]?.vietnameseTranslation || '',
          questions: qs,
        };
      })
      .filter(Boolean);

    const outFile = new File(
      [JSON.stringify(cards, null, 2)],
      `${rawFile.name.replace(/\.[^.]+$/, '')}-normalized.json`,
      { type: 'application/json' }
    );
    return { preparedFile: outFile, autoBoundAudioCount, convertedRawFormat };
  }

  return { preparedFile: rawFile, autoBoundAudioCount: 0, convertedRawFormat: false };
}

export async function saveListeningProgress(req: {
  cardId: string;
  completedQuestions: number;
  totalQuestions: number;
  correctCount?: number;
  wrongCount?: number;
  answeredQuestionIds?: (number | string)[];
  wrongQuestionIds?: (number | string)[];
  flaggedQuestionIds?: (number | string)[];
  userNotes?: Record<string, string>;
  selfAssessments?: Record<string, string>;
  lastQuestionIndex: number;
  status: string;
}): Promise<void> {
  try {
    await writeAuthRequest<void>('POST', '/api/listening/progress', req);
  } catch (error) {
    console.warn('Could not persist listening progress to backend:', error);
  }
}

export async function saveListeningUnitProgress(req: {
  unitId: string;
  completedQuestions: number;
  totalQuestions: number;
  correctCount: number;
  wrongCount: number;
  wrongQuestionIds?: (number | string)[];
  answeredQuestionIds?: (number | string)[];
  flaggedQuestionIds?: (number | string)[];
  userNotes?: Record<string, string>;
  status: string;
  lastQuestionIndex: number;
}): Promise<void> {
  try {
    await writeAuthRequest<void>('POST', '/api/listening/units/progress', req);
  } catch (error) {
    console.warn('Could not persist listening unit progress to backend:', error);
  }
}

export interface ListeningAttemptRecord {
  id: number;
  targetType: 'DICTATION' | 'UNIT';
  targetId: string;
  targetTitle: string;
  part: string;
  mode: string;
  totalQuestions: number;
  completedQuestions: number;
  correctCount: number;
  wrongCount: number;
  accuracyPercent: number;
  durationSeconds: number;
  xpEarned: number;
  details?: Record<string, unknown>;
  createdAt: string;
}

export async function recordListeningAttempt(req: {
  targetType: 'DICTATION' | 'UNIT';
  targetId: string;
  targetTitle: string;
  part: string;
  mode: string;
  totalQuestions: number;
  completedQuestions: number;
  correctCount: number;
  wrongCount: number;
  durationSeconds: number;
  xpEarned?: number;
  details?: Record<string, unknown>;
}): Promise<ListeningAttemptRecord | null> {
  try {
    return await writeAuthRequest<ListeningAttemptRecord>('POST', '/api/listening/attempts', req);
  } catch (error) {
    console.warn('Could not record listening attempt to backend:', error);
    return null;
  }
}

export async function fetchListeningAttempts(targetId?: string, limit = 30): Promise<ListeningAttemptRecord[]> {
  try {
    const params = new URLSearchParams();
    if (targetId) params.set('targetId', targetId);
    params.set('limit', String(limit));
    const list = await apiRequest<ListeningAttemptRecord[]>(`/api/listening/attempts?${params.toString()}`);
    return Array.isArray(list) ? list : [];
  } catch {
    return [];
  }
}

export interface PartMasteryStat {
  part: string;
  answeredCount: number;
  correctCount: number;
  wrongCount: number;
  accuracyPercent: number;
  bktMasteryProbability: number;
  proficiencyLevel: 'MASTERED' | 'DEVELOPING' | 'WEAK' | 'NOT_STARTED';
}

export interface ListeningRecommendationItem {
  id: string;
  part: string;
  targetType: 'UNIT' | 'DICTATION';
  targetId: string;
  title: string;
  reason: string;
  priority: 'HIGH' | 'MEDIUM' | 'LOW';
  recommendedMode: 'PRACTICE' | 'REDO_WRONG' | 'DICTATION' | 'REAL_EXAM';
  wrongCount: number;
}

export interface ListeningAnalyticsSummary {
  totalAttempts: number;
  realExamAttempts: number;
  totalQuestionsAnswered: number;
  totalCorrect: number;
  totalWrong: number;
  overallAccuracyPercent: number;
  estimatedListeningScore: number;
  totalDurationSeconds: number;
  totalXpEarned: number;
  partMastery: PartMasteryStat[];
  recommendations: ListeningRecommendationItem[];
}

export interface AdminListeningAnalyticsSummary {
  activeListeningStudents: number;
  totalAttempts: number;
  realExamAttempts: number;
  dictationAttempts: number;
  totalQuestionsAnswered: number;
  totalCorrect: number;
  totalWrong: number;
  overallAccuracyPercent: number;
  averageEstimatedListeningScore: number;
  totalStudyMinutes: number;
  partBreakdown: PartMasteryStat[];
  bktRecommendations: ListeningRecommendationItem[];
}

export async function fetchListeningAnalytics(): Promise<ListeningAnalyticsSummary | null> {
  try {
    return await apiRequest<ListeningAnalyticsSummary>('/api/listening/analytics');
  } catch {
    return null;
  }
}

export async function fetchAdminListeningAnalytics(): Promise<AdminListeningAnalyticsSummary | null> {
  try {
    return await apiRequest<AdminListeningAnalyticsSummary>('/api/admin/listening/analytics');
  } catch {
    return null;
  }
}

export function buildTranscriptSegmentsFromText(
  transcript: string,
  translation?: string,
  totalDurationSeconds?: number
): TranscriptSegment[] {
  const cleanEn = (transcript || '').trim();
  if (!cleanEn) return [];
  const cleanVi = (translation || '').trim();

  const rawEnParts = cleanEn
    .split(/(?<=\.|\?|!)\s+(?=[A-Z(\[])|\r?\n+/)
    .map((s) => s.trim())
    .filter(Boolean);
  const enLines = rawEnParts.length > 0 ? rawEnParts : [cleanEn];

  const viLines = cleanVi
    ? cleanVi
        .split(/(?<=\.|\?|!)\s+|\r?\n+/)
        .map((s) => s.trim())
        .filter(Boolean)
    : [];

  const wordCounts = enLines.map((line) => Math.max(1, line.split(/\s+/).filter(Boolean).length));
  const totalWords = Math.max(1, wordCounts.reduce((acc, w) => acc + w, 0));
  const estimatedTotal =
    totalDurationSeconds && Number.isFinite(totalDurationSeconds) && totalDurationSeconds > 1.5
      ? totalDurationSeconds
      : Math.max(3.0, Math.round((totalWords * 0.42 + enLines.length * 0.6) * 10) / 10);

  let cursor = 0;
  return enLines.map((line, idx) => {
    const match = line.match(
      /^(customer:|client:|man:|woman:|speaker\s*\d*:|m-[a-z]+:|w-[a-z]+:|\([A-Da-d]\))\s*(.*)$/i
    );
    const speaker = match ? match[1].trim().replace(/:$/, '') : undefined;
    const share = wordCounts[idx] / totalWords;
    const dur =
      idx === enLines.length - 1
        ? Math.max(0.8, estimatedTotal - cursor)
        : Math.max(1.2, Math.round(estimatedTotal * share * 10) / 10);
    const startTime = Math.round(cursor * 10) / 10;
    const endTime = Math.round(Math.min(estimatedTotal, cursor + dur) * 10) / 10;
    cursor = endTime;

    return {
      id: idx + 1,
      speaker,
      startTime,
      endTime: endTime > startTime ? endTime : Math.round((startTime + 1.5) * 10) / 10,
      text: line,
      translation: viLines[idx] ?? (enLines.length === 1 ? cleanVi : ''),
    };
  });
}

const verifiedValidMediaCache = new Set<string>();

export function normalizeCleanMediaUrl(rawUrl?: string | null): string {
  return (rawUrl || '').trim().split('#')[0].trim();
}

export function isSyntacticallyValidMediaUrl(rawUrl?: string | null): boolean {
  const clean = normalizeCleanMediaUrl(rawUrl);
  if (!clean) return false;
  if (clean.includes('..')) return false;
  return /^(https?:\/\/|blob:|data:|\/)/i.test(clean);
}

export async function verifyListeningMediaUrls(
  urls: Array<string | undefined | null>,
  year?: string
): Promise<string[]> {
  const uniqueClean = Array.from(
    new Set(urls.map((u) => normalizeCleanMediaUrl(u)).filter(Boolean))
  );
  if (uniqueClean.length === 0) return [];

  const immediatelyBroken: string[] = [];
  const toCheckOnServer: string[] = [];

  for (const clean of uniqueClean) {
    if (!isSyntacticallyValidMediaUrl(clean)) {
      immediatelyBroken.push(clean);
    } else if (/^(blob:|data:|https?:\/\/)/i.test(clean)) {
      // External/blob URLs are checked by HTML5 media elements in browser
      continue;
    } else if (!verifiedValidMediaCache.has(`${year || ''}|${clean}`)) {
      toCheckOnServer.push(clean);
    }
  }

  if (toCheckOnServer.length === 0) {
    return immediatelyBroken;
  }

  try {
    const res = await fetch('/api/media/verify', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ urls: toCheckOnServer, year }),
    });
    if (!res.ok) return immediatelyBroken;
    const data = (await res.json()) as { brokenUrls?: string[] };
    const serverBroken = new Set(Array.isArray(data.brokenUrls) ? data.brokenUrls : []);
    for (const checked of toCheckOnServer) {
      if (!serverBroken.has(checked)) {
        verifiedValidMediaCache.add(`${year || ''}|${checked}`);
      }
    }
    return Array.from(new Set([...immediatelyBroken, ...serverBroken]));
  } catch {
    return immediatelyBroken;
  }
}
