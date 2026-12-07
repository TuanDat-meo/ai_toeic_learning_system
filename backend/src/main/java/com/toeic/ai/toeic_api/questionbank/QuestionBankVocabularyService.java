package com.toeic.ai.toeic_api.questionbank;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyPartOfSpeech;
import com.toeic.ai.toeic_api.vocabulary.VocabularyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuestionBankVocabularyService {
    private static final Logger log = LoggerFactory.getLogger(QuestionBankVocabularyService.class);
    private static final int MAX_BULK_ITEMS = 500;

    private final JdbcTemplate jdbc;
    private final VocabularyService vocabularyService;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public QuestionBankVocabularyService(
            JdbcTemplate jdbc,
            VocabularyService vocabularyService,
            @Autowired(required = false) AuditLogService auditLogService) {
        this.jdbc = jdbc;
        this.vocabularyService = vocabularyService;
        this.auditLogService = auditLogService;
    }

    public record LinkedVocabularyDto(
            String vocabularyId,
            String word,
            String lemma,
            String partOfSpeech,
            String posNorm,
            String meaning,
            String approvalStatus,
            String linkSource,
            String linkType,
            boolean confirmedByAdmin
    ) {}

    public record LinkedQuestionDto(
            String questionId,
            String externalCode,
            String part,
            String origin,
            String approvalStatus,
            String sourceType,
            String sourceId,
            String questionText,
            String linkSource
    ) {}

    public record PageResult<T>(List<T> items, int page, int size, long totalItems, int totalPages) {}

    public record LinkBulkOutcome(String vocabularyId, String status, String reason) {}

    public record LinkBulkResult(int total, int successCount, int skippedCount, int failedCount, List<LinkBulkOutcome> items) {}

    public record ReconcileResult(
            boolean dryRun,
            int questionsScanned,
            int vocabItemsScanned,
            int matchedCount,
            int linksCreated,
            int skippedAmbiguous,
            int skippedMissingWord,
            int skippedAlreadyOrDeleted
    ) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ReconcileResult reconcileInNewTx(boolean dryRun, List<Long> questionIds, UUID adminId) {
        return reconcileLinks(dryRun, questionIds, adminId);
    }

    @Transactional
    public ReconcileResult reconcileLinks(boolean dryRun, List<Long> questionIds, UUID adminId) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, vocab_list::text AS vocab_json
                FROM toeic_question_bank
                WHERE deleted_at IS NULL AND is_current = TRUE
                  AND vocab_list IS NOT NULL AND jsonb_typeof(vocab_list) = 'array'
                  AND jsonb_array_length(vocab_list) > 0
                """);
        List<Object> params = new ArrayList<>();
        if (questionIds != null && !questionIds.isEmpty()) {
            String placeholders = String.join(",", questionIds.stream().map(id -> "?").toList());
            sql.append(" AND id IN (").append(placeholders).append(")");
            params.addAll(questionIds);
        }
        sql.append(" ORDER BY id ASC");

        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), params.toArray());
        int vocabItemsScanned = 0;
        int matched = 0;
        int linksCreated = 0;
        int ambiguous = 0;
        int missing = 0;
        int alreadyOrDeleted = 0;

        for (Map<String, Object> row : rows) {
            long qId = ((Number) row.get("id")).longValue();
            List<Map<String, Object>> vocabList = parseVocabList(row.get("vocab_json"));
            for (Map<String, Object> v : vocabList) {
                String rawWord = asTrimmed(v.get("word"));
                if (rawWord.isBlank()) rawWord = asTrimmed(v.get("term"));
                if (rawWord.isBlank()) continue;
                vocabItemsScanned++;

                String lemma = rawWord.toLowerCase(Locale.ROOT);
                String rawPos = asTrimmed(v.get("pos"));
                if (rawPos.isBlank()) rawPos = asTrimmed(v.get("partOfSpeech"));
                String posNorm = VocabularyPartOfSpeech.normalizeCanonicalPosKey(rawPos);

                String matchedVocabId = findUniqueVocabularyId(lemma, posNorm);
                if ("AMBIGUOUS".equals(matchedVocabId)) {
                    ambiguous++;
                    continue;
                }
                if (matchedVocabId == null) {
                    missing++;
                    continue;
                }
                String canonicalId = vocabularyService.resolveCanonicalWordId(matchedVocabId);
                Boolean canonicalAlive = jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM vocabulary_items WHERE id = ? AND deleted_at IS NULL)",
                        Boolean.class, canonicalId);
                if (!Boolean.TRUE.equals(canonicalAlive)) {
                    missing++;
                    continue;
                }
                matched++;

                Boolean existsPair = jdbc.queryForObject(
                        "SELECT EXISTS (SELECT 1 FROM question_bank_vocabulary WHERE question_id = ? AND vocabulary_id = ?)",
                        Boolean.class, qId, canonicalId);
                if (Boolean.TRUE.equals(existsPair)) {
                    alreadyOrDeleted++;
                    continue;
                }
                if (!dryRun) {
                    int inserted = jdbc.update("""
                            INSERT INTO question_bank_vocabulary (question_id, vocabulary_id, link_source, link_type)
                            VALUES (?, ?, 'AUTO', 'AUTO_EXTRACTED')
                            ON CONFLICT (question_id, vocabulary_id) DO NOTHING
                            """, qId, canonicalId);
                    if (inserted > 0) {
                        linksCreated++;
                    } else {
                        alreadyOrDeleted++;
                    }
                }
            }
        }
        if (!dryRun && adminId != null) {
            recordAudit(adminId, "QB_VOCAB_RECONCILE", null,
                    "Reconciled vocab links: created=" + linksCreated + ", ambiguous=" + ambiguous + ", missing=" + missing);
        }
        return new ReconcileResult(dryRun, rows.size(), vocabItemsScanned, matched, linksCreated, ambiguous, missing, alreadyOrDeleted);
    }

    public List<LinkedVocabularyDto> getQuestionVocabulary(long questionId) {
        ensureQuestionExists(questionId);
        return jdbc.query("""
                SELECT v.id, v.word, v.lemma, v.part_of_speech, v.pos_norm, v.meaning, v.approval_status,
                       qv.link_source, qv.link_type, qv.confirmed_by_admin
                FROM question_bank_vocabulary qv
                JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                WHERE qv.question_id = ? AND qv.deleted_at IS NULL AND v.deleted_at IS NULL
                ORDER BY qv.link_source DESC, v.word ASC
                """, (rs, rowNum) -> new LinkedVocabularyDto(
                rs.getString("id"),
                rs.getString("word"),
                rs.getString("lemma"),
                rs.getString("part_of_speech"),
                rs.getString("pos_norm"),
                rs.getString("meaning"),
                rs.getString("approval_status"),
                rs.getString("link_source"),
                rs.getString("link_type"),
                rs.getBoolean("confirmed_by_admin")), questionId);
    }

    @Transactional
    public LinkBulkResult addManualLinks(long questionId, List<String> vocabularyIds, UUID adminId) {
        ensureQuestionExists(questionId);
        List<String> cleanIds = validateBulkVocabIds(vocabularyIds);
        List<LinkBulkOutcome> outcomes = new ArrayList<>();
        int success = 0;
        int skipped = 0;
        int failed = 0;

        for (String rawId : cleanIds) {
            String canonicalId = vocabularyService.resolveCanonicalWordId(rawId);
            Boolean wordExists = jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM vocabulary_items WHERE id = ? AND deleted_at IS NULL)",
                    Boolean.class, canonicalId);
            if (!Boolean.TRUE.equals(wordExists)) {
                outcomes.add(new LinkBulkOutcome(rawId, "FAILED", "Không tìm thấy từ vựng"));
                failed++;
                continue;
            }
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT id, link_source, deleted_at FROM question_bank_vocabulary WHERE question_id = ? AND vocabulary_id = ?",
                    questionId, canonicalId);
            if (existing.isEmpty()) {
                jdbc.update("""
                        INSERT INTO question_bank_vocabulary (
                            question_id, vocabulary_id, link_source, link_type, confirmed_by_admin
                        ) VALUES (?, ?, 'MANUAL', 'MANUAL', TRUE)
                        """, questionId, canonicalId);
                outcomes.add(new LinkBulkOutcome(canonicalId, "SUCCESS", "Đã thêm liên kết MANUAL"));
                success++;
            } else {
                Map<String, Object> row = existing.getFirst();
                boolean wasDeleted = row.get("deleted_at") != null;
                String currentSrc = String.valueOf(row.get("link_source"));
                if (!wasDeleted && "MANUAL".equals(currentSrc)) {
                    outcomes.add(new LinkBulkOutcome(canonicalId, "SKIPPED", "Liên kết MANUAL đã tồn tại"));
                    skipped++;
                } else {
                    jdbc.update("""
                            UPDATE question_bank_vocabulary
                            SET link_source = 'MANUAL', link_type = 'MANUAL',
                                confirmed_by_admin = TRUE, deleted_at = NULL
                            WHERE id = ?
                            """, ((Number) row.get("id")).longValue());
                    outcomes.add(new LinkBulkOutcome(canonicalId, "SUCCESS",
                            wasDeleted ? "Đã khôi phục thành liên kết MANUAL" : "Đã nâng cấp thành liên kết MANUAL"));
                    success++;
                }
            }
        }
        recordAudit(adminId, "QB_VOCAB_LINK_ADD", String.valueOf(questionId),
                "Manual link add q=" + questionId + " success=" + success + " skipped=" + skipped + " failed=" + failed);
        return new LinkBulkResult(outcomes.size(), success, skipped, failed, outcomes);
    }

    @Transactional
    public LinkBulkResult removeLinks(long questionId, List<String> vocabularyIds, UUID adminId) {
        ensureQuestionExists(questionId);
        List<String> cleanIds = validateBulkVocabIds(vocabularyIds);
        List<LinkBulkOutcome> outcomes = new ArrayList<>();
        int success = 0;
        int skipped = 0;
        int failed = 0;

        for (String rawId : cleanIds) {
            String canonicalId = vocabularyService.resolveCanonicalWordId(rawId);
            int updated = jdbc.update("""
                    UPDATE question_bank_vocabulary
                    SET deleted_at = now()
                    WHERE question_id = ? AND vocabulary_id = ? AND deleted_at IS NULL
                    """, questionId, canonicalId);
            if (updated > 0) {
                outcomes.add(new LinkBulkOutcome(canonicalId, "SUCCESS", "Đã gỡ liên kết (soft delete)"));
                success++;
            } else {
                outcomes.add(new LinkBulkOutcome(canonicalId, "SKIPPED", "Liên kết không tồn tại hoặc đã gỡ"));
                skipped++;
            }
        }
        recordAudit(adminId, "QB_VOCAB_LINK_REMOVE", String.valueOf(questionId),
                "Soft-removed vocab links q=" + questionId + " success=" + success);
        return new LinkBulkResult(outcomes.size(), success, skipped, failed, outcomes);
    }

    @Transactional
    public LinkBulkOutcome decideLink(long questionId, String vocabularyId, boolean approved, UUID adminId) {
        ensureQuestionExists(questionId);
        String canonicalId = vocabularyService.resolveCanonicalWordId(vocabularyId);
        List<Long> linkIds = jdbc.query("""
                SELECT id FROM question_bank_vocabulary
                WHERE question_id = ? AND vocabulary_id = ? AND deleted_at IS NULL
                """, (rs, rowNum) -> rs.getLong(1), questionId, canonicalId);
        if (linkIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy liên kết đang hoạt động.");
        }
        if (approved) {
            jdbc.update("""
                    UPDATE question_bank_vocabulary
                    SET link_source = 'MANUAL', link_type = 'MANUAL', confirmed_by_admin = TRUE
                    WHERE id = ?
                    """, linkIds.getFirst());
            recordAudit(adminId, "QB_VOCAB_LINK_CONFIRM", String.valueOf(questionId),
                    "Confirmed vocabulary link q=" + questionId + " vocabulary=" + canonicalId);
            return new LinkBulkOutcome(canonicalId, "CONFIRMED", "Đã xác nhận liên kết từ vựng");
        }
        jdbc.update("UPDATE question_bank_vocabulary SET deleted_at = now() WHERE id = ?", linkIds.getFirst());
        recordAudit(adminId, "QB_VOCAB_LINK_REJECT", String.valueOf(questionId),
                "Rejected vocabulary link q=" + questionId + " vocabulary=" + canonicalId);
        return new LinkBulkOutcome(canonicalId, "REJECTED", "Đã từ chối liên kết từ vựng");
    }

    public PageResult<LinkedQuestionDto> getVocabularyQuestions(String rawWordId, int page, int size) {
        String wordId = vocabularyService.resolveCanonicalWordId(rawWordId);
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Integer totalObj = jdbc.queryForObject("""
                SELECT count(*)
                FROM question_bank_vocabulary qv
                JOIN toeic_question_bank q ON q.id = qv.question_id
                JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                WHERE qv.vocabulary_id = ? AND qv.deleted_at IS NULL
                  AND q.deleted_at IS NULL AND q.is_current = TRUE AND v.deleted_at IS NULL
                """, Integer.class, wordId);
        long total = totalObj != null ? totalObj : 0L;
        List<LinkedQuestionDto> items = jdbc.query("""
                SELECT q.id, q.external_code, q.part, q.origin, q.approval_status, q.source_type, q.source_id, q.question_text, qv.link_source
                FROM question_bank_vocabulary qv
                JOIN toeic_question_bank q ON q.id = qv.question_id
                JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                WHERE qv.vocabulary_id = ? AND qv.deleted_at IS NULL
                  AND q.deleted_at IS NULL AND q.is_current = TRUE AND v.deleted_at IS NULL
                ORDER BY q.id DESC
                LIMIT ? OFFSET ?
                """, (rs, rowNum) -> new LinkedQuestionDto(
                Long.toString(rs.getLong("id")),
                rs.getString("external_code"),
                rs.getString("part"),
                rs.getString("origin"),
                rs.getString("approval_status"),
                rs.getString("source_type"),
                rs.getString("source_id"),
                rs.getString("question_text"),
                rs.getString("link_source")), wordId, safeSize, safePage * safeSize);
        int totalPages = (int) Math.max(1, Math.ceil((double) total / safeSize));
        return new PageResult<>(items, safePage, safeSize, total, totalPages);
    }

    private String findUniqueVocabularyId(String lemma, String posNorm) {
        if (posNorm != null && !posNorm.isBlank()) {
            List<String> ids = jdbc.query("""
                    SELECT id FROM vocabulary_items
                    WHERE deleted_at IS NULL AND lower(COALESCE(lemma, word)) = ? AND pos_norm = ?
                    ORDER BY CASE WHEN approval_status = 'APPROVED' THEN 0 ELSE 1 END, id ASC
                    LIMIT 2
                    """, (rs, rowNum) -> rs.getString(1), lemma, posNorm);
            if (ids.isEmpty()) return null;
            return ids.getFirst();
        }
        List<String> ids = jdbc.query("""
                SELECT id FROM vocabulary_items
                WHERE deleted_at IS NULL AND lower(COALESCE(lemma, word)) = ?
                LIMIT 2
                """, (rs, rowNum) -> rs.getString(1), lemma);
        if (ids.isEmpty()) return null;
        if (ids.size() > 1) return "AMBIGUOUS";
        return ids.getFirst();
    }

    private void ensureQuestionExists(long questionId) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM toeic_question_bank WHERE id = ? AND deleted_at IS NULL)",
                Boolean.class, questionId);
        if (!Boolean.TRUE.equals(exists)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy câu hỏi " + questionId);
        }
    }

    private List<String> validateBulkVocabIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách vocabularyIds không được trống.");
        }
        List<String> clean = ids.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (clean.isEmpty() || clean.size() > MAX_BULK_ITEMS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Số lượng vocabularyIds phải từ 1 đến " + MAX_BULK_ITEMS + ".");
        }
        return clean;
    }

    private List<Map<String, Object>> parseVocabList(Object raw) {
        if (raw == null) return List.of();
        try {
            return objectMapper.readValue(String.valueOf(raw), new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String asTrimmed(Object obj) {
        return obj == null ? "" : String.valueOf(obj).trim();
    }

    private void recordAudit(UUID adminId, String action, String targetId, String summary) {
        log.info("QB_VOCAB_AUDIT adminId={} action={} targetId={} summary={}", adminId, action, targetId, summary);
        if (auditLogService != null && adminId != null) {
            try {
                UUID entityUuid = targetId == null || targetId.isBlank()
                        ? null
                        : UUID.nameUUIDFromBytes(targetId.getBytes(StandardCharsets.UTF_8));
                auditLogService.record(adminId, action, "QUESTION_BANK_VOCAB", entityUuid, summary, null);
            } catch (Exception ex) {
                log.error("Could not write audit_logs for {}", action, ex);
            }
        }
    }
}
