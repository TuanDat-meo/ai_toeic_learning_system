package com.toeic.ai.toeic_api.mocktest;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.learning.StudyPlanService;
import com.toeic.ai.toeic_api.listening.ListeningService;
import com.toeic.ai.toeic_api.questionbank.QuestionBankHashUtil;
import com.toeic.ai.toeic_api.questionbank.QuestionBankService;
import com.toeic.ai.toeic_api.reading.ReadingService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionRequestedEvent;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionService;
import org.springframework.context.ApplicationEventPublisher;

@Service
public class MockTestService {

    private static final Logger log = LoggerFactory.getLogger(MockTestService.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final StudyPlanService studyPlanService;
    private final ReadingService readingService;
    private final ListeningService listeningService;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private VocabularyExtractionService vocabularyExtractionService;

    @Autowired(required = false)
    private QuestionBankService questionBankService;

    @Autowired(required = false)
    private com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService questionBankAggregationService;

    @Autowired(required = false)
    private com.toeic.ai.toeic_api.questionbank.QuestionSourceChangeGateway questionSourceChangeGateway;

    public MockTestService(JdbcTemplate jdbc, StudyPlanService studyPlanService) {
        this(jdbc, studyPlanService, null, null);
    }

    @Autowired
    public MockTestService(
            JdbcTemplate jdbc,
            StudyPlanService studyPlanService,
            @Autowired(required = false) ReadingService readingService,
            @Autowired(required = false) ListeningService listeningService) {
        this.jdbc = jdbc;
        this.studyPlanService = studyPlanService;
        this.readingService = readingService;
        this.listeningService = listeningService;
    }

    public List<MockTestItem> listPublishedTests(String volId, UUID userId) {
        String sql = """
                SELECT t.id, t.vol_id, t.title, t.difficulty, t.description,
                       t.duration_minutes, t.status, t.creation_source,
                       (SELECT COUNT(*) FROM mock_test_question_links ql WHERE ql.test_id = t.id) AS total_questions,
                       t.key_vocab::text AS key_vocab,
                       latest.score, latest.listening_score, latest.reading_score,
                       latest.completed_at::text AS completed_at,
                       stats.avg_score, stats.attempt_count
                FROM mock_test_items t
                LEFT JOIN mock_test_collections c ON c.id = t.vol_id
                LEFT JOIN LATERAL (
                    SELECT score, listening_score, reading_score, completed_at
                    FROM user_mock_test_attempts a
                    WHERE a.test_id = t.id AND a.user_id = ?
                    ORDER BY a.completed_at DESC
                    LIMIT 1
                ) latest ON true
                LEFT JOIN LATERAL (
                    SELECT COALESCE(LEAST(990, GREATEST(0, ROUND(AVG(score)::numeric / 5.0) * 5)), 0) AS avg_score,
                           COUNT(id) AS attempt_count
                    FROM user_mock_test_attempts a
                    WHERE a.test_id = t.id
                ) stats ON true
                WHERE t.status = 'PUBLISHED'
                  AND COALESCE(c.is_visible_to_students, true) = true
                  AND EXISTS (SELECT 1 FROM mock_test_question_links ql WHERE ql.test_id = t.id)
                """;

        if (volId != null && !volId.isBlank() && !"all".equalsIgnoreCase(volId)) {
            sql += " AND t.vol_id = ? ORDER BY t.id ASC";
            return jdbc.query(sql, (rs, rowNum) -> mapTestSummary(rs, userId), userId, volId);
        } else {
            sql += " ORDER BY t.id ASC";
            return jdbc.query(sql, (rs, rowNum) -> mapTestSummary(rs, userId), userId);
        }
    }

    public List<MockTestItem> listTests(String volId, UUID userId) {
        String sql = """
                SELECT t.id, t.vol_id, t.title, t.difficulty, t.description,
                       t.duration_minutes, t.status, t.creation_source,
                       (SELECT COUNT(*) FROM mock_test_question_links ql WHERE ql.test_id = t.id) AS total_questions,
                       t.key_vocab::text AS key_vocab,
                       latest.score, latest.listening_score, latest.reading_score,
                       latest.completed_at::text AS completed_at,
                       stats.avg_score, stats.attempt_count
                FROM mock_test_items t
                LEFT JOIN LATERAL (
                    SELECT score, listening_score, reading_score, completed_at
                    FROM user_mock_test_attempts a
                    WHERE a.test_id = t.id AND a.user_id = ?
                    ORDER BY a.completed_at DESC
                    LIMIT 1
                ) latest ON true
                LEFT JOIN LATERAL (
                    SELECT COALESCE(LEAST(990, GREATEST(0, ROUND(AVG(score)::numeric / 5.0) * 5)), 0) AS avg_score,
                           COUNT(id) AS attempt_count
                    FROM user_mock_test_attempts a
                    WHERE a.test_id = t.id
                ) stats ON true
                """;

        if (volId != null && !volId.isBlank() && !"all".equalsIgnoreCase(volId)) {
            sql += " WHERE t.vol_id = ? ORDER BY t.id ASC";
            return jdbc.query(sql, (rs, rowNum) -> mapTestSummary(rs, userId), userId, volId);
        } else {
            sql += " ORDER BY t.id ASC";
            return jdbc.query(sql, (rs, rowNum) -> mapTestSummary(rs, userId), userId);
        }
    }

    public List<MockTestQuestion> getTestQuestions(int testId) {
        String sql = """
                SELECT b.id, l.test_id, l.question_num, b.part, b.question_text,
                       b.passage, b.bilingual_passage, b.audio_url, b.image_url,
                       b.options::text AS options_json,
                       b.correct_answer, b.explanation, b.transcript, b.translation,
                       b.vocab_list::text AS vocab_json
                FROM mock_test_question_links l
                JOIN toeic_question_bank b ON b.id = l.question_id
                WHERE l.test_id = ? AND b.deleted_at IS NULL
                ORDER BY l.question_num ASC
                """;

        return jdbc.query(sql, (rs, rowNum) -> new MockTestQuestion(
                rs.getLong("id"),
                rs.getInt("test_id"),
                rs.getInt("question_num"),
                rs.getString("part"),
                rs.getString("question_text"),
                rs.getString("passage"),
                rs.getString("bilingual_passage"),
                rs.getString("audio_url"),
                rs.getString("image_url"),
                parseMap(rs.getString("options_json")),
                rs.getString("correct_answer"),
                rs.getString("explanation"),
                rs.getString("transcript"),
                rs.getString("translation"),
                parseList(rs.getString("vocab_json"))
        ), testId);
    }

    @Transactional
    public MockTestItem createTest(MockTestUpsertRequest request) {
        validateTestRequest(request);
        String keyVocab = toJson(request.keyVocab() == null ? List.of() : request.keyVocab());
        Integer testId = jdbc.queryForObject("""
                INSERT INTO mock_test_items
                    (vol_id, title, difficulty, description, duration_minutes, status, key_vocab, creation_source)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, 'MANUAL')
                RETURNING id
                """, Integer.class, request.volId().trim(), request.title().trim(), toDatabaseDifficulty(request.difficulty()),
                request.description(), request.durationMinutes(), request.status(), keyVocab);
        if (testId != null) {
            publishMockTestVocabExtraction(testId, request.title().trim(), request.keyVocab(), List.of());
        }
        return findTest(testId);
    }

    @Transactional
    public MockTestItem updateTest(int testId, MockTestUpsertRequest request) {
        List<String> creationSources = jdbc.query("SELECT creation_source FROM mock_test_items WHERE id = ?",
                (rs, rowNum) -> rs.getString(1), testId);
        if (creationSources.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đề thi.");
        }
        if ("QUESTION_BANK".equalsIgnoreCase(creationSources.getFirst())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Đề được tạo từ Question Bank không thể sửa bằng API cũ. Vui lòng dùng compose API.");
        }
        validateTestRequest(request);
        if ("PUBLISHED".equalsIgnoreCase(request.status())) {
            Integer linkedCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM mock_test_question_links WHERE test_id = ?",
                    Integer.class,
                    testId);
            if (linkedCount == null || linkedCount <= 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Đề thi chưa có câu hỏi nào. Vui lòng nạp/chọn câu hỏi trước khi xuất bản cho học viên.");
            }
        }
        String keyVocab = toJson(request.keyVocab() == null ? List.of() : request.keyVocab());
        int updated = jdbc.update("""
                UPDATE mock_test_items
                SET vol_id = ?, title = ?, difficulty = ?, description = ?,
                    duration_minutes = ?, status = ?, key_vocab = ?::jsonb,
                    version = version + 1, updated_at = now()
                WHERE id = ?
                """, request.volId().trim(), request.title().trim(), toDatabaseDifficulty(request.difficulty()), request.description(),
                request.durationMinutes(), request.status(), keyVocab, testId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đề thi.");
        }
        if (vocabularyExtractionService != null) {
            vocabularyExtractionService.updateSourceTitleIfUnlocked(
                    VocabularyExtractionService.SOURCE_MOCK_TEST,
                    String.valueOf(testId),
                    request.title().trim()
            );
        }
        publishMockTestVocabExtraction(testId, request.title().trim(), request.keyVocab(), List.of());
        return findTest(testId);
    }

