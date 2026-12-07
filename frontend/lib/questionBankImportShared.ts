import type {
  QuestionDifficulty,
  QuestionPart,
} from "../app/admin/content/questions/types.ts";
import type { ExerciseCardData } from "../app/admin/content/reading/types.ts";
import { createQuestionBankQuestion } from "./api/questionBank.ts";

export {
  assembleListeningFromQuestionBank,
  convertQuestionItemToMockInput,
  filterQuestionBankItems,
  parseExplicitQuestionBankPart,
  type QuestionBankFilterCriteria,
  type QuestionBankStats,
} from "./questionBankAssembly.ts";

/**
 * Kế thừa y hệt cơ chế lưu Reading import vào Ngân hàng câu hỏi của trang Ngân hàng câu hỏi Admin
 * (part, code, passage, options, correctAnswer, skill, difficulty, explanation, status).
 */
export async function saveReadingCardsToQuestionBank(
  imported: ExerciseCardData | ExerciseCardData[],
  options?: { difficulty?: QuestionDifficulty }
): Promise<{ savedCount: number }> {
  const cards = Array.isArray(imported) ? imported : [imported];
  let savedCount = 0;

  for (const card of cards) {
    const part: QuestionPart =
      card.category === "part6"
        ? "Part 6"
        : card.category === "part7"
        ? "Part 7"
        : card.category === "grammar"
        ? "Grammar"
        : "Part 5";
    const status = card.status === "published" ? "PUBLISHED" : "DRAFT";
    const sharedPassage = [
      card.passageText,
      ...(card.passages || []).map((passage) => passage.text),
    ]
      .filter((text): text is string => Boolean(text?.trim()))
      .join("\n\n");
    const sharedPassageVi = [
      card.passageTextVi,
      ...(card.passages || []).map((passage) => passage.textVi),
    ]
      .filter((text): text is string => Boolean(text?.trim()))
      .join("\n\n");

    for (const [index, question] of card.sampleQuestions.entries()) {
      const qOptions = question.options
        .map((text, optionIndex) => ({
          id: String.fromCharCode(65 + optionIndex),
          text: text.trim(),
          isCorrect: optionIndex === question.correctIndex,
        }))
        .filter((option) => option.text);

      if (
        !question.question.trim() ||
        qOptions.length < 2 ||
        !qOptions.some((option) => option.isCorrect)
      ) {
        continue;
      }

      const passage =
        question.passageText ||
        question.passages?.map((item) => item.text).filter(Boolean).join("\n\n") ||
        sharedPassage;
      const bilingualPassage =
        question.passageTextVi ||
        question.passages?.map((item) => item.textVi).filter(Boolean).join("\n\n") ||
        sharedPassageVi;
      const optionTranslations =
        Array.isArray(question.optionMeanings) && question.optionMeanings.some((m) => m?.trim())
          ? {
              A: question.optionMeanings[0] || "",
              B: question.optionMeanings[1] || "",
              C: question.optionMeanings[2] || "",
              D: question.optionMeanings[3] || "",
            }
          : undefined;
      const baseExplanation = (question.explanation || "").trim();
      const stepsText = Array.isArray(question.steps)
        ? question.steps
            .map((s, sIdx) => `${s.title || `Bước ${sIdx + 1}`}: ${s.desc || ""}`.trim())
            .filter(Boolean)
            .join("\n")
        : "";
      const fullExplanation = stepsText
        ? baseExplanation && !baseExplanation.includes("Bước 1")
          ? `${baseExplanation}\n\n${stepsText}`
          : baseExplanation || stepsText
        : baseExplanation;
      const questionVocab =
        Array.isArray(question.vocabList) && question.vocabList.length > 0
          ? (question.vocabList as unknown as Record<string, unknown>[])
          : Array.isArray(card.vocabList) && card.vocabList.length > 0
          ? (card.vocabList as unknown as Record<string, unknown>[])
          : undefined;

      await createQuestionBankQuestion({
        code: `${card.id}-${question.questionNum || index + 1}`
          .replace(/[^a-zA-Z0-9_-]/g, "-")
          .slice(-120),
        part,
        questionText: question.question,
        passage: passage || undefined,
        ...(bilingualPassage ? { bilingualPassage } : {}),
        ...(question.bilingual?.trim()
          ? { questionTranslation: question.bilingual.trim() }
          : {}),
        options: qOptions,
        ...(optionTranslations ? { optionTranslations } : {}),
        correctAnswer: qOptions.find((option) => option.isCorrect)!.id,
        skill:
          part === "Grammar" || part === "Part 5"
            ? "Grammar (Ngữ pháp)"
            : "Reading (Đọc hiểu)",
        difficulty: options?.difficulty || "650-750",
        explanation: fullExplanation,
        ...(questionVocab ? { vocabList: questionVocab } : {}),
        status,
      });
      savedCount += 1;
    }
  }

  return { savedCount };
}
