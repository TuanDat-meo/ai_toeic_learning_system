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
                new QuestionBankConflictService.ResolutionRequest(
                        "MERGE", canonical, "canonical selected", "A"), adminId);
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
                new QuestionBankConflictService.ResolutionRequest("MERGE", pair[1], "Do not replace locked history."), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("khóa");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE id IN (?, ?) AND is_current = TRUE AND deleted_at IS NULL
                """, Integer.class, pair[0], pair[1])).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM question_bank_conflicts WHERE id = ?",
                String.class, conflictId)).isEqualTo("OPEN");
    }

    @Test
    void clusterGroupsConnectedPairsAndResolvesMemberActionsInOneTransaction() {
        String stem = "Choose the best response " + UUID.randomUUID();
        long canonical = syncVariant("cluster-a-" + UUID.randomUUID(), stem,
                Map.of("A", "A1", "B", "A2", "C", "A3", "D", "A4"), "A");
        long mergeTarget = syncVariant("cluster-b-" + UUID.randomUUID(), stem,
                Map.of("A", "B1", "B", "B2", "C", "B3", "D", "B4"), "B");
        long archiveTarget = syncVariant("cluster-c-" + UUID.randomUUID(), stem,
                Map.of("A", "C1", "B", "C2", "C", "C3", "D", "C4"), "C");
        long rejectTarget = syncVariant("cluster-d-" + UUID.randomUUID(), stem,
                Map.of("A", "D1", "B", "D2", "C", "D3", "D", "D4"), "D");
        jdbc.update("""
                INSERT INTO question_bank_conflicts (question_id_a, question_id_b, normalized_stem)
                SELECT LEAST(?, ?), GREATEST(?, ?),
                       lower(regexp_replace(trim(q.question_text), '\\s+', ' ', 'g'))
                FROM toeic_question_bank q WHERE q.id = ?
                ON CONFLICT (question_id_a, question_id_b) DO NOTHING
                """, mergeTarget, archiveTarget, mergeTarget, archiveTarget, mergeTarget);

        var clusterPage = conflictService.listOpenClusters(0, 20);
        var cluster = clusterPage.items().stream()
                .filter(item -> item.questionIds().containsAll(
                        List.of(canonical, mergeTarget, archiveTarget, rejectTarget)))
                .findFirst().orElseThrow();
        assertThat(cluster.questionCount()).isEqualTo(4);
        assertThat(cluster.conflictCount()).isGreaterThanOrEqualTo(3);
        var clusterDetail = conflictService.clusterDetail(cluster.id());
        assertThat(clusterDetail.questions()).hasSize(4);

        var result = conflictService.resolveCluster(cluster.id(),
                new QuestionBankConflictService.ClusterResolutionRequest(
                        canonical,
                        List.of(
                                new QuestionBankConflictService.ClusterDecision(mergeTarget, "MERGE"),
                                new QuestionBankConflictService.ClusterDecision(archiveTarget, "ARCHIVE"),
                                new QuestionBankConflictService.ClusterDecision(rejectTarget, "REJECT")),
                        "Canonical answer verified.", "A", clusterDetail.version()),
                adminId);

        assertThat(result.mergedCount()).isEqualTo(1);
        assertThat(result.archivedCount()).isEqualTo(1);
        assertThat(result.rejectedCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT merged_into_id FROM toeic_question_bank WHERE id = ?", Long.class, mergeTarget))
                .isEqualTo(canonical);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM toeic_question_bank WHERE id = ?", String.class, archiveTarget))
                .isEqualTo("ARCHIVED");
        assertThat(jdbc.queryForObject(
                "SELECT approval_status FROM toeic_question_bank WHERE id = ?", String.class, rejectTarget))
                .isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_conflicts
                WHERE question_id_a IN (?, ?, ?, ?) AND question_id_b IN (?, ?, ?, ?)
                  AND status = 'OPEN'
                """, Integer.class, canonical, mergeTarget, archiveTarget, rejectTarget,
                canonical, mergeTarget, archiveTarget, rejectTarget)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_conflicts
                WHERE question_id_a = LEAST(?, ?) AND question_id_b = GREATEST(?, ?)
                  AND status = 'SUPERSEDED'
                """, Integer.class, mergeTarget, archiveTarget, mergeTarget, archiveTarget)).isEqualTo(1);
    }

    @Test
    void pairwiseMergeRejectsDifferentAnswersWithoutExplicitConfirmation() {
        long[] pair = createConflictPair("answer-mismatch-" + UUID.randomUUID());
        long conflictId = conflictId(pair);

        assertThatThrownBy(() -> conflictService.resolve(conflictId,
                new QuestionBankConflictService.ResolutionRequest("MERGE", pair[0], "reviewed"), adminId))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("khác đáp án");
        assertThat(jdbc.queryForObject("SELECT status FROM question_bank_conflicts WHERE id = ?",
                String.class, conflictId)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT merged_into_id FROM toeic_question_bank WHERE id = ?",
                Long.class, pair[1])).isNull();
    }

    @Test
    void uniquelyLockedQuestionMustBeCanonicalAndCanKeepItsHistoricalLink() {
        long[] pair = createConflictPair("locked-canonical-" + UUID.randomUUID());
        long conflictId = conflictId(pair);
        Integer testId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) + 1 FROM mock_test_items", Integer.class);
        jdbc.update("""
                INSERT INTO mock_test_items (id, vol_id, title, difficulty, status)
                VALUES (?, 'locked-canonical', 'Canonical lock test', 'MEDIUM', 'PUBLISHED')
                """, testId);
        jdbc.update("""
                INSERT INTO mock_test_question_links (test_id, question_id, question_num)
                VALUES (?, ?, 101)
                """, testId, pair[0]);

        conflictService.resolve(conflictId,
                new QuestionBankConflictService.ResolutionRequest("MERGE", pair[0],
                        "Retain the published answer.", "A"), adminId);

        assertThat(jdbc.queryForObject("SELECT merged_into_id FROM toeic_question_bank WHERE id = ?",
                Long.class, pair[1])).isEqualTo(pair[0]);
        assertThat(jdbc.queryForObject("""
                SELECT question_id FROM mock_test_question_links WHERE test_id = ?
                """, Long.class, testId)).isEqualTo(pair[0]);
    }

    @Test
    void keepSeparateDecisionKeepsHistoryAndDetectsVersionedContentChanges() {
        String prefix = "keep-separate-rescan-" + UUID.randomUUID();
        String stem = "Choose the best response " + prefix;
        String sourceA = prefix + "-a";
        String sourceB = prefix + "-b";
        long first = syncVariant(sourceA, stem, false).syncedQuestionIds().getFirst();
        long second = syncVariant(sourceB, stem, true).syncedQuestionIds().getFirst();
        long conflictId = conflictId(new long[] { first, second });

        conflictService.resolve(conflictId,
                new QuestionBankConflictService.ResolutionRequest("KEEP_BOTH", null, "Distinct meanings."),
                adminId);
        syncVariant(sourceA, stem, false);
        assertThat(jdbc.queryForObject("SELECT status FROM question_bank_conflicts WHERE id = ?",
                String.class, conflictId)).isEqualTo("KEEP_BOTH");

        long updatedFirst = syncVariant(sourceA, stem,
                Map.of("A", "A revised", "B", "A2", "C", "A3", "D", "A4"), "A");

        assertThat(jdbc.queryForObject("SELECT status FROM question_bank_conflicts WHERE id = ?",
                String.class, conflictId)).isEqualTo("KEEP_BOTH");
        long updatedConflictId = conflictId(new long[] { updatedFirst, second });
        assertThat(jdbc.queryForObject("SELECT status FROM question_bank_conflicts WHERE id = ?",
                String.class, updatedConflictId)).isEqualTo("OPEN");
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
        return aggregationService.sync("READING_CARD", sourceId, sourceId, List.of(
                sourceQuestion(stem, options, alternate ? "B" : "A")));
    }

    private long syncVariant(String sourceId, String stem, Map<String, String> options, String answer) {
        return aggregationService.sync("READING_CARD", sourceId, sourceId, List.of(
                sourceQuestion(stem, options, answer))).syncedQuestionIds().getFirst();
    }

    private QuestionBankAggregationService.SourceQuestion sourceQuestion(
            String stem, Map<String, String> options, String answer) {
        return new QuestionBankAggregationService.SourceQuestion(
                "stable-question", "PART_5", stem, null, null, null, null,
                options, Map.of(), answer, "Explanation", null, null, null,
                List.of(), "650-750", "Reading", null, null);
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