    @Transactional
    public void deleteTest(int testId) {
        if (vocabularyExtractionService != null) {
            vocabularyExtractionService.markSourceOrphaned(
                    VocabularyExtractionService.SOURCE_MOCK_TEST,
                    String.valueOf(testId)
            );
        }
        if (questionBankAggregationService != null) {
            questionBankAggregationService.markSourceOrphaned(
                    com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_MOCK_TEST,
                    String.valueOf(testId)
            );
        }
        int deleted = jdbc.update("DELETE FROM mock_test_items WHERE id = ?", testId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đề thi.");
        }
    }

    public MockTestDuplicateCheckResponse checkImportDuplicates(MockTestImportRequest request) {
        if (request == null || request.title() == null || request.title().isBlank()) {
            return new MockTestDuplicateCheckResponse(false, null, null, null, List.of(), List.of(), "");
        }
        String normalizedTitle = normalizeWhitespace(request.title());
        List<Map<String, Object>> existingTests = jdbc.queryForList(
                "SELECT id, title, status FROM mock_test_items WHERE lower(trim(regexp_replace(title, '\\s+', ' ', 'g'))) = lower(?) ORDER BY id ASC LIMIT 1",
                normalizedTitle);
        Integer existingTestId = null;
        String existingTestTitle = null;
        String existingTestStatus = null;
        if (!existingTests.isEmpty()) {
            Map<String, Object> row = existingTests.getFirst();
            existingTestId = ((Number) row.get("id")).intValue();
            existingTestTitle = String.valueOf(row.get("title"));
            existingTestStatus = String.valueOf(row.get("status"));
        }

        boolean shouldCheckSubModules = request.syncToReadingAndListening() == null || request.syncToReadingAndListening();
        List<String> dupListening = new ArrayList<>();
        List<String> dupReading = new ArrayList<>();

        if (shouldCheckSubModules) {
            String baseTitle = cleanBaseMockTitle(normalizedTitle);
            boolean hasP1 = hasPartQuestions(request.questions(), "PART_1", 1, 6);
            boolean hasP2 = hasPartQuestions(request.questions(), "PART_2", 7, 31);
            boolean hasP3 = hasPartQuestions(request.questions(), "PART_3", 32, 70);
            boolean hasP4 = hasPartQuestions(request.questions(), "PART_4", 71, 100);
            boolean hasP5 = hasPartQuestions(request.questions(), "PART_5", 101, 130);
            boolean hasP6 = hasPartQuestions(request.questions(), "PART_6", 131, 146);
            boolean hasP7 = hasPartQuestions(request.questions(), "PART_7", 147, 200);
            boolean noQuestionsProvided = request.questions() == null || request.questions().isEmpty();

            if (listeningService != null) {
                for (String part : List.of("Part 1", "Part 2", "Part 3", "Part 4")) {
                    boolean active = noQuestionsProvided
                            || ("Part 1".equals(part) && hasP1)
                            || ("Part 2".equals(part) && hasP2)
                            || ("Part 3".equals(part) && hasP3)
                            || ("Part 4".equals(part) && hasP4);
                    if (active) {
                        String lTitle = baseTitle + " - " + part;
                        if (listeningService.findDictationCardIdByTitleAndPart(lTitle, part) != null) {
                            dupListening.add(lTitle);
                        }
                    }
                }
            }
            if (readingService != null) {
                Map<String, String> rCandidates = new LinkedHashMap<>();
                if (noQuestionsProvided || hasP5) rCandidates.put("part5", baseTitle + " - Part 5 (Câu 101 - 130)");
                if (noQuestionsProvided || hasP6) rCandidates.put("part6", baseTitle + " - Part 6 (Câu 131 - 146)");
                if (noQuestionsProvided || hasP7) rCandidates.put("part7", baseTitle + " - Part 7 (Câu 147 - 200)");
                for (Map.Entry<String, String> entry : rCandidates.entrySet()) {
                    if (readingService.findExistingCardIdByTitleAndCategory(entry.getValue(), entry.getKey()) != null) {
                        dupReading.add(entry.getValue());
                    }
                }
            }
        }

        boolean hasDup = existingTestId != null;
        List<String> partsMsg = new ArrayList<>();
        if (existingTestTitle != null) partsMsg.add("Đề thi \"" + existingTestTitle + "\"");
        if (!dupListening.isEmpty()) partsMsg.add("Listening (" + String.join(", ", dupListening) + ")");
        if (!dupReading.isEmpty()) partsMsg.add("Reading (" + String.join(", ", dupReading) + ")");
        String msg = hasDup
                ? "Đề thi đã tồn tại trong hệ thống: Đề thi \"" + existingTestTitle + "\". Bấm \"Cập nhật lại bản mới\" để ghi đè."
                : (!dupListening.isEmpty() || !dupReading.isEmpty())
                ? "Kho Đề thi thử chưa có đề này; các thẻ thành phần trùng tên (" + String.join(" | ", partsMsg) + ") sẽ được đồng bộ cập nhật khi lưu."
                : "";
        return new MockTestDuplicateCheckResponse(
                hasDup, existingTestId, existingTestTitle, existingTestStatus, dupListening, dupReading, msg);
    }

    @Transactional
    public MockTestImportResult importMockTest(MockTestImportRequest request) {
        if (request == null || request.volId() == null || request.volId().isBlank()
                || request.title() == null || request.title().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bộ đề và tên đề thi là bắt buộc.");
        }
        if (request.questions() == null || request.questions().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng nạp ít nhất 1 câu hỏi cho đề thi.");
        }
        Map<String, Integer> partCounts = new LinkedHashMap<>();
        List<String> requiredParts = List.of("PART_1", "PART_2", "PART_3", "PART_4", "PART_5", "PART_6", "PART_7");
        for (String reqPart : requiredParts) {
            partCounts.put(reqPart, 0);
        }
        for (int i = 0; i < request.questions().size(); i++) {
            MockTestImportRequest.MockTestImportQuestionItem q = request.questions().get(i);
            int qNum = q.questionNum() != null && q.questionNum() >= 1 ? q.questionNum() : (i + 1);
            String bp = toBankPart(q.part(), qNum);
            partCounts.computeIfPresent(bp, (k, v) -> v + 1);
        }
        List<String> missingParts = requiredParts.stream()
                .filter(p -> partCounts.getOrDefault(p, 0) <= 0)
                .map(p -> p.replace("PART_", "Part "))
                .toList();
        if (!missingParts.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Bộ đề thi thử bắt buộc phải có đủ cả 7 Part (Part 1 – Part 7). Đang thiếu: "
                            + String.join(", ", missingParts)
                            + ". Không thể lưu hoặc xóa bớt Part; vui lòng cập nhật bộ mới đầy đủ 7 Part.");
        }
        String dbDifficulty = toDatabaseDifficulty(request.difficulty() != null ? request.difficulty() : "Trung bình");
        String bankDifficultyBand = toBankDifficultyBand(dbDifficulty);
        int duration = request.durationMinutes() != null && request.durationMinutes() >= 1 && request.durationMinutes() <= 600
                ? request.durationMinutes()
                : 120;
        String status = request.status() != null && List.of("DRAFT", "PUBLISHED", "ARCHIVED").contains(request.status())
                ? request.status()
                : "DRAFT";
        boolean overwrite = Boolean.TRUE.equals(request.overwriteExisting());
        boolean overrideEdited = Boolean.TRUE.equals(request.overrideEdited());
        boolean syncSubModules = request.syncToReadingAndListening() == null || request.syncToReadingAndListening();

