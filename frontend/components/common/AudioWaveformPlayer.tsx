"use client";

import React, { useState, useRef, useEffect } from "react";
import { Play, Pause, RotateCcw, RotateCw, RefreshCw } from "lucide-react";
import { normalizeMockMediaUrl } from "@/lib/mockTestImportParser";

export interface AudioWaveformPlayerProps {
  audioUrl?: string;
  isPlaying?: boolean;
  onPlayPauseChange?: (isPlaying: boolean) => void;
  className?: string;
  autoPlayOnSeek?: boolean;
  title?: string;
  showSpeedControl?: boolean;
  showReplayButton?: boolean;
  replayCount?: number;
  onReplayClick?: () => void;
  onTimeUpdateCallback?: (currentTime: number, duration: number) => void;
  seekCommand?: {
    startTime: number;
    endTime?: number;
    loop?: boolean;
    nonce: number;
  } | null;
  examMode?: boolean;
  examAutoPlay?: boolean;
  playedExamAudioUrls?: Set<string>;
  onExamAudioPlayed?: (audioUrl: string) => void;
  onAudioEnded?: () => void;
}

// Mảng 88 chiều cao mẫu sóng âm thanh tự nhiên trải đều toàn bộ chiều ngang khung phát
const WAVEFORM_HEIGHTS = [
  32, 54, 76, 42, 88, 64, 46, 82, 58, 30, 72, 94, 50, 84, 38, 62, 78, 90, 36, 66, 80, 44,
  70, 56, 32, 86, 60, 40, 96, 52, 74, 84, 46, 64, 34, 58, 82, 48, 92, 68, 38, 74, 56, 30,
  66, 88, 52, 78, 42, 60, 86, 94, 44, 68, 80, 36, 72, 54, 34, 84, 62, 46, 90, 50, 76, 64,
  38, 82, 58, 42, 92, 66, 48, 78, 54, 32, 70, 86, 52, 74, 40, 62, 80, 48, 68, 56, 42, 34,
];

function parseAudioUrlWithClipFragment(rawUrl?: string): {
  cleanSrc: string;
  clipRange: { start: number; end?: number } | null;
} {
  const trimmed = rawUrl?.trim() || "";
  if (!trimmed) return { cleanSrc: "", clipRange: null };
  const hashIdx = trimmed.indexOf("#");
  if (hashIdx === -1) return { cleanSrc: trimmed, clipRange: null };
  const cleanSrc = trimmed.slice(0, hashIdx).trim();
  const fragment = trimmed.slice(hashIdx + 1);
  const match = fragment.match(/^t=(\d+(?:\.\d+)?)(?:,(\d+(?:\.\d+)?))?/i);
  if (!match) return { cleanSrc: trimmed, clipRange: null };
  const start = Math.max(0, Number(match[1]) || 0);
  const endRaw = match[2] !== undefined ? Number(match[2]) : undefined;
  const end = endRaw !== undefined && Number.isFinite(endRaw) && endRaw > start ? endRaw : undefined;
  return { cleanSrc, clipRange: { start, end } };
}

let activeAudioElement: HTMLAudioElement | null = null;

function playSingleAudio(audio: HTMLAudioElement): Promise<void> {
  if (!audio.paused) return Promise.resolve();
  if (activeAudioElement && activeAudioElement !== audio) {
    activeAudioElement.pause();
    activeAudioElement.currentTime = 0;
  }
  activeAudioElement = audio;
  return audio.play();
}

