package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.aireview.AiContentGenerationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
class QuestionBankVocabularyAiJobIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuestionBankVocabularyAiJobService jobService;
    @Autowired private WebApplicationContext webApplicationContext;
    @MockitoBean private AiContentGenerationService aiContentGenerationService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockMvc mockMvc;
    private UUID adminId;
    private String adminEmail;
    private String studentEmail;
    private String setId;
    private String wordPrefix;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity()).build();
        adminId = UUID.randomUUID();
        adminEmail = "qb-vocab-ai-" + adminId + "@test.local";
        studentEmail = "qb-vocab-ai-student-" + adminId + "@test.local";
        setId = "qb-ai-set-" + UUID.randomUUID().toString().substring(0, 8);
        wordPrefix = "qb-ai-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Vocabulary AI Test Admin', 'ADMIN', 'ACTIVE'),
                       (?, ?, 'unused', 'Vocabulary AI Test Student', 'STUDENT', 'ACTIVE')
                """, adminId, adminEmail, UUID.randomUUID(), studentEmail);
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status)
                VALUES (?, 'Vocabulary AI test set', '2026', 'TEST', 4, 'DRAFT')
                """, setId);
        String[] meanings = {"A written account", "A stored document", "A reminder message", "A replacement item"};
        String[] words = {"report", "record", "reminder", "replacement"};
        for (int i = 0; i < words.length; i++) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, meaning, example, level, order_index)
                    VALUES (?, ?, ?, ?, 'The report is ready for review.', 'B2', ?)
                    """, wordPrefix + "-" + i, setId, words[i], meanings[i], i);
        }
    }

    @Test
    void generatedQuestionIsAlwaysDraftWithModelMetadataAndNativeVocabularyLink() throws Exception {
        mockAiWithValidPayload();
        QuestionBankVocabularyAiJobService.JobDto job = jobService.start(
                new QuestionBankVocabularyAiJobService.StartRequest(setId, List.of(), 1), adminId);
        QuestionBankVocabularyAiJobService.JobDto finished = awaitCompletion(job.id());

        assertThat(finished.status()).isEqualTo("COMPLETED");
        assertThat(finished.generatedCount()).isEqualTo(1);
        assertThat(finished.acceptedCount()).isEqualTo(1);
        assertThat(finished.rejectedCount()).isZero();
        Long questionId = finished.report().getFirst().questionId();
        assertThat(jdbc.queryForMap("""
                SELECT origin, source_type, approval_status, difficulty_source, auto_generated,
                       ai_metadata->>'model' AS model, ai_metadata->>'promptVersion' AS prompt_version
                FROM toeic_question_bank WHERE id = ?
                """, questionId))
                .containsEntry("origin", "VOCABULARY")
                .containsEntry("source_type", "VOCAB_AI_GENERATED")
                .containsEntry("approval_status", "DRAFT")
                .containsEntry("difficulty_source", "AI_ESTIMATED")
                .containsEntry("auto_generated", true)
                .containsEntry("model", "fake-model")
                .containsEntry("prompt_version", "vocabulary-mcq-v1");
        assertThat(jdbc.queryForObject("""
                SELECT link_type FROM question_bank_vocabulary
                WHERE question_id = ? AND vocabulary_id = ? AND deleted_at IS NULL
                """, String.class, questionId, wordPrefix + "-0")).isEqualTo("SOURCE_NATIVE");
        assertThat(jdbc.queryForObject("""
                SELECT difficulty FROM toeic_question_bank WHERE id = ?
                """, String.class, questionId)).isEqualTo("650-750");
    }

    @Test
    void generatedQuestionRemainsDraftWhenAiModerationIsDisabled() throws Exception {
        boolean originalModeration = jdbc.queryForObject(
                "SELECT ai_moderation_enabled FROM system_settings WHERE id = 1", Boolean.class);
        jdbc.update("UPDATE system_settings SET ai_moderation_enabled = FALSE WHERE id = 1");
        try {
            mockAiWithValidPayload();
            var job = jobService.start(
                    new QuestionBankVocabularyAiJobService.StartRequest(setId, List.of(), 1), adminId);
            var completed = awaitCompletion(job.id());

            assertThat(completed.acceptedCount()).isEqualTo(1);
            Long questionId = completed.report().getFirst().questionId();
            assertThat(jdbc.queryForObject(
                    "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, questionId))
                    .isEqualTo("DRAFT");
            assertThat(jdbc.queryForObject(
                    "SELECT status FROM toeic_question_bank WHERE id = ?", String.class, questionId))
                    .isEqualTo("DRAFT");
        } finally {
            jdbc.update("UPDATE system_settings SET ai_moderation_enabled = ? WHERE id = 1", originalModeration);
        }
    }

    @Test
    void lowQualityQuestionIsRejectedAndRepeatedCompletedJobDoesNotCreateDuplicate() throws Exception {
        org.mockito.Mockito.when(aiContentGenerationService.generateRawVocabularyQuestion(
                anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(new AiContentGenerationService.RawVocabularyQuestion(
                        objectMapper.readTree("""
                                {"question":"Choose a meaning.","options":{"A":"same","B":"same","C":"third","D":"fourth"},"correctAnswer":"A"}
                                """), "fake-model", "vocabulary-mcq-v1"));
        var first = jobService.start(
                new QuestionBankVocabularyAiJobService.StartRequest(setId, List.of(), 1), adminId);
        var firstFinished = awaitCompletion(first.id());
        assertThat(firstFinished.rejectedCount()).isEqualTo(1);
        assertThat(firstFinished.report().getFirst().reason()).contains("khác nhau");

        mockAiWithValidPayload();
        var second = jobService.start(
                new QuestionBankVocabularyAiJobService.StartRequest(setId, List.of(wordPrefix + "-1"), 1), adminId);
        var secondFinished = awaitCompletion(second.id());
        long firstCount = jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE source_type = 'VOCAB_AI_GENERATED' AND source_id = ?
                """, Long.class, "VOCAB-WORD:" + wordPrefix + "-1");
        assertThat(secondFinished.acceptedCount()).isEqualTo(1);
        var third = jobService.start(
                new QuestionBankVocabularyAiJobService.StartRequest(setId, List.of(wordPrefix + "-1"), 1), adminId);
        var thirdFinished = awaitCompletion(third.id());
        assertThat(thirdFinished.generatedCount()).isZero();
        assertThat(thirdFinished.acceptedCount()).isZero();
        assertThat(thirdFinished.report().getFirst().status()).isEqualTo("SKIPPED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE source_type = 'VOCAB_AI_GENERATED' AND source_id = ?
                """, Long.class, "VOCAB-WORD:" + wordPrefix + "-1")).isEqualTo(firstCount);
    }

    @Test
    void endpointRejectsNonAdminAndConcurrentSameSetJob() throws Exception {
        mockMvc.perform(post("/api/admin/question-bank/vocabulary-ai/jobs").with(csrf())
                        .with(user(studentEmail).roles("STUDENT"))
                        .contentType("application/json")
                        .content("{\"setId\":\"" + setId + "\",\"maxQuestions\":1}"))
                .andExpect(status().isForbidden());

        CountDownLatch aiEntered = new CountDownLatch(1);
        CountDownLatch allowAiToFinish = new CountDownLatch(1);
        doAnswer(invocation -> {
            aiEntered.countDown();
            if (!allowAiToFinish.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Mock AI release timed out.");
            }
            return validPayload();
        }).when(aiContentGenerationService).generateRawVocabularyQuestion(
                anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyList());

        var runningJob = jobService.start(
                new QuestionBankVocabularyAiJobService.StartRequest(setId, List.of(), 1), adminId);
        assertThat(aiEntered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> jobService.start(
                new QuestionBankVocabularyAiJobService.StartRequest(setId, List.of(), 1), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("job đang chạy");
        allowAiToFinish.countDown();
        assertThat(awaitCompletion(runningJob.id()).status()).isEqualTo("COMPLETED");
    }

    private void mockAiWithValidPayload() throws Exception {
        org.mockito.Mockito.when(aiContentGenerationService.generateRawVocabularyQuestion(
                anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyList()))
                .thenReturn(validPayload());
    }

    private AiContentGenerationService.RawVocabularyQuestion validPayload() throws Exception {
        return new AiContentGenerationService.RawVocabularyQuestion(
                objectMapper.readTree("""
                        {"question":"Choose the closest meaning in this short work context.","options":{"A":"A written account","B":"A stored document","C":"A reminder message","D":"A replacement item"},"correctAnswer":"A","explanation":"The context identifies a report."}
                        """), "fake-model", "vocabulary-mcq-v1");
    }

    private QuestionBankVocabularyAiJobService.JobDto awaitCompletion(UUID jobId) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            var job = jobService.get(jobId);
            if ("COMPLETED".equals(job.status()) || "FAILED".equals(job.status())) return job;
            Thread.sleep(100);
        }
        throw new AssertionError("Vocabulary AI job did not finish in time.");
    }
}