import type {
  DictationQuestion,
  TranscriptSegment,
} from "@/app/admin/content/listening/types";
import {
  buildTranscriptSegmentsFromText,
  compareHeardAudioWithQuestionContent,
  inferToeicPartByQuestionNumber,
  isPart1VisionModelReady,
  predictPart1AnswerFromImageInBrowser,
  requestAiListeningAssist,
  transcribeAudioWithWhisperInBrowser,
} from "@/lib/api/listening";
import {
  buildFastAudioProbeUrl,
  isListeningTranscriptMismatchedWithOptions,
} from "@/lib/listeningParsingCore";

export async function executeFullAiListeningPipeline(params: {
  qIdx: number;
  targetQ: DictationQuestion;
  defaultPart: "ALL" | "Part 1" | "Part 2" | "Part 3" | "Part 4";
  onProgress: (msg: string) => void;
  onPartialTranscript?: (
    partialTranscript: string,
    segments: TranscriptSegment[]
  ) => void;
  prefixLabel?: string;
  forceRetranscribeAudio?: boolean;
  forceVisionMatching?: boolean;
}): Promise<{
  updated: DictationQuestion;
  source: string;
  segmentCount: number;
}> {
  const {
    qIdx,
    targetQ,
    defaultPart,
    onProgress,
    onPartialTranscript,
    prefixLabel = "",
    forceRetranscribeAudio = false,
    forceVisionMatching = false,
  } = params;

  const effectiveQPart =
    targetQ.part ||
    (defaultPart === "ALL"
      ? inferToeicPartByQuestionNumber(qIdx + 1)
      : defaultPart);

  let transcriptText = (targetQ.fullTranscript || "").trim();
  let detectedSegments: TranscriptSegment[] | undefined = targetQ.segments;
  let audioDuration: number | undefined;

  const hasExistingOptions = Boolean(
    targetQ.options?.A?.trim() &&
      targetQ.options?.B?.trim() &&
      targetQ.options?.C?.trim()
  );
  const transcriptAlreadyHasFullOptions =
    /\(\s*A\s*\).*\(\s*B\s*\)/i.test(transcriptText) ||
    transcriptText.split(/(?<=[.?!])\s+/).filter((s) => s.trim().length > 3)
      .length >= 4;

  const hasMismatchBetweenTranscriptAndOptions =
    isListeningTranscriptMismatchedWithOptions(transcriptText, targetQ.options);

  // Nếu câu hỏi mới chỉ lưu 1 câu đáp án lẻ mà chưa có đủ phương án A/B/C/D:
  // giữ câu đó làm gợi ý đáp án đúng rồi cho Whisper nghe lại trọn vẹn Audio.
  const knownAnswerSentenceHint =
    !hasExistingOptions && transcriptText && !transcriptAlreadyHasFullOptions
      ? transcriptText
      : undefined;

  const shouldListenFullAudio =
    Boolean(targetQ.audioUrl?.trim()) &&
    (forceRetranscribeAudio ||
      hasMismatchBetweenTranscriptAndOptions ||
      !transcriptText ||
      (!hasExistingOptions && !transcriptAlreadyHasFullOptions));

  let didTranscribeFreshFromAudio = false;
  if (shouldListenFullAudio && targetQ.audioUrl?.trim()) {
    const sttResult = await transcribeAudioWithWhisperInBrowser(
      targetQ.audioUrl,
      (msg) => onProgress(prefixLabel ? `${prefixLabel} ${msg}` : msg)
    );
    if (sttResult.fullTranscript.trim()) {
      transcriptText = sttResult.fullTranscript.trim();
      detectedSegments = sttResult.segments;
      audioDuration = sttResult.durationSeconds;
      didTranscribeFreshFromAudio = true;
      onPartialTranscript?.(transcriptText, sttResult.segments);
    }
  }

  if (!transcriptText) {
    throw new Error(
      `Câu ${qIdx + 1}: AI không nhận diện được lời thoại từ tệp âm thanh.`
    );
  }

  onProgress(
    `${prefixLabel}AI Biên tập sư đang dịch toàn bộ bài Audio, tách gán phương án A/B/C/D & chấm đáp án đúng cho Câu ${qIdx + 1}...`
  );

  const hasImageAttached = Boolean(targetQ.imageUrl?.trim());
  const isAudioSpokenOptionsPart =
    effectiveQPart === "Part 1" || effectiveQPart === "Part 2";
  const shouldPreserveImportedQuestionAndOptions =
    !isAudioSpokenOptionsPart && hasExistingOptions;
  const normalizedOrigKey = (targetQ.correctAnswer || "").trim().toUpperCase();
  const hasValidOrigKey =
    normalizedOrigKey === "A" ||
    normalizedOrigKey === "B" ||
    normalizedOrigKey === "C" ||
    (effectiveQPart !== "Part 2" && normalizedOrigKey === "D");
  const hasCuratedImportedQa =
    hasExistingOptions &&
    hasValidOrigKey &&
    (!didTranscribeFreshFromAudio || Boolean(targetQ.explanation?.trim()));

  const aiEdit = await requestAiListeningAssist({
    part: effectiveQPart,
    transcript: transcriptText,
    segments: detectedSegments?.map((s) => s.text).filter(Boolean),
    knownAnswerSentenceHint,
    question:
      shouldPreserveImportedQuestionAndOptions || !didTranscribeFreshFromAudio
        ? targetQ.question
        : undefined,
    options:
      shouldPreserveImportedQuestionAndOptions ||
      (!didTranscribeFreshFromAudio && hasExistingOptions)
        ? targetQ.options
        : undefined,
    correctAnswer: targetQ.correctAnswer,
    autoDetectAnswer: !hasCuratedImportedQa,
    hasImage: hasImageAttached,
    existingTranslation: targetQ.vietnameseTranslation,
    existingOptionTranslations: targetQ.optionTranslations,
    existingExplanation: targetQ.explanation,
    existingTrapNote: targetQ.trapNote,
  });

  const aiExtractedValidOpts = Boolean(
    aiEdit.options?.A?.trim() &&
      aiEdit.options?.B?.trim() &&
      aiEdit.options?.C?.trim()
  );

  const pickOption = (key: "A" | "B" | "C" | "D"): string => {
    if (shouldPreserveImportedQuestionAndOptions) {
      return (
        targetQ.options?.[key]?.trim() || aiEdit.options?.[key]?.trim() || ""
      );
    }
    if (didTranscribeFreshFromAudio && aiExtractedValidOpts) {
      return (
        aiEdit.options?.[key]?.trim() || targetQ.options?.[key]?.trim() || ""
      );
    }
    return (
      targetQ.options?.[key]?.trim() || aiEdit.options?.[key]?.trim() || ""
    );
  };

  const nextOpts = {
    A: pickOption("A"),
    B: pickOption("B"),
    C: pickOption("C"),
    D: effectiveQPart === "Part 2" ? "" : pickOption("D"),
  };

  const nextOptTrans = {
    A: aiEdit.optionTranslations?.A || targetQ.optionTranslations?.A || "",
    B: aiEdit.optionTranslations?.B || targetQ.optionTranslations?.B || "",
    C: aiEdit.optionTranslations?.C || targetQ.optionTranslations?.C || "",
    D:
      effectiveQPart === "Part 2"
        ? ""
        : aiEdit.optionTranslations?.D ||
          targetQ.optionTranslations?.D ||
          "",
  };

  const rawCandidateKey = (
    aiEdit.correctAnswer ||
    targetQ.correctAnswer ||
    "A"
  )
    .trim()
    .toUpperCase();
  const finalCorrectAnswer: "A" | "B" | "C" | "D" =
    rawCandidateKey === "B" ||
    rawCandidateKey === "C" ||
    rawCandidateKey === "D"
      ? rawCandidateKey
      : "A";
  const finalExplanation = aiEdit.explanation || targetQ.explanation || "";
  let finalSource = aiEdit.source;
  const extraNote = aiEdit.answerConfidenceNote || "";

  const finalFullTranscript = (aiEdit.transcript || transcriptText).trim();
  const finalFullVi = (
    aiEdit.vietnameseTranslation ||
    targetQ.vietnameseTranslation ||
    ""
  ).trim();

  const finalSegments =
    detectedSegments && detectedSegments.length > 0
      ? buildTranscriptSegmentsFromText(
          finalFullTranscript,
          finalFullVi,
          audioDuration
        ).map((seg, sIdx) => ({
          ...seg,
          startTime: detectedSegments?.[sIdx]?.startTime ?? seg.startTime,
          endTime: detectedSegments?.[sIdx]?.endTime ?? seg.endTime,
        }))
      : buildTranscriptSegmentsFromText(
          finalFullTranscript,
          finalFullVi,
          audioDuration
        );

  let updated: DictationQuestion = {
    ...targetQ,
    fullTranscript: finalFullTranscript,
    vietnameseTranslation: finalFullVi,
    question: aiEdit.question || targetQ.question?.trim() || "",
    options: nextOpts,
    optionTranslations: nextOptTrans,
    correctAnswer: finalCorrectAnswer,
    explanation: finalExplanation,
    trapNote: aiEdit.trapNote || targetQ.trapNote || "",
    segments: finalSegments,
  };

  if (
    effectiveQPart === "Part 1" &&
    targetQ.imageUrl?.trim() &&
    !knownAnswerSentenceHint &&
    (forceVisionMatching || forceRetranscribeAudio || isPart1VisionModelReady())
  ) {
    const rec = await reconcilePart1WithVisionAndAudio({
      targetQ: updated,
      qNum: qIdx + 1,
      prefixLabel,
      allowAudioRecovery: !didTranscribeFreshFromAudio,
      preserveCuratedOnLowConfidence: hasCuratedImportedQa && !forceVisionMatching,
      didAlreadyTranscribeAudio: didTranscribeFreshFromAudio,
      onProgress,
    });
    updated = rec.updated;
    if (rec.matched) {
      finalSource = `${aiEdit.source} + CLIP Vision${rec.repairedFromAudio ? " & Audio Sync" : ""}`;
    } else if (rec.mismatched) {
      finalSource = `${aiEdit.source} + CLIP Vision (Cảnh báo lệch ảnh)`;
    }
  } else if (extraNote && !updated.explanation.includes(extraNote)) {
    updated = {
      ...updated,
      explanation: `${updated.explanation} (${extraNote})`.trim(),
    };
  }

  return { updated, source: finalSource, segmentCount: updated.segments?.length || finalSegments.length };
}

