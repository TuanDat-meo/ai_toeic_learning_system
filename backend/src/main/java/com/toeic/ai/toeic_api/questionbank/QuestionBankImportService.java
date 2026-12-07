package com.toeic.ai.toeic_api.questionbank;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.contentimport.ContentType;
import com.toeic.ai.toeic_api.contentimport.ImportFileParser;
import com.toeic.ai.toeic_api.contentimport.ParsedImportRow;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuestionBankImportService {
    private final ImportFileParser parser;
    private final QuestionBankAggregationService aggregationService;
    private final QuestionBankService questionBankService;
    private final QuestionBankImportMediaService mediaService;
    private final JdbcTemplate jdbc;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public QuestionBankImportService(
            ImportFileParser parser,
            QuestionBankAggregationService aggregationService,
            QuestionBankService questionBankService,
            QuestionBankImportMediaService mediaService,
            JdbcTemplate jdbc,
            AuditLogService auditLogService) {
        this.parser = parser;
        this.aggregationService = aggregationService;
        this.questionBankService = questionBankService;
        this.mediaService = mediaService;
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
    }

    public record ImportError(
            int rowNumber,
            String sourceType,
            String sourceId,
            String sourceQuestionKey,
            String reason) {
        public ImportError(int rowNumber, String reason) {
            this(rowNumber, "IMPORT_FILE", null, "IMPORT-" + rowNumber, reason);
        }
    }
    public record ImportReport(
            UUID batchId,
            boolean dryRun,
            int totalRows,
            int newCount,
            int duplicateCount,
            int conflictCount,
            int importedCount,
            int errorCount,
            int mediaAssetsCreated,
            int mediaAssetsReused,
            List<ImportError> errors) {}

    public record ImportBatchDto(
            UUID id,
            String fileName,
            String status,
            int totalRows,
            int createdCount,
            int duplicateCount,
            int conflictCount,
            int errorCount,
            UUID createdBy,
            java.time.LocalDateTime createdAt,
            java.time.LocalDateTime committedAt) {}

    public record RollbackReport(
            UUID batchId,
            int deletedCount,
            int skippedUsedCount,
            int skippedLockedCount,
            int retainedMediaAssetCount) {}

    public ImportReport importFile(MultipartFile file, boolean dryRun, UUID adminId) {
        return importFile(file, dryRun, adminId, null);
    }

    public ImportReport importFile(MultipartFile file, boolean dryRun, UUID adminId, String mediaRoot) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Chọn file JSON, CSV hoặc XLSX có dữ liệu câu hỏi.");
        }
        List<ParsedImportRow> rows = parser.parse(file, ContentType.QUESTION);
        Path validatedMediaRoot = mediaService.validateMediaRoot(mediaRoot);
        UUID batchId = UUID.randomUUID();
        List<ImportError> errors = new ArrayList<>();
        int errorCount = 0;
        String sourceId = "IMPORT-" + batchId;
        List<QuestionBankAggregationService.SourceQuestion> valid = new ArrayList<>();
        Map<String, String> registeredMediaUrls = new HashMap<>();
        Map<String, QuestionBankImportMediaService.MediaReference> resolvedMedia = new HashMap<>();
        Set<String> mediaHashesCreated = new HashSet<>();
        Set<String> mediaHashesReused = new HashSet<>();
        Map<String, Integer> rowNumbersBySourceKey = new HashMap<>();
        Set<String> sourceKeysInFile = new HashSet<>();

        int duplicateCount = 0;
        int conflictCount = 0;
        for (ParsedImportRow row : rows) {
            String sourceQuestionKey = importQuestionKey(row.data(), row.rowNumber());
            if (!sourceKeysInFile.add(sourceQuestionKey)) {
                errorCount++;
                if (errors.size() < 200) {
                    errors.add(new ImportError(
                            row.rowNumber(), "IMPORT_FILE", sourceId, sourceQuestionKey,
                            "sourceQuestionKey bị lặp trong tệp import."));
                }
                continue;
            }
            rowNumbersBySourceKey.put(sourceQuestionKey, row.rowNumber());
            try {
                QuestionBankImportMediaService.MediaReference audio = resolveMediaReference(
                        validatedMediaRoot, row.data(), "audio", resolvedMedia);
                QuestionBankImportMediaService.MediaReference image = resolveMediaReference(
                        validatedMediaRoot, row.data(), "image", resolvedMedia);
                String audioUrl = previewUrl(audio);
                String imageUrl = previewUrl(image);
                QuestionBankAggregationService.SourceQuestion source = mapRow(
                        row.rowNumber(), row.data(), audioUrl, imageUrl,
                        audio != null, image != null, safeFileName(file), sourceQuestionKey);

                if (!dryRun) {
                    audioUrl = registerMedia(audio, registeredMediaUrls, mediaHashesCreated, mediaHashesReused);
                    imageUrl = registerMedia(image, registeredMediaUrls, mediaHashesCreated, mediaHashesReused);
                    source = mapRow(row.rowNumber(), row.data(), audioUrl, imageUrl,
                            audio != null, image != null, safeFileName(file), sourceQuestionKey);
                }
                String hash = QuestionBankHashUtil.computeContentHash(
                        normalizePart(source.part()),
                        source.passage(),
                        source.transcript(),
                        source.questionText(),
                        source.options(),
                        source.correctAnswer(),
                        source.audioUrl(),
                        source.imageUrl());
                List<Map<String, Object>> matches = jdbc.queryForList("""
                        SELECT id, options::text AS options_json, correct_answer
                        FROM toeic_question_bank
                        WHERE content_hash = ? AND is_current = TRUE AND deleted_at IS NULL
                        LIMIT 5
                        """, hash);
                if (!matches.isEmpty()) {
                    duplicateCount++;
                    continue;
                }
                valid.add(source);
            } catch (Exception ex) {
                errorCount++;
                if (errors.size() < 200) {
                    errors.add(new ImportError(
                            row.rowNumber(), "IMPORT_FILE", sourceId,
                            sourceQuestionKey, ex.getMessage()));
                }
            }
        }

        int importedCount = 0;
        int newCount = valid.size();
        if (!dryRun) {
            var outcome = aggregationService.syncInNewTx(
                    "IMPORT_FILE", sourceId, file.getOriginalFilename(), valid);
            importedCount = outcome.createdCount();
            duplicateCount += outcome.skippedByReason().getOrDefault("DUPLICATE", 0);
            errorCount += outcome.rejectedTotal();
            for (QuestionBankAggregationService.RejectedQuestion rejected : outcome.rejectedQuestions()) {
                if (errors.size() < 200) {
                    errors.add(new ImportError(
                            rowNumbersBySourceKey.getOrDefault(rejected.sourceQuestionKey(), 0),
                            rejected.sourceType(), rejected.sourceId(),
                            rejected.sourceQuestionKey(), rejected.reason()));
                }
            }
            if (!outcome.syncedQuestionIds().isEmpty()) {
                String placeholders = String.join(",", outcome.syncedQuestionIds().stream().map(id -> "?").toList());
                List<Object> params = new ArrayList<>();
                params.add(batchId);
                params.addAll(outcome.syncedQuestionIds());
                jdbc.update("UPDATE toeic_question_bank SET import_batch_id = ? WHERE id IN ("
                        + placeholders + ")", params.toArray());
            }
        }

        if (!dryRun) {
            jdbc.update("""
                INSERT INTO question_bank_import_batches (
                    id, file_name, origin, dry_run, status, total_rows,
                    created_count, duplicate_count, conflict_count, error_count, report, created_by, committed_at
                ) VALUES (?, ?, 'IMPORT_FILE', ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                """,
                batchId,
                safeFileName(file),
                dryRun,
                "COMMITTED",
                rows.size(),
                importedCount,
                duplicateCount,
                conflictCount,
                errorCount,
                objectMapper.valueToTree(new ImportReport(batchId, dryRun, rows.size(), newCount,
                        duplicateCount, conflictCount, importedCount, errorCount,
                        mediaHashesCreated.size(), mediaHashesReused.size(), errors)).toString(),
                adminId,
                java.time.LocalDateTime.now());
        }
        if (!dryRun && auditLogService != null && adminId != null) {
            auditLogService.record(adminId, "QB_IMPORT_COMMIT",
                    "QUESTION_BANK_IMPORT_BATCH", batchId,
                    "file=" + safeFileName(file) + ", rows=" + rows.size()
                            + ", created=" + importedCount + ", errors=" + errors.size(),
                    null);
        }

        return new ImportReport(batchId, dryRun, rows.size(), newCount, duplicateCount,
                conflictCount, importedCount, errorCount,
                mediaHashesCreated.size(), mediaHashesReused.size(), errors);
    }

    private QuestionBankImportMediaService.MediaReference resolveMediaReference(
            Path mediaRoot,
            JsonNode data,
            String kind,
            Map<String, QuestionBankImportMediaService.MediaReference> cache) {
        String fileKey = "audio".equals(kind) ? "audioFile" : "imageFile";
        String urlKey = "audio".equals(kind) ? "audioUrl" : "imageUrl";
        String fileName = text(data, fileKey);
        String input = fileName.isBlank() ? text(data, urlKey) : fileName;
        if (input.isBlank()) return null;
        String cacheKey = kind + ":" + input;
        return cache.computeIfAbsent(cacheKey, ignored -> fileName.isBlank()
                ? new QuestionBankImportMediaService.MediaReference(input, null, input, null,
                        "audio".equals(kind) ? "AUDIO" : "IMAGE")
                : mediaService.resolveReference(mediaRoot, fileName,
                        "audio".equals(kind) ? "AUDIO" : "IMAGE"));
    }

    private String previewUrl(QuestionBankImportMediaService.MediaReference reference) {
        if (reference == null) return "";
        if (reference.reusableUrl() != null) return reference.reusableUrl();
        return "/api/media-assets/pending-" + reference.sha256();
    }

    private String registerMedia(
            QuestionBankImportMediaService.MediaReference reference,
            Map<String, String> registeredUrls,
            Set<String> createdHashes,
            Set<String> reusedHashes) {
        if (reference == null) return "";
        if (reference.isExternalUrl()) return reference.reusableUrl();
        String previousUrl = registeredUrls.get(reference.sha256());
        if (previousUrl != null) return previousUrl;
        QuestionBankImportMediaService.RegisteredMedia registered = mediaService.register(reference);
        registeredUrls.put(reference.sha256(), registered.url());
        if (registered.created()) createdHashes.add(reference.sha256());
        else reusedHashes.add(reference.sha256());
        return registered.url();
    }

    private String importQuestionKey(JsonNode row, int rowNumber) {
        String key = text(row, "sourceQuestionKey", "sourceItemKey", "externalCode", "id");
        return key.isBlank() ? "IMPORT-" + rowNumber : key;
    }

    public List<ImportBatchDto> listBatches() {
        return jdbc.query("""
                SELECT id, file_name, status, total_rows, created_count, duplicate_count,
                       conflict_count, error_count, created_by, created_at, committed_at
                FROM question_bank_import_batches
                ORDER BY created_at DESC, id DESC
                """, (rs, rowNum) -> new ImportBatchDto(
                rs.getObject("id", UUID.class),
                rs.getString("file_name"),
                rs.getString("status"),
                rs.getInt("total_rows"),
                rs.getInt("created_count"),
                rs.getInt("duplicate_count"),
                rs.getInt("conflict_count"),
                rs.getInt("error_count"),
                rs.getObject("created_by", UUID.class),
                rs.getTimestamp("created_at").toLocalDateTime(),
                rs.getTimestamp("committed_at") == null ? null : rs.getTimestamp("committed_at").toLocalDateTime()));
    }

    @Transactional
    public RollbackReport rollbackBatch(UUID batchId, UUID adminId) {
        List<String> statuses = jdbc.query(
                "SELECT status FROM question_bank_import_batches WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> rs.getString(1), batchId);
        if (statuses.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô import.");
        }
        String batchStatus = statuses.getFirst();
        if ("ROLLED_BACK".equals(batchStatus)) {
            return new RollbackReport(batchId, 0, 0, 0, 0);
        }
        if (!"COMMITTED".equals(batchStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lô import chưa ở trạng thái có thể rollback.");
        }

        List<Long> questionIds = jdbc.query("""
                SELECT id FROM toeic_question_bank
                WHERE import_batch_id = ? AND deleted_at IS NULL
                ORDER BY id
                FOR UPDATE
                """, (rs, rowNum) -> rs.getLong(1), batchId);
        int retainedMediaAssets = jdbc.queryForObject("""
                SELECT count(DISTINCT asset_id)
                FROM (
                    SELECT regexp_replace(url, '^/api/media-assets/', '')::uuid AS asset_id
                    FROM toeic_question_bank q
                    CROSS JOIN LATERAL (VALUES (q.audio_url), (q.image_url)) media(url)
                    WHERE q.import_batch_id = ? AND q.deleted_at IS NULL
                      AND media.url ~ '^/api/media-assets/[0-9a-fA-F-]{36}$'
                ) referenced_assets
                """, Integer.class, batchId);
        int deleted = 0;
        int skippedUsed = 0;
        int skippedLocked = 0;
        for (Long questionId : questionIds) {
            Boolean used = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM mock_test_question_links WHERE question_id = ?
                    )
                    """, Boolean.class, questionId);
            if (Boolean.TRUE.equals(used)) {
                skippedUsed++;
                continue;
            }
            if (questionBankService.isQuestionLocked(questionId)) {
                skippedLocked++;
                continue;
            }
            questionBankService.deleteQuestion(questionId, adminId);
            deleted++;
        }
        jdbc.update("""
                UPDATE question_bank_import_batches
                SET status = 'ROLLED_BACK', report = report || ?::jsonb
                WHERE id = ?
                """, objectMapper.valueToTree(Map.of(
                        "rollbackDeleted", deleted,
                        "rollbackSkippedUsed", skippedUsed,
                        "rollbackSkippedLocked", skippedLocked,
                        "retainedMediaAssets", retainedMediaAssets)).toString(), batchId);
        if (auditLogService != null && adminId != null) {
            auditLogService.record(adminId, "QB_IMPORT_ROLLBACK", "QUESTION_BANK_IMPORT_BATCH", batchId,
                    "deleted=" + deleted + ", skippedUsed=" + skippedUsed + ", skippedLocked=" + skippedLocked,
                    null);
        }
        return new RollbackReport(batchId, deleted, skippedUsed, skippedLocked, retainedMediaAssets);
    }

    private String safeFileName(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) return "import";
        return name.length() <= 255 ? name : name.substring(name.length() - 255);
    }

    private QuestionBankAggregationService.SourceQuestion mapRow(
            int rowNumber,
            JsonNode data,
            String audioUrl,
            String imageUrl,
            boolean hasAudioReference,
            boolean hasImageReference,
            String sourceDocumentName,
            String sourceQuestionKey) {
        if (data == null || !data.isObject()) throw new IllegalArgumentException("Dòng " + rowNumber + " không phải object.");
        String part = normalizePart(text(data, "part"));
        String questionText = text(data, "questionText", "question");
        if (questionText.isBlank()) throw new IllegalArgumentException("Dòng " + rowNumber + " thiếu questionText.");
        Map<String, String> options = parseOptions(data.get("options"));
        String answer = text(data, "correctAnswer", "answer", "key").toUpperCase(Locale.ROOT);
        if (options.size() < 2) throw new IllegalArgumentException("Dòng " + rowNumber + " thiếu options.");
        if (answer.isBlank() || !options.containsKey(answer)) {
            throw new IllegalArgumentException("Dòng " + rowNumber + " đáp án không hợp lệ.");
        }
        String effectiveImageUrl = hasImageReference && imageUrl.isBlank() ? "pending://image" : imageUrl;
        String effectiveAudioUrl = hasAudioReference && audioUrl.isBlank() ? "pending://audio" : audioUrl;
        List<String> partErrors = new ArrayList<>();
        QuestionBankCanonicalValidator.validatePartMediaAndStructure(
                part, text(data, "passage"), effectiveAudioUrl, effectiveImageUrl, options, answer, false, partErrors);
        if (!partErrors.isEmpty()) {
            throw new IllegalArgumentException("Dòng " + rowNumber + ": " + String.join(" ", partErrors));
        }

        String difficulty = QuestionBankCanonicalValidator.normalizeDifficulty(text(data, "difficulty"));
        List<Map<String, Object>> vocab = new ArrayList<>();
        JsonNode vocabNode = data.get("vocabList");
        if (vocabNode != null && vocabNode.isArray()) {
            vocabNode.forEach(v -> {
                if (v.isObject()) vocab.add(objectMapper.convertValue(v, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}));
            });
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceDocumentName", sourceDocumentName);
        putMetadata(metadata, "sourceDocumentTitle", text(data,
                "sourceDocumentTitle", "documentTitle", "sourceTitle", "sourceName"));
        putMetadata(metadata, "sourceDocumentVersion", text(data,
                "sourceDocumentVersion", "documentVersion", "sourceVersion"));
        putMetadata(metadata, "sourcePage", text(data, "sourcePage", "pageNumber", "page"));
        putMetadata(metadata, "sourceLocation", text(data, "sourceLocation", "location", "position"));
        putMetadata(metadata, "sourceQuestionNumber", text(data,
                "sourceQuestionNumber", "questionNumber", "questionNo", "sequence", "order"));
        metadata.put("sourcePart", part);
        metadata.put("sourceQuestionKey", sourceQuestionKey);
        metadata.put("importRowNumber", rowNumber);

        Map<String, Object> originalSnapshot = new LinkedHashMap<>();
        putSnapshot(originalSnapshot, "questionText", text(data, "questionText", "question"));
        putSnapshot(originalSnapshot, "options", data.get("options"));
        putSnapshot(originalSnapshot, "correctAnswer", text(data, "correctAnswer", "answer", "key"));
        putSnapshot(originalSnapshot, "explanation", text(data, "explanation"));
        putSnapshot(originalSnapshot, "translation", text(data, "translation"));
        putSnapshot(originalSnapshot, "transcript", text(data, "transcript"));
        putSnapshot(originalSnapshot, "passage", text(data, "passage"));
        putSnapshot(originalSnapshot, "audioFile", text(data, "audioFile"));
        putSnapshot(originalSnapshot, "imageFile", text(data, "imageFile"));
        putSnapshot(originalSnapshot, "audioUrl", text(data, "audioUrl"));
        putSnapshot(originalSnapshot, "imageUrl", text(data, "imageUrl"));
        metadata.put("originalSnapshot", originalSnapshot);

        Map<String, String> optTrans = parseOptions(data.get("optionTranslations"));
        List<String> tags = new ArrayList<>();
        JsonNode tagsNode = data.get("tags");
        if (tagsNode != null && tagsNode.isArray()) {
            tagsNode.forEach(t -> {
                String v = t.asText("").trim();
                if (!v.isBlank()) tags.add(v);
            });
        }
        return new QuestionBankAggregationService.SourceQuestion(
                sourceQuestionKey,
                part,
                questionText,
                text(data, "passage"),
                text(data, "bilingualPassage"),
                audioUrl,
                imageUrl,
                options,
                optTrans,
                answer,
                text(data, "explanation"),
                text(data, "transcript"),
                text(data, "translation"),
                text(data, "trapNote"),
                vocab,
                difficulty,
                text(data, "skill"),
                null,
                null,
                Boolean.FALSE,
                "Câu import luôn ở DRAFT cho đến khi được duyệt.",
                metadata,
                text(data, "questionTranslation"),
                List.copyOf(tags));
    }

    private void putMetadata(Map<String, Object> metadata, String key, String value) {
        if (value != null && !value.isBlank()) metadata.put(key, value);
    }

    private void putSnapshot(Map<String, Object> snapshot, String key, Object value) {
        if (value == null) return;
        Object converted = value instanceof JsonNode node
                ? objectMapper.convertValue(node, Object.class)
                : value;
        if (converted instanceof String text && text.isBlank()) return;
        snapshot.put(key, converted);
    }

    private String normalizePart(String raw) {
        if (raw == null) return "";
        String clean = raw.trim().toUpperCase(Locale.ROOT).replace(" ", "_");
        if (clean.matches("PART_?[1-7]")) {
            clean = clean.replace("PART", "PART_").replace("__", "_");
        }
        if (clean.startsWith("PART") && clean.matches("PART_?[1-7]")) {
            return clean.replace("PART", "PART_").replace("__", "_");
        }
        return clean;
    }

    private String normalizeDifficulty(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (QuestionBankStatusResolver.isValidDifficulty(value)) return value;
        return switch (value.toUpperCase(Locale.ROOT)) {
            case "EASY", "450-550" -> "450-550";
            case "MEDIUM", "650-750" -> "650-750";
            case "HARD", "850-900+" -> "850-900+";
            default -> "650-750";
        };
    }

    private Map<String, String> parseOptions(JsonNode node) {
        Map<String, String> out = new LinkedHashMap<>();
        if (node == null) return out;
        if (node.isObject()) {
            node.fields().forEachRemaining(e -> out.put(e.getKey().trim().toUpperCase(Locale.ROOT), e.getValue().asText()));
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                String key = i < 26 ? String.valueOf((char) ('A' + i)) : "O" + i;
                JsonNode item = node.get(i);
                out.put(key, item.isTextual() ? item.asText() : item.path("text").asText(""));
            }
        }
        return out;
    }

    private String text(JsonNode data, String... keys) {
        for (String key : keys) {
            JsonNode value = data.get(key);
            if (value != null && !value.isNull()) {
                String text = value.asText();
                if (!text.isBlank()) return text.trim();
            }
        }
        return "";
    }
}
