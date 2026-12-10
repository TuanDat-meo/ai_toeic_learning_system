package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

class QuestionBankAggregationServiceTest {
    private JdbcTemplate jdbc;
    private QuestionBankService qbService;
    private PlatformTransactionManager txManager;
    private AuditLogService auditLogService;
    private QuestionBankAggregationService service;
    private final UUID adminId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        qbService = mock(QuestionBankService.class);
        txManager = mock(PlatformTransactionManager.class);
        auditLogService = mock(AuditLogService.class);
        service = new QuestionBankAggregationService(jdbc, qbService, txManager, auditLogService);
    }

    @Test
    void backfillOriginDryRunCoversOwnerDeletedConflictAdminEditedLockedAndDuplicateBranches() {
        // 7 VOCAB_GAME sources each with 1 valid question covering lines 916-996
        when(jdbc.queryForList(contains("FROM vocabulary_game_sessions")))
                .thenReturn(List.of(
                        Map.of("id", "g1", "set_id", "s1", "game_type", "SENTENCE"),
                        Map.of("id", "g2", "set_id", "s1", "game_type", "SENTENCE"),
                        Map.of("id", "g3", "set_id", "s1", "game_type", "SENTENCE"),
                        Map.of("id", "g4", "set_id", "s1", "game_type", "SENTENCE"),
                        Map.of("id", "g5", "set_id", "s1", "game_type", "SENTENCE"),
                        Map.of("id", "g6", "set_id", "s1", "game_type", "SENTENCE"),
                        Map.of("id", "g7", "set_id", "s1", "game_type", "SENTENCE")));

        for (int i = 1; i <= 7; i++) {
            String sid = "g" + i;
            String itemKey = "k" + i;
            Map<String, Object> qRow = new HashMap<>();
            qRow.put("id", (long) i);
            qRow.put("question_text", "Choose word " + i);
            qRow.put("options_json", "{\"A\":\"opt1\",\"B\":\"opt2\",\"C\":\"opt3\",\"D\":\"opt4\"}");
            qRow.put("correct_answer", "A");
            qRow.put("explanation", "Exp " + i);
            qRow.put("vocabulary_id", "v" + i);
            qRow.put("word", "word" + i);
            qRow.put("question_order", i);
            when(jdbc.queryForList(contains("FROM vocabulary_game_session_questions"), eq(sid)))
                    .thenReturn(List.of(qRow));
            when(jdbc.queryForList(contains("FROM question_bank_sources"), eq("VOCAB_GAME"), eq(sid)))
                    .thenReturn(List.of());
            when(jdbc.queryForList(contains("FROM question_bank_sources s"), eq("VOCAB_GAME"), eq(sid), anyString()))
                    .thenReturn(switch (i) {
                        case 1 -> List.of(existingRow(101L, "OTHER", sid, itemKey, "other-hash", null, false));
                        case 2 -> List.of(existingRow(102L, "VOCAB_GAME", sid, "q-" + i, "h", "2026-01-01", false));
                        case 3 -> List.of(existingRow(103L, "VOCAB_GAME", sid, "q-" + i, "h", null, false));
                        case 4 -> List.of(existingRow(104L, "VOCAB_GAME", sid, "q-" + i, "h", null, true));
                        case 5 -> List.of(existingRow(105L, "VOCAB_GAME", sid, "q-" + i, "other", null, false));
                        default -> List.of();
                    });
        }
        // Make sure k3/q-3 key matches! Check exact sourceItemKey format in extractVocabularyGameQuestions
        when(jdbc.queryForObject(contains("FROM question_bank_conflicts"), eq(Integer.class), eq(103L))).thenReturn(1);
        when(jdbc.queryForObject(contains("FROM question_bank_conflicts"), eq(Integer.class), eq(105L))).thenReturn(0);
        when(qbService.isQuestionLocked(105L)).thenReturn(true);

        var report = service.backfillOrigin("VOCABULARY", true, 10, 0, adminId);
        assertThat(report.totalSourcesScanned()).isEqualTo(7);
        assertThat(report.dryRun()).isTrue();
    }

    @Test
    void markSourceOrphanedAndDifficultyNormalizationWork() {
        assertThat(service.markSourceOrphaned(null, "1")).isZero();
        when(jdbc.update(contains("SET source_status = 'ORPHANED'"), eq("READING_CARD"), eq("r-1"))).thenReturn(2);
        assertThat(service.markSourceOrphaned("READING_CARD", "r-1")).isEqualTo(2);
        verify(jdbc, org.mockito.Mockito.times(2)).update(contains("SET source_status = 'ORPHANED'"), eq("READING_CARD"), eq("r-1"));

        assertThat(QuestionBankAggregationService.normalizeDifficulty("HARD")).isEqualTo("850-900+");
        assertThat(QuestionBankAggregationService.normalizeDifficulty("EASY")).isEqualTo("450-550");
        assertThat(QuestionBankAggregationService.normalizeDifficulty("")).isEqualTo("650-750");

        assertThatThrownBy(() -> service.backfillOrigin("INVALID_ORIGIN", true, 10, 0, adminId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private static Map<String, Object> existingRow(
            long id, String srcType, String srcId, String itemKey, String hash, String deletedAt, boolean edited) {
        Map<String, Object> m = new HashMap<>();
        m.put("question_id", id);
        m.put("question_source_type", srcType);
        m.put("question_source_id", srcId);
        m.put("question_source_item_key", itemKey);
        m.put("question_content_hash", hash);
        m.put("question_deleted_at", deletedAt);
        m.put("edited_by_admin", edited);
        return m;
    }
}