export interface Part1MultimodalReconcileResult {
  updated: DictationQuestion;
  matched: boolean;
  mismatched: boolean;
  repairedFromAudio: boolean;
  confidencePercent: number;
  mismatchReason?: string;
  visionError?: string;
  audioError?: string;
}

/**
 * Cơ chế đồng bộ đa phương thức cho Part 1:
 * AI vừa XEM ẢNH (CLIP Vision) vừa NGHE ÂM THANH MP3 (Whisper STT),
 * tự khôi phục A/B/C/D theo đúng Audio nếu phát hiện text bị lệch âm thanh/ảnh, rồi chốt đáp án đúng.
 */
export async function reconcilePart1WithVisionAndAudio(params: {
  targetQ: DictationQuestion;
  qNum: number;
  prefixLabel?: string;
  allowAudioRecovery?: boolean;
  forceAudioSync?: boolean;
  preserveCuratedOnLowConfidence?: boolean;
  didAlreadyTranscribeAudio?: boolean;
  onProgress?: (msg: string) => void;
}): Promise<Part1MultimodalReconcileResult> {
  const {
    targetQ,
    qNum,
    prefixLabel = "",
    allowAudioRecovery = true,
    forceAudioSync = false,
    preserveCuratedOnLowConfidence = false,
    didAlreadyTranscribeAudio = false,
    onProgress,
  } = params;

  let workQ: DictationQuestion = { ...targetQ };
  const cleanImg = (workQ.imageUrl || "").trim();
  const hasCoreOpts = (q: DictationQuestion) =>
    Boolean(q.options?.A?.trim() && q.options?.B?.trim() && q.options?.C?.trim());

  let visionError: string | undefined;
  let audioError: string | undefined;
  let visionMatch =
    cleanImg && hasCoreOpts(workQ)
      ? await predictPart1AnswerFromImageInBrowser(
          cleanImg,
          workQ.options || {},
          (msg) => onProgress?.(prefixLabel ? `${prefixLabel}${msg}` : msg),
          (err) => {
            visionError = err;
          }
        )
      : null;

  let repairedFromAudio = false;
  const shouldRecoverFromAudio =
    allowAudioRecovery &&
    !didAlreadyTranscribeAudio &&
    Boolean(workQ.audioUrl?.trim()) &&
    (forceAudioSync ||
      !hasCoreOpts(workQ) ||
      !visionMatch ||
      visionMatch.isImageMismatchedWithOptions ||
      visionMatch.isLowConfidence);

  if (shouldRecoverFromAudio && workQ.audioUrl?.trim()) {
    try {
      onProgress?.(
        `${prefixLabel}🎙️ AI Whisper đang nghe trực tiếp file MP3 Câu ${qNum} để đối chiếu nội dung & ảnh...`
      );
      const stt = await transcribeAudioWithWhisperInBrowser(workQ.audioUrl, (msg) =>
        onProgress?.(prefixLabel ? `${prefixLabel}${msg}` : msg)
      );
      const heardText = stt.fullTranscript.trim();
      if (heardText) {
        const cmp = compareHeardAudioWithQuestionContent({
          part: "Part 1",
          heardTranscript: heardText,
          importedTranscript: workQ.fullTranscript,
          options: workQ.options,
        });
        const heardWordCount = heardText.split(/\s+/).filter(Boolean).length;
        const shouldRebuildFromAudio =
          !hasCoreOpts(workQ) ||
          cmp.status === "mismatch" ||
          (heardWordCount >= 8 && cmp.similarityPercent < 55);

        if (shouldRebuildFromAudio) {
          const aiEdit = await requestAiListeningAssist({
            part: "Part 1",
            transcript: heardText,
            segments: stt.segments?.map((s) => s.text).filter(Boolean),
            hasImage: Boolean(cleanImg),
            forceRedetectAnswer: true,
          });
          const rebuiltOpts = {
            A: (aiEdit.options?.A || workQ.options?.A || "").trim(),
            B: (aiEdit.options?.B || workQ.options?.B || "").trim(),
            C: (aiEdit.options?.C || workQ.options?.C || "").trim(),
            D: (aiEdit.options?.D || workQ.options?.D || "").trim(),
          };
          if (rebuiltOpts.A && rebuiltOpts.B && rebuiltOpts.C) {
            repairedFromAudio = true;
            const rebuiltTrans = {
              A: aiEdit.optionTranslations?.A || workQ.optionTranslations?.A || "",
              B: aiEdit.optionTranslations?.B || workQ.optionTranslations?.B || "",
              C: aiEdit.optionTranslations?.C || workQ.optionTranslations?.C || "",
              D: aiEdit.optionTranslations?.D || workQ.optionTranslations?.D || "",
            };
            const fullVi = (
              aiEdit.vietnameseTranslation ||
              workQ.vietnameseTranslation ||
              ""
            ).trim();
            const fullTrans = (aiEdit.transcript || heardText).trim();
            workQ = {
              ...workQ,
              fullTranscript: fullTrans,
              vietnameseTranslation: fullVi,
              options: rebuiltOpts,
              optionTranslations: rebuiltTrans,
              correctAnswer: aiEdit.correctAnswer || workQ.correctAnswer,
              segments: buildTranscriptSegmentsFromText(
                fullTrans,
                fullVi,
                stt.durationSeconds
              ),
              explanation: aiEdit.explanation || workQ.explanation || "",
              trapNote: aiEdit.trapNote || workQ.trapNote || "",
            };
          }
        }
      }
    } catch (err) {
      audioError =
        err instanceof Error ? err.message : `Không thể đọc Audio MP3 Câu ${qNum}.`;
    }
  }

  if (cleanImg && hasCoreOpts(workQ) && (!visionMatch || repairedFromAudio || forceAudioSync)) {
    visionError = undefined;
    visionMatch = await predictPart1AnswerFromImageInBrowser(
      cleanImg,
      workQ.options || {},
      (msg) => onProgress?.(prefixLabel ? `${prefixLabel}${msg}` : msg),
      (err) => {
        visionError = err;
      }
    );
  }

  if (!visionMatch) {
    return {
      updated: workQ,
      matched: false,
      mismatched: false,
      repairedFromAudio,
      confidencePercent: 0,
      visionError,
      audioError,
    };
  }

  const preservedKey = (workQ.correctAnswer || "A").toUpperCase() as
    | "A"
    | "B"
    | "C"
    | "D";

  if (visionMatch.isImageMismatchedWithOptions) {
    const warnText =
      visionMatch.mismatchReason ||
      `Ảnh Câu ${qNum} không khớp nội dung 4 phương án Audio.`;
    const syncNote = repairedFromAudio ? " Đã nghe & cập nhật lại A/B/C/D theo MP3." : "";
    const prevExpl = (workQ.explanation || "").trim();
    const nextExpl = prevExpl.includes(warnText)
      ? prevExpl
      : `⚠️ Cảnh báo lệch Ảnh–Audio: ${warnText}.${syncNote} Giữ nguyên đáp án [${preservedKey}] — vui lòng đổi ảnh đúng cho câu ${qNum}.${
          prevExpl ? ` (${prevExpl})` : ""
        }`;
    return {
      updated: {
        ...workQ,
        correctAnswer: preservedKey,
        explanation: nextExpl,
        trapNote: `⚠️ ${warnText}`,
      },
      matched: false,
      mismatched: true,
      repairedFromAudio,
      confidencePercent: visionMatch.confidencePercent,
      mismatchReason: warnText,
    };
  }

  if (
    preserveCuratedOnLowConfidence &&
    visionMatch.isLowConfidence &&
    !repairedFromAudio &&
    Boolean(workQ.correctAnswer?.trim() && workQ.explanation?.trim())
  ) {
    return {
      updated: {
        ...workQ,
        trapNote:
          workQ.trapNote ||
          `CLIP Vision độ phân biệt tranh thấp (${visionMatch.confidencePercent}%), giữ nguyên đáp án gốc [${preservedKey}].`,
      },
      matched: false,
      mismatched: false,
      repairedFromAudio,
      confidencePercent: visionMatch.confidencePercent,
    };
  }

  const chosenEn = workQ.options?.[visionMatch.bestKey] || "";
  const chosenVi = workQ.optionTranslations?.[visionMatch.bestKey] || "";
  const audioSyncBadge = repairedFromAudio ? " · Đã nghe MP3 đồng bộ lại A/B/C/D" : "";
  const nextExpl = `🖼️🎙️ AI đã xem ảnh & đối chiếu Audio chọn đáp án ${visionMatch.bestKey} (độ khớp ${visionMatch.confidencePercent}%${audioSyncBadge}): "${chosenEn}"${
    chosenVi ? ` – ${chosenVi}` : ""
  }.`;

  return {
    updated: {
      ...workQ,
      correctAnswer: visionMatch.bestKey,
      explanation: nextExpl,
      trapNote: repairedFromAudio
        ? workQ.trapNote || ""
        : workQ.trapNote?.includes("⚠️")
        ? ""
        : workQ.trapNote || "",
    },
    matched: true,
    mismatched: false,
    repairedFromAudio,
    confidencePercent: visionMatch.confidencePercent,
  };
}

