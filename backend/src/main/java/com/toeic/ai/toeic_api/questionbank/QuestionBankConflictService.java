package com.toeic.ai.toeic_api.questionbank;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuestionBankConflictService {
    private static final Logger log = LoggerFactory.getLogger(QuestionBankConflictService.class);

    private final JdbcTemplate jdbc;
    private final QuestionBankService questionBankService;
    private final AuditLogService auditLogService;

    public QuestionBankConflictService(
            JdbcTemplate jdbc,
            QuestionBankService questionBankService,
            @org.springframework.beans.factory.annotation.Autowired(required = false) AuditLogService auditLogService) {
        this.jdbc = jdbc;
        this.questionBankService = questionBankService;
        this.auditLogService = auditLogService;
    }

    public record ConflictItem(
            long id,
            long questionIdA,
            long questionIdB,
            String stem,
            String part,
            String status,
            String detectedAt,
            boolean questionALocked,
            boolean questionBLocked,
            String questionAPreview,
            String questionBPreview) {}

    public record ConflictPage(List<ConflictItem> items, int page, int size, long totalItems, int totalPages) {}

    public record ConflictQuestion(
            long id,
            String code,
            String part,
            String questionText,
            String optionsJson,
            String correctAnswer,
            String explanation,
            String origin,
            String approvalStatus,
            boolean locked,
            List<QuestionSource> sources,
            List<VocabularyLink> vocabularyLinks) {}

    public record QuestionSource(String sourceType, String sourceId, String sourceQuestionKey, String sourceStatus) {}

    public record VocabularyLink(String vocabularyId, String word, String linkType, boolean confirmedByAdmin) {}

    public record ConflictDetail(long id, String stem, String status, String detectedAt,
            Long canonicalQuestionId, ConflictQuestion questionA, ConflictQuestion questionB) {}

    public record ResolutionRequest(String action, Long canonicalQuestionId, String note) {}

    public record ResolutionResult(long conflictId, String status, Long canonicalQuestionId, String message) {}

    public record ReevaluationCandidate(long conflictId, long questionIdA, long questionIdB, String part, String reason) {}

    public record ReevaluationResult(
            boolean dryRun,
            String batchId,
            int scannedCount,
            int dismissedCount,
            int keptCount,
            List<ReevaluationCandidate> candidates) {}

    public record ReevaluationRollbackResult(String batchId, int reopenedCount, String message) {}

    public ConflictPage list(String status, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        String normalized = status == null || status.isBlank() ? "OPEN" : status.trim().toUpperCase(Locale.ROOT);
        if (!List.of("OPEN", "MERGED", "KEEP_BOTH", "IGNORED", "AUTO_DISMISSED", "ALL").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trạng thái conflict không hợp lệ.");
        }
        String filter = "ALL".equals(normalized) ? " " : " WHERE c.status = ? ";
        Long total = "ALL".equals(normalized)
                ? jdbc.queryForObject("SELECT count(*) FROM question_bank_conflicts", Long.class)
                : jdbc.queryForObject("SELECT count(*) FROM question_bank_conflicts c" + filter, Long.class, normalized);
        List<Object> args = new ArrayList<>();
        if (!"ALL".equals(normalized)) args.add(normalized);
        args.add(safeSize);
        args.add(safePage * safeSize);
        List<ConflictItem> items = jdbc.query("""
                SELECT c.id, c.question_id_a, c.question_id_b, c.normalized_stem, c.status,
                       c.detected_at::text AS detected_at,
                       a.part, a.question_text AS text_a, b.question_text AS text_b
                FROM question_bank_conflicts c
                JOIN toeic_question_bank a ON a.id = c.question_id_a
                JOIN toeic_question_bank b ON b.id = c.question_id_b
                """ + filter + """
                ORDER BY CASE WHEN c.status = 'OPEN' THEN 0 ELSE 1 END, c.detected_at DESC, c.id DESC
                LIMIT ? OFFSET ?
                """, this::mapItem, args.toArray());
        return new ConflictPage(items, safePage, safeSize, total == null ? 0 : total,
                total == null || total == 0 ? 0 : (int) Math.ceil(total / (double) safeSize));
    }

    public ConflictDetail detail(long id) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT id, question_id_a, question_id_b, normalized_stem, status,
                       detected_at::text AS detected_at, canonical_question_id
                FROM question_bank_conflicts WHERE id = ?
                """, id);
        long a = ((Number) row.get("question_id_a")).longValue();
        long b = ((Number) row.get("question_id_b")).longValue();
        Object canonical = row.get("canonical_question_id");
        return new ConflictDetail(id, str(row.get("normalized_stem")), str(row.get("status")),
                str(row.get("detected_at")), canonical == null ? null : ((Number) canonical).longValue(),
                getQuestion(a), getQuestion(b));
    }

    @Transactional
    public ResolutionResult resolve(long conflictId, ResolutionRequest request, UUID adminId) {
        if (request == null || request.action() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hành động xử lý conflict là bắt buộc.");
        }
        String action = request.action().trim().toUpperCase(Locale.ROOT);
        if (!List.of("MERGE", "KEEP_BOTH", "IGNORE").contains(action)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hành động không hợp lệ.");
        }
        Map<String, Object> conflict = jdbc.queryForMap("""
                SELECT question_id_a, question_id_b, status
                FROM question_bank_conflicts WHERE id = ? FOR UPDATE
                """, conflictId);
        long a = ((Number) conflict.get("question_id_a")).longValue();
        long b = ((Number) conflict.get("question_id_b")).longValue();
        if (!"OPEN".equals(str(conflict.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Conflict này đã được xử lý.");
        }

        Long canonical = null;
        if ("MERGE".equals(action)) {
            canonical = request.canonicalQuestionId();
            if (canonical == null || (canonical != a && canonical != b)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chọn một trong hai câu làm canonical.");
            }
            long duplicate = canonical == a ? b : a;
            if (questionBankService.isQuestionLocked(a) || questionBankService.isQuestionLocked(b)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể gộp conflict có câu đang khóa hoặc đã được sử dụng trong bài thi.");
            }
            mergeInto(canonical, duplicate);
        } else {
            jdbc.update("""
                    UPDATE toeic_question_bank SET conflict_status = ?, updated_at = now()
                    WHERE id IN (?, ?)
                    """, "KEEP_BOTH".equals(action) ? "DUPLICATE" : "NONE", a, b);
        }

        String finalStatus = switch (action) {
            case "MERGE" -> "MERGED";
            case "KEEP_BOTH" -> "KEEP_BOTH";
            default -> "IGNORED";
        };
        jdbc.update("""
                UPDATE question_bank_conflicts
                SET status = ?, canonical_question_id = ?, resolved_at = now(), resolved_by = ?, resolution_note = ?
                WHERE id = ?
                """, finalStatus, canonical, adminId, blankToNull(request.note()), conflictId);
        recordAuditRequired(adminId, "QB_CONFLICT_" + action, Long.toString(conflictId),
                "Conflict " + conflictId + " decision=" + action
                        + (canonical == null ? "" : " canonical=" + canonical)
                        + (request.note() == null ? "" : " note=" + request.note()));
        return new ResolutionResult(conflictId, finalStatus, canonical, "Đã lưu quyết định xử lý conflict.");
    }

    @Transactional
    public ReevaluationResult reevaluateOpenConflicts(boolean dryRun, UUID adminId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT c.id AS conflict_id, c.question_id_a, c.question_id_b,
                       qa.part AS part_a, qb.part AS part_b,
                       qa.question_text AS text_a, qb.question_text AS text_b,
                       qa.passage AS passage_a, qb.passage AS passage_b,
                       qa.transcript AS transcript_a, qb.transcript AS transcript_b,
                       qa.audio_url AS audio_a, qb.audio_url AS audio_b,
                       qa.image_url AS image_a, qb.image_url AS image_b,
                       qa.options::text AS opts_a, qb.options::text AS opts_b,
                       qa.correct_answer AS ans_a, qb.correct_answer AS ans_b,
                       qa.deleted_at AS del_a, qb.deleted_at AS del_b
                FROM question_bank_conflicts c
                JOIN toeic_question_bank qa ON qa.id = c.question_id_a
                JOIN toeic_question_bank qb ON qb.id = c.question_id_b
                WHERE c.status = 'OPEN'
                ORDER BY c.id ASC
                """);

        List<ReevaluationCandidate> candidates = new ArrayList<>();
        int kept = 0;
        for (Map<String, Object> r : rows) {
            long conflictId = ((Number) r.get("conflict_id")).longValue();
            long idA = ((Number) r.get("question_id_a")).longValue();
            long idB = ((Number) r.get("question_id_b")).longValue();
            String partA = str(r.get("part_a"));
            String partB = str(r.get("part_b"));
            String reason = classifyFalsePositiveReason(r, partA, partB);
            if (reason != null) {
                candidates.add(new ReevaluationCandidate(conflictId, idA, idB, partA, reason));
            } else {
                kept++;
            }
        }

        if (dryRun || candidates.isEmpty()) {
            return new ReevaluationResult(dryRun, null, rows.size(), candidates.size(), kept, candidates);
        }

        String batchId = "reeval-" + UUID.randomUUID().toString().substring(0, 12);
        for (ReevaluationCandidate cand : candidates) {
            jdbc.update("""
                    UPDATE question_bank_conflicts
                    SET status = 'AUTO_DISMISSED',
                        reevaluation_batch_id = ?,
                        resolved_at = now(),
                        resolved_by = ?,
                        resolution_note = ?
                    WHERE id = ? AND status = 'OPEN'
                    """, batchId, adminId, cand.reason(), cand.conflictId());
            refreshHasConflictFlag(cand.questionIdA());
            refreshHasConflictFlag(cand.questionIdB());
        }
        recordAuditRequired(adminId, "QB_CONFLICT_REEVALUATE", batchId,
                "Auto-dismissed " + candidates.size() + " false-positive conflicts, kept=" + kept);
        return new ReevaluationResult(false, batchId, rows.size(), candidates.size(), kept, candidates);
    }

    @Transactional
    public ReevaluationRollbackResult rollbackReevaluation(String batchId, UUID adminId) {
        if (batchId == null || batchId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu mã lô hoàn tác.");
        }
        String cleanBatchId = batchId.trim();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, question_id_a, question_id_b
                FROM question_bank_conflicts
                WHERE status = 'AUTO_DISMISSED' AND reevaluation_batch_id = ?
                """, cleanBatchId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô conflict có thể hoàn tác: " + cleanBatchId);
        }
        int reopened = jdbc.update("""
                UPDATE question_bank_conflicts
                SET status = 'OPEN',
                    reevaluation_batch_id = NULL,
                    resolved_at = NULL,
                    resolved_by = NULL,
                    resolution_note = NULL
                WHERE status = 'AUTO_DISMISSED' AND reevaluation_batch_id = ?
                """, cleanBatchId);
        for (Map<String, Object> row : rows) {
            refreshHasConflictFlag(((Number) row.get("question_id_a")).longValue());
            refreshHasConflictFlag(((Number) row.get("question_id_b")).longValue());
        }
        recordAuditRequired(adminId, "QB_CONFLICT_REEVALUATE_ROLLBACK", cleanBatchId,
                "Reopened " + reopened + " conflicts from batch " + cleanBatchId);
        return new ReevaluationRollbackResult(cleanBatchId, reopened, "Đã hoàn tác " + reopened + " conflict về OPEN.");
    }

    private String classifyFalsePositiveReason(Map<String, Object> r, String partA, String partB) {
        if (r.get("del_a") != null || r.get("del_b") != null) {
            return "QUESTION_DELETED";
        }
        if (!java.util.Objects.equals(partA, partB)) {
            return "DIFFERENT_PART";
        }
        String stemA = QuestionBankHashUtil.normalizeText(str(r.get("text_a")));
        String stemB = QuestionBankHashUtil.normalizeText(str(r.get("text_b")));
        if (!stemA.equals(stemB)) {
            return "DIFFERENT_STEM";
        }
        if (List.of("PART_3", "PART_4", "PART_6", "PART_7").contains(partA)) {
            String ctxA = QuestionBankHashUtil.normalizeText(
                    blankToNull(str(r.get("passage_a"))) != null ? str(r.get("passage_a")) : str(r.get("transcript_a")));
            String ctxB = QuestionBankHashUtil.normalizeText(
                    blankToNull(str(r.get("passage_b"))) != null ? str(r.get("passage_b")) : str(r.get("transcript_b")));
            if (ctxA.isBlank() || ctxB.isBlank() || !ctxA.equals(ctxB)) {
                return "DIFFERENT_CONTEXT";
            }
        } else if ("PART_1".equals(partA) || "PART_2".equals(partA)) {
            String audA = QuestionBankHashUtil.extractMediaIdentity(str(r.get("audio_a")));
            String audB = QuestionBankHashUtil.extractMediaIdentity(str(r.get("audio_b")));
            if (audA.isBlank() || audB.isBlank() || !audA.equals(audB)) {
                return "DIFFERENT_AUDIO";
            }
            if ("PART_1".equals(partA)) {
                String imgA = QuestionBankHashUtil.extractMediaIdentity(str(r.get("image_a")));
                String imgB = QuestionBankHashUtil.extractMediaIdentity(str(r.get("image_b")));
                if (imgA.isBlank() || imgB.isBlank() || !imgA.equals(imgB)) {
                    return "DIFFERENT_IMAGE";
                }
            }
        }
        String ansA = QuestionBankHashUtil.normalizeText(str(r.get("ans_a")));
        String ansB = QuestionBankHashUtil.normalizeText(str(r.get("ans_b")));
        String optsA = QuestionBankHashUtil.normalizeText(str(r.get("opts_a")));
        String optsB = QuestionBankHashUtil.normalizeText(str(r.get("opts_b")));
        if (ansA.equals(ansB) && optsA.equals(optsB)) {
            return "NO_LONGER_CONFLICTING";
        }
        return null;
    }

    private void refreshHasConflictFlag(long questionId) {
        // Conflict status is derived dynamically from question_bank_conflicts.status = 'OPEN'.
    }

    private void mergeInto(long canonical, long duplicate) {
        Boolean conflictingTestLink = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM mock_test_question_links loser
                    JOIN mock_test_question_links winner
                      ON winner.test_id = loser.test_id AND winner.question_num = loser.question_num
                    WHERE loser.question_id = ? AND winner.question_id = ?)
                """, Boolean.class, duplicate, canonical);
        if (Boolean.TRUE.equals(conflictingTestLink)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể gộp: hai câu chiếm cùng số câu trong một đề thi.");
        }

        jdbc.update("""
                INSERT INTO question_bank_vocabulary (
                    question_id, vocabulary_id, link_source, link_type, confirmed_by_admin
                )
                SELECT ?, vocabulary_id, link_source, link_type, confirmed_by_admin
                FROM question_bank_vocabulary WHERE question_id = ? AND deleted_at IS NULL
                ON CONFLICT (question_id, vocabulary_id) DO UPDATE SET
                    deleted_at = NULL,
                    link_source = CASE WHEN question_bank_vocabulary.link_source = 'MANUAL'
                                       OR EXCLUDED.link_source = 'MANUAL' THEN 'MANUAL' ELSE EXCLUDED.link_source END,
                    link_type = CASE WHEN question_bank_vocabulary.link_type = 'MANUAL'
                                     OR EXCLUDED.link_type = 'MANUAL' THEN 'MANUAL' ELSE EXCLUDED.link_type END,
                    confirmed_by_admin = question_bank_vocabulary.confirmed_by_admin OR EXCLUDED.confirmed_by_admin
                """, canonical, duplicate);
        jdbc.update("""
                UPDATE question_bank_sources loser
                SET deleted_at = now()
                WHERE loser.question_id = ?
                  AND EXISTS (SELECT 1 FROM question_bank_sources winner
                              WHERE winner.question_id = ? AND winner.source_type = loser.source_type
                                AND winner.source_id = loser.source_id
                                AND winner.source_question_key = loser.source_question_key
                                AND winner.deleted_at IS NULL)
                """, duplicate, canonical);
        jdbc.update("UPDATE question_bank_sources SET question_id = ? WHERE question_id = ? AND deleted_at IS NULL",
                canonical, duplicate);
        jdbc.update("UPDATE mock_test_question_links SET question_id = ? WHERE question_id = ?", canonical, duplicate);
        jdbc.update("UPDATE grammar_topic_questions SET question_id = ? WHERE question_id = ?", canonical, duplicate);
        jdbc.update("UPDATE listening_dictation_questions SET bank_question_id = ? WHERE bank_question_id = ?", canonical, duplicate);
        jdbc.update("UPDATE question_bank_vocabulary SET deleted_at = now() WHERE question_id = ? AND deleted_at IS NULL",
                duplicate);
        jdbc.update("""
                UPDATE toeic_question_bank
                SET status = 'ARCHIVED', approval_status = 'DRAFT', is_current = FALSE,
                    conflict_status = 'DUPLICATE', updated_at = now()
                WHERE id = ?
                """, duplicate);
        jdbc.update("UPDATE toeic_question_bank SET conflict_status = 'NONE', updated_at = now() WHERE id = ?",
                canonical);
    }

    private ConflictQuestion getQuestion(long id) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT q.id, q.external_code, q.part, q.question_text, q.options::text AS options_json,
                       q.correct_answer, q.explanation, q.origin, q.approval_status,
                       EXISTS (
                           SELECT 1 FROM mock_test_question_links l
                           JOIN mock_test_items m ON m.id = l.test_id
                           WHERE l.question_id = q.id AND m.status = 'PUBLISHED'
                           UNION ALL SELECT 1 FROM user_mock_test_answers a WHERE a.question_id = q.id
                           UNION ALL SELECT 1 FROM mock_test_question_links l
                           JOIN user_mock_test_attempts a ON a.test_id = l.test_id WHERE l.question_id = q.id
                       ) AS locked
                FROM toeic_question_bank q WHERE q.id = ?
                """, id);
        List<QuestionSource> sources = jdbc.query("""
                SELECT source_type, source_id, source_question_key, source_status
                FROM question_bank_sources WHERE question_id = ? AND deleted_at IS NULL
                ORDER BY source_type, source_id, source_question_key
                """, (rs, rowNum) -> new QuestionSource(
                rs.getString("source_type"), rs.getString("source_id"),
                rs.getString("source_question_key"), rs.getString("source_status")), id);
        List<VocabularyLink> vocabulary = jdbc.query("""
                SELECT qv.vocabulary_id, v.word, qv.link_type, qv.confirmed_by_admin
                FROM question_bank_vocabulary qv
                JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                WHERE qv.question_id = ? AND qv.deleted_at IS NULL
                ORDER BY v.word
                """, (rs, rowNum) -> new VocabularyLink(
                rs.getString("vocabulary_id"), rs.getString("word"), rs.getString("link_type"),
                rs.getBoolean("confirmed_by_admin")), id);
        return new ConflictQuestion(id, str(row.get("external_code")), str(row.get("part")),
                str(row.get("question_text")), str(row.get("options_json")), str(row.get("correct_answer")),
                str(row.get("explanation")), str(row.get("origin")), str(row.get("approval_status")),
                Boolean.TRUE.equals(row.get("locked")), sources, vocabulary);
    }

    private ConflictItem mapItem(ResultSet rs, int rowNum) throws SQLException {
        long a = rs.getLong("question_id_a");
        long b = rs.getLong("question_id_b");
        return new ConflictItem(rs.getLong("id"), a, b, rs.getString("normalized_stem"),
                rs.getString("part"), rs.getString("status"), rs.getString("detected_at"),
                questionBankService.isQuestionLocked(a), questionBankService.isQuestionLocked(b),
                rs.getString("text_a"), rs.getString("text_b"));
    }

    private void recordAuditRequired(UUID adminId, String action, String targetId, String summary) {
        if (auditLogService == null || adminId == null) {
            throw new IllegalStateException("Conflict resolution requires an authenticated admin audit record.");
        }
        UUID entityId = UUID.nameUUIDFromBytes(targetId.getBytes(StandardCharsets.UTF_8));
        auditLogService.record(adminId, action, "QUESTION_BANK_CONFLICT", entityId, summary, null);
        log.info("QB_CONFLICT_AUDIT adminId={} action={} targetId={} summary={}", adminId, action, targetId, summary);
    }

    private String str(Object value) { return value == null ? null : String.valueOf(value); }
    private String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