export const AudioWaveformPlayer: React.FC<AudioWaveformPlayerProps> = ({
  audioUrl,
  isPlaying: controlledIsPlaying,
  onPlayPauseChange,
  className = "",
  autoPlayOnSeek = true,
  title,
  showSpeedControl = true,
  showReplayButton = false,
  replayCount = 0,
  onReplayClick,
  onTimeUpdateCallback,
  seekCommand,
  examMode = false,
  examAutoPlay = false,
  playedExamAudioUrls,
  onExamAudioPlayed,
  onAudioEnded,
}) => {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const trackRef = useRef<HTMLDivElement | null>(null);
  const playedExamUrlsRef = useRef<Set<string>>(new Set());

  // Trạng thái phát
  const [internalIsPlaying, setInternalIsPlaying] = useState(false);
  const isPlaying = controlledIsPlaying !== undefined ? controlledIsPlaying : internalIsPlaying;

  const [currentTime, setCurrentTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [playbackSpeed, setPlaybackSpeed] = useState<number>(1.0);
  const [hasPlayedInExamMode, setHasPlayedInExamMode] = useState(false);
  const normalizedUrl = normalizeMockMediaUrl(audioUrl) || audioUrl?.trim() || "";
  const { cleanSrc, clipRange } = parseAudioUrlWithClipFragment(normalizedUrl);
  const clipStart = clipRange ? clipRange.start : 0;
  const clipEnd =
    clipRange?.end !== undefined && clipRange.end > clipStart
      ? clipRange.end
      : duration > clipStart
      ? duration
      : clipStart;
  const effectiveDuration = clipRange
    ? Math.max(0, (clipRange.end !== undefined ? clipRange.end : duration) - clipStart)
    : duration;
  const effectiveCurrentTime = clipRange
    ? Math.max(0, Math.min(effectiveDuration || Infinity, currentTime - clipStart))
    : currentTime;
  const isExamAudioLocked =
    examMode &&
    Boolean(
      hasPlayedInExamMode ||
        (normalizedUrl && playedExamAudioUrls?.has(normalizedUrl))
    );
  const skipStep = 3; // Tua mặc định 3 giây theo yêu cầu
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  // Trạng thái kéo / tua (Drag & Scrub)
  const [isDragging, setIsDragging] = useState(false);
  const [dragPercent, setDragPercent] = useState<number | null>(null);
  const [dragTime, setDragTime] = useState<number>(0);

  // Hover preview state trên waveform
  const [isHovering, setIsHovering] = useState(false);
  const [hoverTime, setHoverTime] = useState(0);
  const [hoverPercent, setHoverPercent] = useState(0);
  const segmentBoundsRef = useRef<{ startTime: number; endTime?: number; loop?: boolean } | null>(null);

  useEffect(() => () => {
    if (audioRef.current) {
      audioRef.current.pause();
      if (activeAudioElement === audioRef.current) activeAudioElement = null;
    }
  }, []);

  // Giữ ref callback để tránh re-render loop
  const onPlayPauseChangeRef = useRef(onPlayPauseChange);
  useEffect(() => {
    onPlayPauseChangeRef.current = onPlayPauseChange;
  }, [onPlayPauseChange]);

  // Xử lý lệnh tua theo câu/timestamp (seekCommand)
  useEffect(() => {
    if (!seekCommand || !audioRef.current) return;
    const start = Math.max(0, seekCommand.startTime || 0);
    segmentBoundsRef.current = {
      startTime: start,
      endTime: seekCommand.endTime,
      loop: seekCommand.loop,
    };
    audioRef.current.currentTime = start;
    setCurrentTime(start);
    audioRef.current
      .play()
      .then(() => {
        setInternalIsPlaying(true);
        onPlayPauseChangeRef.current?.(true);
      })
      .catch(() => {});
  }, [seekCommand]);

  // Đồng bộ controlledIsPlaying từ bên ngoài (chỉ khi có sự khác biệt thực tế)
  useEffect(() => {
    if (!audioRef.current) return;
    if (controlledIsPlaying !== undefined) {
      if (controlledIsPlaying && audioRef.current.paused) {
        playSingleAudio(audioRef.current).catch((err) => {
          console.warn("Autoplay blocked or playback error:", err);
          onPlayPauseChangeRef.current?.(false);
          setInternalIsPlaying(false);
        });
      } else if (!controlledIsPlaying && !audioRef.current.paused) {
        audioRef.current.pause();
      }
    }
  }, [controlledIsPlaying]);

  // Cập nhật tốc độ nghe khi playbackSpeed thay đổi
  useEffect(() => {
    if (audioRef.current) {
      audioRef.current.playbackRate = examMode ? 1.0 : playbackSpeed;
    }
  }, [playbackSpeed, examMode]);

  useEffect(() => {
    if (!examMode) {
      playedExamUrlsRef.current.clear();
      setHasPlayedInExamMode(false);
    }
  }, [examMode]);

  // Chỉ reset khi audioUrl THẬT SỰ thay đổi (tránh pause oan khi cha re-render)
  const prevAudioUrlRef = useRef<string | undefined>(undefined);
  const prevCleanSrcRef = useRef<string | undefined>(undefined);
  useEffect(() => {
    const trimmed = audioUrl?.trim() || "";
    const parsed = parseAudioUrlWithClipFragment(trimmed);
    const nextStart = parsed.clipRange ? parsed.clipRange.start : 0;
    const alreadyPlayed =
      examMode &&
      Boolean(
        (trimmed && playedExamUrlsRef.current.has(trimmed)) ||
          (trimmed && playedExamAudioUrls?.has(trimmed))
      );

    if (prevAudioUrlRef.current !== undefined && prevAudioUrlRef.current !== audioUrl) {
      const sameUnderlyingFile = prevCleanSrcRef.current === parsed.cleanSrc && Boolean(parsed.cleanSrc);
      if (audioRef.current) {
        audioRef.current.pause();
        if (sameUnderlyingFile) {
          try {
            audioRef.current.currentTime = nextStart;
          } catch {
            // Sẽ được gán lại khi metadata sẵn sàng
          }
        } else {
          audioRef.current.currentTime = 0;
          audioRef.current.load();
        }
      }
      setCurrentTime(nextStart);
      if (!sameUnderlyingFile) {
        setDuration(0);
      }
      setHasPlayedInExamMode(alreadyPlayed);
      setInternalIsPlaying(false);
      onPlayPauseChangeRef.current?.(false);
      setErrorMessage(null);
    } else if (alreadyPlayed && !hasPlayedInExamMode) {
      setHasPlayedInExamMode(true);
    }
    prevAudioUrlRef.current = audioUrl;
    prevCleanSrcRef.current = parsed.cleanSrc;

    // Tự động phát băng trong chế độ Thi thật (chuẩn phòng thi máy IIG) nếu câu này chưa phát
    if (examMode && examAutoPlay && trimmed && !alreadyPlayed) {
      const timer = setTimeout(() => {
        if (!audioRef.current) return;
        const stillUnplayed =
          !playedExamUrlsRef.current.has(trimmed) && !playedExamAudioUrls?.has(trimmed);
        if (stillUnplayed && audioRef.current.paused) {
          audioRef.current.playbackRate = 1.0;
          if (parsed.clipRange && audioRef.current.currentTime < parsed.clipRange.start) {
            try {
              audioRef.current.currentTime = parsed.clipRange.start;
            } catch {
              // ignore
            }
          }
          audioRef.current
            .play()
            .then(() => {
              setInternalIsPlaying(true);
              onPlayPauseChangeRef.current?.(true);
              setErrorMessage(null);
            })
            .catch(() => {
              // Nếu trình duyệt chặn autoplay lần đầu, để học viên bấm Play
            });
        }
      }, 350);
      return () => clearTimeout(timer);
    }
  }, [audioUrl, examMode, examAutoPlay, playedExamAudioUrls, hasPlayedInExamMode]);

  // Hàm bật/tắt phát âm thanh
  const togglePlay = () => {
    if (!audioUrl || !audioUrl.trim()) {
      setErrorMessage("Câu hỏi này chưa có tệp âm thanh.");
      setInternalIsPlaying(false);
      onPlayPauseChangeRef.current?.(false);
      return;
    }
    if (isExamAudioLocked) {
      setErrorMessage("Chế độ Thi thật: Mỗi đoạn băng chỉ được phát 1 lần duy nhất.");
      return;
    }
    if (!audioRef.current) return;
    setErrorMessage(null);

    // Nếu là đoạn cắt ảo (#t=start,end) hoặc đã chạy xong bài trước đó, quay về mốc bắt đầu clipStart
    const maxEnd = clipRange?.end !== undefined ? clipRange.end : duration;
    if (
      !examMode &&
      (audioRef.current.ended ||
        audioRef.current.currentTime < clipStart - 0.05 ||
        (maxEnd > clipStart && audioRef.current.currentTime >= maxEnd - 0.05))
    ) {
      audioRef.current.currentTime = clipStart;
      setCurrentTime(clipStart);
    } else if (examMode && clipRange && audioRef.current.currentTime < clipStart - 0.05) {
      audioRef.current.currentTime = clipStart;
      setCurrentTime(clipStart);
    }

    if (!audioRef.current.paused) {
      if (examMode) {
        setErrorMessage("Chế độ Thi thật: Không thể tạm dừng băng đang phát.");
        return;
      }
      audioRef.current.pause();
      if (activeAudioElement === audioRef.current) activeAudioElement = null;
      setInternalIsPlaying(false);
      onPlayPauseChangeRef.current?.(false);
    } else {
      playSingleAudio(audioRef.current).then(() => {
        setInternalIsPlaying(true);
        onPlayPauseChangeRef.current?.(true);
      }).catch((err) => {
        console.error("Audio playback error:", err);
        setErrorMessage("Trình duyệt chặn tự động phát. Hãy bấm nút Play một lần nữa.");
        setInternalIsPlaying(false);
        onPlayPauseChangeRef.current?.(false);
      });
    }
  };

  // Tua lùi theo khoảng nhảy đã cấu hình.
  const handleRewind = (seconds?: number) => {
    if (examMode || !audioRef.current) return;
    const step = seconds ?? skipStep;
    const newTime = Math.max(clipStart, (audioRef.current.currentTime || clipStart) - step);
    audioRef.current.currentTime = newTime;
    setCurrentTime(newTime);
    if (audioRef.current.paused && autoPlayOnSeek) {
      playSingleAudio(audioRef.current).catch(() => {});
    }
  };

  // Tua tới theo khoảng nhảy đã cấu hình.
  const handleForward = (seconds?: number) => {
    if (examMode || !audioRef.current) return;
    const step = seconds ?? skipStep;
    const rawMax = audioRef.current.duration || duration || 0;
    const maxTime = clipRange?.end !== undefined ? Math.min(rawMax || clipRange.end, clipRange.end) : rawMax;
    const newTime = Math.min(maxTime, Math.max(clipStart, (audioRef.current.currentTime || clipStart) + step));
    audioRef.current.currentTime = newTime;
    setCurrentTime(newTime);
    if (audioRef.current.paused && autoPlayOnSeek) {
      playSingleAudio(audioRef.current).catch(() => {});
    }
  };

  // Tính tỷ lệ vị trí (0 -> 1) dựa theo khung track của các thanh sóng
  const getRatioFromClientX = (clientX: number) => {
    if (!trackRef.current) return 0;
    const rect = trackRef.current.getBoundingClientRect();
    const clickX = clientX - rect.left;
    return Math.max(0, Math.min(1, clickX / rect.width));
  };

  const updateDrag = (clientX: number) => {
    const ratio = getRatioFromClientX(clientX);
    const percent = ratio * 100;
    setDragPercent(percent);

    const rawDur = audioRef.current?.duration || duration || 0;
    const spanDur = clipRange
      ? Math.max(0, (clipRange.end !== undefined ? clipRange.end : rawDur) - clipStart)
      : rawDur;
    const targetAbsoluteTime = clipStart + ratio * spanDur;
    setDragTime(ratio * spanDur);

  };

  const applySeek = (clientX: number) => {
    const ratio = getRatioFromClientX(clientX);
    const rawDur = audioRef.current?.duration || duration || 0;
    const spanDur = clipRange
      ? Math.max(0, (clipRange.end !== undefined ? clipRange.end : rawDur) - clipStart)
      : rawDur;
    const targetAbsoluteTime = clipStart + ratio * spanDur;

    setDragPercent(null);
    if (audioRef.current && spanDur > 0) {
      audioRef.current.currentTime = targetAbsoluteTime;
      setCurrentTime(targetAbsoluteTime);
      if (autoPlayOnSeek) {
        playSingleAudio(audioRef.current).then(() => {
          setInternalIsPlaying(true);
          onPlayPauseChangeRef.current?.(true);
        }).catch((err) => {
          console.warn("Play on seek failed:", err);
        });
      }
    }
  };

  // Use Pointer Events so a touch gesture is not also processed as a mouse seek.
  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if (examMode || (e.pointerType === "mouse" && e.button !== 0)) return;
    e.preventDefault();
    e.currentTarget.setPointerCapture(e.pointerId);
    setIsDragging(true);
    updateDrag(e.clientX);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (isDragging) {
      updateDrag(e.clientX);
      return;
    }
    if (e.pointerType === "mouse") handleHover(e.clientX);
  };

  const handlePointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!isDragging) return;
    setIsDragging(false);
    applySeek(e.clientX);
    if (e.currentTarget.hasPointerCapture(e.pointerId)) e.currentTarget.releasePointerCapture(e.pointerId);
  };

  const handlePointerCancel = (e: React.PointerEvent<HTMLDivElement>) => {
    setIsDragging(false);
    setDragPercent(null);
    if (e.currentTarget.hasPointerCapture(e.pointerId)) e.currentTarget.releasePointerCapture(e.pointerId);
  };

  // Hover di chuột trên khung để xem trước thời gian
  const handleHover = (clientX: number) => {
    const ratio = getRatioFromClientX(clientX);
    const rawDur = audioRef.current?.duration || duration || 0;
    const spanDur = clipRange
      ? Math.max(0, (clipRange.end !== undefined ? clipRange.end : rawDur) - clipStart)
      : rawDur;
    setHoverPercent(ratio * 100);
    setHoverTime(ratio * spanDur);
  };

  // Đổi tốc độ phát
  const cyclePlaybackSpeed = () => {
    const speeds = [0.8, 1.0, 1.2, 1.5];
    const currentIndex = speeds.indexOf(playbackSpeed);
    const nextIndex = (currentIndex + 1) % speeds.length;
    setPlaybackSpeed(speeds[nextIndex]);
  };

  // Format giây thành mm:ss
  const formatTime = (secs: number) => {
    if (!Number.isFinite(secs) || secs < 0) return "00:00";
    const m = Math.floor(secs / 60);
    const s = Math.floor(secs % 60);
    return `${m.toString().padStart(2, "0")}:${s.toString().padStart(2, "0")}`;
  };

  const progressRatio =
    effectiveDuration > 0 ? Math.min(1, Math.max(0, effectiveCurrentTime / effectiveDuration)) : 0;
  const progressPercent = progressRatio * 100;
  // Vị trí thanh dọc dài: khi đang kéo thì theo tay kéo, bình thường theo thời gian phát
  const activePercent = isDragging && dragPercent !== null ? dragPercent : progressPercent;
  // Thời gian hiển thị trên đầu thanh dọc dài
  const activeDisplayTime = isDragging ? dragTime : effectiveCurrentTime;

  return (
    <div className={`bg-white rounded-2xl border border-slate-200/90 p-4 sm:p-5 shadow-xs space-y-3 ${className}`}>
      {/* Thẻ audio ẩn */}
      <audio
        ref={audioRef}
        src={cleanSrc || undefined}
        preload="metadata"
        onLoadedMetadata={(e) => {
          const d = e.currentTarget.duration;
          if (Number.isFinite(d) && d > 0) setDuration(d);
          if (clipRange && e.currentTarget.currentTime < clipStart) {
            e.currentTarget.currentTime = clipStart;
            setCurrentTime(clipStart);
          }
        }}
        onCanPlay={(e) => {
          const d = e.currentTarget.duration;
          if (Number.isFinite(d) && d > 0) setDuration(d);
        }}
        onDurationChange={(e) => {
          const d = e.currentTarget.duration;
          if (Number.isFinite(d) && d > 0) setDuration(d);
        }}
        onTimeUpdate={(e) => {
          const t = e.currentTarget.currentTime;
          const d = e.currentTarget.duration;
          const bounds = segmentBoundsRef.current;
          if (bounds && bounds.endTime !== undefined && bounds.endTime > bounds.startTime && t >= bounds.endTime) {
            if (bounds.loop) {
              e.currentTarget.currentTime = bounds.startTime;
              setCurrentTime(bounds.startTime);
              return;
            } else {
              e.currentTarget.pause();
              setCurrentTime(bounds.endTime);
              segmentBoundsRef.current = null;
              setInternalIsPlaying(false);
              onPlayPauseChangeRef.current?.(false);
              onTimeUpdateCallback?.(bounds.endTime, d || duration);
              return;
            }
          }
          // Dừng khi chạm mốc cuối của đoạn cắt ảo (#t=start,end)
          if (clipRange && clipRange.end !== undefined && clipRange.end > clipStart && t >= clipRange.end) {
            e.currentTarget.pause();
            setCurrentTime(clipRange.end);
            setInternalIsPlaying(false);
            onPlayPauseChangeRef.current?.(false);
            if (examMode) {
              setHasPlayedInExamMode(true);
              if (normalizedUrl) {
                playedExamUrlsRef.current.add(normalizedUrl);
                onExamAudioPlayed?.(normalizedUrl);
              }
            }
            onTimeUpdateCallback?.(clipRange.end - clipStart, effectiveDuration);
            onAudioEnded?.();
            return;
          }
          setCurrentTime(t);
          if (Number.isFinite(d) && d > 0 && Math.abs(d - duration) > 0.1) {
            setDuration(d);
          }
          onTimeUpdateCallback?.(clipRange ? Math.max(0, t - clipStart) : t, effectiveDuration || d || duration);
        }}
        onPlay={() => {
          setInternalIsPlaying(true);
          onPlayPauseChangeRef.current?.(true);
        }}
        onPause={() => {
          if (activeAudioElement === audioRef.current) activeAudioElement = null;
          setInternalIsPlaying(false);
          onPlayPauseChangeRef.current?.(false);
        }}
        onEnded={() => {
          if (activeAudioElement === audioRef.current) activeAudioElement = null;
          setInternalIsPlaying(false);
          onPlayPauseChangeRef.current?.(false);
          if (examMode) {
            setHasPlayedInExamMode(true);
            if (normalizedUrl) {
              playedExamUrlsRef.current.add(normalizedUrl);
              onExamAudioPlayed?.(normalizedUrl);
            }
          }
          // Giữ thanh sóng ở trạng thái hoàn thành đầy đủ khi nói xong
          if (clipRange && clipEnd > clipStart) {
            setCurrentTime(clipEnd);
          } else if (duration > 0) {
            setCurrentTime(duration);
          }
          onAudioEnded?.();
        }}
        onError={(e) => {
          if (!audioUrl?.trim()) return;
          console.error("Audio error event:", e);
          setErrorMessage(
            `Không tìm thấy hoặc không thể đọc tệp âm thanh tại đường dẫn "${audioUrl.trim().split("#")[0]}".`
          );
        }}
        className="hidden"
      />

      {/* Header nhỏ */}
      <div className="flex items-center justify-between text-xs text-slate-500 px-0.5 flex-wrap gap-1.5">
        <div className="flex items-center gap-2 font-medium flex-wrap">
          {title && <span className="text-slate-700 font-bold">{title}</span>}
          <span className="text-[11px] text-slate-400">
            {examMode
              ? "• Chế độ Thi thật: Băng chỉ phát 1 lần (1.0x), khóa tua âm thanh"
              : "• Nhấn vào sóng âm để phát từ điểm mong muốn"}
          </span>
          {clipRange && (
            <span className="px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200 text-[10px] font-bold">
              ✂️ Đoạn câu: {formatTime(clipStart)} – {clipRange.end !== undefined ? formatTime(clipRange.end) : "Hết bài"}
            </span>
          )}
        </div>
        {examMode && (
          <span className="px-2 py-0.5 rounded-full bg-rose-100 text-rose-800 border border-rose-300 text-[10px] font-extrabold">
            {isExamAudioLocked ? "ĐÃ PHÁT XONG (1/1)" : "CHUẨN PHÒNG THI"}
          </span>
        )}
      </div>

      {!audioUrl || !audioUrl.trim() ? (
        <div className="p-2.5 bg-amber-50 text-amber-900 text-xs font-semibold rounded-xl border border-amber-200 flex items-center gap-2">
          <span>⚠️</span>
          <span>Câu hỏi này hiện chưa gắn đường dẫn tệp âm thanh (Audio URL).</span>
        </div>
      ) : !/^(https?:\/\/|blob:|data:|\/)/i.test(audioUrl.trim()) ? (
        <div className="p-2.5 bg-rose-50 text-rose-800 text-xs font-semibold rounded-xl border border-rose-300 flex items-center gap-2">
          <span>❌</span>
          <span>Không tìm thấy tệp âm thanh tại đường dẫn không hợp lệ: &quot;{audioUrl.trim()}&quot;.</span>
        </div>
      ) : errorMessage ? (
        <div className="p-2.5 bg-rose-50 text-rose-800 text-xs font-semibold rounded-xl border border-rose-300">
          ❌ {errorMessage}
        </div>
      ) : null}

      {/* KHỐI SÓNG ÂM TRẢI DÀI 100% KHUNG & HÀNG NÚT ĐIỀU KHIỂN */}
      <div className="flex w-full flex-col gap-3">
        {/* HÀNG 1: THANH SÓNG ÂM TOÀN CHIỀU NGANG (100% WIDTH) */}
        <div
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={handlePointerUp}
          onPointerCancel={handlePointerCancel}
          onPointerEnter={() => setIsHovering(true)}
          onPointerLeave={() => {
            if (!isDragging) setIsHovering(false);
          }}
          className={`w-full py-1.5 select-none touch-none group ${
            examMode ? "cursor-default" : "cursor-pointer"
          }`}
          title={examMode ? "Chế độ Thi thật: Khóa tua âm thanh" : "Kéo hoặc nhấn vào bất kỳ vị trí nào để nghe từ đoạn đó"}
        >
          {/* TRACK SÓNG ÂM (CÙNG HỆ QUY CHIẾU TỌA ĐỘ CHO CẢ CÁC THANH VÀ THANH DỌC) */}
          <div ref={trackRef} className="relative w-full h-9 flex items-center min-w-0">
            {/* Vạch kẻ chỉ thị vị trí chuột hover (khi chưa kéo) */}
            {isHovering && !isDragging && !examMode && effectiveDuration > 0 && Math.abs(hoverPercent - activePercent) > 1.5 && (
              <div
                className="absolute top-0 bottom-0 w-[1.5px] bg-blue-400/70 z-10 pointer-events-none"
                style={{ left: `${hoverPercent}%` }}
              >
                <div className="absolute -top-6 left-1/2 -translate-x-1/2 px-1.5 py-0.5 bg-slate-800/90 text-white font-mono text-[9px] font-medium rounded shadow-sm pointer-events-none whitespace-nowrap">
                  {formatTime(hoverTime)}
                </div>
              </div>
            )}

            {/* Dãy các thanh sóng âm thanh trải đều hết 100% khung */}
            <div className="w-full h-full flex items-center justify-between gap-[2px] sm:gap-[3px] pointer-events-none min-w-0">
              {WAVEFORM_HEIGHTS.map((h, i) => {
                const totalBars = WAVEFORM_HEIGHTS.length;
                const barPercent = totalBars > 1 ? (i / (totalBars - 1)) * 100 : 50;
                const isPlayed = barPercent <= activePercent + 0.35;
                const isNearHead =
                  isPlaying && !isDragging && Math.abs(barPercent - activePercent) < (100 / totalBars) * 2;

                const baseHeightPx = Math.max(6, Math.min(32, Math.round(h * 0.32)));
                const activeHeightPx =
                  isPlaying && !isDragging && (isPlayed || isNearHead)
                    ? Math.max(8, Math.min(34, Math.round(((h * ((i % 3) + 1)) % 100) * 0.32)))
                    : baseHeightPx;

                return (
                  <div
                    key={i}
                    className={`flex-1 min-w-[1.5px] rounded-full transition-all duration-150 ${
                      isPlayed
                        ? isNearHead
                          ? "bg-blue-600 scale-y-110 shadow-xs ring-1 ring-blue-400"
                          : "bg-blue-600"
                        : "bg-slate-300/90 group-hover:bg-slate-400/80"
                    }`}
                    style={{
                      height: `${activeHeightPx}px`,
                    }}
                  />
                );
              })}
            </div>

            {/* THANH DỌC DÀI MÀU XANH (PLAYHEAD / SCRUBBER) LUÔN KHỚP CHÍNH XÁC VỚI CÁC THANH XANH */}
            <div
              className={`absolute top-0 bottom-0 w-[2px] bg-blue-600 z-20 pointer-events-none transition-[left] ${
                isDragging ? "duration-0" : "duration-75"
              } ease-out shadow-xs`}
              style={{ left: `${activePercent}%` }}
            >
              <div
                className={`absolute -top-7 left-1/2 -translate-x-1/2 px-2 py-0.5 bg-blue-600 text-white font-mono text-[10px] font-bold rounded-md shadow-md flex items-center justify-center whitespace-nowrap transition-transform duration-100 ${
                  isDragging ? "scale-100 opacity-100" : "scale-95 opacity-0"
                }`}
              >
                <span>{formatTime(activeDisplayTime)}</span>
                <div className="absolute -bottom-1 left-1/2 -translate-x-1/2 w-0 h-0 border-x-[3.5px] border-x-transparent border-t-[4px] border-t-blue-600" />
              </div>

              <div className="absolute top-1/2 -translate-y-1/2 left-1/2 -translate-x-1/2 w-3 h-3 rounded-full bg-blue-600 ring-2 ring-white shadow-sm" />
            </div>
          </div>
        </div>

        {/* HÀNG 2: NHÓM NÚT ĐIỀU KHIỂN TRÁI & ĐỒNG HỒ / TỐC ĐỘ PHẢI */}
        <div className="flex w-full flex-wrap items-center justify-between gap-2">
          {/* NHÓM NÚT ĐIỀU HƯỚNG: TUA LÙI (-10s) - PLAY/PAUSE - TUA TỚI (+10s) */}
          <div className="flex items-center gap-1.5 sm:gap-2 shrink-0">
            <button
              type="button"
              disabled={examMode}
              onClick={() => handleRewind(3)}
              className="w-9 h-9 sm:w-10 sm:h-10 rounded-full border border-slate-200 bg-slate-50 hover:bg-blue-50 hover:border-blue-300 text-slate-700 hover:text-blue-600 disabled:opacity-35 disabled:cursor-not-allowed flex flex-col items-center justify-center transition active:scale-95 cursor-pointer shadow-xs group"
              title={examMode ? "Khóa tua trong chế độ Thi thật" : "Tua lại 3 giây"}
            >
              <RotateCcw className="w-3.5 h-3.5 transition-transform group-hover:-rotate-45" />
              <span className="text-[9px] font-black -mt-0.5 tracking-tight">-10s</span>
            </button>

            <button
              type="button"
              disabled={isExamAudioLocked}
              onClick={togglePlay}
              className="w-11 h-11 sm:w-12 sm:h-12 rounded-full bg-blue-600 hover:bg-blue-700 disabled:bg-slate-400 disabled:cursor-not-allowed text-white flex items-center justify-center transition shadow-md shadow-blue-500/25 active:scale-95 shrink-0 cursor-pointer"
              title={isExamAudioLocked ? "Đã phát hết lượt nghe trong chế độ Thi thật" : isPlaying ? "Tạm dừng" : "Phát audio"}
            >
              {isPlaying ? (
                <Pause className="w-5 h-5 fill-white" />
              ) : (
                <Play className="w-5 h-5 ml-0.5 fill-white" />
              )}
            </button>

            <button
              type="button"
              disabled={examMode}
              onClick={() => handleForward(3)}
              className="w-9 h-9 sm:w-10 sm:h-10 rounded-full border border-slate-200 bg-slate-50 hover:bg-blue-50 hover:border-blue-300 text-slate-700 hover:text-blue-600 disabled:opacity-35 disabled:cursor-not-allowed flex flex-col items-center justify-center transition active:scale-95 cursor-pointer shadow-xs group"
              title={examMode ? "Khóa tua trong chế độ Thi thật" : "Tua tới 3 giây"}
            >
              <RotateCw className="w-3.5 h-3.5 transition-transform group-hover:rotate-45" />
              <span className="text-[9px] font-black -mt-0.5 tracking-tight">+10s</span>
            </button>
          </div>

          {/* THÔNG TIN THỜI GIAN THỰC & CÁC NÚT TIỆN ÍCH */}
          <div className="flex min-w-0 flex-wrap items-center justify-end gap-1.5 sm:gap-2">
          {/* Badge đồng hồ mm:ss / mm:ss */}
          <span className="font-mono text-[11px] sm:text-xs font-bold text-slate-700 bg-slate-100 px-2 sm:px-2.5 py-1.5 sm:py-2 rounded-xl border border-slate-200/90 whitespace-nowrap">
            {formatTime(effectiveCurrentTime)} / {formatTime(effectiveDuration)}
          </span>

          {/* Nút điều chỉnh tốc độ nghe (0.8x, 1.0x, 1.2x, 1.5x) */}
          {showSpeedControl && !examMode && (
            <button
              type="button"
              onClick={cyclePlaybackSpeed}
              className="px-2 sm:px-2.5 py-1.5 sm:py-2 rounded-xl border border-slate-200 bg-slate-50 hover:bg-slate-100 text-slate-700 text-xs font-bold transition cursor-pointer shrink-0"
              title="Đổi tốc độ phát âm thanh"
            >
              {playbackSpeed}x
            </button>
          )}

          {/* Nút phát lại từ đầu (Replay) nếu bật */}
          {showReplayButton && (
            <button
              type="button"
              onClick={() => {
                if (audioRef.current) {
                  audioRef.current.currentTime = clipStart;
                  setCurrentTime(clipStart);
                  playSingleAudio(audioRef.current).then(() => {
                    setInternalIsPlaying(true);
                    onPlayPauseChangeRef.current?.(true);
                  }).catch(() => {});
                }
                onReplayClick?.();
              }}
              className="inline-flex items-center gap-1.5 px-2.5 py-1.5 sm:py-2 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-bold transition cursor-pointer shrink-0"
              title="Phát lại từ đầu (0:00)"
            >
              <RefreshCw className="w-3.5 h-3.5" />
              {replayCount > 0 && (
                <span className="w-4 h-4 rounded-full bg-slate-200 text-slate-700 text-[10px] flex items-center justify-center font-mono">
                  {replayCount}
                </span>
              )}
            </button>
          )}
          </div>
        </div>
      </div>
    </div>
  );
};