/**
 * Khi có câu Part 1 bị lệch ảnh so với Audio MP3, tự động thử đối chiếu chéo với các ảnh Part 1 khác
 * đang có trong đề (chỉ lấy từ ảnh thừa hoặc câu cũng đang bị lệch, không lấy ảnh của câu đã khớp chuẩn).
 */
export async function rematchPart1MismatchedImages(params: {
  entries: Array<{
    qNum: number;
    question: DictationQuestion;
    matchedCleanly: boolean;
    mismatched: boolean;
  }>;
  extraImagePool?: string[];
  onProgress?: (msg: string) => void;
}): Promise<
  Array<{
    qNum: number;
    updatedImageUrl: string;
    bestKey: "A" | "B" | "C" | "D";
    confidencePercent: number;
    explanation: string;
  }>
> {
  const { entries, extraImagePool = [], onProgress } = params;
  const mismatchedRows = entries.filter(
    (e) =>
      e.mismatched &&
      Boolean(e.question.options?.A?.trim() && e.question.options?.B?.trim() && e.question.options?.C?.trim())
  );
  if (mismatchedRows.length === 0) return [];

  const protectedCleanImages = new Set(
    entries
      .filter((e) => e.matchedCleanly && e.question.imageUrl?.trim())
      .map((e) => e.question.imageUrl!.trim())
  );

  const candidateImages = Array.from(
    new Set([
      ...entries
        .filter((e) => !e.matchedCleanly && e.question.imageUrl?.trim())
        .map((e) => e.question.imageUrl!.trim()),
      ...extraImagePool.map((u) => (u || "").trim()).filter(Boolean),
    ])
  ).filter((u) => !protectedCleanImages.has(u));

  if (candidateImages.length === 0) return [];

  const assignedImages = new Set<string>();
  const fixes: Array<{
    qNum: number;
    updatedImageUrl: string;
    bestKey: "A" | "B" | "C" | "D";
    confidencePercent: number;
    explanation: string;
  }> = [];

  for (const row of mismatchedRows) {
    let bestImg: string | null = null;
    let bestKey: "A" | "B" | "C" | "D" = "A";
    let bestConf = 0;

    for (const imgUrl of candidateImages) {
      if (assignedImages.has(imgUrl)) continue;
      if (imgUrl === (row.question.imageUrl || "").trim()) continue;
      const m = await predictPart1AnswerFromImageInBrowser(
        imgUrl,
        row.question.options || {},
        (msg) => onProgress?.(`[Ghép lại ảnh Câu ${row.qNum}] ${msg}`)
      );
      if (
        m &&
        !m.isImageMismatchedWithOptions &&
        !m.isLowConfidence &&
        m.confidencePercent >= 48 &&
        m.confidencePercent > bestConf
      ) {
        bestImg = imgUrl;
        bestKey = m.bestKey;
        bestConf = m.confidencePercent;
      }
    }

    if (bestImg) {
      assignedImages.add(bestImg);
      const chosenEn = row.question.options?.[bestKey] || "";
      const chosenVi = row.question.optionTranslations?.[bestKey] || "";
      fixes.push({
        qNum: row.qNum,
        updatedImageUrl: bestImg,
        bestKey,
        confidencePercent: bestConf,
        explanation: `🖼️🎙️🔄 AI đã tự tìm & ghép lại đúng bức ảnh khớp với Audio (độ khớp ${bestConf}%), chọn đáp án ${bestKey}: "${chosenEn}"${
          chosenVi ? ` – ${chosenVi}` : ""
        }.`,
      });
    }
  }

  return fixes;
}

