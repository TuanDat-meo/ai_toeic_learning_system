import type { QuestionPart } from "@/app/admin/content/questions/types";

export interface PartFieldRequirements {
  requiresImage: boolean;
  allowsOptionalImage: boolean;
  requiresAudio: boolean;
  allowsTranscript: boolean;
  requiresPassage: boolean;
  allowsBilingualPassage: boolean;
  minOptions: number;
  maxOptions: number;
  defaultSkill: string;
  helperText: string;
}

export function getPartFieldRequirements(part: QuestionPart): PartFieldRequirements {
  switch (part) {
    case "Part 1":
      return {
        requiresImage: true,
        allowsOptionalImage: true,
        requiresAudio: true,
        allowsTranscript: true,
        requiresPassage: false,
        allowsBilingualPassage: false,
        minOptions: 4,
        maxOptions: 4,
        defaultSkill: "Listening (Nghe hiểu)",
        helperText: "Part 1 (Mô tả tranh): bắt buộc có Hình ảnh, Âm thanh và đủ 4 phương án A–D.",
      };
    case "Part 2":
      return {
        requiresImage: false,
        allowsOptionalImage: false,
        requiresAudio: true,
        allowsTranscript: true,
        requiresPassage: false,
        allowsBilingualPassage: false,
        minOptions: 3,
        maxOptions: 4,
        defaultSkill: "Listening (Nghe hiểu)",
        helperText: "Part 2 (Hỏi – Đáp): bắt buộc có Âm thanh và 3 phương án A–C (hoặc 4 phương án A–D).",
      };
    case "Part 3":
    case "Part 4":
      return {
        requiresImage: false,
        allowsOptionalImage: true,
        requiresAudio: true,
        allowsTranscript: true,
        requiresPassage: false,
        allowsBilingualPassage: false,
        minOptions: 4,
        maxOptions: 4,
        defaultSkill: "Listening (Nghe hiểu)",
        helperText: `${part}: bắt buộc có Âm thanh, khuyến khích có Lời thoại (transcript) và đủ 4 phương án A–D.`,
      };
    case "Part 6":
    case "Part 7":
      return {
        requiresImage: false,
        allowsOptionalImage: true,
        requiresAudio: false,
        allowsTranscript: false,
        requiresPassage: true,
        allowsBilingualPassage: true,
        minOptions: 4,
        maxOptions: 4,
        defaultSkill: "Reading (Đọc hiểu)",
        helperText: `${part}: bắt buộc có Đoạn văn (passage) hoặc thuộc nhóm stimulus dùng chung, đủ 4 phương án A–D.`,
      };
    case "Grammar":
      return {
        requiresImage: false,
        allowsOptionalImage: false,
        requiresAudio: false,
        allowsTranscript: false,
        requiresPassage: false,
        allowsBilingualPassage: false,
        minOptions: 4,
        maxOptions: 4,
        defaultSkill: "Grammar (Ngữ pháp)",
        helperText: "Grammar: câu hỏi độc lập kèm 4 phương án A–D và giải thích ngữ pháp.",
      };
    case "Vocabulary":
      return {
        requiresImage: false,
        allowsOptionalImage: false,
        requiresAudio: false,
        allowsTranscript: false,
        requiresPassage: false,
        allowsBilingualPassage: false,
        minOptions: 4,
        maxOptions: 4,
        defaultSkill: "Vocabulary (Từ vựng)",
        helperText: "Vocabulary: câu hỏi kiểm tra từ vựng với 4 phương án A–D.",
      };
    case "Part 5":
    default:
      return {
        requiresImage: false,
        allowsOptionalImage: false,
        requiresAudio: false,
        allowsTranscript: false,
        requiresPassage: false,
        allowsBilingualPassage: false,
        minOptions: 4,
        maxOptions: 4,
        defaultSkill: "Reading (Đọc hiểu)",
        helperText: "Part 5 (Hoàn thành câu): câu hỏi ngắn, đủ 4 phương án A–D.",
      };
  }
}

export interface CanonicalQuestionFormInput {
  part: QuestionPart;
  skill: string;
  questionText: string;
  passage?: string;
  imageUrl?: string;
  audioUrl?: string;
  hasSharedStimulusPassage?: boolean;
  optA: string;
  optB: string;
  optC: string;
  optD?: string;
  correctAnswer: string;
}

export function validateCanonicalQuestionForm(
  input: CanonicalQuestionFormInput,
): Record<string, string> {
  const errors: Record<string, string> = {};
  const req = getPartFieldRequirements(input.part);

  if (!input.skill?.trim()) {
    errors.skill = "Vui lòng nhập hoặc chọn kỹ năng.";
  } else if (input.skill.trim().length > 128) {
    errors.skill = "Kỹ năng tối đa 128 ký tự.";
  }

  if (!input.questionText?.trim()) {
    errors.questionText = "Vui lòng nhập nội dung câu hỏi.";
  }

  if (req.requiresImage && !input.imageUrl?.trim()) {
    errors.imageUrl = `${input.part} bắt buộc phải có URL hoặc file hình ảnh.`;
  }

  if (req.requiresAudio && !input.audioUrl?.trim()) {
    errors.audioUrl = `${input.part} bắt buộc phải có URL hoặc file âm thanh.`;
  }

  if (req.requiresPassage && !input.passage?.trim() && !input.hasSharedStimulusPassage) {
    errors.passage = `${input.part} bắt buộc phải có đoạn văn (passage).`;
  }

  if (!input.optA?.trim()) errors.optA = "Phương án A không được để trống.";
  if (!input.optB?.trim()) errors.optB = "Phương án B không được để trống.";
  if (!input.optC?.trim()) errors.optC = "Phương án C không được để trống.";
  if (req.minOptions >= 4 && !input.optD?.trim()) {
    errors.optD = `${input.part} yêu cầu đủ 4 phương án (thiếu D).`;
  }

  const validKeys = new Set<string>(["A", "B", "C"]);
  if (input.optD?.trim()) validKeys.add("D");
  const ans = (input.correctAnswer || "").trim().toUpperCase();
  if (!validKeys.has(ans)) {
    errors.correctAnswer = "Đáp án đúng phải thuộc các phương án đã nhập.";
  }

  return errors;
}

export function parseTagsInput(raw: string): string[] {
  if (!raw?.trim()) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const piece of raw.split(",")) {
    const clean = piece.trim();
    if (clean && !seen.has(clean)) {
      seen.add(clean);
      out.push(clean);
    }
  }
  return out.slice(0, 20);
}

export function formatTagsInput(tags?: string[] | null): string {
  if (!tags || tags.length === 0) return "";
  return tags.join(", ");
}
