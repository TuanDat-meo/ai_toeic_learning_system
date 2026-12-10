package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QuestionBankCanonicalValidatorTest {

    @Test
    void normalizesPartsDifficultiesDefaultSkillsAndOptions() {
        assertThat(QuestionBankCanonicalValidator.normalizePart(null)).isEmpty();
        assertThat(QuestionBankCanonicalValidator.normalizePart("part 3")).isEqualTo("PART_3");
        assertThat(QuestionBankCanonicalValidator.normalizePart("5")).isEqualTo("PART_5");
        assertThat(QuestionBankCanonicalValidator.normalizePart("ngữ pháp")).isEqualTo("GRAMMAR");
        assertThat(QuestionBankCanonicalValidator.normalizePart("từ vựng")).isEqualTo("VOCABULARY");
        assertThat(QuestionBankCanonicalValidator.normalizePart("custom")).isEqualTo("CUSTOM");

        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty(null)).isEqualTo("650-750");
        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty("550-650")).isEqualTo("550-650");
        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty("A1")).isEqualTo("450-550");
        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty("ELEMENTARY")).isEqualTo("550-650");
        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty("B2")).isEqualTo("650-750");
        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty("C1")).isEqualTo("750-850");
        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty("ADVANCED")).isEqualTo("850-900+");
        assertThat(QuestionBankCanonicalValidator.normalizeDifficulty("UNKNOWN")).isEqualTo("650-750");

        assertThat(QuestionBankCanonicalValidator.defaultSkillForPart(null)).isEqualTo("Reading (Đọc hiểu)");
        assertThat(QuestionBankCanonicalValidator.defaultSkillForPart("PART_2")).isEqualTo("Listening (Nghe hiểu)");
        assertThat(QuestionBankCanonicalValidator.defaultSkillForPart("GRAMMAR")).isEqualTo("Grammar (Ngữ pháp)");
        assertThat(QuestionBankCanonicalValidator.defaultSkillForPart("VOCABULARY")).isEqualTo("Vocabulary (Từ vựng)");
        assertThat(QuestionBankCanonicalValidator.defaultSkillForPart("PART_5")).isEqualTo("Reading (Đọc hiểu)");

        assertThat(QuestionBankCanonicalValidator.normalizeOptions("PART_5", null)).isEmpty();
        assertThat(QuestionBankCanonicalValidator.normalizeOptions("PART_2", Map.of("a", "Yes", "b", "No", "c", "Maybe")))
                .containsExactlyInAnyOrderEntriesOf(Map.of("A", "Yes", "B", "No", "C", "Maybe"));
        assertThat(QuestionBankCanonicalValidator.normalizeOptions("PART_5", Map.of("A", "1", "b", " ", "C", "3", "D", "4")))
                .containsExactlyInAnyOrderEntriesOf(Map.of("A", "1", "C", "3", "D", "4"));
    }

    @Test
    void validatesCrudRulesAcrossParts() {
        List<QuestionBankOption> validOpts = List.of(
                new QuestionBankOption("A", "Opt A", true),
                new QuestionBankOption("B", "Opt B", false),
                new QuestionBankOption("C", "Opt C", false),
                new QuestionBankOption("D", "Opt D", false));

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "BAD_PART", "Q", null, null, null, validOpts, "A", "Reading", "650-750", "DRAFT", false))
                .containsExactly("Phần thi (part) không hợp lệ.");

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "PART_5", "", null, null, null, validOpts, "A", "", "BAD_DIFF", "UNKNOWN", false))
                .hasSize(4);

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "PART_5", "Q", null, null, null,
                List.of(new QuestionBankOption("A", "", false)),
                "A", "Reading", "650-750", "PUBLISHED", false))
                .containsExactly("Mã và nội dung các phương án không được để trống.");

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "PART_5", "Q", null, null, null,
                List.of(new QuestionBankOption("Z", "Opt Z", false), new QuestionBankOption("A", "Opt A", true)),
                "A", "Reading", "650-750", "PUBLISHED", false))
                .containsExactly("Mã phương án chỉ hỗ trợ A, B, C, D.");

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "PART_5", "Q", null, null, null,
                List.of(new QuestionBankOption("A", "Opt 1", true), new QuestionBankOption("A", "Opt 2", false)),
                "A", "Reading", "650-750", "PUBLISHED", false))
                .containsExactly("Mã phương án bị trùng: A.");

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "PART_1", "Q", null, null, null, validOpts, "E", "Listening", "650-750", "PUBLISHED", false))
                .hasSize(3);

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "PART_6", "Q", null, null, null, validOpts, "A", "Reading", "650-750", "PUBLISHED", false))
                .hasSize(1);

        assertThat(QuestionBankCanonicalValidator.validateForCrud(
                "PART_6", "Q", null, null, null, validOpts, "A", "Reading", "650-750", "PUBLISHED", true))
                .isEmpty();

        Map<String, String> tooMany = new LinkedHashMap<>();
        tooMany.put("A", "1");
        tooMany.put("B", "2");
        tooMany.put("C", "3");
        tooMany.put("D", "4");
        tooMany.put("E", "5");
        List<String> errsP2 = new java.util.ArrayList<>();
        QuestionBankCanonicalValidator.validatePartMediaAndStructure("PART_2", null, null, null, tooMany, "A", false, errsP2);
        assertThat(errsP2).anyMatch(e -> e.contains("Part 2 tối đa 4 phương án"));
        List<String> errsP5 = new java.util.ArrayList<>();
        QuestionBankCanonicalValidator.validatePartMediaAndStructure("PART_5", null, null, null, tooMany, "A", false, errsP5);
        assertThat(errsP5).anyMatch(e -> e.contains("PART 5 tối đa 4 phương án"));
    }

    @Test
    void validatesAggregationSourceQuestions() {
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(null)).isEqualTo("NULL_QUESTION");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("", "PART_5", "Q", Map.of("A", "1", "B", "2", "C", "3", "D", "4"), "A")))
                .isEqualTo("MISSING_SOURCE_ITEM_KEY");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("k1", "INVALID", "Q", Map.of("A", "1", "B", "2"), "A")))
                .isEqualTo("INVALID_PART");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("k1", "PART_5", "", Map.of("A", "1", "B", "2", "C", "3", "D", "4"), "A")))
                .isEqualTo("MISSING_QUESTION_TEXT");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("k1", "PART_2", "Q", Map.of("A", "1"), "A")))
                .isEqualTo("INVALID_OPTIONS");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("k1", "PART_5", "Q", Map.of("A", "1", "B", "2"), "A")))
                .isEqualTo("READING_REQUIRES_4_OPTIONS");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("k1", "PART_2", "Q", Map.of("A", "1", "B", " "), "A")))
                .isEqualTo("BLANK_OPTION_TEXT");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("k1", "PART_2", "Q", Map.of("A", "1", "B", "2", "C", "3"), "Z")))
                .isEqualTo("INVALID_CORRECT_ANSWER");
        assertThat(QuestionBankCanonicalValidator.validateForAggregation(sourceQ("k1", "PART_5", "Q", Map.of("A", "1", "B", "2", "C", "3", "D", "4"), "B")))
                .isNull();
    }

    private static QuestionBankAggregationService.SourceQuestion sourceQ(
            String key, String part, String text, Map<String, String> opts, String answer) {
        return new QuestionBankAggregationService.SourceQuestion(
                key, part, text, null, null, null, null, opts, null, answer,
                null, null, null, null, null, "650-750", "Reading", null, null, true, null, null, null, null, null);
    }
}