/**
 * Kiểm tra chéo file MP3 thật cho Part 2, Part 3, Part 4 bằng Whisper:
 * - Part 3/4 dùng đoạn mở đầu #t=0,14 (nhanh gấp ~4 lần) cho cụm 3 câu; nếu phát hiện lệch mới nghe full đoạn để sửa.
 * - Part 2 nghe file ngắn ~5s và tự sửa lại A/B/C + đáp án nếu MP3 khác với nội dung chữ hiện có.
 */
export async function auditAndRepairPart234AudioWithWhisper(params: {
  part: "Part 2" | "Part 3" | "Part 4";
  qNum: number;
  audioUrl: string;
  transcript?: string;
  questionText?: string;
  options?: { A?: string; B?: string; C?: string; D?: string };
  correctAnswer?: string;
  hasCuratedKey?: boolean;
  hasImage?: boolean;
  onProgress?: (msg: string) => void;
}): Promise<{
  audioStatus: "matched" | "repaired" | "mismatch";
  similarityPercent: number;
  repairedTranscript?: string;
  repairedTranslation?: string;
  repairedQuestion?: string;
  repairedOptions?: { A: string; B: string; C: string; D: string };
  repairedOptionTranslations?: { A: string; B: string; C: string; D: string };
  repairedCorrectAnswer?: "A" | "B" | "C" | "D";
  repairedExplanation?: string;
  repairedTrapNote?: string;
}> {
  const {
    part,
    qNum,
    audioUrl,
    transcript,
    questionText,
    options,
    correctAnswer,
    hasCuratedKey = false,
    hasImage = false,
    onProgress,
  } = params;

  const isLongPart = part === "Part 3" || part === "Part 4";
  const probeUrl = isLongPart ? buildFastAudioProbeUrl(audioUrl, 14) : audioUrl;
  const sttProbe = await transcribeAudioWithWhisperInBrowser(probeUrl, onProgress);
  const heardProbe = sttProbe.fullTranscript.trim();

  const cmp = compareHeardAudioWithQuestionContent({
    part,
    heardTranscript: heardProbe,
    importedTranscript: transcript,
    questionText,
    options,
  });

  if (cmp.status === "matched") {
    return {
      audioStatus: "matched",
      similarityPercent: cmp.similarityPercent,
    };
  }

  // Nếu Part 2 thiếu hoặc lệch MP3, hoặc Part 3/4 nghe thử 14s bị lệch -> nghe full đoạn audio để sửa cho khớp
  let fullHeard = heardProbe;
  let fullSegments = sttProbe.segments;
  if (isLongPart && probeUrl !== audioUrl) {
    const fullStt = await transcribeAudioWithWhisperInBrowser(audioUrl, (m) =>
      onProgress?.(`[Nghe đầy đủ đoạn lệch Câu ${qNum}] ${m}`)
    );
    if (fullStt.fullTranscript.trim()) {
      fullHeard = fullStt.fullTranscript.trim();
      fullSegments = fullStt.segments;
    }
  }

  if (!fullHeard) {
    return {
      audioStatus: "mismatch",
      similarityPercent: cmp.similarityPercent,
    };
  }

  const aiEdit = await requestAiListeningAssist({
    part,
    transcript: fullHeard,
    segments: fullSegments?.map((s) => s.text).filter(Boolean),
    question: isLongPart ? questionText : undefined,
    options: isLongPart ? options : undefined,
    correctAnswer: hasCuratedKey ? correctAnswer : undefined,
    autoDetectAnswer: !(isLongPart && hasCuratedKey),
    forceRedetectAnswer: !hasCuratedKey || part === "Part 2",
    hasImage,
  });

  return {
    audioStatus: "repaired",
    similarityPercent: cmp.similarityPercent,
    repairedTranscript: (aiEdit.transcript || fullHeard).trim(),
    repairedTranslation: aiEdit.vietnameseTranslation || "",
    repairedQuestion: aiEdit.question || questionText || "",
    repairedOptions: aiEdit.options,
    repairedOptionTranslations: aiEdit.optionTranslations,
    repairedCorrectAnswer: aiEdit.correctAnswer,
    repairedExplanation: aiEdit.explanation,
    repairedTrapNote: aiEdit.trapNote,
  };
}
