package com.toeic.ai.toeic_api.questionbank;

import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

public record QuestionBankQuestionRequest(
        String code,
        @NotBlank String part,
        @NotBlank String questionText,
        String passage,
        String imageUrl,
        String audioUrl,
        @NotEmpty List<@Valid QuestionBankOption> options,
        @NotBlank String correctAnswer,
        @NotBlank String skill,
        @NotBlank String difficulty,
        String explanation,
        @NotBlank String status,
        String bilingualPassage,
        String transcript,
        String translation,
        String questionTranslation,
        String trapNote,
        Map<String, String> optionTranslations,
        List<Map<String, Object>> vocabList,
        List<String> tags,
        Long stimulusId,
        Integer groupOrder
) {
    /**
     * Backward-compatible 12-arg constructor preserving existing callers and tests.
     */
    public QuestionBankQuestionRequest(
            String code,
            String part,
            String questionText,
            String passage,
            String imageUrl,
            String audioUrl,
            List<QuestionBankOption> options,
            String correctAnswer,
            String skill,
            String difficulty,
            String explanation,
            String status
    ) {
        this(code, part, questionText, passage, imageUrl, audioUrl, options,
                correctAnswer, skill, difficulty, explanation, status,
                null, null, null, null, null, null, null, null, null, null);
    }
}
