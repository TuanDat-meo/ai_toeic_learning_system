package com.toeic.ai.toeic_api.mocktest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionRequestedEvent;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
public class MockTestComposeService {

    public static final int MAX_BULK_ITEMS = 500;

    public static final Map<String, Integer> STANDARD_TOEIC_STRUCTURE = Map.of(
            "PART_1", 6,
            "PART_2", 25,
            "PART_3", 39,
            "PART_4", 30,
            "PART_5", 30,
            "PART_6", 16,
            "PART_7", 54
    );

    private static final List<String> PART_ORDER = List.of(
            "PART_1", "PART_2", "PART_3", "PART_4", "PART_5", "PART_6", "PART_7"
    );

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AuditLogService auditLogService;
    private final ApplicationEventPublisher eventPublisher;
    private final VocabularyExtractionService vocabularyExtractionService;

    @Autowired
    public MockTestComposeService(
            JdbcTemplate jdbc,
            @Autowired(required = false) AuditLogService auditLogService,
            @Autowired(required = false) ApplicationEventPublisher eventPublisher,
            @Autowired(required = false) VocabularyExtractionService vocabularyExtractionService) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
        this.eventPublisher = eventPublisher;
        this.vocabularyExtractionService = vocabularyExtractionService;
    }

    public record CandidateQuestionDto(
            String id,
            String code,
            String part,
            String questionText,
            String passage,
            String audioUrl,
            String imageUrl,
            List<Map<String, Object>> options,
            String correctAnswer,
            String transcript,
            String difficulty,
            String skill,
            String origin,
            String sourceStatus,
            int version,
            String stimulusId,
            Integer groupOrder,
            boolean locked,
            int usedInTestsCount,
            int linkedVocabularyCount
    ) {}

    public record CandidateGroupDto(
            String stimulusId,
            String part,
            String passage,
            String audioUrl,
            String imageUrl,
            int questionCount,
            boolean anyOrphaned,
            boolean anyLocked,
            int usedInTestsCount,
            List<CandidateQuestionDto> questions
    ) {}

    public record CandidatesResponse(
            boolean groupByStimulus,
            List<CandidateQuestionDto> items,
            List<CandidateGroupDto> groups,
            int page,
            int size,
            long totalItems,
            int totalPages
    ) {}

    public record ComposeQuestionEntry(
            Long questionId,
            Long stimulusId
    ) {}

    public record ComposeDraftRequest(
            String title,
            String volId,
            String difficulty,
            String description,
            Integer durationMinutes,
            Integer expectedVersion,
            Map<String, Integer> targetStructure,
            List<ComposeQuestionEntry> items
    ) {}

    public record PublishComposeRequest(
            Integer expectedVersion,
            boolean confirmCustomStructure
    ) {}

    public record ValidationIssue(
            String code,
            String severity,
            String message,
            String part,
            Integer questionNum,
            String questionId,
            String stimulusId
    ) {}

    public record ValidationReport(
            boolean canPublish,
            boolean customStructure,
            int totalQuestions,
            int expectedTotalQuestions,
            Map<String, Integer> countsByPart,
            Map<String, Integer> targetByPart,
            List<ValidationIssue> blockingErrors,
            List<ValidationIssue> warnings
    ) {}

    public record ComposedQuestionDto(
            int questionNum,
            String questionId,
            String code,
            String part,
            String questionText,
            String passage,
            String audioUrl,
            String imageUrl,
            List<Map<String, Object>> options,
            String correctAnswer,
            String difficulty,
            String skill,
            String origin,
            String approvalStatus,
            String sourceStatus,
            int version,
            boolean current,
            String stimulusId,
            Integer groupOrder,
            boolean locked,
            boolean hasNewerVersion,
            String latestQuestionId,
            Integer latestVersion
    ) {}

    public record ComposedTestMetadata(
            int id,
            String volId,
            String title,
            String difficulty,
            String description,
            int durationMinutes,
            String status,
            int version,
            String creationSource,
            boolean customStructure,
            boolean lockedForEditing,
            int attemptCount,
            Map<String, Integer> targetStructure
    ) {}

    public record ComposedTestDetailDto(
            ComposedTestMetadata test,
            List<ComposedQuestionDto> items,
            ValidationReport validation
    ) {}

    public record AutoSuggestRequest(
            Map<String, Integer> targetStructure,
            List<Long> existingQuestionIds,
            String difficulty,
            boolean preferUnused,
            Long seed
    ) {}

    public record AutoSuggestPartSummary(
            String part,
            int needed,
            int suggested,
            boolean exactMatch,
            String note
    ) {}

    public record AutoSuggestResponse(
            boolean previewOnly,
            List<CandidateQuestionDto> suggestedQuestions,
            List<AutoSuggestPartSummary> partSummaries
    ) {}

    public CandidatesResponse searchCandidates(
            String part,
            String difficulty,
            String skill,
            String origin,
            String linkedVocabularyId,
            String usage,
            String keyword,
            boolean groupByStimulus,
            int page,
            int size) {
        return searchCandidates(
                part, difficulty, skill, origin, linkedVocabularyId, usage, keyword,
                null, null, groupByStimulus, page, size);
    }

    public CandidatesResponse searchCandidates(
            String part,
            String difficulty,
            String skill,
            String origin,
            String linkedVocabularyId,
            String usage,
            String keyword,
            String sourceId,
            UUID importBatchId,
            boolean groupByStimulus,
            int page,
            int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));

        if (groupByStimulus) {
            StringBuilder where = new StringBuilder("""
                     WHERE EXISTS (
                        SELECT 1 FROM toeic_question_bank q
                        WHERE q.stimulus_id = s.id
                          AND q.approval_status = 'APPROVED'
                          AND q.is_current = TRUE
                          AND q.deleted_at IS NULL
                          AND q.status <> 'ARCHIVED'
                    """);
            List<Object> params = new ArrayList<>();
            appendCandidateSubFilters("q", where, params, part, difficulty, skill, origin, linkedVocabularyId, usage, keyword, sourceId, importBatchId);
            where.append(")");

            Integer totalObj = jdbc.queryForObject(
                    "SELECT count(*) FROM question_bank_stimuli s " + where, Integer.class, params.toArray());
            long total = totalObj != null ? totalObj : 0L;

            List<Object> qParams = new ArrayList<>(params);
            qParams.add(safeSize);
            qParams.add(safePage * safeSize);
            List<Map<String, Object>> stimRows = jdbc.queryForList("""
                    SELECT s.id, s.part, s.passage, s.audio_url, s.image_url
                    FROM question_bank_stimuli s
                    """ + where + " ORDER BY s.id DESC LIMIT ? OFFSET ?", qParams.toArray());

            List<CandidateGroupDto> groups = new ArrayList<>();
            for (Map<String, Object> sr : stimRows) {
                long stimId = ((Number) sr.get("id")).longValue();
                List<CandidateQuestionDto> children = jdbc.query("""
                        SELECT q.id, q.external_code, q.part, q.question_text, q.passage,
                               q.audio_url, q.image_url, q.options::text AS options_json,
                               q.correct_answer, q.transcript, q.difficulty, q.skill,
                               q.origin, q.source_status, q.version, q.stimulus_id, q.group_order,
                               """ + lockedExpr("q") + """
                                AS is_locked,
                               (SELECT count(*) FROM mock_test_question_links l WHERE l.question_id = q.id) AS used_count,
                               (SELECT count(*) FROM question_bank_vocabulary qv
                                JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                                WHERE qv.question_id = q.id AND qv.deleted_at IS NULL AND v.deleted_at IS NULL) AS vocab_count
                        FROM toeic_question_bank q
                        WHERE q.stimulus_id = ?
                          AND q.approval_status = 'APPROVED'
                          AND q.is_current = TRUE
                          AND q.deleted_at IS NULL
                          AND q.status <> 'ARCHIVED'
                        ORDER BY q.group_order ASC NULLS LAST, q.id ASC
                        """, this::mapCandidateQuestion, stimId);
                if (children.isEmpty()) continue;
                boolean anyOrphaned = children.stream().anyMatch(c -> "ORPHANED".equals(c.sourceStatus()));
                boolean anyLocked = children.stream()
                        .anyMatch(question -> Objects.requireNonNull(question).locked());
                int maxUsed = children.stream()
                        .mapToInt(question -> Objects.requireNonNull(question).usedInTestsCount()).max().orElse(0);
                groups.add(new CandidateGroupDto(
                        Long.toString(stimId),
                        asStr(sr.get("part")),
                        asStr(sr.get("passage")),
                        asStr(sr.get("audio_url")),
                        asStr(sr.get("image_url")),
                        children.size(),
                        anyOrphaned,
                        anyLocked,
                        maxUsed,
                        children));
            }
            int totalPages = (int) Math.max(1, Math.ceil((double) total / safeSize));
            return new CandidatesResponse(true, List.of(), groups, safePage, safeSize, total, totalPages);
        }

        StringBuilder where = new StringBuilder("""
                 WHERE q.approval_status = 'APPROVED'
                   AND q.is_current = TRUE
                   AND q.deleted_at IS NULL
                   AND q.status <> 'ARCHIVED'
                """);
        List<Object> params = new ArrayList<>();
        appendCandidateSubFilters("q", where, params, part, difficulty, skill, origin, linkedVocabularyId, usage, keyword, sourceId, importBatchId);

        Integer totalObj = jdbc.queryForObject(
                "SELECT count(*) FROM toeic_question_bank q " + where, Integer.class, params.toArray());
        long total = totalObj != null ? totalObj : 0L;

        List<Object> qParams = new ArrayList<>(params);
        qParams.add(safeSize);
        qParams.add(safePage * safeSize);

        List<CandidateQuestionDto> items = jdbc.query("""
                SELECT q.id, q.external_code, q.part, q.question_text, q.passage,
                       q.audio_url, q.image_url, q.options::text AS options_json,
                       q.correct_answer, q.transcript, q.difficulty, q.skill,
                       q.origin, q.source_status, q.version, q.stimulus_id, q.group_order,
                       """ + lockedExpr("q") + """
                        AS is_locked,
                       (SELECT count(*) FROM mock_test_question_links l WHERE l.question_id = q.id) AS used_count,
                       (SELECT count(*) FROM question_bank_vocabulary qv
                        JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                        WHERE qv.question_id = q.id AND qv.deleted_at IS NULL AND v.deleted_at IS NULL) AS vocab_count
                FROM toeic_question_bank q
                """ + where + " ORDER BY q.id DESC LIMIT ? OFFSET ?", this::mapCandidateQuestion, qParams.toArray());

        int totalPages = (int) Math.max(1, Math.ceil((double) total / safeSize));
        return new CandidatesResponse(false, items, List.of(), safePage, safeSize, total, totalPages);
    }

    public ComposedTestDetailDto getComposedTest(int testId) {
        ComposedTestMetadata meta = loadTestMetadata(testId);
        List<ComposedQuestionDto> items = loadComposedQuestions(testId);
        ValidationReport report = buildValidationReport(meta, items);
        return new ComposedTestDetailDto(meta, items, report);
    }

    @Transactional
    public ComposedTestDetailDto createDraft(ComposeDraftRequest req, UUID adminId) {
        if (req == null || req.title() == null || req.title().isBlank() || req.volId() == null || req.volId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên đề và bộ đề (volId) là bắt buộc.");
        }
        String cleanTitle = req.title().trim();
        ensureUniqueTitle(cleanTitle, null);

        Map<String, Integer> structure = normalizeTargetStructure(req.targetStructure());
        List<Long> expandedIds = expandAndValidateRequestedEntries(req.items());
        int duration = req.durationMinutes() != null && req.durationMinutes() > 0 ? req.durationMinutes() : 120;
        String difficulty = normalizeDbDifficulty(req.difficulty());
        String description = req.description() != null ? req.description().trim()
                : "Đề thi thử soạn từ Ngân hàng câu hỏi (" + expandedIds.size() + " câu).";

        Integer testId = jdbc.queryForObject("""
                INSERT INTO mock_test_items
                    (vol_id, title, difficulty, description, duration_minutes, status, key_vocab,
                     version, creation_source, target_structure)
                VALUES (?, ?, ?, ?, ?, 'DRAFT', '[]'::jsonb, 1, 'QUESTION_BANK', ?::jsonb)
                RETURNING id
                """, Integer.class, req.volId().trim(), cleanTitle, difficulty, description,
                duration, toJson(structure));
        if (testId == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Không thể tạo đề thi nháp.");
        }

        replaceTestLinksAtomic(testId, expandedIds);
        recordAudit(adminId, "MOCK_TEST_COMPOSE_CREATE_DRAFT", String.valueOf(testId),
                "Created composed draft test #" + testId + " with " + expandedIds.size() + " questions");
        publishVocabExtractionForComposedTest(testId, cleanTitle);

        return getComposedTest(testId);
    }

    @Transactional
    public ComposedTestDetailDto updateDraft(int testId, ComposeDraftRequest req, UUID adminId) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu cập nhật không hợp lệ.");
        }
        ComposedTestMetadata meta = loadTestMetadata(testId);
        if (meta.lockedForEditing()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đề thi đã xuất bản hoặc đã có bài làm học viên, không thể sửa danh sách câu. Vui lòng nhân bản thành bản nháp mới.");
        }
        checkOptimisticVersion(meta.version(), req.expectedVersion());

        String cleanTitle = req.title() != null && !req.title().isBlank() ? req.title().trim() : meta.title();
        if (!cleanTitle.equalsIgnoreCase(meta.title())) {
            ensureUniqueTitle(cleanTitle, testId);
        }
        String volId = req.volId() != null && !req.volId().isBlank() ? req.volId().trim() : meta.volId();
        String difficulty = req.difficulty() != null && !req.difficulty().isBlank()
                ? normalizeDbDifficulty(req.difficulty()) : meta.difficulty();
        String description = req.description() != null ? req.description().trim() : meta.description();
        int duration = req.durationMinutes() != null && req.durationMinutes() > 0
                ? req.durationMinutes() : meta.durationMinutes();
        Map<String, Integer> structure = req.targetStructure() != null
                ? normalizeTargetStructure(req.targetStructure()) : meta.targetStructure();

        List<Long> expandedIds = expandAndValidateRequestedEntries(req.items());

        int updated = jdbc.update("""
                UPDATE mock_test_items
                SET vol_id = ?, title = ?, difficulty = ?, description = ?, duration_minutes = ?,
                    target_structure = ?::jsonb, version = version + 1, updated_at = now()
                WHERE id = ? AND version = ?
                """, volId, cleanTitle, difficulty, description, duration, toJson(structure), testId, meta.version());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đề thi vừa được quản trị viên khác chỉnh sửa. Vui lòng tải lại trước khi lưu.");
        }

        replaceTestLinksAtomic(testId, expandedIds);
        recordAudit(adminId, "MOCK_TEST_COMPOSE_UPDATE_DRAFT", String.valueOf(testId),
                "Updated composed draft #" + testId + " (" + expandedIds.size() + " questions)");
        publishVocabExtractionForComposedTest(testId, cleanTitle);

        return getComposedTest(testId);
    }

    public ValidationReport validateComposedTest(int testId) {
        ComposedTestMetadata meta = loadTestMetadata(testId);
        List<ComposedQuestionDto> items = loadComposedQuestions(testId);
        return buildValidationReport(meta, items);
    }

    @Transactional
    public ComposedTestDetailDto publishComposedTest(int testId, PublishComposeRequest req, UUID adminId) {
        ComposedTestMetadata meta = loadTestMetadata(testId);
        checkOptimisticVersion(meta.version(), req != null ? req.expectedVersion() : null);

        List<ComposedQuestionDto> items = loadComposedQuestions(testId);
        ValidationReport report = buildValidationReport(meta, items);
        if (!report.canPublish()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Không thể xuất bản vì còn " + report.blockingErrors().size() + " lỗi chặn: "
                            + report.blockingErrors().getFirst().message());
        }
        if (report.customStructure() && (req == null || !req.confirmCustomStructure())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Đề có cấu trúc tùy biến (khác chuẩn 200 câu). Vui lòng xác nhận cảnh báo thang điểm trước khi xuất bản.");
        }

        int updated = jdbc.update("""
                UPDATE mock_test_items
                SET status = 'PUBLISHED', version = version + 1, updated_at = now()
                WHERE id = ? AND version = ?
                """, testId, meta.version());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đề thi vừa bị thay đổi bởi quản trị viên khác. Vui lòng tải lại.");
        }

        recordAuditRequired(adminId, "MOCK_TEST_COMPOSE_PUBLISH", String.valueOf(testId),
                "Published composed test #" + testId + " (" + items.size() + " questions)");
        publishVocabExtractionForComposedTest(testId, meta.title());

        return getComposedTest(testId);
    }

    @Transactional
    public ComposedTestDetailDto unpublishComposedTest(int testId, Integer expectedVersion, UUID adminId) {
        ComposedTestMetadata meta = loadTestMetadata(testId);
        if (expectedVersion != null) {
            checkOptimisticVersion(meta.version(), expectedVersion);
        }
        int updated = jdbc.update("""
                UPDATE mock_test_items
                SET status = 'DRAFT', version = version + 1, updated_at = now()
                WHERE id = ? AND version = ?
                """, testId, meta.version());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đề thi vừa bị thay đổi bởi quản trị viên khác. Vui lòng tải lại.");
        }
        recordAuditRequired(adminId, "MOCK_TEST_COMPOSE_UNPUBLISH", String.valueOf(testId),
                "Unpublished composed test #" + testId + " back to DRAFT");
        return getComposedTest(testId);
    }

    @Transactional
    public ComposedTestDetailDto cloneTestToDraft(int testId, UUID adminId) {
        ComposedTestMetadata src = loadTestMetadata(testId);
        String newTitle = generateUniqueCloneTitle(src.title());

        Integer newTestId = jdbc.queryForObject("""
                INSERT INTO mock_test_items
                    (vol_id, title, difficulty, description, duration_minutes, status, key_vocab,
                     version, creation_source, target_structure)
                SELECT vol_id, ?, difficulty, description, duration_minutes, 'DRAFT', COALESCE(key_vocab, '[]'::jsonb),
                       1, creation_source, target_structure
                FROM mock_test_items
                WHERE id = ?
                RETURNING id
                """, Integer.class, newTitle, testId);
        if (newTestId == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Không thể nhân bản đề thi.");
        }

        jdbc.update("""
                INSERT INTO mock_test_question_links (test_id, question_id, question_num)
                SELECT ?, question_id, question_num
                FROM mock_test_question_links
                WHERE test_id = ?
                ORDER BY question_num ASC
                """, newTestId, testId);

        recordAuditRequired(adminId, "MOCK_TEST_COMPOSE_CLONE", String.valueOf(newTestId),
                "Cloned test #" + testId + " into draft #" + newTestId);
        return getComposedTest(newTestId);
    }

    @Transactional
    public ComposedTestDetailDto upgradeQuestionToLatestVersion(
            int testId, long oldQuestionId, Integer expectedVersion, UUID adminId) {
        ComposedTestMetadata meta = loadTestMetadata(testId);
        if (meta.lockedForEditing()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Chỉ đề nháp chưa có bài làm mới được phép cập nhật lên phiên bản mới.");
        }
        checkOptimisticVersion(meta.version(), expectedVersion);

        Integer existsInTest = jdbc.queryForObject(
                "SELECT count(*) FROM mock_test_question_links WHERE test_id = ? AND question_id = ?",
                Integer.class, testId, oldQuestionId);
        if (existsInTest == null || existsInTest == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Câu hỏi không nằm trong đề thi này.");
        }

        Long latestId = findLatestApprovedVersionId(oldQuestionId);
        if (latestId == null || latestId == oldQuestionId) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Câu hỏi đã ở phiên bản mới nhất được duyệt.");
        }

        Integer dupInTest = jdbc.queryForObject(
                "SELECT count(*) FROM mock_test_question_links WHERE test_id = ? AND question_id = ?",
                Integer.class, testId, latestId);
        if (dupInTest != null && dupInTest > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Phiên bản mới #" + latestId + " đã tồn tại trong đề thi này.");
        }

        int updated = jdbc.update("""
                UPDATE mock_test_items
                SET version = version + 1, updated_at = now()
                WHERE id = ? AND version = ?
                """, testId, meta.version());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đề thi vừa bị thay đổi bởi quản trị viên khác. Vui lòng tải lại trước khi cập nhật phiên bản câu.");
        }
        int relinked = jdbc.update("""
                UPDATE mock_test_question_links
                SET question_id = ?
                WHERE test_id = ? AND question_id = ?
                """, latestId, testId, oldQuestionId);
        if (relinked == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Câu hỏi vừa bị thay đổi khỏi đề. Vui lòng tải lại trước khi cập nhật.");
        }

        recordAudit(adminId, "MOCK_TEST_COMPOSE_UPGRADE_VERSION", testId + ":" + oldQuestionId,
                "Upgraded question #" + oldQuestionId + " -> #" + latestId + " in test #" + testId);
        return getComposedTest(testId);
    }

    public AutoSuggestResponse autoSuggest(AutoSuggestRequest req) {
        Map<String, Integer> target = normalizeTargetStructure(req != null ? req.targetStructure() : null);
        Set<Long> excludedQIds = new HashSet<>();
        if (req != null && req.existingQuestionIds() != null) {
            excludedQIds.addAll(req.existingQuestionIds());
        }
        // Count existing questions by part
        Map<String, Integer> existingByPart = new LinkedHashMap<>();
        for (String p : PART_ORDER) existingByPart.put(p, 0);
        if (!excludedQIds.isEmpty()) {
            String placeholders = String.join(",", Collections.nCopies(excludedQIds.size(), "?"));
            jdbc.query("SELECT part, count(*) AS c FROM toeic_question_bank WHERE id IN (" + placeholders + ") GROUP BY part",
                    rs -> {
                        String p = rs.getString("part");
                        existingByPart.put(p, existingByPart.getOrDefault(p, 0) + rs.getInt("c"));
                    }, excludedQIds.toArray());
        }

        long seed = req != null && req.seed() != null ? req.seed() : 42L;
        boolean preferUnused = req == null || req.preferUnused();
        String diff = req != null && req.difficulty() != null && !req.difficulty().isBlank() ? req.difficulty().trim() : null;

        List<CandidateQuestionDto> suggested = new ArrayList<>();
        List<AutoSuggestPartSummary> summaries = new ArrayList<>();

        for (String part : PART_ORDER) {
            int needed = Math.max(0, target.getOrDefault(part, 0) - existingByPart.getOrDefault(part, 0));
            if (needed == 0) {
                summaries.add(new AutoSuggestPartSummary(part, 0, 0, true, "Đã đủ số câu."));
                continue;
            }
            if (isStimulusPart(part)) {
                List<CandidateGroupDto> pool = loadEligibleStimulusGroupsForSuggest(part, excludedQIds, diff, preferUnused, seed);
                List<CandidateGroupDto> chosen = selectGroupsSubsetDp(pool, needed);
                int count = 0;
                for (CandidateGroupDto g : chosen) {
                    suggested.addAll(g.questions());
                    count += g.questionCount();
                }
                boolean exact = count == needed;
                String note = exact
                        ? "Đã chọn " + chosen.size() + " nhóm vừa khít " + needed + " câu."
                        : "Không tìm được tổ hợp nhóm cộng đúng " + needed + " câu; đề xuất gần nhất " + count + " câu (" + chosen.size() + " nhóm).";
                summaries.add(new AutoSuggestPartSummary(part, needed, count, exact, note));
            } else {
                List<CandidateQuestionDto> pool = loadEligibleStandaloneForSuggest(part, excludedQIds, diff, preferUnused, seed, needed);
                suggested.addAll(pool);
                boolean exact = pool.size() == needed;
                String note = exact ? "Đã gợi ý đủ " + needed + " câu." : "Chỉ còn " + pool.size() + "/" + needed + " câu khả dụng.";
                summaries.add(new AutoSuggestPartSummary(part, needed, pool.size(), exact, note));
            }
        }

        return new AutoSuggestResponse(true, suggested, summaries);
    }

    // ---- Helpers ----

    private List<CandidateGroupDto> selectGroupsSubsetDp(List<CandidateGroupDto> pool, int target) {
        if (target <= 0 || pool.isEmpty()) return List.of();
        int maxN = Math.min(pool.size(), 150);
        // dp[s] = index of group used to reach sum s (-1 = unreachable, -2 = 0 start)
        int[] parentGroup = new int[target + 1];
        int[] prevSum = new int[target + 1];
        Arrays.fill(parentGroup, -1);
        Arrays.fill(prevSum, -1);
        parentGroup[0] = -2;

        int bestSum = 0;
        for (int idx = 0; idx < maxN; idx++) {
            int sz = pool.get(idx).questionCount();
            if (sz <= 0 || sz > target) continue;
            for (int s = target; s >= sz; s--) {
                if (parentGroup[s - sz] != -1 && parentGroup[s] == -1) {
                    parentGroup[s] = idx;
                    prevSum[s] = s - sz;
                    if (s > bestSum) bestSum = s;
                }
            }
            if (bestSum == target) break;
        }

        List<CandidateGroupDto> result = new ArrayList<>();
        int cur = bestSum;
        while (cur > 0 && parentGroup[cur] >= 0) {
            result.add(pool.get(parentGroup[cur]));
            cur = prevSum[cur];
        }
        Collections.reverse(result);
        return result;
    }

    private List<CandidateGroupDto> loadEligibleStimulusGroupsForSuggest(
            String part, Set<Long> excludedQIds, String difficulty, boolean preferUnused, long seed) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.stimulus_id, count(*) AS cnt,
                       MAX((SELECT count(*) FROM mock_test_question_links l WHERE l.question_id = q.id)) AS used_cnt,
                       BOOL_OR(q.difficulty = ?) AS diff_match
                FROM toeic_question_bank q
                WHERE q.part = ?
                  AND q.stimulus_id IS NOT NULL
                  AND q.approval_status = 'APPROVED'
                  AND q.is_current = TRUE
                  AND q.deleted_at IS NULL
                  AND q.status <> 'ARCHIVED'
                GROUP BY q.stimulus_id
                """, difficulty != null ? difficulty : "", part);

        List<Long> stimIds = new ArrayList<>();
        rows.sort((a, b) -> {
            if (preferUnused) {
                int uA = ((Number) a.get("used_cnt")).intValue() == 0 ? 0 : 1;
                int uB = ((Number) b.get("used_cnt")).intValue() == 0 ? 0 : 1;
                if (uA != uB) return Integer.compare(uA, uB);
            }
            boolean dA = Boolean.TRUE.equals(a.get("diff_match"));
            boolean dB = Boolean.TRUE.equals(b.get("diff_match"));
            if (dA != dB) return Boolean.compare(dB, dA);
            return Long.compare(
                    Objects.hash(seed, a.get("stimulus_id")),
                    Objects.hash(seed, b.get("stimulus_id")));
        });

        for (Map<String, Object> r : rows) {
            stimIds.add(((Number) r.get("stimulus_id")).longValue());
        }

        List<CandidateGroupDto> out = new ArrayList<>();
        for (Long stimId : stimIds) {
            List<CandidateQuestionDto> qs = jdbc.query("""
                    SELECT q.id, q.external_code, q.part, q.question_text, q.passage,
                           q.audio_url, q.image_url, q.options::text AS options_json,
                           q.correct_answer, q.transcript, q.difficulty, q.skill,
                           q.origin, q.source_status, q.version, q.stimulus_id, q.group_order,
                           """ + lockedExpr("q") + """
                            AS is_locked,
                           (SELECT count(*) FROM mock_test_question_links l WHERE l.question_id = q.id) AS used_count,
                           0 AS vocab_count
                    FROM toeic_question_bank q
                    WHERE q.stimulus_id = ?
                      AND q.approval_status = 'APPROVED'
                      AND q.is_current = TRUE
                      AND q.deleted_at IS NULL
                      AND q.status <> 'ARCHIVED'
                    ORDER BY q.group_order ASC NULLS LAST, q.id ASC
                    """, this::mapCandidateQuestion, stimId);
            if (qs.isEmpty()) continue;
            boolean anyExcluded = qs.stream().anyMatch(c -> excludedQIds.contains(Long.parseLong(c.id())));
            if (anyExcluded) continue;
            out.add(new CandidateGroupDto(
                    Long.toString(stimId), part, qs.getFirst().passage(), qs.getFirst().audioUrl(),
                    qs.getFirst().imageUrl(), qs.size(), false, false, 0, qs));
        }
        return out;
    }

    private List<CandidateQuestionDto> loadEligibleStandaloneForSuggest(
            String part, Set<Long> excludedQIds, String difficulty, boolean preferUnused, long seed, int needed) {
        List<CandidateQuestionDto> all = jdbc.query("""
                SELECT q.id, q.external_code, q.part, q.question_text, q.passage,
                       q.audio_url, q.image_url, q.options::text AS options_json,
                       q.correct_answer, q.transcript, q.difficulty, q.skill,
                       q.origin, q.source_status, q.version, q.stimulus_id, q.group_order,
                       """ + lockedExpr("q") + """
                        AS is_locked,
                       (SELECT count(*) FROM mock_test_question_links l WHERE l.question_id = q.id) AS used_count,
                       0 AS vocab_count
                FROM toeic_question_bank q
                WHERE q.part = ?
                  AND q.approval_status = 'APPROVED'
                  AND q.is_current = TRUE
                  AND q.deleted_at IS NULL
                  AND q.status <> 'ARCHIVED'
                """, this::mapCandidateQuestion, part);

        List<CandidateQuestionDto> filtered = new ArrayList<>();
        for (CandidateQuestionDto q : all) {
            if (!excludedQIds.contains(Long.parseLong(q.id()))) {
                filtered.add(q);
            }
        }
        filtered.sort((a, b) -> {
            if (preferUnused) {
                int uA = a.usedInTestsCount() == 0 ? 0 : 1;
                int uB = b.usedInTestsCount() == 0 ? 0 : 1;
                if (uA != uB) return Integer.compare(uA, uB);
            }
            if (difficulty != null) {
                int dA = difficulty.equalsIgnoreCase(a.difficulty()) ? 0 : 1;
                int dB = difficulty.equalsIgnoreCase(b.difficulty()) ? 0 : 1;
                if (dA != dB) return Integer.compare(dA, dB);
            }
            return Integer.compare(Objects.hash(seed, a.id()), Objects.hash(seed, b.id()));
        });
        return filtered.size() > needed ? filtered.subList(0, needed) : filtered;
    }

    private List<Long> expandAndValidateRequestedEntries(List<ComposeQuestionEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        if (entries.size() > MAX_BULK_ITEMS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Tối đa " + MAX_BULK_ITEMS + " mục mỗi lần lưu.");
        }
        LinkedHashSet<Long> orderedUniqueIds = new LinkedHashSet<>();
        for (ComposeQuestionEntry entry : entries) {
            if (entry == null) continue;
            if (entry.stimulusId() != null && entry.stimulusId() > 0) {
                List<Long> groupIds = jdbc.queryForList("""
                        SELECT id FROM toeic_question_bank
                        WHERE stimulus_id = ?
                          AND approval_status = 'APPROVED'
                          AND is_current = TRUE
                          AND deleted_at IS NULL
                          AND status <> 'ARCHIVED'
                        ORDER BY group_order ASC NULLS LAST, id ASC
                        """, Long.class, entry.stimulusId());
                if (groupIds.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Nhóm stimulus #" + entry.stimulusId() + " không có câu hỏi APPROVED hợp lệ.");
                }
                for (Long gid : groupIds) {
                    if (!orderedUniqueIds.add(gid)) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                "Câu hỏi #" + gid + " xuất hiện trùng lặp trong cùng đề.");
                    }
                }
            } else if (entry.questionId() != null && entry.questionId() > 0) {
                List<Map<String, Object>> rows = jdbc.queryForList("""
                        SELECT id, approval_status, is_current, deleted_at, status, stimulus_id
                        FROM toeic_question_bank WHERE id = ?
                        """, entry.questionId());
                if (rows.isEmpty() || rows.getFirst().get("deleted_at") != null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Câu hỏi #" + entry.questionId() + " không tồn tại hoặc đã bị xóa mềm.");
                }
                Map<String, Object> r = rows.getFirst();
                if (!"APPROVED".equals(r.get("approval_status")) || !Boolean.TRUE.equals(r.get("is_current"))
                        || "ARCHIVED".equals(r.get("status"))) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Câu hỏi #" + entry.questionId() + " chưa được duyệt (APPROVED) hoặc không phải bản hiện hành.");
                }
                if (!orderedUniqueIds.add(entry.questionId())) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Câu hỏi #" + entry.questionId() + " không được xuất hiện hai lần trong cùng đề.");
                }
            }
        }
        if (orderedUniqueIds.size() > MAX_BULK_ITEMS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Tổng số câu sau khi mở rộng nhóm vượt quá giới hạn " + MAX_BULK_ITEMS + " câu.");
        }
        return new ArrayList<>(orderedUniqueIds);
    }

    private void replaceTestLinksAtomic(int testId, List<Long> questionIds) {
        jdbc.update("DELETE FROM mock_test_question_links WHERE test_id = ?", testId);
        int qNum = 1;
        for (Long qId : questionIds) {
            jdbc.update("""
                    INSERT INTO mock_test_question_links (test_id, question_id, question_num)
                    VALUES (?, ?, ?)
                    """, testId, qId, qNum++);
        }
    }

    private ValidationReport buildValidationReport(ComposedTestMetadata meta, List<ComposedQuestionDto> items) {
        List<ValidationIssue> blocking = new ArrayList<>();
        List<ValidationIssue> warnings = new ArrayList<>();

        Map<String, Integer> countsByPart = new LinkedHashMap<>();
        for (String p : PART_ORDER) countsByPart.put(p, 0);

        Map<String, Integer> target = meta.targetStructure();
        boolean customStructure = !target.equals(STANDARD_TOEIC_STRUCTURE);
        int expectedTotal = target.values().stream()
                .mapToInt(value -> Objects.requireNonNull(value).intValue()).sum();

        Set<String> seenIds = new HashSet<>();
        Map<String, List<Integer>> stimPositions = new LinkedHashMap<>();
        Map<String, Integer> stimExpectedSize = new LinkedHashMap<>();
        Map<String, Integer> hashCounts = new HashMap<>();

        // Preload content_hash for items
        Map<String, String> idToHash = new HashMap<>();
        if (!items.isEmpty()) {
            List<Long> ids = items.stream().map(i -> Long.parseLong(i.questionId())).toList();
            String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
            jdbc.query("SELECT id, content_hash FROM toeic_question_bank WHERE id IN (" + placeholders + ")",
                    rs -> {
                        idToHash.put(Long.toString(rs.getLong("id")), rs.getString("content_hash"));
                    }, ids.toArray());
        }

        for (int idx = 0; idx < items.size(); idx++) {
            ComposedQuestionDto item = items.get(idx);
            String part = item.part();
            countsByPart.put(part, countsByPart.getOrDefault(part, 0) + 1);

            if (!seenIds.add(item.questionId())) {
                blocking.add(new ValidationIssue("DUPLICATE_QUESTION", "BLOCKING",
                        "Câu #" + item.questionId() + " bị lặp trong đề.", part, item.questionNum(), item.questionId(), item.stimulusId()));
            }
            if (!"APPROVED".equals(item.approvalStatus())) {
                blocking.add(new ValidationIssue("NOT_APPROVED", "BLOCKING",
                        "Câu #" + item.questionId() + " chưa ở trạng thái APPROVED.", part, item.questionNum(), item.questionId(), item.stimulusId()));
            }
            if (item.options() == null || item.options().size() < 2 || item.correctAnswer() == null || item.correctAnswer().isBlank()) {
                blocking.add(new ValidationIssue("MISSING_OPTIONS_OR_ANSWER", "BLOCKING",
                        "Câu #" + item.questionId() + " thiếu lựa chọn hoặc đáp án đúng.", part, item.questionNum(), item.questionId(), item.stimulusId()));
            }
            if (List.of("PART_1", "PART_2", "PART_3", "PART_4").contains(part)
                    && (item.audioUrl() == null || item.audioUrl().isBlank())) {
                blocking.add(new ValidationIssue("MISSING_AUDIO", "BLOCKING",
                        "Câu Listening #" + item.questionId() + " (" + part + ") thiếu audioUrl.", part, item.questionNum(), item.questionId(), item.stimulusId()));
            }
            if ("PART_1".equals(part) && (item.imageUrl() == null || item.imageUrl().isBlank())) {
                blocking.add(new ValidationIssue("MISSING_IMAGE", "BLOCKING",
                        "Câu Part 1 #" + item.questionId() + " thiếu imageUrl.", part, item.questionNum(), item.questionId(), item.stimulusId()));
            }

            if (item.stimulusId() != null) {
                stimPositions.computeIfAbsent(item.stimulusId(), k -> new ArrayList<>()).add(idx);
                stimExpectedSize.computeIfAbsent(item.stimulusId(), k -> {
                    Integer cnt = jdbc.queryForObject("""
                            SELECT count(*) FROM toeic_question_bank
                            WHERE stimulus_id = ? AND is_current = TRUE AND deleted_at IS NULL AND status <> 'ARCHIVED'
                            """, Integer.class, Long.parseLong(item.stimulusId()));
                    return cnt != null ? cnt : 0;
                });
            }

            if ("ORPHANED".equals(item.sourceStatus())) {
                warnings.add(new ValidationIssue("ORPHANED_SOURCE", "WARNING",
                        "Câu #" + item.questionId() + " có nguồn đã bị xóa (ORPHANED).", part, item.questionNum(), item.questionId(), item.stimulusId()));
            }
            if (item.hasNewerVersion()) {
                warnings.add(new ValidationIssue("NEWER_VERSION_AVAILABLE", "WARNING",
                        "Câu #" + item.questionId() + " đã có phiên bản mới #" + item.latestQuestionId() + ".", part, item.questionNum(), item.questionId(), item.stimulusId()));
            }
            String ch = idToHash.get(item.questionId());
            if (ch != null && !ch.isBlank()) {
                int c = hashCounts.merge(ch, 1, MockTestComposeService::sumCounts);
                if (c == 2) {
                    warnings.add(new ValidationIssue("DUPLICATE_CONTENT_HASH", "WARNING",
                            "Nội dung câu #" + item.questionId() + " trùng content_hash với một câu khác trong đề.", part, item.questionNum(), item.questionId(), item.stimulusId()));
                }
            }
        }

        // Check part counts against target structure
        for (String p : PART_ORDER) {
            int actual = countsByPart.getOrDefault(p, 0);
            int expected = target.getOrDefault(p, 0);
            if (actual != expected) {
                blocking.add(new ValidationIssue("PART_COUNT_MISMATCH", "BLOCKING",
                        p + ": hiện có " + actual + "/" + expected + " câu theo cấu trúc.", p, null, null, null));
            }
        }

        // Check stimulus completeness and contiguity
        for (Map.Entry<String, List<Integer>> entry : stimPositions.entrySet()) {
            String stimId = entry.getKey();
            List<Integer> pos = entry.getValue();
            int expected = stimExpectedSize.getOrDefault(stimId, 0);
            if (pos.size() != expected) {
                blocking.add(new ValidationIssue("INCOMPLETE_STIMULUS_GROUP", "BLOCKING",
                        "Nhóm stimulus #" + stimId + " chưa đủ câu (" + pos.size() + "/" + expected + ").",
                        items.get(pos.getFirst()).part(), items.get(pos.getFirst()).questionNum(), null, stimId));
            } else if (pos.size() > 1) {
                boolean contiguous = true;
                for (int k = 1; k < pos.size(); k++) {
                    if (pos.get(k) != pos.get(k - 1) + 1) {
                        contiguous = false;
                        break;
                    }
                }
                if (!contiguous) {
                    blocking.add(new ValidationIssue("SPLIT_STIMULUS_GROUP", "BLOCKING",
                            "Các câu thuộc nhóm stimulus #" + stimId + " phải đứng liền nhau trong đề.",
                            items.get(pos.getFirst()).part(), items.get(pos.getFirst()).questionNum(), null, stimId));
                }
            }
        }

        if (customStructure) {
            warnings.add(new ValidationIssue("CUSTOM_STRUCTURE_SCORING", "WARNING",
                    "Đề có cấu trúc tùy biến khác chuẩn 200 câu; thang điểm quy đổi hiện hành vẫn giả định 100 Listening + 100 Reading.",
                    null, null, null, null));
        }

        return new ValidationReport(
                blocking.isEmpty(),
                customStructure,
                items.size(),
                expectedTotal,
                countsByPart,
                target,
                blocking,
                warnings);
    }

    private ComposedTestMetadata loadTestMetadata(int testId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT t.id, t.vol_id, t.title, t.difficulty, t.description, t.duration_minutes, t.status,
                       t.version, t.creation_source, t.target_structure::text AS target_structure_json,
                       (SELECT count(*) FROM user_mock_test_attempts a WHERE a.test_id = t.id) AS attempt_count
                FROM mock_test_items t
                WHERE t.id = ?
                """, testId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đề thi #" + testId);
        }
        Map<String, Object> r = rows.getFirst();
        Map<String, Integer> structure = parseStructureJson(asStr(r.get("target_structure_json")));
        boolean custom = !structure.equals(STANDARD_TOEIC_STRUCTURE);
        String status = asStr(r.get("status"));
        int attempts = ((Number) r.get("attempt_count")).intValue();
        boolean lockedForEditing = "PUBLISHED".equalsIgnoreCase(status) || attempts > 0;
        return new ComposedTestMetadata(
                ((Number) r.get("id")).intValue(),
                asStr(r.get("vol_id")),
                asStr(r.get("title")),
                asStr(r.get("difficulty")),
                asStr(r.get("description")),
                ((Number) r.get("duration_minutes")).intValue(),
                status,
                ((Number) r.get("version")).intValue(),
                asStr(r.get("creation_source")),
                custom,
                lockedForEditing,
                attempts,
                structure);
    }

    private List<ComposedQuestionDto> loadComposedQuestions(int testId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT l.question_num, q.id, q.external_code, q.part, q.question_text, q.passage,
                       q.audio_url, q.image_url, q.options::text AS options_json, q.correct_answer,
                       q.difficulty, q.skill, q.origin, q.approval_status, q.source_status,
                       q.version, q.is_current, q.stimulus_id, q.group_order, q.deleted_at,
                       """ + lockedExpr("q") + """
                        AS is_locked
                FROM mock_test_question_links l
                JOIN toeic_question_bank q ON q.id = l.question_id
                WHERE l.test_id = ?
                ORDER BY l.question_num ASC
                """, testId);

        List<ComposedQuestionDto> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            long qId = ((Number) r.get("id")).longValue();
            boolean isCurrent = Boolean.TRUE.equals(r.get("is_current"));
            Long latestId = isCurrent ? qId : findLatestApprovedVersionId(qId);
            boolean hasNewer = latestId != null && latestId != qId;
            Integer latestVersion = null;
            if (hasNewer) {
                latestVersion = jdbc.queryForObject(
                        "SELECT version FROM toeic_question_bank WHERE id = ?", Integer.class, latestId);
            }
            String correctAns = asStr(r.get("correct_answer"));
            out.add(new ComposedQuestionDto(
                    ((Number) r.get("question_num")).intValue(),
                    Long.toString(qId),
                    asStr(r.get("external_code")),
                    asStr(r.get("part")),
                    asStr(r.get("question_text")),
                    asStr(r.get("passage")),
                    asStr(r.get("audio_url")),
                    asStr(r.get("image_url")),
                    parseOptionsList(asStr(r.get("options_json")), correctAns),
                    correctAns,
                    asStr(r.get("difficulty")),
                    asStr(r.get("skill")),
                    asStr(r.get("origin")),
                    r.get("deleted_at") != null ? "DELETED" : asStr(r.get("approval_status")),
                    asStr(r.get("source_status")),
                    ((Number) r.get("version")).intValue(),
                    isCurrent,
                    r.get("stimulus_id") != null ? Long.toString(((Number) r.get("stimulus_id")).longValue()) : null,
                    r.get("group_order") != null ? ((Number) r.get("group_order")).intValue() : null,
                    Boolean.TRUE.equals(r.get("is_locked")),
                    hasNewer,
                    latestId != null ? Long.toString(latestId) : null,
                    latestVersion));
        }
        return out;
    }

    private Long findLatestApprovedVersionId(long questionId) {
        List<Long> ids = jdbc.queryForList("""
                WITH RECURSIVE tree AS (
                    SELECT id, parent_question_id FROM toeic_question_bank WHERE id = ?
                    UNION
                    SELECT q.id, q.parent_question_id FROM toeic_question_bank q
                    JOIN tree t ON q.parent_question_id = t.id
                )
                SELECT q.id
                FROM toeic_question_bank q
                JOIN tree t ON t.id = q.id
                WHERE q.is_current = TRUE AND q.approval_status = 'APPROVED' AND q.deleted_at IS NULL
                ORDER BY q.version DESC, q.id DESC
                LIMIT 1
                """, Long.class, questionId);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private void publishVocabExtractionForComposedTest(int testId, String title) {
        if (eventPublisher == null || vocabularyExtractionService == null) return;
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.id, q.question_text, q.passage, q.vocab_list::text AS vocab_json
                FROM mock_test_question_links l
                JOIN toeic_question_bank q ON q.id = l.question_id
                WHERE l.test_id = ? AND q.deleted_at IS NULL
                ORDER BY l.question_num ASC
                """, testId);
        List<VocabularyExtractionService.ExtractedWord> extracted = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String context = asStr(r.get("passage"));
            if (context.isBlank()) context = asStr(r.get("question_text"));
            String vocabJson = asStr(r.get("vocab_json"));
            if (!vocabJson.isBlank()) {
                try {
                    List<Map<String, Object>> raw = objectMapper.readValue(vocabJson, new TypeReference<>() {});
                    extracted.addAll(vocabularyExtractionService.extractFromMapList(raw, context));
                } catch (Exception ignored) {}
            }
            long qId = ((Number) r.get("id")).longValue();
            List<Map<String, Object>> linked = jdbc.queryForList("""
                    SELECT v.word, v.ipa, v.part_of_speech, v.meaning, v.level
                    FROM question_bank_vocabulary qv
                    JOIN vocabulary_items v ON v.id = qv.vocabulary_id
                    WHERE qv.question_id = ? AND qv.deleted_at IS NULL AND v.deleted_at IS NULL
                    """, qId);
            if (!linked.isEmpty()) {
                extracted.addAll(vocabularyExtractionService.extractFromMapList(linked, context));
            }
        }
        if (!extracted.isEmpty()) {
            eventPublisher.publishEvent(new VocabularyExtractionRequestedEvent(
                    VocabularyExtractionService.SOURCE_MOCK_TEST,
                    String.valueOf(testId),
                    title,
                    extracted));
        }
    }

    private void appendCandidateSubFilters(
            String alias,
            StringBuilder where,
            List<Object> params,
            String part,
            String difficulty,
            String skill,
            String origin,
            String linkedVocabularyId,
            String usage,
            String keyword,
            String sourceId,
            UUID importBatchId) {
        if (part != null && !part.isBlank() && !"ALL".equalsIgnoreCase(part)) {
            where.append(" AND ").append(alias).append(".part = ? ");
            params.add(part.trim().toUpperCase(Locale.ROOT).replace(" ", "_"));
        }
        if (difficulty != null && !difficulty.isBlank() && !"ALL".equalsIgnoreCase(difficulty)) {
            where.append(" AND lower(").append(alias).append(".difficulty) = lower(?) ");
            params.add(difficulty.trim());
        }
        if (skill != null && !skill.isBlank() && !"ALL".equalsIgnoreCase(skill)) {
            where.append(" AND lower(COALESCE(").append(alias).append(".skill,'')) LIKE ? ");
            params.add("%" + skill.trim().toLowerCase(Locale.ROOT) + "%");
        }
        if (origin != null && !origin.isBlank() && !"ALL".equalsIgnoreCase(origin)) {
            where.append(" AND upper(COALESCE(").append(alias).append(".origin,'')) = ? ");
            params.add(origin.trim().toUpperCase(Locale.ROOT));
        }
        if (sourceId != null && !sourceId.isBlank()) {
            where.append(" AND ").append(alias).append(".source_id = ? ");
            params.add(sourceId.trim());
        }
        if (importBatchId != null) {
            where.append(" AND ").append(alias).append(".import_batch_id = ? ");
            params.add(importBatchId);
        }
        if (linkedVocabularyId != null && !linkedVocabularyId.isBlank()) {
            where.append(" AND EXISTS (SELECT 1 FROM question_bank_vocabulary qv WHERE qv.question_id = ")
                    .append(alias).append(".id AND qv.vocabulary_id = ?::uuid AND qv.deleted_at IS NULL) ");
            params.add(linkedVocabularyId.trim());
        }
        if ("used".equalsIgnoreCase(usage)) {
            where.append(" AND EXISTS (SELECT 1 FROM mock_test_question_links l WHERE l.question_id = ")
                    .append(alias).append(".id) ");
        } else if ("unused".equalsIgnoreCase(usage)) {
            where.append(" AND NOT EXISTS (SELECT 1 FROM mock_test_question_links l WHERE l.question_id = ")
                    .append(alias).append(".id) ");
        }
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
            where.append(" AND (lower(").append(alias).append(".question_text) LIKE ? OR lower(COALESCE(")
                    .append(alias).append(".external_code,'')) LIKE ? OR lower(COALESCE(")
                    .append(alias).append(".passage,'')) LIKE ?) ");
            params.add(like);
            params.add(like);
            params.add(like);
        }
    }

    private CandidateQuestionDto mapCandidateQuestion(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        String correctAnswer = rs.getString("correct_answer");
        List<Map<String, Object>> options = parseOptionsList(rs.getString("options_json"), correctAnswer);
        return new CandidateQuestionDto(
                Long.toString(rs.getLong("id")),
                rs.getString("external_code"),
                rs.getString("part"),
                rs.getString("question_text"),
                rs.getString("passage"),
                rs.getString("audio_url"),
                rs.getString("image_url"),
                options,
                correctAnswer,
                rs.getString("transcript"),
                rs.getString("difficulty"),
                rs.getString("skill"),
                rs.getString("origin"),
                rs.getString("source_status"),
                rs.getInt("version"),
                rs.getObject("stimulus_id") != null ? Long.toString(rs.getLong("stimulus_id")) : null,
                rs.getObject("group_order") != null ? rs.getInt("group_order") : null,
                rs.getBoolean("is_locked"),
                rs.getInt("used_count"),
                rs.getInt("vocab_count"));
    }

    private Map<String, Integer> normalizeTargetStructure(Map<String, Integer> raw) {
        if (raw == null || raw.isEmpty()) {
            return new LinkedHashMap<>(STANDARD_TOEIC_STRUCTURE);
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String p : PART_ORDER) {
            int val = raw.getOrDefault(p, 0);
            if (val < 0) val = 0;
            out.put(p, val);
        }
        return out;
    }

    private Map<String, Integer> parseStructureJson(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>(STANDARD_TOEIC_STRUCTURE);
        try {
            Map<String, Integer> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            return normalizeTargetStructure(parsed);
        } catch (Exception e) {
            return new LinkedHashMap<>(STANDARD_TOEIC_STRUCTURE);
        }
    }

    private List<Map<String, Object>> parseOptionsList(String json, String correctAnswer) {
        if (json == null || json.isBlank()) return List.of();
        try {
            com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(json);
            if (root == null || root.isNull()) return List.of();
            String normCorrect = correctAnswer == null ? "" : correctAnswer.trim();

            if (root.isObject()) {
                List<String> keys = new ArrayList<>();
                root.fieldNames().forEachRemaining(keys::add);
                keys.sort(String.CASE_INSENSITIVE_ORDER);
                List<Map<String, Object>> out = new ArrayList<>();
                for (String key : keys) {
                    com.fasterxml.jackson.databind.JsonNode val = root.get(key);
                    if (val == null || val.isNull()) continue;
                    String text = val.asText("");
                    if (text.isBlank()) continue;
                    Map<String, Object> opt = new LinkedHashMap<>();
                    opt.put("id", key);
                    opt.put("text", text);
                    opt.put("isCorrect", !normCorrect.isBlank() && key.equalsIgnoreCase(normCorrect));
                    out.add(opt);
                }

                return out;
            }

            if (root.isArray()) {
                List<Map<String, Object>> out = new ArrayList<>();
                for (com.fasterxml.jackson.databind.JsonNode item : root) {
                    if (item == null || !item.isObject()) continue;
                    String id = item.path("id").asText("").trim();
                    String text = item.path("text").asText("");
                    if (id.isBlank() || text.isBlank()) continue;
                    Map<String, Object> opt = new LinkedHashMap<>();
                    opt.put("id", id);
                    opt.put("text", text);
                    boolean isCorr = item.has("isCorrect")
                            ? item.path("isCorrect").asBoolean(false)
                            : (!normCorrect.isBlank() && id.equalsIgnoreCase(normCorrect));
                    opt.put("isCorrect", isCorr);
                    out.add(opt);
                }
                return out;
            }
            return List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private void ensureUniqueTitle(String title, Integer excludeTestId) {
        Integer cnt = excludeTestId == null
                ? jdbc.queryForObject("SELECT count(*) FROM mock_test_items WHERE lower(title) = lower(?)", Integer.class, title)
                : jdbc.queryForObject("SELECT count(*) FROM mock_test_items WHERE lower(title) = lower(?) AND id <> ?", Integer.class, title, excludeTestId);
        if (cnt != null && cnt > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Đã tồn tại đề thi có tên \"" + title + "\".");
        }
    }

    private String generateUniqueCloneTitle(String baseTitle) {
        String candidate = baseTitle + " (Bản sao)";
        int suffix = 2;
        while (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM mock_test_items WHERE lower(title) = lower(?))",
                Boolean.class, candidate))) {
            candidate = baseTitle + " (Bản sao " + suffix++ + ")";
        }
        return candidate;
    }

    private void checkOptimisticVersion(int currentVersion, Integer expectedVersion) {
        if (expectedVersion == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "expectedVersion là bắt buộc để cập nhật đề thi an toàn.");
        }
        if (expectedVersion != currentVersion) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Xung đột phiên bản (hiện tại v" + currentVersion + ", yêu cầu v" + expectedVersion + "). Vui lòng tải lại đề.");
        }
    }

    private static boolean isStimulusPart(String part) {
        return "PART_3".equals(part) || "PART_4".equals(part) || "PART_6".equals(part) || "PART_7".equals(part);
    }

    private static String normalizeDbDifficulty(String raw) {
        if (raw == null || raw.isBlank()) return "MEDIUM";
        String t = raw.trim();
        if ("MEDIUM".equalsIgnoreCase(t) || "Trung bình".equalsIgnoreCase(t) || "Vừa sức".equalsIgnoreCase(t)) return "MEDIUM";
        if ("EASY".equalsIgnoreCase(t) || "Dễ".equalsIgnoreCase(t)) return "EASY";
        if ("HARD".equalsIgnoreCase(t) || "Khó".equalsIgnoreCase(t)) return "HARD";
        return "MEDIUM";
    }

    private static String lockedExpr(String alias) {
        return """
                EXISTS (
                    SELECT 1 FROM mock_test_question_links l2
                    JOIN mock_test_items m2 ON m2.id = l2.test_id
                    WHERE l2.question_id = %s.id AND m2.status = 'PUBLISHED'
                    UNION ALL
                    SELECT 1 FROM user_mock_test_answers a2 WHERE a2.question_id = %s.id
                    UNION ALL
                    SELECT 1 FROM mock_test_question_links l3
                    JOIN user_mock_test_attempts att2 ON att2.test_id = l3.test_id
                    WHERE l3.question_id = %s.id
                )
                """.formatted(alias, alias, alias);
    }

    private void recordAudit(UUID adminId, String action, String targetId, String detail) {
        if (auditLogService != null && adminId != null) {
            try {
                UUID entityUuid = targetId == null || targetId.isBlank()
                        ? null
                        : UUID.nameUUIDFromBytes(targetId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                auditLogService.record(adminId, action, "MOCK_TEST", entityUuid, detail, null);
            } catch (Exception ex) {
                org.slf4j.LoggerFactory.getLogger(getClass()).error("Could not write audit_logs for {}", action, ex);
            }
        }
    }

    private void recordAuditRequired(UUID adminId, String action, String targetId, String detail) {
        if (auditLogService == null || adminId == null) {
            throw new IllegalStateException("Required audit service or administrator identity is unavailable");
        }
        UUID entityUuid = targetId == null || targetId.isBlank() ? null
                : UUID.nameUUIDFromBytes(targetId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        auditLogService.record(adminId, action, "MOCK_TEST", entityUuid, detail, null);
    }

    private static String asStr(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static Integer sumCounts(Integer left, Integer right) {
        return Math.addExact(Objects.requireNonNull(left), Objects.requireNonNull(right));
    }
}
