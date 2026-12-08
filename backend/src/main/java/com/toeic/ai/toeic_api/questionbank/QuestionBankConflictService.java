package com.toeic.ai.toeic_api.questionbank;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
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

    public record ConflictCluster(
            long id,
            int conflictCount,
            int questionCount,
            int lockedQuestionCount,
            int answerVariantCount,
            String part,
            String stem,
            String detectedAt,
            List<Long> questionIds) {}

    public record ConflictClusterPage(
            List<ConflictCluster> items, int page, int size, long totalItems, int totalPages) {}

    public record ConflictQuestion(
            long id,
            String code,
            String part,
            String questionText,
            String optionsJson,
            String correctAnswer,
            String explanation,
            String origin,
            String status,
            String contentHash,
            String approvalStatus,
            Long mergedIntoId,
            boolean locked,
            int usedInTestsCount,
            int attemptCount,
            List<QuestionSource> sources,
            List<VocabularyLink> vocabularyLinks) {}

    public record QuestionSource(String sourceType, String sourceId, String sourceQuestionKey, String sourceStatus) {}

    public record VocabularyLink(String vocabularyId, String word, String linkType, boolean confirmedByAdmin) {}

    public record ConflictDetail(long id, String stem, String status, String detectedAt,
            Long canonicalQuestionId, ConflictQuestion questionA, ConflictQuestion questionB) {}

    public record ConflictClusterDetail(
            long id,
            List<ConflictItem> conflicts,
            List<ConflictQuestion> questions,
            Long suggestedCanonicalQuestionId,
            String canonicalSuggestionReason,
            String version) {}

    public record ResolutionRequest(
            String action, Long canonicalQuestionId, String note, String confirmedCorrectAnswer) {
        public ResolutionRequest(String action, Long canonicalQuestionId, String note) {
            this(action, canonicalQuestionId, note, null);
        }
    }

    public record ClusterDecision(long questionId, String action) {}

    public record ClusterResolutionRequest(
            Long canonicalQuestionId,
            List<ClusterDecision> decisions,
            String note,
            String confirmedCorrectAnswer,
            String expectedVersion) {}

    public record ClusterResolutionResult(
            long clusterId, Long canonicalQuestionId, int mergedCount, int archivedCount, int rejectedCount,
            int keptSeparateCount, int supersededConflictCount, String message) {}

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
        if (!List.of(
                "OPEN", "MERGED", "KEEP_BOTH", "IGNORED", "AUTO_DISMISSED",
                "SUPERSEDED", "ARCHIVED", "REJECTED", "ALL").contains(normalized)) {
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

    public ConflictClusterPage listOpenClusters(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        List<ConflictClusterGraph> graphs = clusterGraphs(openConflictEdges());
        List<ConflictCluster> clusters = graphs.stream()
                .map(this::summarizeCluster)
                .sorted(Comparator.comparing((ConflictCluster cluster) -> cluster.detectedAt()).reversed()
                        .thenComparing(Comparator.comparingLong((ConflictCluster cluster) -> cluster.id()).reversed()))
                .toList();
        int start = Math.min(safePage * safeSize, clusters.size());
        int end = Math.min(start + safeSize, clusters.size());
        List<ConflictCluster> pageItems = clusters.subList(start, end);
        return new ConflictClusterPage(pageItems, safePage, safeSize, clusters.size(),
                clusters.isEmpty() ? 0 : (int) Math.ceil(clusters.size() / (double) safeSize));
    }

    public ConflictClusterDetail clusterDetail(long clusterId) {
        ConflictClusterGraph graph = findCluster(clusterId, openConflictEdges());
        List<ConflictQuestion> questions = getQuestions(graph.questionIds().stream().sorted().toList());
        List<Long> lockedIds = questions.stream().filter(question -> question.locked())
                .map(question -> question.id()).toList();
        Long suggestedCanonical = lockedIds.size() == 1 ? lockedIds.getFirst() : null;
        String suggestionReason = lockedIds.size() == 1
                ? "Câu này đang khóa duy nhất trong cluster; chọn làm canonical để không chuyển lịch sử."
                : lockedIds.size() > 1
                        ? "Có nhiều câu đang khóa; hệ thống không tự đề xuất canonical."
                        : "Không có câu bị khóa; quản trị viên chọn câu canonical.";
        return new ConflictClusterDetail(graph.id(), graph.edges().stream().map(edge -> edge.toItem()).toList(),
                questions, suggestedCanonical, suggestionReason, clusterVersion(questions));
    }

    @Transactional
    public ClusterResolutionResult resolveCluster(
            long clusterId, ClusterResolutionRequest request, UUID adminId) {
        if (request == null || request.canonicalQuestionId() == null || request.decisions() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cần chọn câu canonical và quyết định cho từng câu còn lại.");
        }
        if (blankToNull(request.note()) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cần ghi lý do xử lý để lưu đầy đủ audit.");
        }
        ConflictClusterGraph initial = findCluster(clusterId, openConflictEdges());
        List<Long> questionIds = initial.questionIds().stream().sorted().toList();
        List<Long> conflictIds = initial.edges().stream().map(edge -> edge.id()).sorted().toList();
        lockQuestions(questionIds);
        lockConflicts(conflictIds);

        ConflictClusterGraph current = findCluster(clusterId, openConflictEdges());
        if (!new HashSet<>(current.questionIds()).equals(new HashSet<>(questionIds))
                || !new HashSet<>(current.edges().stream().map(edge -> edge.id()).toList())
                        .equals(new HashSet<>(conflictIds))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cluster đã thay đổi trong lúc xử lý. Tải lại danh sách trước khi tiếp tục.");
        }

        long canonical = request.canonicalQuestionId();
        if (!current.questionIds().contains(canonical)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Câu canonical không thuộc cluster đang chọn.");
        }

        Map<Long, String> actions = new LinkedHashMap<>();
        for (ClusterDecision decision : request.decisions()) {
            if (decision == null || decision.action() == null || decision.questionId() == canonical
                    || !current.questionIds().contains(decision.questionId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Danh sách hành động chứa câu không hợp lệ hoặc trùng câu canonical.");
            }
            String action = decision.action().trim().toUpperCase(Locale.ROOT);
            if (!List.of("MERGE", "KEEP_SEPARATE", "ARCHIVE", "REJECT").contains(action)
                    || actions.putIfAbsent(decision.questionId(), action) != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Mỗi câu trong cluster phải có đúng một hành động hợp lệ.");
            }
        }
        if (actions.size() != current.questionIds().size() - 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cần quyết định cho toàn bộ câu không được chọn làm canonical.");
        }

        List<ConflictQuestion> clusterQuestions = getQuestions(questionIds);
        if (blankToNull(request.expectedVersion()) == null
                || !clusterVersion(clusterQuestions).equals(request.expectedVersion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Nội dung hoặc trạng thái câu hỏi đã thay đổi. Tải lại cluster trước khi xử lý.");
        }
        Map<Long, Boolean> lockedById = new HashMap<>();
        for (ConflictQuestion question : clusterQuestions) {
            lockedById.put(question.id(), question.locked());
        }
        long lockedCount = lockedById.values().stream().filter(Boolean.TRUE::equals).count();
        if (lockedCount == 1 && !Boolean.TRUE.equals(lockedById.get(canonical))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Câu đang khóa duy nhất phải được chọn làm canonical.");
        }
        for (Map.Entry<Long, String> entry : actions.entrySet()) {
            if ("MERGE".equals(entry.getValue()) && Boolean.TRUE.equals(lockedById.get(entry.getKey()))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể gộp câu đang khóa; hãy giữ riêng hoặc lưu trữ để bảo toàn lịch sử.");
            }
        }

        Set<String> answers = new HashSet<>();
        clusterQuestions.forEach(question -> answers.add(question.correctAnswer()));
        boolean willMerge = actions.containsValue("MERGE");
        if (answers.size() > 1 && willMerge) {
            String confirmed = blankToNull(request.confirmedCorrectAnswer());
            if (confirmed == null || blankToNull(request.note()) == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cluster có đáp án khác nhau. Xác nhận đáp án đúng và ghi lý do trước khi xử lý.");
            }
            confirmAnswer(canonical, confirmed, request.note());
        }

        int merged = 0;
        int archived = 0;
        int rejected = 0;
        int keptSeparate = 0;
        int superseded = 0;
        for (Map.Entry<Long, String> entry : actions.entrySet()) {
            long questionId = entry.getKey();
            switch (entry.getValue()) {
                case "MERGE" -> {
                    if (Boolean.TRUE.equals(lockedById.get(canonical))
                            && lockedCount > 1) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT,
                                "Có nhiều câu đang khóa. Không thể gộp cluster có lịch sử vào một câu duy nhất.");
                    }
                    mergeInto(canonical, questionId, request.note());
                    merged++;
                }
                case "ARCHIVE" -> {
                    jdbc.update("""
                            UPDATE toeic_question_bank
                            SET status = 'ARCHIVED', status_set_by_admin = TRUE,
                                status_reason = ?, is_current = FALSE, updated_at = now()
                            WHERE id = ?
                            """, request.note().trim(), questionId);
                    archived++;
                }
                case "REJECT" -> {
                    jdbc.update("""
                            UPDATE toeic_question_bank
                            SET status = 'ARCHIVED', approval_status = 'REJECTED',
                                status_set_by_admin = TRUE, status_reason = ?,
                                is_current = FALSE, updated_at = now()
                            WHERE id = ?
                            """, "Từ chối trong cluster conflict #" + clusterId
                                    + (blankToNull(request.note()) == null ? "" : ": " + request.note()),
                            questionId);
                    rejected++;
                }
                default -> keptSeparate++;
            }
        }

        for (ConflictEdge edge : current.edges()) {
            String edgeStatus;
            if (edge.questionIdA() == canonical || edge.questionIdB() == canonical) {
                long other = edge.questionIdA() == canonical ? edge.questionIdB() : edge.questionIdA();
                edgeStatus = switch (actions.get(other)) {
                    case "MERGE" -> "MERGED";
                    case "KEEP_SEPARATE" -> "KEEP_BOTH";
                    case "ARCHIVE" -> "ARCHIVED";
                    case "REJECT" -> "REJECTED";
                    default -> throw new IllegalStateException("Unexpected cluster action.");
                };
            } else {
                String actionA = actions.get(edge.questionIdA());
                String actionB = actions.get(edge.questionIdB());
                if ("KEEP_SEPARATE".equals(actionA) && "KEEP_SEPARATE".equals(actionB)) {
                    edgeStatus = "KEEP_BOTH";
                } else if ("REJECT".equals(actionA) || "REJECT".equals(actionB)) {
                    edgeStatus = "REJECTED";
                } else if ("ARCHIVE".equals(actionA) || "ARCHIVE".equals(actionB)) {
                    edgeStatus = "ARCHIVED";
                } else {
                    edgeStatus = "SUPERSEDED";
                }
            }
            if ("SUPERSEDED".equals(edgeStatus)) superseded++;
            String edgeNote = "Cluster #" + clusterId + " resolved; canonical=" + canonical
                    + "; actions=" + actions
                    + (blankToNull(request.note()) == null ? "" : "; note=" + request.note());
            jdbc.update("""
                    UPDATE question_bank_conflicts
                    SET status = ?, canonical_question_id = ?, resolved_at = now(),
                        resolved_by = ?, resolution_note = ?
                    WHERE id = ? AND status = 'OPEN'
                    """, edgeStatus, canonical, adminId, edgeNote, edge.id());
        }
        for (long questionId : questionIds) refreshHasConflictFlag(questionId);
        recordAuditRequired(adminId, "QB_CONFLICT_CLUSTER_RESOLVE", Long.toString(clusterId),
                "Resolved cluster " + clusterId + " canonical=" + canonical + " actions=" + actions
                        + (blankToNull(request.note()) == null ? "" : " note=" + request.note()));
        return new ClusterResolutionResult(clusterId, canonical, merged, archived, rejected, keptSeparate,
                superseded, "Đã xử lý toàn bộ cluster trong một transaction.");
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
        if (blankToNull(request.note()) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cần ghi lý do xử lý để lưu đầy đủ audit.");
        }
        String action = request.action().trim().toUpperCase(Locale.ROOT);
        if (!List.of("MERGE", "KEEP_BOTH", "IGNORE").contains(action)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hành động không hợp lệ.");
        }
        Map<String, Object> conflict = jdbc.queryForMap("""
                SELECT question_id_a, question_id_b, status
                FROM question_bank_conflicts WHERE id = ?
                """, conflictId);
        long a = ((Number) conflict.get("question_id_a")).longValue();
        long b = ((Number) conflict.get("question_id_b")).longValue();
        ConflictClusterGraph graph = clusterGraphs(openConflictEdges()).stream()
                .filter(candidate -> candidate.edges().stream().anyMatch(edge -> edge.id() == conflictId))
                .findFirst().orElse(null);
        if (graph == null) {
            lockQuestions(List.of(a, b).stream().sorted().toList());
            lockConflicts(List.of(conflictId));
        } else {
            lockQuestions(graph.questionIds().stream().sorted().toList());
            lockConflicts(graph.edges().stream().map(edge -> edge.id()).sorted().toList());
        }
        conflict = jdbc.queryForMap("""
                SELECT question_id_a, question_id_b, status
                FROM question_bank_conflicts WHERE id = ? FOR UPDATE
                """, conflictId);
        if (!"OPEN".equals(str(conflict.get("status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Conflict này đã được xử lý.");
        }

        Long canonical = null;
        int supersededCount = 0;
        List<Long> supersededQuestionIds = List.of();
        if ("MERGE".equals(action)) {
            canonical = request.canonicalQuestionId();
            if (canonical == null || (canonical != a && canonical != b)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chọn một trong hai câu làm canonical.");
            }
            long duplicate = canonical == a ? b : a;
            boolean aLocked = questionBankService.isQuestionLocked(a);
            boolean bLocked = questionBankService.isQuestionLocked(b);
            if (aLocked && bLocked) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cả hai câu đều đang khóa; không thể gộp để tránh thay đổi lịch sử đề thi.");
            }
            if ((aLocked && canonical != a) || (bLocked && canonical != b)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Câu đang khóa phải được chọn làm canonical; không thể chuyển lịch sử sang câu khác.");
            }
            String canonicalAnswer = questionBankService.getQuestion(canonical).correctAnswer();
            String duplicateAnswer = questionBankService.getQuestion(duplicate).correctAnswer();
            if (!canonicalAnswer.equalsIgnoreCase(duplicateAnswer)) {
                String confirmedAnswer = blankToNull(request.confirmedCorrectAnswer());
                if (confirmedAnswer == null || blankToNull(request.note()) == null) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Hai câu khác đáp án. Cần xác nhận đáp án đúng và ghi lý do trước khi gộp.");
                }
                confirmAnswer(canonical, confirmedAnswer, request.note());
            }
            supersededQuestionIds = jdbc.query("""
                    SELECT CASE WHEN question_id_a = ? THEN question_id_b ELSE question_id_a END
                    FROM question_bank_conflicts
                    WHERE status = 'OPEN' AND id <> ? AND (question_id_a = ? OR question_id_b = ?)
                    """, (rs, rowNum) -> rs.getLong(1), duplicate, conflictId, duplicate, duplicate);
            mergeInto(canonical, duplicate, request.note());
            supersededCount = jdbc.update("""
                    UPDATE question_bank_conflicts
                    SET status = 'SUPERSEDED',
                        canonical_question_id = ?,
                        resolved_at = now(),
                        resolved_by = ?,
                        resolution_note = ?
                    WHERE status = 'OPEN'
                      AND id <> ?
                      AND (question_id_a = ? OR question_id_b = ?)
                    """, canonical, adminId,
                    "Câu #" + duplicate + " được gộp vào #" + canonical
                            + (blankToNull(request.note()) == null ? "" : ". " + request.note()),
                    conflictId, duplicate, duplicate);
        } else {
            jdbc.update("""
                    UPDATE toeic_question_bank SET updated_at = now()
                    WHERE id IN (?, ?)
                    """, a, b);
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
                        + (blankToNull(request.confirmedCorrectAnswer()) == null
                                ? "" : " confirmedAnswer=" + request.confirmedCorrectAnswer())
                        + (supersededCount == 0 ? "" : " supersededOpenConflicts=" + supersededCount)
                        + (request.note() == null ? "" : " note=" + request.note()));
        refreshHasConflictFlag(a);
        refreshHasConflictFlag(b);
        supersededQuestionIds.forEach(questionId -> refreshHasConflictFlag(questionId.longValue()));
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

    private List<ConflictEdge> openConflictEdges() {
        return jdbc.query("""
                SELECT c.id, c.question_id_a, c.question_id_b, c.normalized_stem,
                       c.detected_at::text AS detected_at, a.part,
                       a.question_text AS text_a, b.question_text AS text_b,
                       a.correct_answer AS answer_a, b.correct_answer AS answer_b,
                       EXISTS (
                           SELECT 1 FROM mock_test_question_links l
                           JOIN mock_test_items m ON m.id = l.test_id
                           WHERE l.question_id = a.id AND m.status = 'PUBLISHED'
                           UNION ALL SELECT 1 FROM user_mock_test_answers ans WHERE ans.question_id = a.id
                           UNION ALL
                           SELECT 1 FROM mock_test_question_links l
                           JOIN user_mock_test_attempts att ON att.test_id = l.test_id
                           WHERE l.question_id = a.id
                       ) AS locked_a,
                       EXISTS (
                           SELECT 1 FROM mock_test_question_links l
                           JOIN mock_test_items m ON m.id = l.test_id
                           WHERE l.question_id = b.id AND m.status = 'PUBLISHED'
                           UNION ALL SELECT 1 FROM user_mock_test_answers ans WHERE ans.question_id = b.id
                           UNION ALL
                           SELECT 1 FROM mock_test_question_links l
                           JOIN user_mock_test_attempts att ON att.test_id = l.test_id
                           WHERE l.question_id = b.id
                       ) AS locked_b
                FROM question_bank_conflicts c
                JOIN toeic_question_bank a ON a.id = c.question_id_a
                JOIN toeic_question_bank b ON b.id = c.question_id_b
                WHERE c.status = 'OPEN'
                ORDER BY c.id
                """, (rs, rowNum) -> new ConflictEdge(
                rs.getLong("id"), rs.getLong("question_id_a"), rs.getLong("question_id_b"),
                rs.getString("normalized_stem"), rs.getString("part"), rs.getString("detected_at"),
                rs.getString("text_a"), rs.getString("text_b"),
                rs.getString("answer_a"), rs.getString("answer_b"),
                rs.getBoolean("locked_a"), rs.getBoolean("locked_b")));
    }

    private List<ConflictClusterGraph> clusterGraphs(List<ConflictEdge> edges) {
        Map<Long, List<ConflictEdge>> adjacency = new HashMap<>();
        Map<Long, ConflictEdge> edgesById = new HashMap<>();
        for (ConflictEdge edge : edges) {
            edgesById.put(edge.id(), edge);
            adjacency.computeIfAbsent(edge.questionIdA(), ignored -> new ArrayList<>()).add(edge);
            adjacency.computeIfAbsent(edge.questionIdB(), ignored -> new ArrayList<>()).add(edge);
        }
        Set<Long> visited = new HashSet<>();
        List<ConflictClusterGraph> result = new ArrayList<>();
        for (long start : adjacency.keySet()) {
            if (!visited.add(start)) continue;
            Set<Long> questionIds = new LinkedHashSet<>();
            Set<Long> edgeIds = new LinkedHashSet<>();
            ArrayDeque<Long> queue = new ArrayDeque<>();
            queue.add(start);
            while (!queue.isEmpty()) {
                long questionId = queue.removeFirst();
                questionIds.add(questionId);
                for (ConflictEdge edge : adjacency.getOrDefault(questionId, List.of())) {
                    edgeIds.add(edge.id());
                    long neighbor = edge.questionIdA() == questionId ? edge.questionIdB() : edge.questionIdA();
                    if (visited.add(neighbor)) queue.addLast(neighbor);
                }
            }
            List<ConflictEdge> clusterEdges = edgeIds.stream().map(edgesById::get)
                    .sorted(Comparator.comparingLong(edge -> edge.id())).toList();
            long clusterId = clusterEdges.stream().mapToLong(edge -> edge.id()).min().orElseThrow();
            result.add(new ConflictClusterGraph(clusterId, clusterEdges, questionIds));
        }
        return result;
    }

    private ConflictClusterGraph findCluster(long clusterId, List<ConflictEdge> edges) {
        return clusterGraphs(edges).stream()
                .filter(graph -> graph.id() == clusterId)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy cluster conflict đang mở."));
    }

    private ConflictCluster summarizeCluster(ConflictClusterGraph graph) {
        Set<Long> lockedIds = new HashSet<>();
        Set<String> answers = new HashSet<>();
        graph.edges().forEach(edge -> {
            if (edge.lockedA()) lockedIds.add(edge.questionIdA());
            if (edge.lockedB()) lockedIds.add(edge.questionIdB());
            answers.add(edge.answerA());
            answers.add(edge.answerB());
        });
        int lockedCount = lockedIds.size();
        List<Long> questionIds = graph.questionIds().stream().sorted().toList();
        ConflictEdge representative = graph.edges().getFirst();
        String detectedAt = graph.edges().stream().map(edge -> edge.detectedAt())
                .max((left, right) -> left.compareTo(right)).orElse(representative.detectedAt());
        return new ConflictCluster(graph.id(), graph.edges().size(), questionIds.size(),
                lockedCount, answers.size(),
                representative.part(), representative.stem(), detectedAt, questionIds);
    }

    private void lockQuestions(List<Long> questionIds) {
        String placeholders = String.join(",", java.util.Collections.nCopies(questionIds.size(), "?"));
        jdbc.queryForList("SELECT id FROM toeic_question_bank WHERE id IN (" + placeholders
                + ") ORDER BY id FOR UPDATE", questionIds.toArray());
    }

    private void lockConflicts(List<Long> conflictIds) {
        String placeholders = String.join(",", java.util.Collections.nCopies(conflictIds.size(), "?"));
        jdbc.queryForList("SELECT id FROM question_bank_conflicts WHERE id IN (" + placeholders
                + ") AND status = 'OPEN' ORDER BY id FOR UPDATE", conflictIds.toArray());
    }

    private void confirmAnswer(long canonical, String confirmedAnswer, String note) {
        String normalized = confirmedAnswer.trim().toUpperCase(Locale.ROOT);
        Boolean exists = jdbc.queryForObject(
                "SELECT options ? ? FROM toeic_question_bank WHERE id = ?",
                Boolean.class, normalized, canonical);
        if (!Boolean.TRUE.equals(exists)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Đáp án xác nhận không tồn tại trong lựa chọn của câu canonical.");
        }
        String existing = questionBankService.getQuestion(canonical).correctAnswer();
        boolean locked = questionBankService.isQuestionLocked(canonical);
        if (locked && !existing.equalsIgnoreCase(normalized)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể đổi đáp án câu canonical đang khóa vì sẽ làm thay đổi lịch sử.");
        }
        if (!locked) {
            jdbc.update("""
                    UPDATE toeic_question_bank
                    SET correct_answer = ?, content_hash = NULL, edited_by_admin = TRUE,
                        status_set_by_admin = TRUE,
                        status_reason = CONCAT_WS(' | ', NULLIF(status_reason, ''),
                            'Conflict answer confirmed: ' || ?),
                        updated_at = now()
                    WHERE id = ?
                    """, normalized, blankToNull(note), canonical);
        }
    }

    private String clusterVersion(List<ConflictQuestion> questions) {
        String snapshot = questions.stream()
                .sorted(Comparator.comparingLong(question -> question.id()))
                .map(question -> question.id() + ":" + question.contentHash() + ":"
                        + question.status() + ":" + question.approvalStatus() + ":"
                        + question.questionText() + ":" + question.optionsJson() + ":"
                        + question.correctAnswer())
                .collect(java.util.stream.Collectors.joining("|"));
        return UUID.nameUUIDFromBytes(snapshot.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private record ConflictClusterGraph(long id, List<ConflictEdge> edges, Set<Long> questionIds) {}

    private record ConflictEdge(
            long id,
            long questionIdA,
            long questionIdB,
            String stem,
            String part,
            String detectedAt,
            String questionAPreview,
            String questionBPreview,
            String answerA,
            String answerB,
            boolean lockedA,
            boolean lockedB) {
        private ConflictItem toItem() {
            return new ConflictItem(id, questionIdA, questionIdB, stem, part, "OPEN", detectedAt,
                    lockedA, lockedB, questionAPreview, questionBPreview);
        }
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
        jdbc.update("""
                UPDATE toeic_question_bank q
                SET conflict_status = CASE
                        WHEN EXISTS (
                            SELECT 1 FROM question_bank_conflicts c
                            WHERE c.status = 'OPEN'
                              AND (c.question_id_a = q.id OR c.question_id_b = q.id)
                        ) THEN 'CONFLICT'
                        ELSE 'NONE'
                    END,
                    updated_at = now()
                WHERE q.id = ? AND COALESCE(q.conflict_status, 'NONE') <> 'DUPLICATE'
                """, questionId);
    }

    private void mergeInto(long canonical, long duplicate, String resolutionNote) {
        Boolean conflictingTestLink = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM mock_test_question_links loser
                    JOIN mock_test_question_links winner
                      ON winner.test_id = loser.test_id AND winner.question_id = ?
                    WHERE loser.question_id = ?)
                """, Boolean.class, canonical, duplicate);
        if (Boolean.TRUE.equals(conflictingTestLink)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể gộp an toàn: cả hai câu cùng nằm trong một đề thi.");
        }
        Boolean conflictingGrammarLink = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM grammar_topic_questions loser
                    JOIN grammar_topic_questions winner ON winner.topic_id = loser.topic_id
                    WHERE loser.question_id = ? AND winner.question_id = ?)
                """, Boolean.class, duplicate, canonical);
        if (Boolean.TRUE.equals(conflictingGrammarLink)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể gộp tự động: cả hai câu cùng nằm trong một chủ đề ngữ pháp.");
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
                    status_set_by_admin = TRUE,
                    status_reason = ?,
                    conflict_status = 'DUPLICATE', merged_into_id = ?, updated_at = now()
                WHERE id = ?
                """, "Merged into #" + canonical
                        + (blankToNull(resolutionNote) == null ? "" : ": " + resolutionNote.trim()),
                canonical, duplicate);
        jdbc.update("UPDATE toeic_question_bank SET conflict_status = 'NONE', updated_at = now() WHERE id = ?",
                canonical);
    }

    private ConflictQuestion getQuestion(long id) {
        List<ConflictQuestion> questions = getQuestions(List.of(id));
        if (questions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy câu hỏi #" + id);
        }
        return questions.getFirst();
    }

    private List<ConflictQuestion> getQuestions(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.id, q.external_code, q.part, q.question_text, q.options::text AS options_json,
                       q.correct_answer, q.explanation, q.origin, q.status, q.content_hash, q.approval_status,
                       q.merged_into_id,
                       (SELECT count(DISTINCT l.test_id)
                        FROM mock_test_question_links l WHERE l.question_id = q.id) AS used_in_tests_count,
                       (SELECT count(*)
                        FROM (
                            SELECT a.attempt_id AS attempt_id
                            FROM user_mock_test_answers a WHERE a.question_id = q.id
                            UNION
                            SELECT attempts.id AS attempt_id
                            FROM user_mock_test_attempts attempts
                            JOIN mock_test_question_links l ON l.test_id = attempts.test_id
                            WHERE l.question_id = q.id
                        ) attempt_refs) AS attempt_count,
                       EXISTS (
                           SELECT 1 FROM mock_test_question_links l
                           JOIN mock_test_items m ON m.id = l.test_id
                           WHERE l.question_id = q.id AND m.status = 'PUBLISHED'
                           UNION ALL SELECT 1 FROM user_mock_test_answers a WHERE a.question_id = q.id
                           UNION ALL SELECT 1 FROM mock_test_question_links l
                           JOIN user_mock_test_attempts a ON a.test_id = l.test_id WHERE l.question_id = q.id
                       ) AS locked
                FROM toeic_question_bank q WHERE q.id IN (
                """ + placeholders + ") ORDER BY q.id", ids.toArray());
        Map<Long, List<QuestionSource>> sourcesByQuestion = new HashMap<>();
        jdbc.query("""
                SELECT question_id, source_type, source_id, source_question_key, source_status
                FROM question_bank_sources WHERE question_id IN (
                """ + placeholders + ") AND deleted_at IS NULL "
                        + "ORDER BY question_id, source_type, source_id, source_question_key",
                (RowCallbackHandler) rs -> {
                    sourcesByQuestion.computeIfAbsent(rs.getLong("question_id"), ignored -> new ArrayList<>())
                            .add(new QuestionSource(rs.getString("source_type"), rs.getString("source_id"),
                                    rs.getString("source_question_key"), rs.getString("source_status")));
                },
                ids.toArray());
        Map<Long, List<VocabularyLink>> vocabularyByQuestion = new HashMap<>();
        jdbc.query("""
                SELECT qv.question_id, qv.vocabulary_id, v.word, qv.link_type, qv.confirmed_by_admin
                FROM question_bank_vocabulary qv
                JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                WHERE qv.question_id IN (
                """ + placeholders + ") AND qv.deleted_at IS NULL ORDER BY qv.question_id, v.word",
                (RowCallbackHandler) rs -> {
                    vocabularyByQuestion.computeIfAbsent(rs.getLong("question_id"), ignored -> new ArrayList<>())
                            .add(new VocabularyLink(rs.getString("vocabulary_id"), rs.getString("word"),
                                    rs.getString("link_type"), rs.getBoolean("confirmed_by_admin")));
                },
                ids.toArray());
        return rows.stream().map(row -> {
            long questionId = ((Number) row.get("id")).longValue();
            Object mergedInto = row.get("merged_into_id");
            return new ConflictQuestion(questionId, str(row.get("external_code")), str(row.get("part")),
                    str(row.get("question_text")), str(row.get("options_json")), str(row.get("correct_answer")),
                    str(row.get("explanation")), str(row.get("origin")), str(row.get("status")),
                    str(row.get("content_hash")), str(row.get("approval_status")),
                    mergedInto == null ? null : ((Number) mergedInto).longValue(),
                    Boolean.TRUE.equals(row.get("locked")),
                    ((Number) row.get("used_in_tests_count")).intValue(),
                    ((Number) row.get("attempt_count")).intValue(),
                    sourcesByQuestion.getOrDefault(questionId, List.of()),
                    vocabularyByQuestion.getOrDefault(questionId, List.of()));
        }).toList();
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
