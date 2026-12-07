package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
class QuestionBankCanonicalSchemaIntegrationTest {

    @Autowired
    private QuestionBankService questionBankService;

    @Autowired
    private QuestionBankAggregationService aggregationService;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void centralValidatorEnforcesPartRulesOnCrud() {
        var validOpts = List.of(
                new QuestionBankOption("A", "Option A", true),
                new QuestionBankOption("B", "Option B", false),
                new QuestionBankOption("C", "Option C", false),
                new QuestionBankOption("D", "Option D", false)
        );

        // Part 1 without imageUrl -> 400
        assertThatThrownBy(() -> questionBankService.createQuestion(new QuestionBankQuestionRequest(
                null, "PART_1", "Photo question", null, null, "/audio/p1.mp3",
                validOpts, "A", "Listening", "650-750", null, "DRAFT")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("imageUrl");

        // Part 2 without audioUrl -> 400
        assertThatThrownBy(() -> questionBankService.createQuestion(new QuestionBankQuestionRequest(
                null, "PART_2", "Where is the meeting?", null, null, null,
                validOpts.subList(0, 3), "A", "Listening", "650-750", null, "DRAFT")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("audioUrl");

        // Part 7 without passage or stimulus -> 400
        assertThatThrownBy(() -> questionBankService.createQuestion(new QuestionBankQuestionRequest(
                null, "PART_7", "What is stated?", null, null, null,
                validOpts, "A", "Reading", "650-750", null, "DRAFT")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("passage");

        // Part 5 with full canonical fields -> persists without dropping data
        var created = questionBankService.createQuestion(new QuestionBankQuestionRequest(
                "CANON-" + UUID.randomUUID().toString().substring(0, 8),
                "PART_5",
                "The report ___ yesterday.",
                null,
                null,
                null,
                validOpts,
                "A",
                "Reading (Đọc hiểu)",
                "650-750",
                "Giải thích tiếng Việt",
                "DRAFT",
                null,
                null,
                "Bản dịch đầy đủ",
                "Báo cáo đã được gửi hôm qua.",
                "Lưu ý thì quá khứ",
                Map.of("A", "đã được gửi"),
                List.of(Map.of("word", "report", "meaning", "báo cáo")),
                List.of("grammar", "passive-voice"),
                null,
                0
        ));
        assertThat(created.questionTranslation()).isEqualTo("Báo cáo đã được gửi hôm qua.");
        assertThat(created.translation()).isEqualTo("Bản dịch đầy đủ");
        assertThat(created.trapNote()).isEqualTo("Lưu ý thì quá khứ");
        assertThat(created.optionTranslations()).containsEntry("A", "đã được gửi");
        assertThat(created.tags()).containsExactly("grammar", "passive-voice");
    }

    @Test
    void aggregationPreservesAllCanonicalFieldsWithoutDataLossAcrossSources() {
        String idSuffix = UUID.randomUUID().toString().substring(0, 8);

        // 1. Reading card with passages array, tag, questionTranslation, optionTranslations
        String cardId = "canon-rd-" + idSuffix;
        String sqJson = String.format(
                "[{\"id\":\"rd-1\",\"question\":\"Why did she write (%s)?\",\"options\":[\"A1\",\"B1\",\"C1\",\"D1\"],\"correctIndex\":0,\"explanation\":\"Giải thích\",\"questionTranslation\":\"Tại sao cô ấy viết?\",\"translation\":\"Dịch câu\",\"optionTranslations\":{\"A\":\"Phương án A\"}}]",
                idSuffix);
        jdbc.update("""
                INSERT INTO reading_exercise_cards (
                    id, title, category, sub_category, tag, status, total_questions,
                    passage_text, passage_text_vi, passages, theory, sample_questions, order_index
                ) VALUES (
                    ?, 'Reading Canonical', 'part7', 'Email', '750-850', 'published', 1,
                    '', 'Bản dịch đoạn', '[{"label":"Text 1","content":"Multi-passage body"}]'::jsonb, '{}'::jsonb,
                    ?::jsonb,
                    0
                )
                """, cardId, sqJson);
        List<QuestionBankAggregationService.SourceQuestion> readingQuestions =
                aggregationService.extractReadingQuestionsFromCard(cardId);
        assertThat(readingQuestions).hasSize(1);
        var rdOutcome = aggregationService.sync(
                QuestionBankAggregationService.SOURCE_READING_CARD, cardId, "Reading Canonical", readingQuestions);
        assertThat(rdOutcome.createdCount()).isEqualTo(1);
        long rdBankId = rdOutcome.syncedQuestionIds().getFirst();
        QuestionBankQuestion rdStored = questionBankService.getQuestion(rdBankId);
        assertThat(rdStored.passage()).contains("Multi-passage body");
        assertThat(rdStored.bilingualPassage()).isEqualTo("Bản dịch đoạn");
        assertThat(rdStored.questionTranslation()).isEqualTo("Tại sao cô ấy viết?");
        assertThat(rdStored.optionTranslations()).containsEntry("A", "Phương án A");
        assertThat(rdStored.difficulty()).isEqualTo("750-850");
        assertThat(rdStored.tags()).contains("part7", "Email", "750-850");

        // 2. Grammar topic with translation, questionTranslation, optionTranslations, difficulty
        String topicId = "canon-gr-" + idSuffix;
        String grammarGroup = jdbc.queryForObject(
                "SELECT code FROM grammar_categories ORDER BY code ASC LIMIT 1", String.class);
        String grJson = String.format(
                "[{\"questionText\":\"It (%s) ___ done.\",\"options\":{\"A\":\"was\",\"B\":\"were\",\"C\":\"be\",\"D\":\"is\"},\"correctAnswer\":\"A\",\"explanation\":\"Số ít\",\"questionTranslation\":\"Nó đã được làm.\",\"translation\":\"Bản dịch\",\"optionTranslations\":{\"A\":\"đã được\"}}]",
                idSuffix);
        jdbc.update("""
                INSERT INTO grammar_topics (
                    id, code, title, part, status, difficulty, grammar_group, questions, order_index
                ) VALUES (
                    ?, ?, 'Passive Voice', 'Part 5', 'PUBLISHED', 'HARD', ?, ?::jsonb, 0
                )
                """, topicId, "GR-" + idSuffix, grammarGroup, grJson);
        UUID adminId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'hash', 'Canonical Test Admin', 'ADMIN', 'ACTIVE')
                """, adminId, "canon-" + idSuffix + "@test.local");
        var grOutcome = aggregationService.backfillOrigin("GRAMMAR", false, 500, 0, adminId);
        assertThat(grOutcome.createdCount()).isGreaterThanOrEqualTo(1);
        Long grBankId = jdbc.queryForObject(
                "SELECT id FROM toeic_question_bank WHERE source_type = 'GRAMMAR_TOPIC' AND source_id = ? LIMIT 1",
                Long.class, topicId);
        QuestionBankQuestion grStored = questionBankService.getQuestion(grBankId);
        assertThat(grStored.questionTranslation()).isEqualTo("Nó đã được làm.");
        assertThat(grStored.translation()).isEqualTo("Bản dịch");
        assertThat(grStored.optionTranslations()).containsEntry("A", "đã được");
        assertThat(grStored.difficulty()).isEqualTo("850-900+");
        assertThat(grStored.tags()).contains("Passive Voice", grammarGroup);
    }
}