        MockTestDuplicateCheckResponse dup = checkImportDuplicates(request);
        if (dup.existingTestId() != null && !overwrite) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, dup.message());
        }
        if (dup.hasDuplicate() && dup.existingTestId() != null) {
            int existingId = dup.existingTestId();
            String existingStatus = jdbc.queryForObject(
                    "SELECT status FROM mock_test_items WHERE id = ?", String.class, existingId);
            boolean isPublished = "PUBLISHED".equalsIgnoreCase(existingStatus);
            Boolean hasAttempts = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM user_mock_test_attempts WHERE test_id = ?
                        UNION ALL
                        SELECT 1 FROM user_mock_test_answers a
                        JOIN mock_test_question_links l ON l.question_id = a.question_id
                        WHERE l.test_id = ?
                    )
                    """, Boolean.class, existingId, existingId);
            if (isPublished || Boolean.TRUE.equals(hasAttempts)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Đề thi #" + existingId + " đã xuất bản hoặc đã có bài làm học viên, không thể ghi đè trực tiếp. "
                                + "Vui lòng import thành đề mới với tên khác hoặc nhân bản đề.");
            }
        }

        String normalizedTitle = normalizeWhitespace(request.title());
        String targetVolId = request.volId().trim();
        ensureCollectionExists(targetVolId);
        String description = request.description() != null && !request.description().isBlank()
                ? request.description().trim()
                : "Đề thi thử TOEIC đầy đủ 7 Part (" + request.questions().size() + " câu · 120 phút: 45p Listening + 75p Reading).";
        List<Map<String, Object>> resolvedKeyVocab = (request.keyVocab() != null && !request.keyVocab().isEmpty())
                ? request.keyVocab()
                : extractTopKeyVocabFromImport(request.questions(), 45);
        String keyVocab = toJson(resolvedKeyVocab);

        Integer testId = dup.existingTestId();
        if (testId != null) {
            jdbc.update("""
                    UPDATE mock_test_items
                    SET vol_id = ?, title = ?, difficulty = ?, description = ?,
                        duration_minutes = ?, status = ?, key_vocab = ?::jsonb,
                        version = version + 1, updated_at = now()
                    WHERE id = ?
                    """, request.volId().trim(), normalizedTitle, dbDifficulty, description, duration, status, keyVocab, testId);
            jdbc.update("DELETE FROM mock_test_question_links WHERE test_id = ?", testId);
        } else {
            testId = jdbc.queryForObject("""
                    INSERT INTO mock_test_items
                        (vol_id, title, difficulty, description, duration_minutes, status, key_vocab)
                    VALUES (?, ?, ?, ?, ?, ?, ?::jsonb)
                    RETURNING id
                    """, Integer.class, request.volId().trim(), normalizedTitle, dbDifficulty, description, duration, status, keyVocab);
        }

        // Normalize the source payload here; the Question Bank gateway owns persistence.
        java.util.Set<Integer> usedNums = new java.util.HashSet<>();
        int fallbackNum = 1;
        List<MockTestImportRequest.MockTestImportQuestionItem> normalizedItems = new ArrayList<>();
        List<MockTestImportResult.ImportQuestionOutcome> questionOutcomes = new ArrayList<>();
        List<com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SourceQuestion> bankQuestions =
                new ArrayList<>();
        Map<String, Map<String, Object>> existingSnapshots = new LinkedHashMap<>();

        for (int i = 0; i < request.questions().size(); i++) {
            MockTestImportRequest.MockTestImportQuestionItem q = request.questions().get(i);
            int qNum = q.questionNum() != null && q.questionNum() >= 1 ? q.questionNum() : fallbackNum;
            while (usedNums.contains(qNum)) {
                qNum++;
            }
            usedNums.add(qNum);
            fallbackNum = Math.max(fallbackNum, qNum + 1);
            String bankPart = toBankPart(q.part(), qNum);
            String qText = q.questionText() != null && !q.questionText().isBlank()
                    ? q.questionText().trim()
                    : ("PART_1".equals(bankPart) ? "Look at the picture and listen to the four statements."
                    : "PART_2".equals(bankPart) ? "Listen to the question and the three responses."
                    : "Question " + qNum);
            Map<String, String> cleanOpts = new LinkedHashMap<>();
            if (q.options() != null) {
                for (String key : List.of("A", "B", "C", "D")) {
                    String val = q.options().getOrDefault(key, q.options().getOrDefault(key.toLowerCase(Locale.ROOT), ""));
                    if (val != null && (!"PART_2".equals(bankPart) || !"D".equals(key))) {
                        cleanOpts.put(key, val);
                    }
                }
            }
            if (cleanOpts.isEmpty()) {
                cleanOpts.put("A", "(A)");
                cleanOpts.put("B", "(B)");
                cleanOpts.put("C", "(C)");
                if (!"PART_2".equals(bankPart)) cleanOpts.put("D", "(D)");
            }
            String ans = q.correctAnswer() != null ? q.correctAnswer().trim().toUpperCase(Locale.ROOT) : "A";
            if (!List.of("A", "B", "C", "D").contains(ans)) ans = "A";
            boolean isListeningPart = bankPart.matches("PART_[1-4]");
            String skill = isListeningPart ? "Listening (Nghe hiểu)" : "Reading (Đọc hiểu)";
            String sourceItemKey = "Q" + qNum;
            String sourceIdStr = String.valueOf(testId);
            List<Map<String, Object>> existing = jdbc.queryForList("""
                    SELECT id, edited_by_admin, content_hash, version
                    FROM toeic_question_bank
                    WHERE source_type = 'MOCK_TEST' AND source_id = ? AND source_item_key = ?
                      AND is_current = TRUE AND deleted_at IS NULL
                    ORDER BY id DESC LIMIT 1
                    """, sourceIdStr, sourceItemKey);
            if (!existing.isEmpty()) existingSnapshots.put(sourceItemKey, existing.getFirst());

            bankQuestions.add(new com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SourceQuestion(
                    sourceItemKey, bankPart, qText,
                    q.passage(), q.bilingualPassage(), q.audioUrl(), q.imageUrl(),
                    cleanOpts, q.optionTranslations() == null ? Map.of() : q.optionTranslations(),
                    ans, q.explanation(), q.transcript(), q.translation(), q.trapNote(),
                    q.vocabList() == null ? List.of() : q.vocabList(),
                    bankDifficultyBand, skill, null, null,
                    "PUBLISHED".equals(status), null));

            normalizedItems.add(new MockTestImportRequest.MockTestImportQuestionItem(
                    qNum, bankPart, qText, q.passage(), q.bilingualPassage(),
                    q.audioUrl(), q.imageUrl(), cleanOpts, q.optionTranslations(),
                    ans, q.explanation(), q.transcript(), q.translation(), q.trapNote(), q.vocabList()));
        }

        String mockSourceId = String.valueOf(testId);
        if (questionSourceChangeGateway == null) {
            throw new IllegalStateException("Question Bank source-change gateway is unavailable.");
        }
        var syncOutcome = questionBankAggregationService.areSourceQuestionsUnchanged(
                com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_MOCK_TEST,
                mockSourceId, bankQuestions)
                ? null
                : questionSourceChangeGateway.publishAndSync(
                        com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_MOCK_TEST,
                        mockSourceId, normalizedTitle, bankQuestions, overrideEdited);
        for (int i = 0; i < normalizedItems.size(); i++) {
            var item = normalizedItems.get(i);
            String sourceItemKey = "Q" + item.questionNum();
            Long questionId = jdbc.queryForObject("""
                    SELECT question_id FROM question_bank_sources
                    WHERE source_type = 'MOCK_TEST' AND source_id = ? AND source_question_key = ?
                      AND deleted_at IS NULL
                    """, Long.class, mockSourceId, sourceItemKey);
            Map<String, Object> existing = existingSnapshots.get(sourceItemKey);
            String action = existing == null ? "CREATED"
                    : Boolean.TRUE.equals(existing.get("edited_by_admin")) && !overrideEdited ? "SKIPPED_EDITED"
                    : Boolean.TRUE.equals(existing.get("edited_by_admin")) ? "NEW_VERSION_OVERRIDE"
                    : questionBankService != null && questionBankService.isQuestionLocked(
                            ((Number) existing.get("id")).longValue()) ? "NEW_VERSION" : "UPDATED_IN_PLACE";
            String reason = switch (action) {
                case "CREATED" -> "Tạo câu hỏi qua cổng tổng hợp";
                case "SKIPPED_EDITED" -> "Bỏ qua do đã chỉnh tay bởi admin";
                case "NEW_VERSION_OVERRIDE" -> "Tạo phiên bản mới do overrideEdited=true";
                case "NEW_VERSION" -> "Tạo phiên bản mới do câu đang khóa";
                default -> "Đồng bộ tại chỗ qua cổng tổng hợp";
            };
            questionOutcomes.add(new MockTestImportResult.ImportQuestionOutcome(
                    item.questionNum(), action, reason, questionId));
            jdbc.update("""
                    INSERT INTO mock_test_question_links (test_id, question_id, question_num)
                    VALUES (?, ?, ?)
                    ON CONFLICT (test_id, question_id) DO UPDATE SET question_num = EXCLUDED.question_num
                    """, testId, questionId, item.questionNum());
        }

        List<String> syncedListeningTitles = new ArrayList<>();
        List<String> syncedReadingTitles = new ArrayList<>();

        if (syncSubModules) {
            String baseTitle = cleanBaseMockTitle(normalizedTitle);
            String year = inferYear(request.volId(), normalizedTitle);
            int testNumber = inferTestNumber(normalizedTitle);
            String listeningPubStatus = "PUBLISHED".equals(status) ? "PUBLISHED" : "DRAFT";
            String readingStatus = "PUBLISHED".equals(status) ? "published" : "draft";

            if (listeningService != null) {
                for (String bankPart : List.of("PART_1", "PART_2", "PART_3", "PART_4")) {
                    String displayPart = bankPart.replace("PART_", "Part ");
                    List<MockTestImportRequest.MockTestImportQuestionItem> partQs = normalizedItems.stream()
                            .filter(item -> bankPart.equals(item.part()))
                            .toList();
                    if (partQs.isEmpty()) continue;

                    String lTitle = baseTitle + " - " + displayPart;
                    List<Map<String, Object>> lQuestions = new ArrayList<>();
                    int idx = 1;
                    for (MockTestImportRequest.MockTestImportQuestionItem item : partQs) {
                        Map<String, Object> lq = new LinkedHashMap<>();
                        lq.put("id", idx++);
                        lq.put("part", displayPart);
                        lq.put("question", item.questionText());
                        lq.put("audioUrl", item.audioUrl() == null ? "" : item.audioUrl());
                        if (item.imageUrl() != null && !item.imageUrl().isBlank()) lq.put("imageUrl", item.imageUrl());
                        String tr = item.transcript() != null && !item.transcript().isBlank()
                                ? item.transcript()
                                : (item.passage() != null && !item.passage().isBlank() ? item.passage() : "");
                        lq.put("fullTranscript", tr);
                        lq.put("vietnameseTranslation", item.translation() != null && !item.translation().isBlank()
                                ? item.translation()
                                : (item.bilingualPassage() != null ? item.bilingualPassage() : ""));
                        lq.put("options", item.options());
                        if (item.optionTranslations() != null) lq.put("optionTranslations", item.optionTranslations());
                        lq.put("correctAnswer", item.correctAnswer());
                        lq.put("explanation", item.explanation() != null ? item.explanation() : "");
                        if (item.trapNote() != null) lq.put("trapNote", item.trapNote());
                        if (item.vocabList() != null) lq.put("vocabList", item.vocabList());
                        lQuestions.add(lq);
                    }

                    Map<String, Object> cardPayload = new LinkedHashMap<>();
                    cardPayload.put("recordType", "DICTATION");
                    cardPayload.put("title", lTitle);
                    cardPayload.put("part", displayPart);
                    cardPayload.put("testNumber", testNumber);
                    cardPayload.put("year", year);
                    cardPayload.put("totalQuestions", lQuestions.size());
                    cardPayload.put("publicationStatus", listeningPubStatus);
                    cardPayload.put("originTestId", testId);
                    cardPayload.put("questions", lQuestions);
                    listeningService.syncDictationCardFromMockTest(cardPayload);
                    syncedListeningTitles.add(lTitle);
                }
            }

            if (readingService != null) {
                Map<String, String> readingMeta = Map.of(
                        "PART_5", "part5",
                        "PART_6", "part6",
                        "PART_7", "part7"
                );
                for (String bankPart : List.of("PART_5", "PART_6", "PART_7")) {
                    List<MockTestImportRequest.MockTestImportQuestionItem> partQs = normalizedItems.stream()
                            .filter(item -> bankPart.equals(item.part()))
                            .toList();
                    if (partQs.isEmpty()) continue;

                    String rCat = readingMeta.get(bankPart);
                    String rTitle = switch (rCat) {
                        case "part5" -> baseTitle + " - Part 5 (Câu 101 - 130)";
                        case "part6" -> baseTitle + " - Part 6 (Câu 131 - 146)";
                        default -> baseTitle + " - Part 7 (Câu 147 - 200)";
                    };

                    List<Map<String, Object>> sampleQuestions = new ArrayList<>();
                    StringBuilder sharedPassage = new StringBuilder();
                    StringBuilder sharedPassageVi = new StringBuilder();
                    for (MockTestImportRequest.MockTestImportQuestionItem item : partQs) {
                        if (item.passage() != null && !item.passage().isBlank() && sharedPassage.isEmpty()) {
                            sharedPassage.append(item.passage());
                        }
                        if (item.bilingualPassage() != null && !item.bilingualPassage().isBlank() && sharedPassageVi.isEmpty()) {
                            sharedPassageVi.append(item.bilingualPassage());
                        }
                        Map<String, Object> sq = new LinkedHashMap<>();
                        sq.put("questionNum", String.valueOf(item.questionNum()));
                        sq.put("question", item.questionText());
                        if (item.translation() != null && !item.translation().isBlank()) sq.put("bilingual", item.translation());
                        List<String> optsArr = List.of(
                                item.options().getOrDefault("A", ""),
                                item.options().getOrDefault("B", ""),
                                item.options().getOrDefault("C", ""),
                                item.options().getOrDefault("D", "")
                        );
                        sq.put("options", optsArr);
                        if (item.optionTranslations() != null && !item.optionTranslations().isEmpty()) {
                            List<String> optMeanings = List.of(
                                    item.optionTranslations().getOrDefault("A", ""),
                                    item.optionTranslations().getOrDefault("B", ""),
                                    item.optionTranslations().getOrDefault("C", ""),
                                    item.optionTranslations().getOrDefault("D", "")
                            );
                            sq.put("optionMeanings", optMeanings);
                            sq.put("optionTranslations", item.optionTranslations());
                        }
                        int correctIdx = Math.max(0, List.of("A", "B", "C", "D").indexOf(item.correctAnswer()));
                        sq.put("correctIndex", correctIdx);
                        sq.put("explanation", item.explanation() != null ? item.explanation() : "");
                        if (item.passage() != null && !item.passage().isBlank()) sq.put("passageText", item.passage());
                        if (item.bilingualPassage() != null && !item.bilingualPassage().isBlank()) sq.put("passageTextVi", item.bilingualPassage());
                        if (item.vocabList() != null && !item.vocabList().isEmpty()) sq.put("vocabList", item.vocabList());
                        sampleQuestions.add(sq);
                    }

                    Map<String, Object> readingPayload = new LinkedHashMap<>();
                    readingPayload.put("title", rTitle);
                    readingPayload.put("category", rCat);
                    readingPayload.put("subCategory", "part5".equals(rCat) ? "word_types" : "text_types");
                    readingPayload.put("tag", "part5".equals(rCat) ? "Part 5 - Câu đơn" : "part6".equals(rCat) ? "Part 6 - Điền đoạn" : "Part 7 - Đọc hiểu");
                    readingPayload.put("status", readingStatus);
                    readingPayload.put("originTestId", testId);
                    readingPayload.put("totalQuestions", sampleQuestions.size());
                    if (!sharedPassage.isEmpty()) readingPayload.put("passageText", sharedPassage.toString());
                    if (!sharedPassageVi.isEmpty()) readingPayload.put("passageTextVi", sharedPassageVi.toString());
                    readingPayload.put("sampleQuestions", sampleQuestions);
                    Map<String, Object> theory = new LinkedHashMap<>();
                    theory.put("summary", "Chuyên đề " + rCat.toUpperCase(Locale.ROOT) + " đồng bộ từ đề thi " + baseTitle + " (" + sampleQuestions.size() + " câu).");
                    theory.put("rules", List.of("Nắm chắc ngữ pháp và từ vựng theo ngữ cảnh.", "Đọc kỹ câu hỏi và loại trừ phương án nhiễu."));
                    theory.put("example", partQs.getFirst().questionText());
                    readingPayload.put("theory", theory);

                    readingService.syncCardFromMockTest(readingPayload);
                    syncedReadingTitles.add(rTitle);
                }
            }
        }

        publishMockTestVocabExtraction(testId, normalizedTitle, request.keyVocab(), normalizedItems);

        return new MockTestImportResult(
                findTest(testId),
                normalizedItems.size(),
                syncedListeningTitles.size(),
                syncedReadingTitles.size(),
                syncedListeningTitles,
                syncedReadingTitles,
                questionOutcomes
        );
    }

    private boolean hasPartQuestions(
            List<MockTestImportRequest.MockTestImportQuestionItem> questions,
            String targetBankPart,
            int minNum,
            int maxNum) {
        if (questions == null) return false;
        for (MockTestImportRequest.MockTestImportQuestionItem q : questions) {
            int qNum = q.questionNum() != null ? q.questionNum() : 0;
            String bp = toBankPart(q.part(), qNum);
            if (targetBankPart.equals(bp) || (qNum >= minNum && qNum <= maxNum)) {
                return true;
            }
        }
        return false;
    }

    private String toBankPart(String rawPart, int questionNum) {
        if (rawPart != null && !rawPart.isBlank()) {
            String cleaned = rawPart.toUpperCase(Locale.ROOT).replaceAll("[\\s_-]+", "");
            if (cleaned.contains("PART1") || "1".equals(cleaned)) return "PART_1";
            if (cleaned.contains("PART2") || "2".equals(cleaned)) return "PART_2";
            if (cleaned.contains("PART3") || "3".equals(cleaned)) return "PART_3";
            if (cleaned.contains("PART4") || "4".equals(cleaned)) return "PART_4";
            if (cleaned.contains("PART5") || "5".equals(cleaned)) return "PART_5";
            if (cleaned.contains("PART6") || "6".equals(cleaned)) return "PART_6";
            if (cleaned.contains("PART7") || "7".equals(cleaned)) return "PART_7";
        }
        if (questionNum >= 1 && questionNum <= 6) return "PART_1";
        if (questionNum >= 7 && questionNum <= 31) return "PART_2";
        if (questionNum >= 32 && questionNum <= 70) return "PART_3";
        if (questionNum >= 71 && questionNum <= 100) return "PART_4";
        if (questionNum >= 101 && questionNum <= 130) return "PART_5";
        if (questionNum >= 131 && questionNum <= 146) return "PART_6";
        return "PART_7";
    }

    private String computeImportGroupKey(String bankPart, String audioUrl, String passage) {
        if ("PART_3".equals(bankPart) || "PART_4".equals(bankPart)) {
            String audioId = QuestionBankHashUtil.extractMediaIdentity(audioUrl);
            return audioId.isBlank() ? null : "AUDIO:" + audioId;
        }
        if ("PART_6".equals(bankPart) || "PART_7".equals(bankPart)) {
            String normPassage = QuestionBankHashUtil.normalizeText(passage);
            return normPassage.isBlank() ? null : "PASSAGE:" + QuestionBankHashUtil.computeStimulusHash(
                    bankPart, passage, "[]", null, null, null);
        }
        return null;
    }

    private MockTestImportResult.ImportQuestionOutcome upsertImportedBankQuestion(
            int testId,
            String sourceId,
            String sourceItemKey,
            String externalCode,
            String bankPart,
            String qText,
            MockTestImportRequest.MockTestImportQuestionItem q,
            Map<String, String> cleanOpts,
            String ans,
            String bankDifficultyBand,
            String bankStatus,
            String skill,
            Long stimulusId,
            int groupOrder,
            String contentHash,
            boolean overrideEdited,
            int qNum) {
        List<Map<String, Object>> existingRows = jdbc.queryForList("""
                SELECT id, external_code, version, edited_by_admin
                FROM toeic_question_bank
                WHERE source_type = 'MOCK_TEST' AND source_id = ? AND source_item_key = ?
                  AND is_current = TRUE AND deleted_at IS NULL
                ORDER BY id DESC LIMIT 1
                """, sourceId, sourceItemKey);

        if (existingRows.isEmpty()) {
            existingRows = jdbc.queryForList("""
                    SELECT id, external_code, version, edited_by_admin
                    FROM toeic_question_bank
                    WHERE external_code = ? AND deleted_at IS NULL
                    ORDER BY id DESC LIMIT 1
                    """, externalCode);
        }

        if (!existingRows.isEmpty()) {
            Map<String, Object> existing = existingRows.getFirst();
            long existingId = ((Number) existing.get("id")).longValue();
            boolean editedByAdmin = Boolean.TRUE.equals(existing.get("edited_by_admin"));

            if (editedByAdmin && !overrideEdited) {
                return new MockTestImportResult.ImportQuestionOutcome(
                        qNum, "SKIPPED_EDITED", "Bỏ qua do đã chỉnh tay bởi admin", existingId);
            }

            boolean locked = questionBankService != null && questionBankService.isQuestionLocked(existingId);
            Boolean usedInOtherTest = jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM mock_test_question_links WHERE question_id = ? AND test_id <> ?)",
                    Boolean.class, existingId, testId);

            if ((editedByAdmin && overrideEdited) || locked || Boolean.TRUE.equals(usedInOtherTest)) {
                int oldVersion = existing.get("version") != null ? ((Number) existing.get("version")).intValue() : 1;
                int nextVersion = oldVersion + 1;
                String oldCode = existing.get("external_code") != null
                        ? String.valueOf(existing.get("external_code"))
                        : externalCode;
                String newCode = QuestionBankService.buildVersionedExternalCode(oldCode, nextVersion);

                jdbc.update("UPDATE toeic_question_bank SET is_current = FALSE, updated_at = now() WHERE id = ?", existingId);

                Long newId = jdbc.queryForObject("""
                        INSERT INTO toeic_question_bank (
                            external_code, part, question_text, passage, bilingual_passage,
                            audio_url, image_url, options, option_translations, correct_answer,
                            explanation, transcript, translation, trap_note, vocab_list,
                            difficulty, status, skill,
                            origin, source_type, source_id, source_item_key, source_status,
                            auto_generated, edited_by_admin, approval_status,
                            stimulus_id, group_order, content_hash, version, parent_question_id, is_current, updated_at
                        ) VALUES (
                            ?, ?, ?, ?, ?,
                            ?, ?, ?::jsonb, ?::jsonb, ?,
                            ?, ?, ?, ?, ?::jsonb,
                            ?, ?, ?,
                            'MOCK_TEST', 'MOCK_TEST', ?, ?, 'ACTIVE',
                            TRUE, FALSE, 'APPROVED',
                            ?, ?, ?, ?, ?, TRUE, now()
                        )
                        RETURNING id
                        """, Long.class,
                        newCode, bankPart, qText,
                        blankToNull(q.passage()), blankToNull(q.bilingualPassage()),
                        blankToNull(q.audioUrl()), blankToNull(q.imageUrl()),
                        toJson(cleanOpts), toJson(q.optionTranslations() == null ? Map.of() : q.optionTranslations()),
                        ans, blankToNull(q.explanation()),
                        blankToNull(q.transcript()), blankToNull(q.translation()), blankToNull(q.trapNote()),
                        toJson(q.vocabList() == null ? List.of() : q.vocabList()),
                        bankDifficultyBand, bankStatus, skill,
                        sourceId, sourceItemKey,
                        stimulusId, groupOrder, contentHash, nextVersion, existingId);
                if (editedByAdmin && overrideEdited) {
                    log.info("MOCK_TEST_IMPORT_OVERRIDE_EDITED testId={} oldId={} newId={} version={}",
                            testId, existingId, newId, nextVersion);
                    return new MockTestImportResult.ImportQuestionOutcome(
                            qNum, "NEW_VERSION_OVERRIDE", "Tạo phiên bản mới ghi đè bản đã chỉnh tay (overrideEdited=true)", newId);
                }
                return new MockTestImportResult.ImportQuestionOutcome(
                        qNum, "NEW_VERSION", "Tạo phiên bản mới do câu bị khóa hoặc thuộc đề khác", newId);
            }

            jdbc.update("""
                    UPDATE toeic_question_bank
                    SET part = ?, question_text = ?, passage = ?, bilingual_passage = ?,
                        audio_url = ?, image_url = ?, options = ?::jsonb, option_translations = ?::jsonb,
                        correct_answer = ?, explanation = ?, transcript = ?, translation = ?, trap_note = ?,
                        vocab_list = ?::jsonb, difficulty = ?, status = ?, skill = ?,
                        origin = 'MOCK_TEST', source_type = 'MOCK_TEST', source_id = ?, source_item_key = ?,
                        source_status = 'ACTIVE', auto_generated = TRUE, approval_status = 'APPROVED',
                        stimulus_id = ?, group_order = ?, content_hash = ?, updated_at = now()
                    WHERE id = ?
                    """,
                    bankPart, qText,
                    blankToNull(q.passage()), blankToNull(q.bilingualPassage()),
                    blankToNull(q.audioUrl()), blankToNull(q.imageUrl()),
                    toJson(cleanOpts), toJson(q.optionTranslations() == null ? Map.of() : q.optionTranslations()),
                    ans, blankToNull(q.explanation()),
                    blankToNull(q.transcript()), blankToNull(q.translation()), blankToNull(q.trapNote()),
                    toJson(q.vocabList() == null ? List.of() : q.vocabList()),
                    bankDifficultyBand, bankStatus, skill,
                    sourceId, sourceItemKey, stimulusId, groupOrder, contentHash, existingId);
            return new MockTestImportResult.ImportQuestionOutcome(
                    qNum, "UPDATED_IN_PLACE", "Cập nhật tại chỗ", existingId);
        }

        Long createdId = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank (
                    external_code, part, question_text, passage, bilingual_passage,
                    audio_url, image_url, options, option_translations, correct_answer,
                    explanation, transcript, translation, trap_note, vocab_list,
                    difficulty, status, skill,
                    origin, source_type, source_id, source_item_key, source_status,
                    auto_generated, edited_by_admin, approval_status,
                    stimulus_id, group_order, content_hash, version, is_current, updated_at
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?::jsonb, ?::jsonb, ?,
                    ?, ?, ?, ?, ?::jsonb,
                    ?, ?, ?,
                    'MOCK_TEST', 'MOCK_TEST', ?, ?, 'ACTIVE',
                    TRUE, FALSE, 'APPROVED',
                    ?, ?, ?, 1, TRUE, now()
                )
                RETURNING id
                """, Long.class,
                externalCode, bankPart, qText,
                blankToNull(q.passage()), blankToNull(q.bilingualPassage()),
                blankToNull(q.audioUrl()), blankToNull(q.imageUrl()),
                toJson(cleanOpts), toJson(q.optionTranslations() == null ? Map.of() : q.optionTranslations()),
                ans, blankToNull(q.explanation()),
                blankToNull(q.transcript()), blankToNull(q.translation()), blankToNull(q.trapNote()),
                toJson(q.vocabList() == null ? List.of() : q.vocabList()),
                bankDifficultyBand, bankStatus, skill,
                sourceId, sourceItemKey, stimulusId, groupOrder, contentHash);
        return new MockTestImportResult.ImportQuestionOutcome(
                qNum, "CREATED", "Tạo câu hỏi mới", createdId);
    }

    private String cleanBaseMockTitle(String raw) {
        if (raw == null) return "ETS TOEIC";
        return raw.replaceAll("(?i)\\s*-\\s*(?:Full\\s*Test|Full\\s*7\\s*Part|Part\\s*[1-7]).*$", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String normalizeWhitespace(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String inferYear(String volId, String title) {
        String combined = ((volId == null ? "" : volId) + " " + (title == null ? "" : title)).toLowerCase(Locale.ROOT);
        if (combined.contains("2022") || combined.contains("vol3")) return "2022";
        if (combined.contains("2023") || combined.contains("vol2")) return "2023";
        return "2024";
    }

    private int inferTestNumber(String title) {
        if (title == null) return 1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)test\\s*0?(\\d+)").matcher(title);
        return m.find() ? Math.max(1, Integer.parseInt(m.group(1))) : 1;
    }

    private MockTestItem findTest(int testId) {
        return listTests(null, null).stream()
                .filter(test -> test.id() == testId)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy đề thi."));
    }

    private void validateTestRequest(MockTestUpsertRequest request) {
        if (request == null || request.volId() == null || request.volId().isBlank()
                || request.title() == null || request.title().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bộ đề và tên đề thi là bắt buộc.");
        }
        toDatabaseDifficulty(request.difficulty());
        if (request.durationMinutes() == null || request.durationMinutes() < 1 || request.durationMinutes() > 600) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thời lượng phải từ 1 đến 600 phút.");
        }
        if (request.status() == null || !List.of("DRAFT", "PUBLISHED", "ARCHIVED").contains(request.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trạng thái đề thi không hợp lệ.");
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu từ vựng không hợp lệ.", e);
        }
    }

    private String toDatabaseDifficulty(String difficulty) {
        if (difficulty == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mức độ đề thi là bắt buộc.");
        }
        return switch (difficulty.trim()) {
            case "Dễ", "EASY", "450-550" -> "EASY";
            case "Vừa sức", "Trung bình", "MEDIUM", "550-650", "650-750" -> "MEDIUM";
            case "Khó", "HARD", "750-850", "850-900+" -> "HARD";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mức độ đề thi không hợp lệ.");
        };
    }

    private String toBankDifficultyBand(String dbDifficulty) {
        return switch (dbDifficulty) {
            case "EASY" -> "450-550";
            case "HARD" -> "750-850";
            default -> "650-750";
        };
    }

    private String displayDifficulty(String difficulty) {
        return switch (difficulty) {
            case "EASY" -> "Dễ";
            case "HARD" -> "Khó";
            default -> "Trung bình";
        };
    }

    public MockTestAttempt submitAttempt(UUID userId, SubmitMockTestRequest req) {
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để lưu kết quả thi thử.");
        }

        UUID attemptId = UUID.randomUUID();
        String sql = """
                INSERT INTO user_mock_test_attempts (id, user_id, test_id, score, listening_score, reading_score, correct_count, total_count, duration_seconds)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;

        jdbc.update(sql, attemptId, userId, req.testId(), req.score(), req.listeningScore(), req.readingScore(),
                req.correctCount(), req.totalCount(), req.durationSeconds());

        MockTestAttempt result = new MockTestAttempt(
                attemptId, req.testId(), req.score(), req.listeningScore(), req.readingScore(),
                req.correctCount(), req.totalCount(), req.durationSeconds(), java.time.Instant.now()
        );

        // Tự động cập nhật lại lộ trình học tập sau khi có điểm thi thử mới
        // Chạy ngoài transaction chính để không làm rollback bài nộp nếu học viên chưa hoàn tất onboarding
        if (studyPlanService != null) {
            try {
                studyPlanService.generateOrRefreshStudyPlan(userId);
            } catch (Exception ex) {
                log.warn("Không thể tự động cập nhật study plan sau khi nộp bài thi thử userId={}: {}", userId, ex.getMessage());
            }
        }

        return result;
    }

    public List<MockTestSubmissionDto> listAllSubmissions(Integer testId) {
        String sql = """
                SELECT a.id, a.test_id, t.title AS test_title,
                       t.vol_id AS vol_id,
                       a.user_id, u.full_name AS student_name,
                       u.email AS student_email,
                       a.score, a.listening_score, a.reading_score,
                       a.correct_count, a.total_count, a.duration_seconds, a.completed_at
                FROM user_mock_test_attempts a
                LEFT JOIN mock_test_items t ON t.id = a.test_id
                LEFT JOIN users u ON u.id = a.user_id
                """;
        if (testId != null && testId > 0) {
            sql += " WHERE a.test_id = ? ORDER BY a.completed_at DESC";
            return jdbc.query(sql, (rs, rowNum) -> mapSubmissionDto(rs), testId);
        } else {
            sql += " ORDER BY a.completed_at DESC";
            return jdbc.query(sql, (rs, rowNum) -> mapSubmissionDto(rs));
        }
    }

    private MockTestSubmissionDto mapSubmissionDto(ResultSet rs) throws SQLException {
        return new MockTestSubmissionDto(
                rs.getObject("id", UUID.class),
                rs.getInt("test_id"),
                rs.getString("test_title"),
                rs.getString("vol_id"),
                rs.getObject("user_id", UUID.class),
                rs.getString("student_name"),
                rs.getString("student_email"),
                rs.getInt("score"),
                rs.getInt("listening_score"),
                rs.getInt("reading_score"),
                rs.getInt("correct_count"),
                rs.getInt("total_count"),
                rs.getInt("duration_seconds"),
                rs.getTimestamp("completed_at").toInstant(),
                "Đã chấm điểm"
        );
    }

    public List<MockTestAttempt> getHistoryAttempts(int testId, UUID userId) {
        if (userId == null) return Collections.emptyList();

        String sql = """
                SELECT id, test_id, score, listening_score, reading_score, correct_count, total_count, duration_seconds, completed_at
                FROM user_mock_test_attempts
                WHERE test_id = ? AND user_id = ?
                ORDER BY completed_at DESC
                """;

        return jdbc.query(sql, (rs, rowNum) -> new MockTestAttempt(
                rs.getObject("id", UUID.class),
                rs.getInt("test_id"),
                rs.getInt("score"),
                rs.getInt("listening_score"),
                rs.getInt("reading_score"),
                rs.getInt("correct_count"),
                rs.getInt("total_count"),
                rs.getInt("duration_seconds"),
                rs.getTimestamp("completed_at").toInstant()
        ), testId, userId);
    }

    private MockTestItem mapTestSummary(ResultSet rs, UUID userId) throws SQLException {
        int testId = rs.getInt("id");
        List<MockTestAttempt> attempts = userId != null ? getHistoryAttempts(testId, userId) : Collections.emptyList();
        Integer score = rs.getObject("score") != null ? rs.getInt("score") : null;
        Integer listeningScore = rs.getObject("listening_score") != null ? rs.getInt("listening_score") : null;
        Integer readingScore = rs.getObject("reading_score") != null ? rs.getInt("reading_score") : null;
        Double avgScore = rs.getObject("avg_score") != null ? rs.getDouble("avg_score") : 0.0;
        int attemptCount = rs.getInt("attempt_count");
        String creationSource = "MANUAL";
        try {
            String rawSource = rs.getString("creation_source");
            if (rawSource != null && !rawSource.isBlank()) {
                creationSource = rawSource;
            }
        } catch (SQLException ignored) {
        }

        return new MockTestItem(
                testId,
                rs.getString("vol_id"),
                rs.getString("title"),
                displayDifficulty(rs.getString("difficulty")),
                rs.getString("description"),
                rs.getInt("duration_minutes"),
                rs.getInt("total_questions"),
                score,
                listeningScore,
                readingScore,
                rs.getString("status"),
                rs.getString("completed_at"),
                parseList(rs.getString("key_vocab")),
                attempts,
                avgScore,
                attemptCount,
                creationSource
        );
    }

    // =====================================================
    // QUẢN LÝ BỘ SƯU TẬP (COLLECTIONS) & THANG QUY ĐỔI ĐIỂM
    // =====================================================

    public List<MockTestCollectionDto> listAllCollections() {
        return queryCollections(false);
    }

    public List<MockTestCollectionDto> listVisibleCollections() {
        return queryCollections(true);
    }

    private List<MockTestCollectionDto> queryCollections(boolean visibleOnly) {
        String whereClause = visibleOnly ? "WHERE c.is_visible_to_students = true " : "";
        String sql = """
                SELECT c.id, c.name, c.description, c.release_year, c.badge_color,
                       c.display_order, c.is_visible_to_students,
                       COUNT(t.id) AS total_tests,
                       COUNT(t.id) FILTER (WHERE t.status = 'PUBLISHED') AS published_tests,
                       COUNT(t.id) FILTER (WHERE t.status <> 'PUBLISHED') AS draft_tests,
                       COALESCE((
                           SELECT COUNT(*)
                           FROM user_mock_test_attempts a
                           JOIN mock_test_items mt ON mt.id = a.test_id
                           WHERE mt.vol_id = c.id
                       ), 0) AS attempt_count
                FROM mock_test_collections c
                LEFT JOIN mock_test_items t ON t.vol_id = c.id
                """ + whereClause + """
                GROUP BY c.id, c.name, c.description, c.release_year, c.badge_color, c.display_order, c.is_visible_to_students
                ORDER BY c.display_order ASC, c.release_year DESC NULLS LAST, c.id ASC
                """;
        return jdbc.query(sql, (rs, rowNum) -> new MockTestCollectionDto(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getObject("release_year") != null ? rs.getInt("release_year") : null,
                rs.getString("badge_color"),
                rs.getInt("display_order"),
                rs.getBoolean("is_visible_to_students"),
                rs.getInt("total_tests"),
                rs.getInt("published_tests"),
                rs.getInt("draft_tests"),
                rs.getInt("attempt_count")
        ));
    }

    @Transactional
    public MockTestCollectionDto createCollection(MockTestCollectionUpsertRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên bộ sưu tập không được để trống.");
        }
        String rawId = (request.id() != null && !request.id().isBlank()) ? request.id() : request.name();
        String slugId = normalizeCollectionId(rawId);
        Integer exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class, slugId);
        if (exists != null && exists > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mã bộ sưu tập \"" + slugId + "\" đã tồn tại.");
        }
        String name = normalizeWhitespace(request.name());
        String desc = request.description() != null ? request.description().trim() : "";
        String badge = normalizeBadgeColor(request.badgeColor());
        int order = request.displayOrder() != null ? request.displayOrder() : 10;
        boolean visible = request.visibleToStudents() == null || request.visibleToStudents();

        jdbc.update("""
                INSERT INTO mock_test_collections
                    (id, name, description, release_year, badge_color, display_order, is_visible_to_students)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, slugId, name, desc, request.releaseYear(), badge, order, visible);

        return findCollection(slugId);
    }

    @Transactional
    public MockTestCollectionDto updateCollection(String id, MockTestCollectionUpsertRequest request) {
        if (id == null || id.isBlank() || request == null || request.name() == null || request.name().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thông tin bộ sưu tập không hợp lệ.");
        }
        String name = normalizeWhitespace(request.name());
        String desc = request.description() != null ? request.description().trim() : "";
        String badge = normalizeBadgeColor(request.badgeColor());
        int order = request.displayOrder() != null ? request.displayOrder() : 10;
        boolean visible = request.visibleToStudents() == null || request.visibleToStudents();

        int updated = jdbc.update("""
                UPDATE mock_test_collections
                SET name = ?, description = ?, release_year = ?, badge_color = ?,
                    display_order = ?, is_visible_to_students = ?, updated_at = now()
                WHERE id = ?
                """, name, desc, request.releaseYear(), badge, order, visible, id.trim());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bộ sưu tập.");
        }
        return findCollection(id.trim());
    }

    @Transactional
    public void deleteCollection(String id, String moveTestsToVolId) {
        if (id == null || id.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã bộ sưu tập không hợp lệ.");
        }
        String trimmedId = id.trim();
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM mock_test_items WHERE vol_id = ?", Integer.class, trimmedId);
        int linkedTests = count != null ? count : 0;
        if (linkedTests > 0) {
            if (moveTestsToVolId == null || moveTestsToVolId.isBlank() || trimmedId.equals(moveTestsToVolId.trim())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Bộ sưu tập đang chứa " + linkedTests + " đề thi. Vui lòng chọn bộ sưu tập đích để chuyển đề trước khi xóa.");
            }
            String target = moveTestsToVolId.trim();
            Integer targetExists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class, target);
            if (targetExists == null || targetExists == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bộ sưu tập đích không tồn tại.");
            }
            jdbc.update("UPDATE mock_test_items SET vol_id = ?, version = version + 1, updated_at = now() WHERE vol_id = ?", target, trimmedId);
        }
        int deleted = jdbc.update("DELETE FROM mock_test_collections WHERE id = ?", trimmedId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bộ sưu tập.");
        }
    }

    private MockTestCollectionDto findCollection(String id) {
        return listAllCollections().stream()
                .filter(c -> c.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bộ sưu tập."));
    }

    private void ensureCollectionExists(String volId) {
        if (volId == null || volId.isBlank()) return;
        String clean = volId.trim();
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM mock_test_collections WHERE id = ?", Integer.class, clean);
        if (existing != null && existing > 0) return;
        String label = switch (clean) {
            case "vol1", "ets2024" -> "ETS 2024";
            case "vol2", "ets2023" -> "ETS 2023";
            case "vol3", "ets2022" -> "ETS 2022";
            default -> clean.toUpperCase(Locale.ROOT);
        };
        Integer year = null;
        try {
            year = Integer.valueOf(inferYear(clean, clean));
        } catch (Exception ignored) {}
        jdbc.update("""
                INSERT INTO mock_test_collections (id, name, description, release_year, badge_color, display_order, is_visible_to_students)
                VALUES (?, ?, ?, ?, 'blue', 10, true)
                ON CONFLICT (id) DO NOTHING
                """, clean, label, "Bộ sưu tập đề thi thử TOEIC.", year);
    }

    private String normalizeCollectionId(String raw) {
        String slug = raw.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "_")
                .replaceAll("^_+|_+$", "");
        return slug.isBlank() ? "col_" + System.currentTimeMillis() : slug.substring(0, Math.min(slug.length(), 60));
    }

    private String normalizeBadgeColor(String color) {
        if (color == null) return "blue";
        String c = color.trim().toLowerCase(Locale.ROOT);
        return List.of("blue", "indigo", "emerald", "amber", "rose", "violet", "slate").contains(c) ? c : "blue";
    }

    public MockTestScoringConfigDto getScoringConfig() {
        List<MockTestScoringConfigDto> rows = jdbc.query("""
                SELECT scoring_mode, points_per_correct, listening_max_score, reading_max_score,
                       total_max_score, listening_conversion::text AS lc_json,
                       reading_conversion::text AS rc_json, updated_at
                FROM mock_test_scoring_config
                WHERE id = 1
                """, (rs, rowNum) -> new MockTestScoringConfigDto(
                rs.getString("scoring_mode"),
                rs.getInt("points_per_correct"),
                rs.getInt("listening_max_score"),
                rs.getInt("reading_max_score"),
                rs.getInt("total_max_score"),
                parseScoreTable(rs.getString("lc_json"), true),
                parseScoreTable(rs.getString("rc_json"), false),
                rs.getTimestamp("updated_at") != null ? rs.getTimestamp("updated_at").toInstant() : java.time.Instant.now()
        ));
        if (!rows.isEmpty()) {
            return rows.getFirst();
        }
        return new MockTestScoringConfigDto(
                "FIXED_5_PT",
                5,
                495,
                495,
                990,
                defaultEtsConversion(true),
                defaultEtsConversion(false),
                java.time.Instant.now()
        );
    }

    @Transactional
    public MockTestScoringConfigDto updateScoringConfig(MockTestScoringConfigDto req) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cấu hình thang điểm không hợp lệ.");
        }
        String mode = "ETS_CONVERSION_TABLE".equalsIgnoreCase(req.scoringMode())
                ? "ETS_CONVERSION_TABLE"
                : "FIXED_5_PT";
        int pts = Math.max(1, Math.min(20, req.pointsPerCorrect() > 0 ? req.pointsPerCorrect() : 5));
        int lcMax = Math.max(100, Math.min(500, req.listeningMaxScore() > 0 ? req.listeningMaxScore() : 495));
        int rcMax = Math.max(100, Math.min(500, req.readingMaxScore() > 0 ? req.readingMaxScore() : 495));
        int totalMax = Math.max(200, Math.min(1000, req.totalMaxScore() > 0 ? req.totalMaxScore() : (lcMax + rcMax)));

        List<Integer> lcTable = sanitizeConversionTable(req.listeningConversion(), true, lcMax);
        List<Integer> rcTable = sanitizeConversionTable(req.readingConversion(), false, rcMax);
        String lcJson = toJson(lcTable);
        String rcJson = toJson(rcTable);

        jdbc.update("""
                INSERT INTO mock_test_scoring_config
                    (id, scoring_mode, points_per_correct, listening_max_score, reading_max_score, total_max_score, listening_conversion, reading_conversion, updated_at)
                VALUES (1, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, now())
                ON CONFLICT (id) DO UPDATE SET
                    scoring_mode = EXCLUDED.scoring_mode,
                    points_per_correct = EXCLUDED.points_per_correct,
                    listening_max_score = EXCLUDED.listening_max_score,
                    reading_max_score = EXCLUDED.reading_max_score,
                    total_max_score = EXCLUDED.total_max_score,
                    listening_conversion = EXCLUDED.listening_conversion,
                    reading_conversion = EXCLUDED.reading_conversion,
                    updated_at = now()
                """, mode, pts, lcMax, rcMax, totalMax, lcJson, rcJson);

        return getScoringConfig();
    }

    @Transactional
    public void deleteSubmission(UUID submissionId) {
        if (submissionId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã bài nộp không hợp lệ.");
        }
        int deleted = jdbc.update("DELETE FROM user_mock_test_attempts WHERE id = ?", submissionId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bài nộp để xóa.");
        }
    }

    @Transactional
    public void clearUserAttempts(int testId, UUID userId) {
        if (userId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để xóa lịch sử làm bài.");
        }
        jdbc.update("DELETE FROM user_mock_test_attempts WHERE test_id = ? AND user_id = ?", testId, userId);
    }

    private List<Map<String, Object>> extractTopKeyVocabFromImport(
            List<MockTestImportRequest.MockTestImportQuestionItem> questions,
            int limit) {
        if (questions == null || questions.isEmpty() || limit <= 0) {
            return List.of();
        }
        Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
        for (MockTestImportRequest.MockTestImportQuestionItem q : questions) {
            if (q == null || q.vocabList() == null) continue;
            for (Map<String, Object> raw : q.vocabList()) {
                if (raw == null) continue;
                Object wordObj = raw.get("word");
                String word = wordObj != null ? String.valueOf(wordObj).trim() : "";
                if (word.isBlank()) continue;
                String dedupeKey = word.toLowerCase(Locale.ROOT);
                if (unique.containsKey(dedupeKey)) continue;
                unique.put(dedupeKey, raw);
                if (unique.size() >= limit) {
                    return new ArrayList<>(unique.values());
                }
            }
        }
        return new ArrayList<>(unique.values());
    }

    private List<Integer> parseScoreTable(String json, boolean listening) {
        if (json == null || json.isBlank()) return defaultEtsConversion(listening);
        try {
            List<Integer> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            return sanitizeConversionTable(parsed, listening, 495);
        } catch (Exception e) {
            return defaultEtsConversion(listening);
        }
    }

    private List<Integer> sanitizeConversionTable(List<Integer> raw, boolean listening, int maxCap) {
        List<Integer> fallback = defaultEtsConversion(listening);
        List<Integer> out = new ArrayList<>(101);
        for (int i = 0; i <= 100; i++) {
            int val = (raw != null && i < raw.size() && raw.get(i) != null) ? raw.get(i) : fallback.get(i);
            int snapped = Math.max(5, Math.min(maxCap, Math.round(val / 5f) * 5));
            out.add(snapped);
        }
        return out;
    }

    private List<Integer> defaultEtsConversion(boolean listening) {
        if (listening) {
            return List.of(
                    5, 5, 5, 5, 5, 5, 5, 10, 15, 20,
                    25, 30, 35, 40, 45, 50, 55, 60, 65, 70,
                    75, 80, 85, 90, 95, 100, 105, 110, 115, 120,
                    125, 135, 140, 145, 150, 155, 160, 165, 170, 175,
                    180, 185, 190, 195, 200, 205, 215, 220, 225, 230,
                    235, 240, 245, 255, 260, 265, 270, 275, 280, 285,
                    295, 300, 305, 310, 315, 325, 330, 335, 340, 345,
                    350, 360, 365, 370, 375, 380, 390, 395, 400, 405,
                    410, 420, 425, 430, 435, 440, 450, 455, 460, 465,
                    470, 475, 480, 485, 490, 495, 495, 495, 495, 495,
                    495
            );
        }
        return List.of(
                5, 5, 5, 5, 5, 5, 5, 5, 5, 5,
                10, 15, 20, 25, 30, 35, 40, 45, 50, 55,
                60, 65, 70, 75, 80, 85, 90, 95, 100, 105,
                110, 115, 120, 125, 130, 135, 140, 145, 150, 155,
                160, 165, 170, 175, 180, 185, 190, 195, 200, 205,
                210, 215, 220, 225, 230, 235, 240, 245, 250, 255,
                260, 265, 270, 275, 280, 285, 290, 295, 300, 305,
                310, 315, 320, 325, 330, 335, 340, 345, 350, 355,
                360, 365, 370, 375, 380, 385, 395, 400, 405, 415,
                420, 430, 435, 445, 455, 460, 470, 480, 485, 490,
                495
        );
    }

    private Map<String, String> parseMap(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            com.fasterxml.jackson.databind.JsonNode root = objectMapper.readTree(json);
            if (root == null || root.isNull()) return Collections.emptyMap();
            Map<String, String> out = new LinkedHashMap<>();
            if (root.isObject()) {
                root.fields().forEachRemaining(entry -> {
                    if (entry.getValue() != null && !entry.getValue().isNull()) {
                        out.put(entry.getKey(), entry.getValue().asText());
                    }
                });
                return out;
            }
            if (root.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode item : root) {
                    if (item != null && item.isObject()) {
                        String id = item.path("id").asText("").trim();
                        String text = item.path("text").asText("");
                        if (!id.isBlank()) {
                            out.put(id, text);
                        }
                    }
                }
                return out;
            }
            return Collections.emptyMap();
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private List<Map<String, Object>> parseList(String json) {
        if (json == null || json.isBlank()) return Collections.emptyList();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private void publishMockTestVocabExtraction(
            int testId,
            String title,
            List<Map<String, Object>> keyVocab,
            List<MockTestImportRequest.MockTestImportQuestionItem> items) {
        if (eventPublisher == null || vocabularyExtractionService == null) {
            return;
        }
        List<VocabularyExtractionService.ExtractedWord> extracted = new ArrayList<>();
        if (keyVocab != null && !keyVocab.isEmpty()) {
            extracted.addAll(vocabularyExtractionService.extractFromMapList(keyVocab, null));
        }
        if (items != null) {
            for (MockTestImportRequest.MockTestImportQuestionItem item : items) {
                if (item.vocabList() == null || item.vocabList().isEmpty()) continue;
                String context = item.passage() != null && !item.passage().isBlank()
                        ? item.passage()
                        : item.questionText();
                extracted.addAll(vocabularyExtractionService.extractFromMapList(item.vocabList(), context));
            }
        }
        if (!extracted.isEmpty()) {
            eventPublisher.publishEvent(new VocabularyExtractionRequestedEvent(
                    VocabularyExtractionService.SOURCE_MOCK_TEST,
                    String.valueOf(testId),
                    title,
                    extracted
            ));
        }
    }
}
