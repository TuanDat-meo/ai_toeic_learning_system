package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class QuestionBankConflictIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuestionBankAggregationService aggregationService;
    @Autowired private QuestionBankConflictService conflictService;

    private UUID adminId;
    private String adminEmail;

    @BeforeEach
    void setUp() {
        adminId = UUID.randomUUID();
        adminEmail = "qb-conflict-" + adminId + "@test.local";
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Conflict Admin', 'ADMIN', 'ACTIVE')
                """, adminId, adminEmail);
    }

    @Test
    void detectsStemConflictAndRepeatSyncPreservesConflictAndBothVersions() {
        String key = UUID.randomUUID().toString();
        long first = syncVariant("conflict-a-" + key, "Which option is correct?", false)
                .syncedQuestionIds().getFirst();
        long second = syncVariant("conflict-b-" + key, " Which   option is correct? ", true)
                .syncedQuestionIds().getFirst();

        assertThat(first).isNotEqualTo(second);
        assertThat(conflictService.list("OPEN", 0, 10).items())
                .anySatisfy(item -> {
                    assertThat(List.of(item.questionIdA(), item.questionIdB())).contains(first, second);
                    assertThat(item.status()).isEqualTo("OPEN");
                });
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE id IN (?, ?) AND conflict_status = 'CONFLICT'
                """, Integer.class, first, second)).isEqualTo(2);

        syncVariant("conflict-b-" + key, "Which option is correct?", true);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_conflicts
                WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)
                  AND status = 'OPEN'
                """, Integer.class, first, second, first, second)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank WHERE id IN (?, ?) AND conflict_status = 'CONFLICT'
                """, Integer.class, first, second)).isEqualTo(2);
    }

    @Test
    void keepBothIgnoreAndMergeAreAuditedAndMergeMovesSources() {
        long[] keepPair = createConflictPair("keep-" + UUID.randomUUID());
        long keepConflict = conflictId(keepPair);
        conflictService.resolve(keepConflict,
                new QuestionBankConflictService.ResolutionRequest("KEEP_BOTH", null, "retain both"), adminId);
        assertResolutionAudited(keepConflict, "QB_CONFLICT_KEEP_BOTH");

        long[] ignorePair = createConflictPair("ignore-" + UUID.randomUUID());
        long ignoreConflict = conflictId(ignorePair);
        conflictService.resolve(ignoreConflict,
                new QuestionBankConflictService.ResolutionRequest("IGNORE", null, "reviewed"), adminId);
        assertResolutionAudited(ignoreConflict, "QB_CONFLICT_IGNORE");

        long[] mergePair = createConflictPair("merge-" + UUID.randomUUID());
        long mergeConflict = conflictId(mergePair);
        long canonical = mergePair[0];
        long duplicate = mergePair[1];
        conflictService.resolve(mergeConflict,
                new QuestionBankConflictService.ResolutionRequest("MERGE", canonical, "canonical selected"), adminId);
        assertResolutionAudited(mergeConflict, "QB_CONFLICT_MERGE");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE question_id = ? AND deleted_at IS NULL
                """, Integer.class, canonical)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT is_current AND status = 'ARCHIVED' FROM toeic_question_bank WHERE id = ?
                """, Boolean.class, duplicate)).isFalse();
        assertThat(conflictService.detail(mergeConflict).canonicalQuestionId()).isEqualTo(canonical);
    }

    @Test
    void mergeRejectsLockedQuestionWithoutChangingEitherQuestion() {
        long[] pair = createConflictPair("locked-" + UUID.randomUUID());
        long conflictId = conflictId(pair);
        Integer testId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 1 FROM mock_test_items", Integer.class);
        jdbc.update("""
                INSERT INTO mock_test_items (id, vol_id, title, difficulty, status)
                VALUES (?, 'conflict-test', 'Conflict lock test', 'MEDIUM', 'PUBLISHED')
                """, testId);
        jdbc.update("""
                INSERT INTO mock_test_question_links (test_id, question_id, question_num)
                VALUES (?, ?, 101)
                """, testId, pair[0]);

        assertThatThrownBy(() -> conflictService.resolve(conflictId,
                new QuestionBankConflictService.ResolutionRequest("MERGE", pair[1], null), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("khóa");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE id IN (?, ?) AND is_current = TRUE AND deleted_at IS NULL
                """, Integer.class, pair[0], pair[1])).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM question_bank_conflicts WHERE id = ?",
                String.class, conflictId)).isEqualTo("OPEN");
    }

    private long[] createConflictPair(String sourcePrefix) {
        String uniqueStem = "Which option is correct " + sourcePrefix + "?";
        long first = syncVariant(sourcePrefix + "-a", uniqueStem, false)
                .syncedQuestionIds().getFirst();
        long second = syncVariant(sourcePrefix + "-b", uniqueStem, true)
                .syncedQuestionIds().getFirst();
        return new long[] { first, second };
    }

    private QuestionBankAggregationService.SyncOutcome syncVariant(String sourceId, String stem, boolean alternate) {
        Map<String, String> options = alternate
                ? Map.of("A", "A different answer", "B", "Option B", "C", "Option C", "D", "Option D")
                : Map.of("A", "Option A", "B", "Option B", "C", "Option C", "D", "Option D");
        var question = new QuestionBankAggregationService.SourceQuestion(
                "stable-question", "PART_5", stem, null, null, null, null,
                options, Map.of(), alternate ? "B" : "A", "Explanation", null, null, null,
                List.of(), "650-750", "Reading", null, null);
        return aggregationService.sync("READING_CARD", sourceId, sourceId, List.of(question));
    }

    private long conflictId(long[] pair) {
        return jdbc.queryForObject("""
                SELECT id FROM question_bank_conflicts
                WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)
                """, Long.class, pair[0], pair[1], pair[0], pair[1]);
    }

    private void assertResolutionAudited(long conflictId, String action) {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE user_id = ? AND action = ? AND entity_type = 'QUESTION_BANK_CONFLICT'
                """, Integer.class, adminId, action)).isGreaterThan(0);
        assertThat(jdbc.queryForObject("""
                SELECT status FROM question_bank_conflicts WHERE id = ?
                """, String.class, conflictId)).isNotEqualTo("OPEN");
    }
}
