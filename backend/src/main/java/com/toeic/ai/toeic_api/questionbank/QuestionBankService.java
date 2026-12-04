package com.toeic.ai.toeic_api.questionbank;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuestionBankService {
    private static final Logger log = LoggerFactory.getLogger(QuestionBankService.class);
    private static final Set<String> PARTS = Set.of(
            "PART_1", "PART_2", "PART_3", "PART_4", "PART_5", "PART_6", "PART_7", "GRAMMAR", "VOCABULARY");
    private static final Set<String> DIFFICULTIES = Set.of(
            "450-550", "550-650", "650-750", "750-850", "850-900+");
    private static final Set<String> STATUSES = Set.of("DRAFT", "PUBLISHED");
    private static final int MAX_BULK_IDS = 500;

    private final JdbcTemplate jdbc;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public QuestionBankService(JdbcTemplate jdbc) {
        this(jdbc, null);
    }

    @Autowired
    public QuestionBankService(JdbcTemplate jdbc, @Autowired(required = false) AuditLogService auditLogService) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
    }

    public record UploadedMedia(String url, String fileName, long sizeBytes, String contentType) {}

    public record BulkItemOutcome(long id, String status, String reason) {}

    public record BulkActionResult(int total, int successCount, int skippedCount, int failedCount, List<BulkItemOutcome> items) {}

    public record ApproveBySourceResult(String sourceType, String sourceId, int updatedCount) {}

    public record HashBackfillResult(boolean dryRun, int scanned, int missingOrChanged, int updated) {}

    public record LegacyGroupCandidate(Integer testId, String part, String stimulusHash, int startNum, int endNum, List<Long> questionIds, boolean certain, String reason) {}

    public record LegacyGroupBackfillPreviewResult(int ungroupedQuestions, List<LegacyGroupCandidate> certainGroups, List<LegacyGroupCandidate> uncertainGroups) {}

    public record StimulusUpdateRequest(String passage, String bilingualPassage, String audioUrl, String imageUrl, String transcript, String translation) {}

    public record StimulusDto(long id, String part, String passage, String bilingualPassage, String audioUrl, String imageUrl, String transcript, String translation, String stimulusHash) {}

    @Transactional
    public UploadedMedia uploadMedia(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn file media.");
        }
        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String extension = originalName.substring(Math.max(originalName.lastIndexOf('.'), 0) + 1)
                .trim().toLowerCase(Locale.ROOT);
        Map<String, String> supportedTypes = Map.of(
                "jpg", "image/jpeg", "jpeg", "image/jpeg", "png", "image/png", "webp", "image/webp",
                "mp3", "audio/mpeg", "wav", "audio/wav", "m4a", "audio/mp4");
        String contentType = supportedTypes.get(extension);
        if (contentType == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Chỉ hỗ trợ ảnh JPG, PNG, WEBP và audio MP3, WAV, M4A.");
        }
        long maxSize = contentType.startsWith("image/") ? 10L * 1024 * 1024 : 25L * 1024 * 1024;
        if (file.getSize() > maxSize) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    contentType.startsWith("image/") ? "Ảnh không được vượt quá 10 MB." : "Audio không được vượt quá 25 MB.");
        }
        try {
            UUID id = UUID.randomUUID();
            String safeName = originalName.replaceAll("[\\r\\n\\\\/]", "_");
            if (safeName.length() > 255) safeName = safeName.substring(safeName.length() - 255);
            jdbc.update("""
                    INSERT INTO media_assets (id, storage_key, original_name, content_type, size_bytes, content)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, id, "question-bank/" + id + "." + extension, safeName,
                    contentType, file.getSize(), file.getBytes());
            return new UploadedMedia("/api/media-assets/" + id, safeName, file.getSize(), contentType);
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không đọc được file media đã chọn.", exception);
        }
    }

    @Transactional
    public void syncFromImportItem(JsonNode data) {
        List<QuestionBankOption> options = new ArrayList<>();
        JsonNode importedOptions = data.path("options");
        if (importedOptions.isArray()) {
            importedOptions.forEach(option -> options.add(new QuestionBankOption(
                    option.path("id").asText(), option.path("text").asText(),
                    option.path("isCorrect").asBoolean(option.path("id").asText().equalsIgnoreCase(data.path("correctAnswer").asText())))));
        }
        String code = data.path("code").asText("");
        if (!code.isBlank() && Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM toeic_question_bank WHERE external_code = ? AND deleted_at IS NULL)", Boolean.class, code))) {
            return;
        }
        String importedDifficulty = data.path("difficulty").asText("650-750").toUpperCase(Locale.ROOT);
        String difficulty = switch (importedDifficulty) {
            case "EASY" -> "550-650";
            case "MEDIUM" -> "650-750";
            case "HARD" -> "750-850";
            default -> importedDifficulty;
        };
        createQuestionInternal(new QuestionBankQuestionRequest(
                code.isBlank() ? null : code,
                data.path("part").asText(),
                data.path("questionText").asText(),
                data.path("passage").asText(null),
                data.path("imageUrl").asText(null),
                data.path("audioUrl").asText(null),
                options,
                data.path("correctAnswer").asText(),
                data.path("skill").asText(),
                difficulty,
                data.path("explanation").asText(null),
                data.path("status").asText("DRAFT")),
                "IMPORT", null, null, null, false, "DRAFT", null);
    }

    @Transactional
    public void syncFromListeningImportItem(JsonNode data) {
        JsonNode questions = data.path("questions");
        if (questions.isArray()) {
            questions.forEach(question -> syncListeningQuestion(data, question));
        } else if (data.has("question") || data.has("questionText")) {
            syncListeningQuestion(data, data);
        }
    }

    private void syncListeningQuestion(JsonNode parent, JsonNode source) {
        String part = source.path("part").asText(parent.path("part").asText(""));
        String questionText = firstText(source, "questionText", "question", "fullTranscript", "transcript");
        if (questionText.isBlank()) questionText = firstText(parent, "questionText", "question", "fullTranscript", "transcript");
        String answer = firstText(source, "correctAnswer", "answer").toUpperCase(Locale.ROOT);
        List<QuestionBankOption> options = new ArrayList<>();
        JsonNode optionsNode = source.path("options");
        if (optionsNode.isObject()) {
            optionsNode.fields().forEachRemaining(entry -> options.add(new QuestionBankOption(
                    entry.getKey().toUpperCase(Locale.ROOT), entry.getValue().asText(), entry.getKey().equalsIgnoreCase(answer))));
        } else if (optionsNode.isArray()) {
            optionsNode.forEach(option -> options.add(new QuestionBankOption(
                    option.path("id").asText(), option.path("text").asText(),
                    option.path("isCorrect").asBoolean(option.path("id").asText().equalsIgnoreCase(answer)))));
        }
        if (questionText.isBlank() || answer.isBlank() || options.size() < 2) return;
        String partValue = part.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        if (partValue.matches("[1-4]")) partValue = "PART_" + partValue;
        if (!partValue.matches("PART_[1-4]")) return;
        String imageUrl = firstText(source, "imageUrl", "imageURL");
        if (imageUrl.isBlank()) imageUrl = firstText(parent, "imageUrl", "imageURL");
        String audioUrl = firstText(source, "audioUrl", "audioURL");
        if (audioUrl.isBlank()) audioUrl = firstText(parent, "audioUrl", "audioURL");
        String passage = firstText(source, "passage", "transcript", "fullTranscript");
        if (passage.isBlank()) passage = firstText(parent, "passage", "transcript", "fullTranscript");
        String parentCode = firstText(parent, "code", "id", "title");
        String questionCode = firstText(source, "code", "questionNumber", "id");
        String code = (parentCode.isBlank() ? "LISTENING" : parentCode) + "-"
                + (questionCode.isBlank()
                        ? partValue + "-" + Integer.toUnsignedString(questionText.hashCode(), 36)
                        : questionCode);
        code = code.replaceAll("[^A-Za-z0-9_-]", "-");
        if (code.length() > 120) code = code.substring(code.length() - 120);
        String difficulty = firstText(source, "difficulty");
        if (!DIFFICULTIES.contains(difficulty.toUpperCase(Locale.ROOT))) difficulty = "650-750";
        String explanation = firstText(source, "explanation", "trapNote");
        var normalized = objectMapper.createObjectNode();
        normalized.put("part", partValue);
        normalized.put("questionText", questionText);
        normalized.put("correctAnswer", answer);
        normalized.set("options", objectMapper.valueToTree(options.stream()
                .map(option -> Map.of("id", option.id(), "text", option.text(), "isCorrect", option.isCorrect())).toList()));
        normalized.put("skill", "Listening (Nghe hiểu)");
        normalized.put("difficulty", difficulty);
        normalized.put("imageUrl", imageUrl);
        normalized.put("audioUrl", audioUrl);
        normalized.put("passage", passage);
        normalized.put("code", code);
        normalized.put("explanation", explanation);
        normalized.put("status", "PUBLISHED");
        syncFromImportItem(normalized);
    }

    private String firstText(JsonNode data, String... fields) {
        for (String field : fields) {
            String value = data.path(field).asText("").trim();
            if (!value.isBlank()) return value;
        }
        return "";
    }

    public List<QuestionBankQuestion> listQuestions() {
        return listQuestions(null, null, null, null, false, false, null);
    }

    public List<QuestionBankQuestion> listQuestions(
            String origin,
            String approvalStatus,
            String sourceStatus,
            String part,
            boolean includeDeleted,
            boolean duplicatesOnly,
            String keyword) {
        StringBuilder sql = new StringBuilder("""
                SELECT q.id, q.external_code, q.part, q.question_text, q.passage, q.bilingual_passage,
                       q.audio_url, q.image_url, q.options::text AS options_json,
                       q.option_translations::text AS option_translations_json, q.correct_answer,
                       q.explanation, q.transcript, q.translation, q.question_translation, q.trap_note,
                       q.vocab_list::text AS vocab_json, q.difficulty, q.source_difficulty, q.source_audio_path, q.source_image_path,
                       q.status, q.skill, q.created_at::text AS created_at,
                       q.approval_status, q.origin, q.source_type, q.source_id, q.source_status,
                       q.auto_generated, q.edited_by_admin, q.version, q.parent_question_id,
                       q.is_current, q.stimulus_id, q.group_order, q.content_hash, q.deleted_at::text AS deleted_at,
                       EXISTS (
                           SELECT 1 FROM mock_test_question_links l
                           JOIN mock_test_items m ON m.id = l.test_id
                           WHERE l.question_id = q.id AND m.status = 'PUBLISHED'
                           UNION ALL
                           SELECT 1 FROM user_mock_test_answers a WHERE a.question_id = q.id
                           UNION ALL
                           SELECT 1 FROM mock_test_question_links l
                           JOIN user_mock_test_attempts att ON att.test_id = l.test_id
                           WHERE l.question_id = q.id
                       ) AS is_locked
                FROM toeic_question_bank q
                WHERE q.status <> 'ARCHIVED' AND q.is_current = TRUE
                """);
        List<Object> params = new ArrayList<>();
        if (!includeDeleted) {
            sql.append(" AND q.deleted_at IS NULL");
        }
        if (origin != null && !origin.isBlank()) {
            sql.append(" AND q.origin = ?");
            params.add(origin.trim().toUpperCase(Locale.ROOT));
        }
        if (approvalStatus != null && !approvalStatus.isBlank()) {
            sql.append(" AND q.approval_status = ?");
            params.add(approvalStatus.trim().toUpperCase(Locale.ROOT));
        }
        if (sourceStatus != null && !sourceStatus.isBlank()) {
            sql.append(" AND q.source_status = ?");
            params.add(sourceStatus.trim().toUpperCase(Locale.ROOT));
        }
        if (part != null && !part.isBlank()) {
            sql.append(" AND q.part = ?");
            params.add(toDatabasePart(part));
        }
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (lower(q.question_text) LIKE ? OR lower(COALESCE(q.external_code,'')) LIKE ? OR lower(COALESCE(q.passage,'')) LIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        if (duplicatesOnly) {
            sql.append("""
                     AND q.content_hash IS NOT NULL
                     AND q.content_hash IN (
                         SELECT content_hash FROM toeic_question_bank
                         WHERE deleted_at IS NULL AND is_current = TRUE AND content_hash IS NOT NULL
                         GROUP BY content_hash HAVING count(*) > 1
                     )
                    """);
        }
        sql.append(" ORDER BY q.created_at DESC, q.id DESC");
        return jdbc.query(sql.toString(), this::mapQuestion, params.toArray());
    }

    @Transactional
    public QuestionBankQuestion createQuestion(QuestionBankQuestionRequest request) {
        return createQuestion(request, null);
    }

    @Transactional
    public QuestionBankQuestion createQuestion(QuestionBankQuestionRequest request, UUID adminId) {
        // Admin manual creation defaults to origin=MANUAL and approval_status=APPROVED
        return createQuestionInternal(request, "MANUAL", null, null, null, false, "APPROVED", adminId);
    }

    private QuestionBankQuestion createQuestionInternal(
            QuestionBankQuestionRequest request,
            String origin,
            String sourceType,
            String sourceId,
            String sourceItemKey,
            boolean autoGenerated,
            String approvalStatus,
            UUID adminId) {
        validateRequest(request);
        String dbPart = toDatabasePart(request.part());
        Map<String, String> optsMap = optionsMap(request.options());
        String correct = request.correctAnswer().trim().toUpperCase(Locale.ROOT);
        String contentHash = QuestionBankHashUtil.computeContentHash(
                dbPart, request.passage(), null, request.questionText(), optsMap, correct, request.audioUrl(), request.imageUrl());

        Long id = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank (
                    external_code, part, question_text, passage, audio_url, image_url, options,
                    correct_answer, explanation, difficulty, status, skill,
                    origin, source_type, source_id, source_item_key, source_status,
                    auto_generated, edited_by_admin, approval_status, content_hash, version, is_current
                ) VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, FALSE, ?, ?, 1, TRUE)
                RETURNING id
                """, Long.class,
                blankToNull(request.code()), dbPart, request.questionText().trim(),
                blankToNull(request.passage()), blankToNull(request.audioUrl()), blankToNull(request.imageUrl()),
                writeJson(optsMap), correct,
                blankToNull(request.explanation()), toDatabaseDifficulty(request.difficulty()),
                request.status().toUpperCase(Locale.ROOT), request.skill().trim(),
                origin, sourceType, sourceId, sourceItemKey,
                autoGenerated, approvalStatus, contentHash);

        if (blankToNull(request.code()) == null && id != null) {
            jdbc.update("UPDATE toeic_question_bank SET external_code = ? WHERE id = ?",
                    generatedCode(request.part(), id), id);
        }
        recordAudit(adminId, "QB_QUESTION_CREATE", id == null ? null : String.valueOf(id),
                "Created question " + id + " origin=" + origin);
        return getQuestion(Objects.requireNonNull(id));
    }

    @Transactional
    public QuestionBankQuestion updateQuestion(long id, QuestionBankQuestionRequest request) {
        return updateQuestion(id, request, null);
    }

    @Transactional
    public QuestionBankQuestion updateQuestion(long id, QuestionBankQuestionRequest request, UUID adminId) {
        validateRequest(request);
        QuestionBankQuestion existing = getQuestion(id);
        if (existing == null || existing.deletedAt() != null || "ARCHIVED".equalsIgnoreCase(existing.status())) {
            throw notFound(id);
        }

        String newPart = toDatabasePart(request.part());
        String oldPart = toDatabasePart(existing.part());
        Map<String, String> newOpts = optionsMap(request.options());
        Map<String, String> oldOpts = optionsMap(existing.options());
        String newCorrect = request.correctAnswer().trim().toUpperCase(Locale.ROOT);
        boolean coreChanged = !Objects.equals(oldPart, newPart)
                || !Objects.equals(blankToNull(existing.questionText()), blankToNull(request.questionText()))
                || !Objects.equals(blankToNull(existing.passage()), blankToNull(request.passage()))
                || !Objects.equals(blankToNull(existing.audioUrl()), blankToNull(request.audioUrl()))
                || !Objects.equals(blankToNull(existing.imageUrl()), blankToNull(request.imageUrl()))
                || !Objects.equals(existing.correctAnswer(), newCorrect)
                || !Objects.equals(oldOpts, newOpts);

        if (coreChanged && isQuestionLocked(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Câu hỏi #" + id + " đang bị khóa (thuộc đề đã xuất bản hoặc đã có bài làm). "
                            + "Vui lòng tạo phiên bản mới qua POST /api/admin/question-bank/questions/" + id + "/new-version.");
        }

        String newHash = coreChanged
                ? QuestionBankHashUtil.computeContentHash(
                        newPart, request.passage(), existing.transcript(), request.questionText(),
                        newOpts, newCorrect, request.audioUrl(), request.imageUrl())
                : existing.contentHash();

        int updated = jdbc.update("""
                UPDATE toeic_question_bank
                SET part = ?, question_text = ?, passage = ?, audio_url = ?, image_url = ?,
                    options = ?::jsonb, correct_answer = ?, explanation = ?, difficulty = ?,
                    status = ?, skill = ?,
                    edited_by_admin = CASE WHEN ? THEN TRUE ELSE edited_by_admin END,
                    content_hash = ?,
                    updated_at = now()
                WHERE id = ? AND status <> 'ARCHIVED' AND deleted_at IS NULL
                """,
                newPart, request.questionText().trim(),
                blankToNull(request.passage()), blankToNull(request.audioUrl()), blankToNull(request.imageUrl()),
                writeJson(newOpts), newCorrect,
                blankToNull(request.explanation()), toDatabaseDifficulty(request.difficulty()),
                request.status().toUpperCase(Locale.ROOT), request.skill().trim(),
                coreChanged, newHash, id);
        if (updated == 0) {
            throw notFound(id);
        }
        recordAudit(adminId, "QB_QUESTION_UPDATE", String.valueOf(id),
                "Updated question " + id + " coreChanged=" + coreChanged);
        return getQuestion(id);
    }

    @Transactional
    public QuestionBankQuestion createNewVersion(long id, QuestionBankQuestionRequest request, UUID adminId) {
        List<Map<String, Object>> lockedRows = jdbc.queryForList("""
                SELECT id, external_code, part, question_text, passage, audio_url, image_url,
                       options::text AS options_json, correct_answer, explanation,
                       difficulty, status, skill,
                       version, origin, source_type, source_id, source_item_key,
                       source_status, auto_generated, approval_status, stimulus_id, group_order,
                       bilingual_passage, transcript, translation, question_translation, trap_note,
                       vocab_list::text AS vocab_json, option_translations::text AS opt_tr_json
                FROM toeic_question_bank
                WHERE id = ? AND deleted_at IS NULL
                FOR UPDATE
                """, id);
        if (lockedRows.isEmpty()) {
            throw notFound(id);
        }
        Map<String, Object> oldRow = lockedRows.getFirst();
        if (request != null) {
            validateRequest(request);
        }
        int oldVersion = ((Number) oldRow.getOrDefault("version", 1)).intValue();
        int nextVersion = oldVersion + 1;
        String effectivePart = request != null ? toDatabasePart(request.part()) : String.valueOf(oldRow.get("part"));
        String oldCode = oldRow.get("external_code") != null ? String.valueOf(oldRow.get("external_code")) : generatedCode(effectivePart, id);
        String newCode = buildVersionedExternalCode(oldCode, nextVersion);

        jdbc.update("UPDATE toeic_question_bank SET is_current = FALSE, updated_at = now() WHERE id = ?", id);

        String dbPart = effectivePart;
        Map<String, String> optsMap = request != null
                ? optionsMap(request.options())
                : parseOptions(oldRow.get("options_json") != null ? String.valueOf(oldRow.get("options_json")) : "{}");
        String correct = (request != null ? request.correctAnswer() : String.valueOf(oldRow.get("correct_answer")))
                .trim().toUpperCase(Locale.ROOT);
        String questionText = request != null
                ? request.questionText().trim()
                : String.valueOf(oldRow.get("question_text")).trim();
        String passage = request != null ? blankToNull(request.passage()) : blankToNull(oldRow.get("passage") != null ? String.valueOf(oldRow.get("passage")) : null);
        String audioUrl = request != null ? blankToNull(request.audioUrl()) : blankToNull(oldRow.get("audio_url") != null ? String.valueOf(oldRow.get("audio_url")) : null);
        String imageUrl = request != null ? blankToNull(request.imageUrl()) : blankToNull(oldRow.get("image_url") != null ? String.valueOf(oldRow.get("image_url")) : null);
        String explanation = request != null ? blankToNull(request.explanation()) : blankToNull(oldRow.get("explanation") != null ? String.valueOf(oldRow.get("explanation")) : null);
        String difficulty = request != null ? toDatabaseDifficulty(request.difficulty()) : String.valueOf(oldRow.getOrDefault("difficulty", "MEDIUM"));
        String status = request != null ? request.status().toUpperCase(Locale.ROOT) : String.valueOf(oldRow.getOrDefault("status", "ACTIVE"));
        String skill = request != null ? request.skill().trim() : String.valueOf(oldRow.getOrDefault("skill", "GRAMMAR")).trim();
        String transcript = oldRow.get("transcript") != null ? String.valueOf(oldRow.get("transcript")) : null;
        String contentHash = QuestionBankHashUtil.computeContentHash(
                dbPart, passage, transcript, questionText, optsMap, correct, audioUrl, imageUrl);

        Long newId = jdbc.queryForObject("""
                INSERT INTO toeic_question_bank (
                    external_code, part, question_text, passage, bilingual_passage,
                    audio_url, image_url, options, option_translations, correct_answer,
                    explanation, transcript, translation, question_translation, trap_note,
                    vocab_list, difficulty, status, skill,
                    origin, source_type, source_id, source_item_key, source_status,
                    auto_generated, edited_by_admin, approval_status,
                    stimulus_id, group_order, content_hash, version, parent_question_id, is_current
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?::jsonb, ?::jsonb, ?,
                    ?, ?, ?, ?, ?,
                    ?::jsonb, ?, ?, ?,
                    ?, ?, ?, ?, ?,
                    ?, TRUE, ?,
                    ?, ?, ?, ?, ?, TRUE
                )
                RETURNING id
                """, Long.class,
                newCode, dbPart, questionText, passage,
                oldRow.get("bilingual_passage"),
                audioUrl, imageUrl,
                writeJson(optsMap),
                oldRow.get("opt_tr_json") != null ? String.valueOf(oldRow.get("opt_tr_json")) : "{}",
                correct,
                explanation, transcript, oldRow.get("translation"),
                oldRow.get("question_translation"), oldRow.get("trap_note"),
                oldRow.get("vocab_json") != null ? String.valueOf(oldRow.get("vocab_json")) : "[]",
                difficulty,
                status,
                skill,
                oldRow.get("origin"), oldRow.get("source_type"), oldRow.get("source_id"), oldRow.get("source_item_key"),
                oldRow.getOrDefault("source_status", "ACTIVE"),
                Boolean.TRUE.equals(oldRow.get("auto_generated")),
                oldRow.getOrDefault("approval_status", "APPROVED"),
                oldRow.get("stimulus_id"), oldRow.getOrDefault("group_order", 0),
                contentHash, nextVersion, id);

        recordAudit(adminId, "QB_QUESTION_NEW_VERSION", newId == null ? null : String.valueOf(newId),
                "Created version " + nextVersion + " from question " + id);
        return getQuestion(Objects.requireNonNull(newId));
    }

    public static String buildVersionedExternalCode(String existingCode, int nextVersion) {
        String base = existingCode == null || existingCode.isBlank()
                ? "QB"
                : existingCode.replaceFirst("~v\\d+$", "");
        String suffix = "~v" + nextVersion;
        if (base.length() + suffix.length() > 128) {
            base = base.substring(0, 128 - suffix.length());
        }
        return base + suffix;
    }

    public boolean isQuestionLocked(long id) {
        Boolean locked = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM mock_test_question_links l
                    JOIN mock_test_items m ON m.id = l.test_id
                    WHERE l.question_id = ? AND m.status = 'PUBLISHED'
                    UNION ALL
                    SELECT 1 FROM user_mock_test_answers WHERE question_id = ?
                    UNION ALL
                    SELECT 1 FROM mock_test_question_links l
                    JOIN user_mock_test_attempts a ON a.test_id = l.test_id
                    WHERE l.question_id = ?
                )
                """, Boolean.class, id, id, id);
        return Boolean.TRUE.equals(locked);
    }

    @Transactional
    public QuestionBankQuestion approveQuestion(long id, UUID adminId) {
        int updated = jdbc.update("""
                UPDATE toeic_question_bank
                SET approval_status = 'APPROVED', updated_at = now()
                WHERE id = ? AND deleted_at IS NULL
                """, id);
        if (updated == 0) throw notFound(id);
        recordAudit(adminId, "QB_QUESTION_APPROVE", String.valueOf(id), "Approved question " + id);
        return getQuestion(id);
    }

    @Transactional
    public QuestionBankQuestion rejectQuestion(long id, UUID adminId) {
        if (!questionExists(id)) throw notFound(id);
        if (isQuestionLocked(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Câu hỏi #" + id + " đang bị khóa (thuộc đề đã xuất bản hoặc đã có bài làm), không thể đưa về nháp.");
        }
        int updated = jdbc.update("""
                UPDATE toeic_question_bank
                SET approval_status = 'DRAFT', updated_at = now()
                WHERE id = ? AND deleted_at IS NULL
                """, id);
        if (updated == 0) throw notFound(id);
        recordAudit(adminId, "QB_QUESTION_UNAPPROVE", String.valueOf(id), "Set approval_status=DRAFT for question " + id);
        return getQuestion(id);
    }

    @Transactional
    public BulkActionResult bulkApprove(List<Long> ids, UUID adminId) {
        return bulkSetApproval(ids, "APPROVED", adminId, "QB_QUESTIONS_BULK_APPROVE");
    }

    @Transactional
    public BulkActionResult bulkReject(List<Long> ids, UUID adminId) {
        return bulkSetApproval(ids, "DRAFT", adminId, "QB_QUESTIONS_BULK_UNAPPROVE");
    }

    private BulkActionResult bulkSetApproval(List<Long> ids, String targetApproval, UUID adminId, String auditAction) {
        if (ids == null || ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách ID không được để trống.");
        }
        if (ids.size() > MAX_BULK_IDS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chỉ xử lý tối đa " + MAX_BULK_IDS + " câu mỗi lần.");
        }
        List<BulkItemOutcome> items = new ArrayList<>();
        int success = 0;
        int skipped = 0;
        int failed = 0;
        for (Long id : ids.stream().distinct().toList()) {
            if (id == null || id <= 0) {
                items.add(new BulkItemOutcome(id == null ? -1L : id, "FAILED", "ID không hợp lệ"));
                failed++;
                continue;
            }
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT approval_status, deleted_at FROM toeic_question_bank WHERE id = ?", id);
            if (rows.isEmpty() || rows.getFirst().get("deleted_at") != null) {
                items.add(new BulkItemOutcome(id, "FAILED", "Không tìm thấy câu hỏi"));
                failed++;
                continue;
            }
            String current = String.valueOf(rows.getFirst().get("approval_status"));
            if (targetApproval.equals(current)) {
                items.add(new BulkItemOutcome(id, "SKIPPED", "Đã ở trạng thái " + targetApproval));
                skipped++;
                continue;
            }
            if ("DRAFT".equals(targetApproval) && isQuestionLocked(id)) {
                items.add(new BulkItemOutcome(id, "FAILED",
                        "Không thể đưa về nháp câu đang bị khóa (thuộc đề đã xuất bản hoặc đã có bài làm)"));
                failed++;
                continue;
            }
            jdbc.update("UPDATE toeic_question_bank SET approval_status = ?, updated_at = now() WHERE id = ?",
                    targetApproval, id);
            items.add(new BulkItemOutcome(id, "SUCCESS", "Đã chuyển sang " + targetApproval));
            success++;
        }
        String auditSummary = "Bulk " + targetApproval + ": success=" + success + ", skipped=" + skipped + ", failed=" + failed;
        if ("DRAFT".equals(targetApproval)) {
            recordAuditRequired(adminId, auditAction, null, auditSummary);
        } else {
            recordAudit(adminId, auditAction, null, auditSummary);
        }
        return new BulkActionResult(items.size(), success, skipped, failed, items);
    }

    @Transactional
    public ApproveBySourceResult approveBySource(String sourceType, String sourceId, UUID adminId) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sourceType và sourceId là bắt buộc.");
        }
        int updated = jdbc.update("""
                UPDATE toeic_question_bank
                SET approval_status = 'APPROVED', updated_at = now()
                WHERE source_type = ? AND source_id = ? AND is_current = TRUE AND deleted_at IS NULL AND approval_status <> 'APPROVED'
                """, sourceType.trim().toUpperCase(Locale.ROOT), sourceId.trim());
        recordAudit(adminId, "QB_APPROVE_BY_SOURCE", sourceType + ":" + sourceId,
                "Approved " + updated + " questions from " + sourceType + ":" + sourceId);
        return new ApproveBySourceResult(sourceType.trim().toUpperCase(Locale.ROOT), sourceId.trim(), updated);
    }

    @Transactional
    public Long findOrCreateStimulus(
            String part,
            String passage,
            String bilingualPassage,
            String passagesJson,
            String audioUrl,
            String imageUrl,
            String transcript,
            String translation) {
        String dbPart = toDatabasePart(part);
        String cleanPassage = blankToNull(passage);
        String cleanAudio = blankToNull(audioUrl);
        String cleanImage = blankToNull(imageUrl);
        String cleanTranscript = blankToNull(transcript);
        if (cleanPassage == null && cleanAudio == null && cleanImage == null && cleanTranscript == null) {
            return null;
        }
        String safePassagesJson = (passagesJson == null || passagesJson.isBlank()) ? "[]" : passagesJson;
        String hash = QuestionBankHashUtil.computeStimulusHash(
                dbPart, cleanPassage, safePassagesJson, cleanAudio, cleanImage, cleanTranscript);
        List<Long> existing = jdbc.query(
                "SELECT id FROM question_bank_stimuli WHERE stimulus_hash = ? AND part = ? ORDER BY id ASC LIMIT 1",
                (rs, rowNum) -> rs.getLong(1), hash, dbPart);
        if (!existing.isEmpty()) {
            return existing.getFirst();
        }
        return jdbc.queryForObject("""
                INSERT INTO question_bank_stimuli
                    (part, passage, bilingual_passage, passages, audio_url, image_url, transcript, translation, stimulus_hash)
                VALUES (?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class,
                dbPart, cleanPassage, blankToNull(bilingualPassage), safePassagesJson,
                cleanAudio, cleanImage, cleanTranscript, blankToNull(translation), hash);
    }

    @Transactional
    public StimulusDto updateStimulus(long stimulusId, StimulusUpdateRequest request, UUID adminId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, part FROM question_bank_stimuli WHERE id = ?", stimulusId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy stimulus " + stimulusId);
        }
        Boolean anyLocked = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM toeic_question_bank q
                    WHERE q.stimulus_id = ? AND q.is_current = TRUE AND q.deleted_at IS NULL
                      AND (
                          EXISTS (SELECT 1 FROM mock_test_question_links l JOIN mock_test_items m ON m.id = l.test_id WHERE l.question_id = q.id AND m.status = 'PUBLISHED')
                          OR EXISTS (SELECT 1 FROM user_mock_test_answers a WHERE a.question_id = q.id)
                          OR EXISTS (SELECT 1 FROM mock_test_question_links l JOIN user_mock_test_attempts att ON att.test_id = l.test_id WHERE l.question_id = q.id)
                      )
                )
                """, Boolean.class, stimulusId);
        if (Boolean.TRUE.equals(anyLocked)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Nhóm stimulus #" + stimulusId + " có câu hỏi đang bị khóa. Vui lòng tạo phiên bản mới cho từng câu thay vì sửa trực tiếp.");
        }
        String part = String.valueOf(rows.getFirst().get("part"));
        String hash = QuestionBankHashUtil.computeStimulusHash(
                part, request.passage(), "[]", request.audioUrl(), request.imageUrl(), request.transcript());
        jdbc.update("""
                UPDATE question_bank_stimuli
                SET passage = ?, bilingual_passage = ?, audio_url = ?, image_url = ?,
                    transcript = ?, translation = ?, stimulus_hash = ?, updated_at = now()
                WHERE id = ?
                """,
                blankToNull(request.passage()), blankToNull(request.bilingualPassage()),
                blankToNull(request.audioUrl()), blankToNull(request.imageUrl()),
                blankToNull(request.transcript()), blankToNull(request.translation()),
                hash, stimulusId);
        recordAudit(adminId, "QB_STIMULUS_UPDATE", String.valueOf(stimulusId), "Updated stimulus " + stimulusId);
        return jdbc.queryForObject("""
                SELECT id, part, passage, bilingual_passage, audio_url, image_url, transcript, translation, stimulus_hash
                FROM question_bank_stimuli WHERE id = ?
                """, (rs, rowNum) -> new StimulusDto(
                rs.getLong("id"), rs.getString("part"), rs.getString("passage"),
                rs.getString("bilingual_passage"), rs.getString("audio_url"), rs.getString("image_url"),
                rs.getString("transcript"), rs.getString("translation"), rs.getString("stimulus_hash")), stimulusId);
    }

    public LegacyGroupBackfillPreviewResult previewLegacyGroupBackfill() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.id, l.test_id, l.question_num, q.part, q.passage, q.audio_url, q.image_url, q.transcript
                FROM toeic_question_bank q
                LEFT JOIN mock_test_question_links l ON l.question_id = q.id
                WHERE q.stimulus_id IS NULL
                  AND q.deleted_at IS NULL
                  AND q.is_current = TRUE
                  AND q.part IN ('PART_3', 'PART_4', 'PART_6', 'PART_7')
                ORDER BY l.test_id NULLS LAST, l.question_num NULLS LAST, q.id ASC
                """);
        List<LegacyGroupCandidate> certain = new ArrayList<>();
        List<LegacyGroupCandidate> uncertain = new ArrayList<>();

        Map<String, List<Map<String, Object>>> byTestPartHash = new LinkedHashMap<>();
        for (Map<String, Object> r : rows) {
            Integer testId = r.get("test_id") != null ? ((Number) r.get("test_id")).intValue() : null;
            String part = String.valueOf(r.get("part"));
            String stimHash = QuestionBankHashUtil.computeStimulusHash(
                    part,
                    r.get("passage") != null ? String.valueOf(r.get("passage")) : null,
                    "[]",
                    r.get("audio_url") != null ? String.valueOf(r.get("audio_url")) : null,
                    r.get("image_url") != null ? String.valueOf(r.get("image_url")) : null,
                    r.get("transcript") != null ? String.valueOf(r.get("transcript")) : null);
            String key = (testId == null ? "NO_TEST" : testId) + "|" + part + "|" + stimHash;
            byTestPartHash.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }

        for (var entry : byTestPartHash.entrySet()) {
            List<Map<String, Object>> group = entry.getValue();
            if (group.size() < 2) continue;
            Integer testId = group.getFirst().get("test_id") != null ? ((Number) group.getFirst().get("test_id")).intValue() : null;
            String part = String.valueOf(group.getFirst().get("part"));
            String hash = entry.getKey().substring(entry.getKey().lastIndexOf('|') + 1);
            List<Long> ids = group.stream().map(m -> ((Number) m.get("id")).longValue()).toList();
            if (testId == null) {
                uncertain.add(new LegacyGroupCandidate(null, part, hash, -1, -1, ids, false, "Không gắn với mock_test_question_links"));
                continue;
            }
            boolean contiguous = true;
            int prev = -1;
            int start = -1;
            int end = -1;
            for (Map<String, Object> m : group) {
                int num = ((Number) m.get("question_num")).intValue();
                if (start < 0) start = num;
                end = num;
                if (prev >= 0 && num != prev + 1) {
                    contiguous = false;
                }
                prev = num;
            }
            if (contiguous) {
                certain.add(new LegacyGroupCandidate(testId, part, hash, start, end, ids, true, "Cùng đề, cùng part, cùng stimulus_hash và số câu liên tiếp"));
            } else {
                uncertain.add(new LegacyGroupCandidate(testId, part, hash, start, end, ids, false, "Số câu không liên tiếp"));
            }
        }
        return new LegacyGroupBackfillPreviewResult(rows.size(), certain, uncertain);
    }

    @Transactional
    public HashBackfillResult backfillContentHashes(boolean dryRun, UUID adminId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, part, passage, transcript, question_text, options::text AS options_json,
                       correct_answer, audio_url, image_url, content_hash
                FROM toeic_question_bank
                WHERE deleted_at IS NULL
                """);
        int changed = 0;
        int updated = 0;
        for (Map<String, Object> r : rows) {
            long id = ((Number) r.get("id")).longValue();
            String computed = QuestionBankHashUtil.computeContentHash(
                    asStr(r.get("part")), asStr(r.get("passage")), asStr(r.get("transcript")),
                    asStr(r.get("question_text")), parseOptions(asStr(r.get("options_json"))),
                    asStr(r.get("correct_answer")), asStr(r.get("audio_url")), asStr(r.get("image_url")));
            String current = asStr(r.get("content_hash"));
            if (!Objects.equals(computed, current)) {
                changed++;
                if (!dryRun) {
                    jdbc.update("UPDATE toeic_question_bank SET content_hash = ?, updated_at = now() WHERE id = ?", computed, id);
                    updated++;
                }
            }
        }
        if (!dryRun) {
            recordAudit(adminId, "QB_HASH_BACKFILL", null, "Backfilled content_hash for " + updated + " questions");
        }
        return new HashBackfillResult(dryRun, rows.size(), changed, updated);
    }

    @Transactional
    public void deleteQuestion(long id) {
        deleteQuestion(id, null);
    }

    @Transactional
    public void deleteQuestion(long id, UUID adminId) {
        if (!questionExists(id)) {
            throw notFound(id);
        }
        if (isQuestionLocked(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Câu hỏi #" + id + " đang bị khóa (thuộc đề đã xuất bản hoặc đã có bài làm), không thể xóa.");
        }
        if (hasReferences(id)) {
            jdbc.update("""
                    UPDATE toeic_question_bank
                    SET status = 'ARCHIVED', deleted_at = COALESCE(deleted_at, now()), updated_at = now()
                    WHERE id = ?
                    """, id);
        } else {
            jdbc.update("""
                    UPDATE toeic_question_bank
                    SET deleted_at = COALESCE(deleted_at, now()), updated_at = now()
                    WHERE id = ?
                    """, id);
        }
        recordAudit(adminId, "QB_QUESTION_DELETE", String.valueOf(id), "Soft-deleted question " + id);
    }

    @Transactional
    public int deleteQuestions(List<Long> ids) {
        return deleteQuestions(ids, null);
    }

    @Transactional
    public int deleteQuestions(List<Long> ids, UUID adminId) {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn ít nhất một câu hỏi hợp lệ.");
        }
        List<Long> uniqueIds = ids.stream().distinct().toList();
        for (Long id : uniqueIds) {
            deleteQuestion(id, adminId);
        }
        return uniqueIds.size();
    }

    public QuestionBankQuestion getQuestion(long id) {
        return jdbc.query("""
                SELECT q.id, q.external_code, q.part, q.question_text, q.passage, q.bilingual_passage,
                       q.audio_url, q.image_url, q.options::text AS options_json,
                       q.option_translations::text AS option_translations_json, q.correct_answer,
                       q.explanation, q.transcript, q.translation, q.question_translation, q.trap_note,
                       q.vocab_list::text AS vocab_json, q.difficulty, q.source_difficulty, q.source_audio_path, q.source_image_path,
                       q.status, q.skill, q.created_at::text AS created_at,
                       q.approval_status, q.origin, q.source_type, q.source_id, q.source_status,
                       q.auto_generated, q.edited_by_admin, q.version, q.parent_question_id,
                       q.is_current, q.stimulus_id, q.group_order, q.content_hash, q.deleted_at::text AS deleted_at,
                       EXISTS (
                           SELECT 1 FROM mock_test_question_links l
                           JOIN mock_test_items m ON m.id = l.test_id
                           WHERE l.question_id = q.id AND m.status = 'PUBLISHED'
                           UNION ALL
                           SELECT 1 FROM user_mock_test_answers a WHERE a.question_id = q.id
                           UNION ALL
                           SELECT 1 FROM mock_test_question_links l
                           JOIN user_mock_test_attempts att ON att.test_id = l.test_id
                           WHERE l.question_id = q.id
                       ) AS is_locked
                FROM toeic_question_bank q
                WHERE q.id = ? AND q.deleted_at IS NULL
                """, rs -> rs.next() ? mapQuestion(rs, 0) : null, id);
    }

    private QuestionBankQuestion mapQuestion(ResultSet rs, int rowNum) throws SQLException {
        String correctAnswer = rs.getString("correct_answer");
        Map<String, String> options = parseOptions(rs.getString("options_json"));
        List<QuestionBankOption> questionOptions = options.entrySet().stream()
                .map(entry -> new QuestionBankOption(entry.getKey(), entry.getValue(),
                        entry.getKey().equalsIgnoreCase(correctAnswer)))
                .toList();

        boolean locked = rs.getBoolean("is_locked");
        long parentIdRaw = rs.getLong("parent_question_id");
        String parentId = rs.wasNull() ? null : Long.toString(parentIdRaw);
        long stimIdRaw = rs.getLong("stimulus_id");
        String stimId = rs.wasNull() ? null : Long.toString(stimIdRaw);

        return new QuestionBankQuestion(
                Long.toString(rs.getLong("id")),
                rs.getString("external_code"),
                fromDatabasePart(rs.getString("part")),
                rs.getString("question_text"),
                rs.getString("passage"),
                rs.getString("image_url"),
                rs.getString("audio_url"),
                questionOptions,
                correctAnswer,
                rs.getString("skill"),
                fromDatabaseDifficulty(rs.getString("difficulty")),
                rs.getString("explanation"),
                rs.getString("status"),
                rs.getString("created_at"),
                rs.getString("bilingual_passage"),
                rs.getString("transcript"),
                rs.getString("translation"),
                rs.getString("question_translation"),
                rs.getString("trap_note"),
                parseVocab(rs.getString("vocab_json")),
                rs.getString("source_difficulty"),
                rs.getString("source_audio_path"),
                rs.getString("source_image_path"),
                parseOptions(rs.getString("option_translations_json")),
                rs.getString("approval_status"),
                rs.getString("origin"),
                rs.getString("source_type"),
                rs.getString("source_id"),
                rs.getString("source_status"),
                rs.getBoolean("auto_generated"),
                rs.getBoolean("edited_by_admin"),
                rs.getInt("version"),
                parentId,
                rs.getBoolean("is_current"),
                stimId,
                rs.getInt("group_order"),
                rs.getString("content_hash"),
                rs.getString("deleted_at"),
                locked,
                locked ? "Câu hỏi thuộc đề đã xuất bản hoặc đã có bài làm" : null
        );
    }

    private void validateRequest(QuestionBankQuestionRequest request) {
        if (request == null || request.part() == null || request.difficulty() == null || request.status() == null
                || request.questionText() == null || request.skill() == null || request.correctAnswer() == null
                || request.options() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu dữ liệu bắt buộc của câu hỏi.");
        }
        String part = toDatabasePart(request.part());
        String difficulty = toDatabaseDifficulty(request.difficulty());
        String status = request.status().toUpperCase(Locale.ROOT);
        if (!PARTS.contains(part) || !DIFFICULTIES.contains(difficulty) || !STATUSES.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phần thi, độ khó hoặc trạng thái không hợp lệ.");
        }
        if (request.questionText().isBlank() || request.skill().isBlank()
                || request.skill().length() > 128 || (request.code() != null && request.code().length() > 128)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Nội dung câu hỏi và kỹ năng không được để trống; mã câu và kỹ năng tối đa 128 ký tự.");
        }
        String correctAnswer = request.correctAnswer().trim().toUpperCase(Locale.ROOT);
        if (request.options().stream().anyMatch(Objects::isNull)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách phương án chứa dữ liệu không hợp lệ.");
        }
        Set<String> optionIds = request.options().stream()
                .map(option -> option.id() == null ? "" : option.id().trim().toUpperCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());
        if (optionIds.size() != request.options().size() || optionIds.size() < 2 || !optionIds.contains(correctAnswer)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cần ít nhất hai phương án có mã riêng biệt và phải có phương án đúng.");
        }
        if (request.options().stream().anyMatch(option -> option.id() == null || option.id().isBlank()
                || option.text() == null || option.text().isBlank()
                || !Set.of("A", "B", "C", "D").contains(option.id().trim().toUpperCase(Locale.ROOT)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã và nội dung phương án không được để trống.");
        }
    }

    private boolean questionExists(long id) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM toeic_question_bank WHERE id = ? AND deleted_at IS NULL)",
                Boolean.class, id);
        return Boolean.TRUE.equals(exists);
    }

    private boolean hasReferences(long id) {
        Boolean referenced = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM grammar_topic_questions WHERE question_id = ?
                    UNION ALL
                    SELECT 1 FROM mock_test_question_links WHERE question_id = ?
                    UNION ALL
                    SELECT 1 FROM user_mock_test_answers WHERE question_id = ?
                )
                """, Boolean.class, id, id, id);
        return Boolean.TRUE.equals(referenced);
    }

    private Map<String, String> optionsMap(List<QuestionBankOption> options) {
        Map<String, String> map = new LinkedHashMap<>();
        if (options == null) return map;
        options.stream().sorted(java.util.Comparator.comparing(QuestionBankOption::id))
                .forEach(option -> map.put(option.id().trim().toUpperCase(Locale.ROOT), option.text().trim()));
        return map;
    }

    private Map<String, String> parseOptions(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private List<Map<String, Object>> parseVocab(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception exception) {
            return List.of();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to serialize question options.", exception);
        }
    }

    private String toDatabasePart(String part) {
        return part.trim().toUpperCase(Locale.ROOT).replace(" ", "_");
    }

    private String fromDatabasePart(String part) {
        if ("GRAMMAR".equals(part)) return "Grammar";
        if ("VOCABULARY".equals(part)) return "Vocabulary";
        return part != null && part.startsWith("PART_") ? "Part " + part.substring(5) : part;
    }

    private String toDatabaseDifficulty(String difficulty) {
        return difficulty.trim().toUpperCase(Locale.ROOT);
    }

    private String fromDatabaseDifficulty(String difficulty) {
        return difficulty == null || difficulty.isBlank() ? "650-750" : difficulty;
    }

    private String generatedCode(String part, long id) {
        String partNumber = toDatabasePart(part).replace("PART_", "");
        return "P" + partNumber + "-" + String.format("%06d", id);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String asStr(Object obj) {
        return obj == null ? null : String.valueOf(obj);
    }

    private ResponseStatusException notFound(long id) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy câu hỏi " + id + ".");
    }

    private void recordAudit(UUID adminId, String action, String targetId, String summary) {
        log.info("QB_AUDIT adminId={} action={} targetId={} summary={}", adminId, action, targetId, summary);
        if (auditLogService != null && adminId != null) {
            try {
                UUID entityUuid = targetId == null || targetId.isBlank()
                        ? null
                        : UUID.nameUUIDFromBytes(targetId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                auditLogService.record(adminId, action, "QUESTION_BANK", entityUuid, summary, null);
            } catch (Exception ex) {
                log.error("Could not write audit_logs for {}", action, ex);
            }
        }
    }

    private void recordAuditRequired(UUID adminId, String action, String targetId, String summary) {
        if (auditLogService == null || adminId == null) {
            throw new IllegalStateException("Required audit service or administrator identity is unavailable");
        }
        UUID entityUuid = targetId == null || targetId.isBlank() ? null
                : UUID.nameUUIDFromBytes(targetId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        auditLogService.record(adminId, action, "QUESTION_BANK", entityUuid, summary, null);
    }
}
