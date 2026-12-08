package com.toeic.ai.toeic_api.contentimport;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.toeic.ai.toeic_api.grammar.GrammarService;
import com.toeic.ai.toeic_api.listening.ListeningService;
import com.toeic.ai.toeic_api.reading.ReadingService;
import com.toeic.ai.toeic_api.vocabulary.VocabularyService;
import com.toeic.ai.toeic_api.questionbank.QuestionBankService;

@Service
public class ContentImportService {
    private static final long MAX_FILE_SIZE = 256L * 1024 * 1024;
    private static final int PREVIEW_LIMIT = 20;

    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedParameterJdbcTemplate;
    private final ImportFileParser fileParser;
    private final ContentPayloadValidator validator;
    private final GrammarService grammarService;
    private final VocabularyService vocabularyService;
    private final ReadingService readingService;
    private final ListeningService listeningService;
    private final QuestionBankService questionBankService;
    private final ContentImportUploadService uploadService;
    private final DocumentContentRecognizer recognizer;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ContentImportService(JdbcTemplate jdbcTemplate, ImportFileParser fileParser,
            ContentPayloadValidator validator, GrammarService grammarService,
            VocabularyService vocabularyService) {
        this(jdbcTemplate, fileParser, validator, grammarService, vocabularyService, null, null, null, null, null);
    }

    public ContentImportService(JdbcTemplate jdbcTemplate, ImportFileParser fileParser,
            ContentPayloadValidator validator, GrammarService grammarService,
            VocabularyService vocabularyService, ReadingService readingService,
            ContentImportUploadService uploadService, DocumentContentRecognizer recognizer) {
        this(jdbcTemplate, fileParser, validator, grammarService, vocabularyService, readingService, null, null, uploadService, recognizer);
    }

    @Autowired
    public ContentImportService(JdbcTemplate jdbcTemplate, ImportFileParser fileParser,
            ContentPayloadValidator validator, GrammarService grammarService,
            VocabularyService vocabularyService,
            @Autowired(required = false) ReadingService readingService,
            @Autowired(required = false) ListeningService listeningService,
            @Autowired(required = false) QuestionBankService questionBankService,
            @Autowired(required = false) ContentImportUploadService uploadService,
            @Autowired(required = false) DocumentContentRecognizer recognizer) {
        this.jdbcTemplate = jdbcTemplate;
        this.namedParameterJdbcTemplate = new NamedParameterJdbcTemplate(jdbcTemplate);
        this.fileParser = fileParser;
        this.validator = validator;
        this.grammarService = grammarService;
        this.vocabularyService = vocabularyService;
        this.readingService = readingService;
        this.listeningService = listeningService;
        this.questionBankService = questionBankService;
        this.uploadService = uploadService;
        this.recognizer = recognizer;
    }

    @Transactional
    public BatchDetails preview(ContentType type, MultipartFile file, UUID uploadedBy) {
        return preview(type, file, uploadedBy, null, null, null);
    }

    @Transactional
    public BatchDetails preview(ContentType type, MultipartFile file, UUID uploadedBy,
            String vocabularySetId, String vocabularySetName) {
        return preview(type, file, uploadedBy, vocabularySetId, vocabularySetName, null);
    }

    @Transactional
    public BatchDetails preview(ContentType type, MultipartFile file, UUID uploadedBy,
            String vocabularySetId, String vocabularySetName, String releaseAt) {
        if (type == null) {
            throw new IllegalArgumentException("Chọn loại nội dung cần nhập.");
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Chọn file có dữ liệu trước khi xem trước.");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File không được vượt quá 256 MB.");
        }

        String fileName = safeFileName(file.getOriginalFilename());
        String ext = fileExtension(fileName);
        List<ParsedImportRow> rows;
        if (Set.of("json", "csv", "xlsx", "xls").contains(ext)) {
            rows = fileParser.parse(file, type);
        } else if (uploadService != null && recognizer != null) {
            // Unstructured file (pdf, doc, docx, txt, md, image...)
            var extraction = uploadService.extract(type, file);
            List<Map<String, Object>> recognizedItems = recognizer.recognize(type, extraction.text());
            if (recognizedItems.isEmpty()) {
                throw new IllegalArgumentException("Không thể nhận diện nội dung " + type + " từ file " + fileName + ". Hãy kiểm tra nội dung file.");
            }
            rows = new ArrayList<>();
            for (int idx = 0; idx < recognizedItems.size(); idx++) {
                rows.add(new ParsedImportRow(idx + 1, objectMapper.valueToTree(recognizedItems.get(idx))));
            }
        } else {
            rows = fileParser.parse(file, type);
        }

        validator.validateFileShape(type, rows);
        return createPreviewBatch(type, fileName, file.getSize(),
                applyVocabularyTarget(type, rows, vocabularySetId, vocabularySetName), uploadedBy, releaseAt);
    }

    public List<ParsedImportRow> parseVocabularyFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Chọn file từ vựng có dữ liệu.");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File không được vượt quá 256 MB.");
        }
        String extension = fileExtension(safeFileName(file.getOriginalFilename()));
        if (Set.of("doc", "docx").contains(extension)) {
            if (uploadService == null) {
                throw new IllegalStateException("Dịch vụ đọc tài liệu Word hiện không khả dụng.");
            }
            String text = uploadService.extractTextOnly(ContentType.VOCABULARY, file);
            return List.of(new ParsedImportRow(1, objectMapper.createObjectNode().put("extractedText", text)));
        }
        if (!Set.of("csv", "xlsx", "xls").contains(extension)) {
            throw new IllegalArgumentException("Chỉ hỗ trợ CSV, XLS, XLSX hoặc Word DOC/DOCX cho nhập nhanh.");
        }
        return fileParser.parse(file, ContentType.VOCABULARY);
    }

    @Transactional
    public BatchDetails previewExtractedText(ContentType type, String fileName, String text, UUID uploadedBy) {
        return previewExtractedText(type, fileName, text, uploadedBy, null, null, null);
    }

    @Transactional
    public BatchDetails previewExtractedText(ContentType type, String fileName, String text, UUID uploadedBy,
            String vocabularySetId, String vocabularySetName) {
        return previewExtractedText(type, fileName, text, uploadedBy, vocabularySetId, vocabularySetName, null);
    }

    @Transactional
    public BatchDetails previewExtractedText(ContentType type, String fileName, String text, UUID uploadedBy,
            String vocabularySetId, String vocabularySetName, String releaseAt) {
        return previewExtractedText(type, fileName, text, uploadedBy, vocabularySetId, vocabularySetName,
                releaseAt, null, Map.of());
    }

    @Transactional
    public BatchDetails previewExtractedText(ContentType type, String fileName, String text, UUID uploadedBy,
            String vocabularySetId, String vocabularySetName, String releaseAt,
            String recognitionInstructions, Map<String, String> vocabularyFieldMapping) {
        if (type == null) {
            throw new IllegalArgumentException("Chọn loại nội dung cần nhập.");
        }
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Văn bản trích xuất rỗng.");
        }
        List<Map<String, Object>> recognizedItems = recognizer != null
                ? recognizer.recognize(type, text, recognitionInstructions, vocabularyFieldMapping) : List.of();
        if (recognizedItems.isEmpty()) {
            throw new IllegalArgumentException("Không thể nhận diện nội dung " + type + " từ văn bản trích xuất.");
        }
        List<ParsedImportRow> rows = new ArrayList<>();
        for (int idx = 0; idx < recognizedItems.size(); idx++) {
            rows.add(new ParsedImportRow(idx + 1, objectMapper.valueToTree(recognizedItems.get(idx))));
        }
        String safeName = fileName == null || fileName.isBlank() ? "extracted-document.json" : safeFileName(fileName);
        validator.validateFileShape(type, rows);
        return createPreviewBatch(type, safeName, text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
                applyVocabularyTarget(type, rows, vocabularySetId, vocabularySetName), uploadedBy, releaseAt);
    }

    private List<ParsedImportRow> applyVocabularyTarget(ContentType type, List<ParsedImportRow> rows,
            String vocabularySetId, String vocabularySetName) {
        String targetId = vocabularySetId == null ? "" : vocabularySetId.trim();
        String targetName = vocabularySetName == null ? "" : vocabularySetName.trim();
        if (type != ContentType.VOCABULARY) {
            if (!targetId.isEmpty() || !targetName.isEmpty()) {
                throw new IllegalArgumentException("Chỉ nội dung từ vựng mới hỗ trợ chọn bộ đích.");
            }
            return rows;
        }
        if (!targetId.isEmpty() && !targetName.isEmpty()) {
            throw new IllegalArgumentException("Chỉ chọn bộ từ vựng có sẵn hoặc nhập tên bộ mới, không chọn đồng thời.");
        }
        if (targetName.length() > 255) {
            throw new IllegalArgumentException("Tên bộ từ vựng không được vượt quá 255 ký tự.");
        }
        String existingSetName = "";
        if (!targetId.isEmpty()) {
            List<String> setNames = jdbcTemplate.query(
                    "SELECT title FROM vocabulary_test_sets WHERE id = ? AND deleted_at IS NULL",
                    (rs, rowNum) -> rs.getString("title"), targetId);
            if (setNames.isEmpty()) {
                throw new IllegalArgumentException("Không tìm thấy bộ từ vựng có mã " + targetId + ".");
            }
            existingSetName = setNames.getFirst();
        }
        String generatedSetId = targetName.isEmpty()
                ? "" : "import-" + UUID.nameUUIDFromBytes(targetName.toLowerCase(Locale.ROOT)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().substring(0, 12);

        List<ParsedImportRow> targetedRows = new ArrayList<>(rows.size());
        for (ParsedImportRow row : rows) {
            ObjectNode data = row.data().deepCopy();
            if (!targetId.isEmpty()) {
                data.put("setId", targetId);
                data.put("setName", existingSetName);
            } else if (!targetName.isEmpty()) {
                data.put("setId", generatedSetId);
                data.put("setName", targetName);
            } else if (!hasText(data, "setId") && !hasText(data, "set_id")
                    && !hasText(data, "topic") && !hasText(data, "category")) {
                throw new IllegalArgumentException("Dòng " + row.rowNumber()
                        + " chưa có setId/topic. Hãy chọn bộ từ vựng có sẵn hoặc nhập tên bộ mới.");
            }
            targetedRows.add(new ParsedImportRow(row.rowNumber(), data));
        }
        return targetedRows;
    }

    private boolean hasText(JsonNode data, String field) {
        return data.has(field) && !data.path(field).asText("").isBlank();
    }

    private JsonNode withReleaseAt(JsonNode data, Instant releaseAt) {
        if (releaseAt == null || data == null || !data.isObject()) return data;
        ObjectNode scheduled = ((ObjectNode) data).deepCopy();
        scheduled.put("releaseAt", releaseAt.toString());
        return scheduled;
    }

    private BatchDetails createPreviewBatch(ContentType type, String fileName, long fileSizeBytes,
            List<ParsedImportRow> rows, UUID uploadedBy, String releaseAt) {
        Timestamp scheduledRelease = parseReleaseAt(type, releaseAt);
        List<PreparedImportRow> preparedRows = new ArrayList<>();
        Set<String> dedupeKeys = new java.util.HashSet<>();
        Set<String> mockQuestionCodes = new java.util.HashSet<>();
        for (ParsedImportRow row : rows) {
            ContentPayloadValidator.ValidationResult result = validator.validate(type, row.data());
            List<String> errors = new ArrayList<>(result.errors());
            appendRecognitionIssue(row.data(), errors);
            if (errors.isEmpty()) {
                dedupeKeys.add(result.dedupeKey());
                if (type == ContentType.MOCK_TEST) {
                    result.normalizedData().path("questionCodes").forEach(
                            code -> mockQuestionCodes.add(code.asText().toLowerCase(Locale.ROOT)));
                }
            }
            preparedRows.add(new PreparedImportRow(row, result, errors));
        }
        Map<String, UUID> existingContent = findExistingContentIds(type,
                preparedRows.stream().map(row -> row.result()).toList(), dedupeKeys);
        Set<String> publishedQuestionCodes = type == ContentType.MOCK_TEST
                ? findPublishedQuestionCodes(mockQuestionCodes) : Set.of();
        if (type == ContentType.MOCK_TEST) {
            for (PreparedImportRow prepared : preparedRows) {
                if (prepared.errors().isEmpty()) {
                    for (JsonNode code : prepared.result().normalizedData().path("questionCodes")) {
                        if (!publishedQuestionCodes.contains(code.asText().toLowerCase(Locale.ROOT))) {
                            prepared.errors().add("Không tìm thấy mã câu hỏi đã publish: " + code.asText() + ".");
                        }
                    }
                }
            }
        }
        String sourceType = sourceType(fileName);
        UUID sourceId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO content_sources (id, name, type, reference) VALUES (?, ?, ?, ?)",
                sourceId, truncateByCodePoints(fileName, 255), sourceType, "Content import");
        UUID batchId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO import_batches (id, source_id, file_name, total_records, success_count, "
                        + "failed_count, status, content_type, uploaded_by, file_size_bytes, release_at) "
                        + "VALUES (?, ?, ?, ?, 0, 0, 'PREVIEW', ?, ?, ?, ?)",
                batchId, sourceId, fileName, rows.size(), type.name(), uploadedBy, fileSizeBytes, scheduledRelease);

        int validCount = 0;
        int invalidCount = 0;
        var seenKeys = new java.util.HashSet<String>();
        for (PreparedImportRow prepared : preparedRows) {
            ParsedImportRow row = prepared.row();
            ContentPayloadValidator.ValidationResult result = prepared.result();
            List<String> errors = prepared.errors();
            UUID existingContentId = errors.isEmpty() ? existingContent.get(result.dedupeKey()) : null;
            boolean duplicateInFile = false;
            if (errors.isEmpty()) {
                duplicateInFile = !seenKeys.add(result.dedupeKey());
            }
            String status = !errors.isEmpty() ? "INVALID"
                    : existingContentId != null || duplicateInFile ? "DUPLICATE" : "VALID";
            if (status.equals("VALID")) validCount++; else invalidCount++;

            UUID itemId = UUID.randomUUID();
            jdbcTemplate.update(
                    "INSERT INTO import_items (id, import_batch_id, raw_data, status, row_number, "
                            + "normalized_data, validation_errors, dedupe_key, title, duplicate_of_content_id) "
                            + "VALUES (?, ?, ?::jsonb, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)",
                    itemId, batchId, toJson(row.data()), status, row.rowNumber(),
                    toJson(result.normalizedData()), toJson(errors), result.dedupeKey(),
                    result.title(), existingContentId);
        }
        jdbcTemplate.update(
                "UPDATE import_batches SET success_count = ?, failed_count = ?, "
                        + "status = ?, completed_at = CASE WHEN ? = 0 THEN now() ELSE NULL END WHERE id = ?",
                validCount, invalidCount, validCount == 0 ? "NO_VALID_ROWS" : "PREVIEW", validCount, batchId);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional(readOnly = true)
    public List<BatchSummary> listBatches(int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, 100));
        return jdbcTemplate.query(batchSummarySql() + " WHERE b.content_type IS NOT NULL "
                        + "GROUP BY b.id ORDER BY b.created_at DESC LIMIT ?",
                (rs, rowNum) -> mapBatchSummary(rs), limit);
    }

    @Transactional(readOnly = true)
    public BatchDetails getBatch(UUID batchId, int requestedOffset, int requestedLimit) {
        return getBatch(batchId, requestedOffset, requestedLimit, null, null);
    }

    @Transactional(readOnly = true)
    public BatchDetails getBatch(UUID batchId, int requestedOffset, int requestedLimit,
            String requestedStatus, String requestedSearch) {
        return getBatch(batchId, requestedOffset, requestedLimit, requestedStatus, requestedSearch, null);
    }

    @Transactional(readOnly = true)
    public BatchDetails getBatch(UUID batchId, int requestedOffset, int requestedLimit,
            String requestedStatus, String requestedSearch, String requestedCategory) {
        int offset = Math.max(0, Math.min(requestedOffset, ImportFileParser.MAX_ROWS));
        int limit = Math.max(1, Math.min(requestedLimit, PREVIEW_LIMIT));
        String category = requestedCategory == null || requestedCategory.isBlank()
                || "ALL".equalsIgnoreCase(requestedCategory.trim())
                ? null : requestedCategory.trim().toUpperCase(Locale.ROOT);
        if (category != null && !Set.of("MISSING_FIELDS", "UNCERTAIN",
                "AUTO_FILLED_VALID", "AUTO_FILLED_INVALID").contains(category)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bộ lọc phân loại không hợp lệ.");
        }
        String status = category != null ? null : requestedStatus == null || requestedStatus.isBlank()
                || "ALL".equalsIgnoreCase(requestedStatus.trim())
                ? null : requestedStatus.trim().toUpperCase(Locale.ROOT);
        if (status != null && !Set.of("VALID", "INVALID", "DUPLICATE", "PUBLISHED", "DELETED").contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bộ lọc trạng thái không hợp lệ.");
        }
        String search = requestedSearch == null || requestedSearch.isBlank()
                ? null : "%" + escapeLike(requestedSearch.trim().toLowerCase(Locale.ROOT)) + "%";
        BatchSummary summary;
        try {
            summary = jdbcTemplate.queryForObject(batchSummarySql()
                            + " WHERE b.id = ? AND b.content_type IS NOT NULL GROUP BY b.id",
                    (rs, rowNum) -> mapBatchSummary(rs), batchId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô nhập.");
        }
        StringBuilder filterSql = new StringBuilder(" WHERE item.import_batch_id = ?");
        List<Object> filterParameters = new ArrayList<>();
        filterParameters.add(batchId);
        if (category != null) {
            switch (category) {
                case "MISSING_FIELDS" -> filterSql.append("""
                         AND item.status = 'INVALID'
                         AND EXISTS (
                             SELECT 1
                             FROM jsonb_array_elements_text(
                                 CASE WHEN jsonb_typeof(item.validation_errors) = 'array'
                                     THEN item.validation_errors ELSE '[]'::jsonb END
                             ) AS error(value)
                             WHERE error.value ~* '(thiếu trường|thiếu dữ liệu|cần có|bắt buộc|required|missing required)'
                         )
                        """);
                case "UNCERTAIN" -> filterSql.append("""
                         AND item.status = 'INVALID'
                         AND NOT EXISTS (
                             SELECT 1
                             FROM jsonb_array_elements_text(
                                 CASE WHEN jsonb_typeof(item.validation_errors) = 'array'
                                     THEN item.validation_errors ELSE '[]'::jsonb END
                             ) AS error(value)
                             WHERE error.value ~* '(thiếu trường|thiếu dữ liệu|cần có|bắt buộc|required|missing required)'
                         )
                        """);
                case "AUTO_FILLED_VALID" -> filterSql.append("""
                         AND item.status = 'VALID'
                         AND item.raw_data ->> '_dictionaryAutoFilled' = 'true'
                        """);
                case "AUTO_FILLED_INVALID" -> filterSql.append("""
                         AND item.status = 'INVALID'
                         AND item.raw_data ->> '_dictionaryAutoFilled' = 'true'
                        """);
                default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Bộ lọc phân loại không hợp lệ.");
            }
        }
        if (status != null) {
            filterSql.append(" AND item.status = ?");
            filterParameters.add(status);
        }
        if (search != null) {
            filterSql.append("""
                     AND (item.normalized_data::text ILIKE ? ESCAPE '!'
                          OR item.raw_data::text ILIKE ? ESCAPE '!'
                          OR item.validation_errors::text ILIKE ? ESCAPE '!'
                          OR item.row_number::text ILIKE ? ESCAPE '!')
                    """);
            filterParameters.add(search);
            filterParameters.add(search);
            filterParameters.add(search);
            filterParameters.add(search);
        }
        filterSql.append(' ');
        Long matchingRecords = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM import_items item" + filterSql, Long.class, filterParameters.toArray());
        List<Object> itemParameters = new ArrayList<>(filterParameters);
        itemParameters.add(limit);
        itemParameters.add(offset);
        List<PreviewItem> items = jdbcTemplate.query(
                """
                SELECT item.id, item.row_number, item.status, item.raw_data, item.normalized_data,
                       item.validation_errors, item.duplicate_of_content_id, item.duplicate_resolution,
                       COALESCE(published.title, batch_duplicate.title) AS duplicate_of_title,
                       COALESCE(published.payload_json, batch_duplicate.normalized_data) AS duplicate_of_data,
                       batch_duplicate.row_number AS duplicate_of_row_number,
                       CASE WHEN published.id IS NOT NULL THEN 'PUBLISHED'
                            WHEN batch_duplicate.id IS NOT NULL THEN 'BATCH'
                            ELSE NULL END AS duplicate_source
                FROM import_items item
                LEFT JOIN imported_content published ON published.id = item.duplicate_of_content_id
                LEFT JOIN LATERAL (
                    SELECT source.id, source.row_number, source.title, source.normalized_data
                    FROM import_items source
                    WHERE source.import_batch_id = item.import_batch_id
                      AND source.id <> item.id
                      AND source.dedupe_key = item.dedupe_key
                      AND source.row_number < item.row_number
                      AND source.status IN ('VALID', 'PUBLISHED')
                    ORDER BY source.row_number
                    LIMIT 1
                ) batch_duplicate ON item.duplicate_of_content_id IS NULL
                """ + filterSql + """
                ORDER BY item.row_number
                LIMIT ? OFFSET ?
                """,
                (rs, rowNum) -> new PreviewItem(rs.getObject("id", UUID.class), rs.getInt("row_number"),
                        rs.getString("status"), readJsonObject(rs.getString("raw_data")),
                        readJsonObject(rs.getString("normalized_data")),
                        readStringList(rs.getString("validation_errors")),
                        rs.getObject("duplicate_of_content_id", UUID.class),
                        rs.getString("duplicate_of_title"),
                        readJsonObject(rs.getString("duplicate_of_data")),
                        (Integer) rs.getObject("duplicate_of_row_number"),
                        rs.getString("duplicate_source"), rs.getString("duplicate_resolution")),
                itemParameters.toArray());
        long totalMatchingRecords = matchingRecords == null ? 0 : matchingRecords;
        StringBuilder countScopeSql = new StringBuilder(" WHERE item.import_batch_id = ?");
        List<Object> countParameters = new ArrayList<>();
        countParameters.add(batchId);
        if (category == null && status != null) {
            countScopeSql.append(" AND item.status = ?");
            countParameters.add(status);
        }
        if (search != null) {
            countScopeSql.append("""
                     AND (item.normalized_data::text ILIKE ? ESCAPE '!'
                          OR item.raw_data::text ILIKE ? ESCAPE '!'
                          OR item.validation_errors::text ILIKE ? ESCAPE '!'
                          OR item.row_number::text ILIKE ? ESCAPE '!')
                    """);
            countParameters.add(search);
            countParameters.add(search);
            countParameters.add(search);
            countParameters.add(search);
        }
        PreviewFilterCounts filterCounts = jdbcTemplate.queryForObject("""
                SELECT count(*) AS all_count,
                       count(*) FILTER (WHERE item.status = 'INVALID'
                           AND EXISTS (
                               SELECT 1
                               FROM jsonb_array_elements_text(
                                   CASE WHEN jsonb_typeof(item.validation_errors) = 'array'
                                       THEN item.validation_errors ELSE '[]'::jsonb END
                               ) AS error(value)
                               WHERE error.value ~* '(thiếu trường|thiếu dữ liệu|cần có|bắt buộc|required|missing required)'
                           )) AS missing_fields_count,
                       count(*) FILTER (WHERE item.status = 'INVALID'
                           AND NOT EXISTS (
                               SELECT 1
                               FROM jsonb_array_elements_text(
                                   CASE WHEN jsonb_typeof(item.validation_errors) = 'array'
                                       THEN item.validation_errors ELSE '[]'::jsonb END
                               ) AS error(value)
                               WHERE error.value ~* '(thiếu trường|thiếu dữ liệu|cần có|bắt buộc|required|missing required)'
                           )) AS uncertain_count,
                       count(*) FILTER (WHERE item.raw_data ->> '_dictionaryAutoFilled' = 'true'
                           AND item.status = 'VALID') AS auto_filled_valid_count,
                       count(*) FILTER (WHERE item.raw_data ->> '_dictionaryAutoFilled' = 'true'
                           AND item.status = 'INVALID') AS auto_filled_invalid_count
                FROM import_items item
                """ + countScopeSql, (rs, rowNum) -> new PreviewFilterCounts(
                rs.getLong("all_count"),
                rs.getLong("missing_fields_count"),
                rs.getLong("uncertain_count"),
                rs.getLong("auto_filled_valid_count"),
                rs.getLong("auto_filled_invalid_count")), countParameters.toArray());
        return new BatchDetails(summary, items, offset, limit, totalMatchingRecords,
                totalMatchingRecords > offset + items.size(), filterCounts);
    }

    @Transactional(readOnly = true)
    public String exportBatchReviewCsv(UUID batchId) {
        try {
            jdbcTemplate.queryForObject("SELECT id FROM import_batches WHERE id = ?", UUID.class, batchId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô nhập.");
        }

        List<String> rows = jdbcTemplate.query(
                """
                SELECT item.row_number, item.status, item.raw_data, item.normalized_data,
                       item.validation_errors, item.duplicate_resolution,
                       COALESCE(published.title, batch_duplicate.title,
                                published.payload_json ->> 'word',
                                batch_duplicate.normalized_data ->> 'word') AS duplicate_of_title,
                       batch_duplicate.row_number AS duplicate_of_row_number,
                       CASE WHEN published.id IS NOT NULL THEN 'PUBLISHED'
                            WHEN batch_duplicate.id IS NOT NULL THEN 'BATCH'
                            ELSE NULL END AS duplicate_source,
                       COALESCE(published.payload_json, batch_duplicate.normalized_data)::text
                           AS duplicate_of_data
                FROM import_items item
                LEFT JOIN imported_content published ON published.id = item.duplicate_of_content_id
                LEFT JOIN LATERAL (
                    SELECT source.id, source.row_number, source.title, source.normalized_data
                    FROM import_items source
                    WHERE source.import_batch_id = item.import_batch_id
                      AND source.id <> item.id
                      AND source.dedupe_key = item.dedupe_key
                      AND source.row_number < item.row_number
                      AND source.status IN ('VALID', 'PUBLISHED')
                    ORDER BY source.row_number
                    LIMIT 1
                ) batch_duplicate ON item.duplicate_of_content_id IS NULL
                WHERE item.import_batch_id = ?
                ORDER BY item.row_number
                """,
                (rs, rowNum) -> {
                    JsonNode raw = readJson(rs.getString("raw_data"));
                    JsonNode normalized = readJson(rs.getString("normalized_data"));
                    JsonNode duplicate = readJson(rs.getString("duplicate_of_data"));
                    return String.join(",",
                            csvCell(rs.getInt("row_number")),
                            csvCell(rs.getString("status")),
                            csvCell(firstReportText(normalized, raw, "word", "title", "questionText", "term")),
                            csvCell(firstReportText(normalized, raw, "pos", "partOfSpeech")),
                            csvCell(firstReportText(normalized, raw, "ipa")),
                            csvCell(firstReportText(normalized, raw, "meaning", "explanation", "rule",
                                    "content", "passage", "transcript")),
                            csvCell(String.join(" | ", readStringList(rs.getString("validation_errors")))),
                            csvCell(rs.getString("duplicate_source")),
                            csvCell(rs.getObject("duplicate_of_row_number")),
                            csvCell(rs.getString("duplicate_of_title")),
                            csvCell(rs.getString("duplicate_resolution")),
                            csvCell(toJson(duplicate)),
                            csvCell(toJson(normalized)),
                            csvCell(toJson(raw)));
                }, batchId);

        String header = "row_number,status,word_or_title,part_of_speech,ipa,meaning_or_content,"
                + "validation_errors,duplicate_source,duplicate_row_number,duplicate_target,"
                + "duplicate_resolution,duplicate_target_json,normalized_data_json,raw_data_json";
        return "\uFEFF" + header + "\r\n" + String.join("\r\n", rows) + (rows.isEmpty() ? "" : "\r\n");
    }

    private String firstReportText(JsonNode primary, JsonNode fallback, String... fields) {
        for (String field : fields) {
            String value = primary.path(field).asText("").trim();
            if (value.isBlank()) value = fallback.path(field).asText("").trim();
            if (!value.isBlank()) return value;
        }
        return "";
    }

    private String csvCell(Object value) {
        String text = value == null ? "" : String.valueOf(value);
        if (text.matches("^[\\s\\u0000-\\u0020]*[=+@-].*")) {
            text = "'" + text;
        }
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    @Transactional
    public BatchDetails revalidateBatch(UUID batchId) {
        ContentType type = requireEditableBatch(batchId);
        refreshBatchPreview(batchId, type);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional
    public void deleteBatch(UUID batchId) {
        List<EditableBatch> batches = jdbcTemplate.query(
                "SELECT content_type, status FROM import_batches WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> new EditableBatch(ContentType.valueOf(rs.getString("content_type")),
                        rs.getString("status")), batchId);
        if (batches.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô nhập.");
        }
        EditableBatch batch = batches.getFirst();
        if ("PUBLISHED".equals(batch.status()) || "PARTIAL".equals(batch.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không được xóa lô import đã publish dữ liệu.");
        }
        jdbcTemplate.update("DELETE FROM import_items WHERE import_batch_id = ?", batchId);
        jdbcTemplate.update("DELETE FROM import_batches WHERE id = ?", batchId);
    }

    @Transactional
    public BatchDetails addVocabularyPreviewItem(UUID batchId, Map<String, Object> data) {
        ContentType type = requireEditableBatch(batchId);
        JsonNode raw = vocabularyPayload(data);
        int rowNumber = jdbcTemplate.queryForObject(
                "SELECT coalesce(max(row_number), 0) + 1 FROM import_items WHERE import_batch_id = ?",
                Integer.class, batchId);
        insertPreviewItem(batchId, type, raw, rowNumber);
        refreshBatchPreview(batchId, type);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional
    public BatchDetails updateVocabularyPreviewItem(UUID batchId, UUID itemId, Map<String, Object> data) {
        ContentType type = requireEditableBatch(batchId);
        if (data == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu cập nhật không được để trống.");
        }
        JsonNode raw = objectMapper.valueToTree(data);
        int updated = jdbcTemplate.update(
                "UPDATE import_items SET raw_data = ?::jsonb, duplicate_resolution = NULL "
                        + "WHERE id = ? AND import_batch_id = ?",
                toJson(raw), itemId, batchId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy dòng xem trước.");
        }
        refreshBatchPreview(batchId, type);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional
    public BatchDetails updateVocabularyPreviewItems(UUID batchId, List<VocabularyPreviewItemUpdate> updates) {
        requireEditableVocabularyBatch(batchId);
        if (updates == null || updates.isEmpty() || updates.size() > ImportFileParser.MAX_ROWS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cập nhật hàng loạt phải có từ 1 đến " + ImportFileParser.MAX_ROWS + " dòng.");
        }
        Set<UUID> itemIds = new java.util.HashSet<>();
        for (VocabularyPreviewItemUpdate update : updates) {
            if (update == null || update.itemId() == null || update.data() == null
                    || !itemIds.add(update.itemId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Danh sách cập nhật có dòng thiếu mã, dữ liệu hoặc bị trùng.");
            }
            int updated = jdbcTemplate.update(
                    "UPDATE import_items SET raw_data = ?::jsonb, duplicate_resolution = NULL "
                            + "WHERE id = ? AND import_batch_id = ?",
                    toJson(objectMapper.valueToTree(update.data())), update.itemId(), batchId);
            if (updated == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy một trong các dòng xem trước cần cập nhật.");
            }
        }
        refreshVocabularyPreview(batchId);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional
    public BatchDetails approveVocabularyPreviewItem(UUID batchId, UUID itemId) {
        requireEditableVocabularyBatch(batchId);
        List<JsonNode> normalizedItems = jdbcTemplate.query(
                "SELECT normalized_data FROM import_items WHERE id = ? AND import_batch_id = ? AND status = 'INVALID'",
                (rs, rowNum) -> readJson(rs.getString(1)), itemId, batchId);
        if (!normalizedItems.isEmpty()) {
            requireVocabularyPersistable(normalizedItems.getFirst());
        }
        int updated = jdbcTemplate.update("""
                UPDATE import_items
                SET raw_data = jsonb_set(raw_data, '{_manualApproved}', 'true'::jsonb, true),
                    validation_errors = '[]'::jsonb,
                    status = 'VALID'
                WHERE id = ? AND import_batch_id = ? AND status = 'INVALID'
                """, itemId, batchId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Dòng không còn ở trạng thái lỗi để duyệt.");
        }
        refreshVocabularyPreview(batchId);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional
    public BatchDetails approveAutoFilledInvalidVocabularyItems(UUID batchId) {
        requireEditableVocabularyBatch(batchId);
        List<JsonNode> normalizedItems = jdbcTemplate.query(
                "SELECT normalized_data FROM import_items WHERE import_batch_id = ? "
                        + "AND status = 'INVALID' AND raw_data ->> '_dictionaryAutoFilled' = 'true'",
                (rs, rowNum) -> readJson(rs.getString(1)), batchId);
        if (normalizedItems.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không còn mục auto điền đang lỗi để duyệt.");
        }
        normalizedItems.forEach(this::requireVocabularyPersistable);
        int approvedCount = jdbcTemplate.update("""
                UPDATE import_items
                SET raw_data = jsonb_set(raw_data, '{_manualApproved}', 'true'::jsonb, true),
                    validation_errors = '[]'::jsonb,
                    status = 'VALID'
                WHERE import_batch_id = ?
                  AND status = 'INVALID'
                  AND raw_data ->> '_dictionaryAutoFilled' = 'true'
                """, batchId);
        if (approvedCount == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không còn mục auto điền đang lỗi để duyệt.");
        }
        refreshVocabularyPreview(batchId);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional
    public BatchDetails approveUncertainVocabularyItems(UUID batchId) {
        requireEditableVocabularyBatch(batchId);
        String uncertainCondition = """
                status = 'INVALID'
                AND NOT EXISTS (
                    SELECT 1
                    FROM jsonb_array_elements_text(
                        CASE WHEN jsonb_typeof(validation_errors) = 'array'
                            THEN validation_errors ELSE '[]'::jsonb END
                    ) AS error(value)
                    WHERE error.value ~* '(thiếu trường|thiếu dữ liệu|cần có|bắt buộc|required|missing required)'
                )
                """;
        List<JsonNode> normalizedItems = jdbcTemplate.query(
                "SELECT normalized_data FROM import_items WHERE import_batch_id = ? AND "
                        + uncertainCondition,
                (rs, rowNum) -> readJson(rs.getString(1)), batchId);
        if (normalizedItems.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không còn mục không chắc chắn cần rà soát để duyệt.");
        }
        normalizedItems.forEach(this::requireVocabularyPersistable);
        int approvedCount = jdbcTemplate.update("""
                UPDATE import_items
                SET raw_data = jsonb_set(raw_data, '{_manualApproved}', 'true'::jsonb, true),
                    validation_errors = '[]'::jsonb,
                    status = 'VALID'
                WHERE import_batch_id = ?
                  AND status = 'INVALID'
                  AND NOT EXISTS (
                      SELECT 1
                      FROM jsonb_array_elements_text(
                          CASE WHEN jsonb_typeof(validation_errors) = 'array'
                              THEN validation_errors ELSE '[]'::jsonb END
                      ) AS error(value)
                      WHERE error.value ~* '(thiếu trường|thiếu dữ liệu|cần có|bắt buộc|required|missing required)'
                  )
                """, batchId);
        if (approvedCount == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không còn mục không chắc chắn cần rà soát để duyệt.");
        }
        refreshVocabularyPreview(batchId);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    private void requireVocabularyPersistable(JsonNode normalizedData) {
        List<String> storageErrors = validator.vocabularyPersistenceErrors(normalizedData);
        if (!storageErrors.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể duyệt mục này vì dữ liệu vượt giới hạn lưu trữ. "
                            + String.join(" ", storageErrors));
        }
    }

    private JsonNode vocabularyPayload(Map<String, Object> data) {
        if (data == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu không được để trống.");
        }
        return objectMapper.valueToTree(data);
    }

    @Transactional
    public BatchDetails deleteVocabularyPreviewItem(UUID batchId, UUID itemId) {
        ContentType type = requireEditableBatch(batchId);
        int deleted = jdbcTemplate.update(
                "DELETE FROM import_items WHERE id = ? AND import_batch_id = ?",
                itemId, batchId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy dòng xem trước.");
        }
        jdbcTemplate.update("""
                WITH numbered AS (
                    SELECT id, row_number() OVER (ORDER BY row_number, id) AS new_row_number
                    FROM import_items
                    WHERE import_batch_id = ?
                )
                UPDATE import_items item
                SET row_number = numbered.new_row_number
                FROM numbered
                WHERE item.id = numbered.id
                """, batchId);
        refreshBatchPreview(batchId, type);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    @Transactional
    public BatchDetails resolveVocabularyDuplicate(UUID batchId, UUID itemId, String resolution) {
        requireEditableVocabularyBatch(batchId);
        if (!Set.of("ADD_MEANING", "CREATE_NEW").contains(resolution)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lựa chọn xử lý từ trùng không hợp lệ.");
        }
        List<DuplicatePreviewItem> matches = jdbcTemplate.query(
                "SELECT raw_data, normalized_data, dedupe_key, status FROM import_items "
                        + "WHERE id = ? AND import_batch_id = ? FOR UPDATE",
                (rs, rowNum) -> new DuplicatePreviewItem(readJson(rs.getString("raw_data")),
                        readJson(rs.getString("normalized_data")), rs.getString("dedupe_key"),
                        rs.getString("status")),
                itemId, batchId);
        if (matches.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy dòng xem trước.");
        }
        DuplicatePreviewItem item = matches.getFirst();
        if (!"DUPLICATE".equals(item.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Dòng này không còn ở trạng thái trùng từ.");
        }

        if ("ADD_MEANING".equals(resolution)) {
            UUID existingContentId = jdbcTemplate.query(
                    "SELECT duplicate_of_content_id FROM import_items "
                            + "WHERE id = ? AND duplicate_of_content_id IS NOT NULL",
                    (rs, rowNum) -> rs.getObject(1, UUID.class), itemId).stream().findFirst().orElse(null);
            if (existingContentId == null) {
                List<UUID> batchMatches = jdbcTemplate.query(
                        "SELECT id FROM import_items WHERE import_batch_id = ? AND id <> ? "
                                + "AND dedupe_key = ? AND status = 'VALID' ORDER BY row_number LIMIT 1",
                        (rs, rowNum) -> rs.getObject("id", UUID.class), batchId, itemId, item.dedupeKey());
                if (batchMatches.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Không tìm thấy từ đã publish hoặc dòng hợp lệ trong lô để bổ sung nghĩa.");
                }
            }
        } else {
            ObjectNode normalized = item.normalizedData().deepCopy();
            normalized.put("duplicateResolution", resolution);
            jdbcTemplate.update(
                    "UPDATE import_items SET duplicate_resolution = ?, dedupe_key = ?, "
                            + "normalized_data = ?::jsonb, status = 'VALID', duplicate_of_content_id = NULL "
                            + "WHERE id = ?",
                    resolution, item.dedupeKey() + ":" + itemId, toJson(normalized), itemId);
            refreshVocabularyPreview(batchId);
            return getBatch(batchId, 0, PREVIEW_LIMIT);
        }
        jdbcTemplate.update(
                "UPDATE import_items SET duplicate_resolution = ? WHERE id = ?", resolution, itemId);
        refreshVocabularyPreview(batchId);
        return getBatch(batchId, 0, PREVIEW_LIMIT);
    }

    private void appendMeaning(ObjectNode payload, String meaning) {
        if (meaning.isBlank()) return;
        String current = payload.path("meaning").asText("").trim();
        if (current.isBlank()) {
            payload.put("meaning", meaning);
        } else if (java.util.Arrays.stream(current.split("\\s*;\\s*"))
                .noneMatch(existing -> existing.equalsIgnoreCase(meaning))) {
            payload.put("meaning", current + "; " + meaning);
        }
    }

    private void insertPreviewItem(UUID batchId, ContentType type, JsonNode raw, int rowNumber) {
        ContentPayloadValidator.ValidationResult result = validator.validate(type, raw);
        jdbcTemplate.update(
                "INSERT INTO import_items (id, import_batch_id, raw_data, status, row_number, "
                        + "normalized_data, validation_errors, dedupe_key, title) "
                        + "VALUES (?, ?, ?::jsonb, 'INVALID', ?, ?::jsonb, ?::jsonb, ?, ?)",
                UUID.randomUUID(), batchId, toJson(raw), rowNumber,
                toJson(result.normalizedData()), toJson(result.errors()), result.dedupeKey(), result.title());
    }

    private ContentType requireEditableBatch(UUID batchId) {
        List<EditableBatch> batches = jdbcTemplate.query(
                "SELECT content_type, status FROM import_batches WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> new EditableBatch(ContentType.valueOf(rs.getString("content_type")),
                        rs.getString("status")), batchId);
        if (batches.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô nhập.");
        }
        EditableBatch batch = batches.getFirst();
        if (!Set.of("PREVIEW", "NO_VALID_ROWS").contains(batch.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Chỉ có thể chỉnh sửa lô đang ở trạng thái xem trước.");
        }
        return batch.contentType();
    }

    private ContentType requireEditableVocabularyBatch(UUID batchId) {
        ContentType type = requireEditableBatch(batchId);
        if (type != ContentType.VOCABULARY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Chỉ hỗ trợ thao tác từ vựng đối với lô từ vựng.");
        }
        return type;
    }

    private void refreshVocabularyPreview(UUID batchId) {
        refreshBatchPreview(batchId, ContentType.VOCABULARY);
    }

    private void restoreMissingVocabularyBatchTarget(UUID batchId) {
        List<VocabularyBatchTarget> targets = jdbcTemplate.query(
                """
                SELECT DISTINCT normalized_data ->> 'setId' AS set_id,
                                normalized_data ->> 'setName' AS set_name
                FROM import_items
                WHERE import_batch_id = ?
                  AND NULLIF(BTRIM(normalized_data ->> 'setId'), '') IS NOT NULL
                """,
                (rs, rowNum) -> new VocabularyBatchTarget(rs.getString("set_id"), rs.getString("set_name")),
                batchId);
        if (targets.size() != 1) return;

        VocabularyBatchTarget target = targets.getFirst();
        jdbcTemplate.update(
                """
                UPDATE import_items
                SET raw_data = jsonb_set(
                        jsonb_set(COALESCE(raw_data, '{}'::jsonb), '{setId}', to_jsonb(?::text), true),
                        '{setName}', to_jsonb(?::text), true),
                    normalized_data = jsonb_set(
                        jsonb_set(COALESCE(normalized_data, '{}'::jsonb), '{setId}', to_jsonb(?::text), true),
                        '{setName}', to_jsonb(?::text), true)
                WHERE import_batch_id = ?
                  AND NULLIF(BTRIM(normalized_data ->> 'setId'), '') IS NULL
                  AND NULLIF(BTRIM(normalized_data ->> 'set_id'), '') IS NULL
                  AND NULLIF(BTRIM(normalized_data ->> 'topic'), '') IS NULL
                  AND NULLIF(BTRIM(normalized_data ->> 'category'), '') IS NULL
                  AND NULLIF(BTRIM(normalized_data ->> 'setName'), '') IS NULL
                """,
                target.setId(), target.setName() == null ? "" : target.setName(),
                target.setId(), target.setName() == null ? "" : target.setName(), batchId);
    }

    private void refreshBatchPreview(UUID batchId, ContentType type) {
        List<PreviewRevalidation> rows = jdbcTemplate.query(
                "SELECT id, raw_data, duplicate_resolution FROM import_items WHERE import_batch_id = ? ORDER BY row_number, id",
                (rs, rowNum) -> new PreviewRevalidation(rs.getObject("id", UUID.class),
                        readJson(rs.getString("raw_data")), rs.getString("duplicate_resolution")), batchId);
        List<ContentPayloadValidator.ValidationResult> validations = rows.stream()
                .map(row -> validator.validate(type, row.rawData()))
                .toList();
        Set<String> dedupeKeys = new java.util.HashSet<>();
        validations.stream().filter(validation -> validation.valid())
                .forEach(result -> dedupeKeys.add(result.dedupeKey()));
        Map<String, UUID> existingContent = findExistingContentIds(
                type, validations, dedupeKeys);
        Set<String> seenKeys = new java.util.HashSet<>();
        int validCount = 0;
        int failedCount = 0;

        for (int i = 0; i < rows.size(); i++) {
            PreviewRevalidation row = rows.get(i);
            ContentPayloadValidator.ValidationResult result = validations.get(i);
            List<String> errors = new ArrayList<>(result.errors());
            appendRecognitionIssue(row.rawData(), errors);
            boolean manuallyApproved = row.rawData().path("_manualApproved").asBoolean(false);
            if (manuallyApproved) {
                List<String> persistenceErrors = validator.vocabularyPersistenceErrors(result.normalizedData());
                errors.removeIf(error -> !persistenceErrors.contains(error));
            }
            UUID existingId = errors.isEmpty() ? existingContent.get(result.dedupeKey()) : null;
            boolean duplicateInFile = errors.isEmpty() && !seenKeys.add(result.dedupeKey());
            ObjectNode normalized = result.normalizedData();
            if ("CREATE_NEW".equals(row.duplicateResolution())) {
                normalized.put("duplicateResolution", "CREATE_NEW");
            }
            String dedupeKey = "CREATE_NEW".equals(row.duplicateResolution())
                    ? result.dedupeKey() + ":" + row.id() : result.dedupeKey();
            String status = !errors.isEmpty() ? "INVALID"
                    : "CREATE_NEW".equals(row.duplicateResolution())
                            || "ADD_MEANING".equals(row.duplicateResolution()) ? "VALID"
                    : existingId != null || duplicateInFile ? "DUPLICATE" : "VALID";
            if ("VALID".equals(status)) validCount++;
            else failedCount++;
            jdbcTemplate.update(
                    "UPDATE import_items SET normalized_data = ?::jsonb, validation_errors = ?::jsonb, "
                            + "dedupe_key = ?, title = ?, status = ?, duplicate_of_content_id = ? WHERE id = ?",
                    toJson(normalized), toJson(errors), dedupeKey, result.title(),
                    status, "CREATE_NEW".equals(row.duplicateResolution()) ? null : existingId, row.id());
        }

        jdbcTemplate.update(
                "UPDATE import_batches SET total_records = ?, success_count = ?, failed_count = ?, "
                        + "status = ?, completed_at = CASE WHEN ? = 0 THEN now() ELSE NULL END WHERE id = ?",
                rows.size(), validCount, failedCount, validCount == 0 ? "NO_VALID_ROWS" : "PREVIEW",
                validCount, batchId);
    }

    private void appendRecognitionIssue(JsonNode rawData, List<String> errors) {
        String issue = rawData.path(DocumentContentRecognizer.RECOGNITION_ISSUE_FIELD).asText("").trim();
        if (!issue.isBlank()) errors.add(issue);
    }

    @Transactional
    public BatchSummary publish(UUID batchId, UUID publishedBy) {
        return publish(batchId, publishedBy, false);
    }

    @Transactional
    public BatchSummary publish(UUID batchId, UUID publishedBy, boolean alsoSyncListeningQuestionsToBank) {
        return publish(batchId, publishedBy, alsoSyncListeningQuestionsToBank, false);
    }

    @Transactional
    public BatchSummary publish(UUID batchId, UUID publishedBy, boolean alsoSyncListeningQuestionsToBank,
            boolean overwriteDuplicates) {
        BatchForPublish batch;
        try {
            batch = jdbcTemplate.queryForObject(
                    "SELECT id, content_type, status, total_records, release_at, scheduled_by FROM import_batches WHERE id = ? FOR UPDATE",
                    (rs, rowNum) -> new BatchForPublish(rs.getObject("id", UUID.class),
                            ContentType.valueOf(rs.getString("content_type")), rs.getString("status"),
                            rs.getInt("total_records"),
                            rs.getTimestamp("release_at") == null ? null : rs.getTimestamp("release_at").toInstant(),
                            rs.getObject("scheduled_by", UUID.class)),
                    batchId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô nhập.");
        }
        if (!"PREVIEW".equals(batch.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lô nhập này đã được xử lý và không thể publish lại.");
        }
        if (batch.contentType() == ContentType.VOCABULARY) {
            restoreMissingVocabularyBatchTarget(batchId);
            List<String> storageErrors = jdbcTemplate.query(
                    "SELECT row_number, normalized_data FROM import_items "
                            + "WHERE import_batch_id = ? AND status = 'VALID' ORDER BY row_number",
                    (rs, rowNum) -> {
                        List<String> errors = validator.vocabularyPersistenceErrors(
                                readJson(rs.getString("normalized_data")));
                        return errors.isEmpty() ? ""
                                : "Dòng " + rs.getInt("row_number") + ": " + String.join(" ", errors);
                    },
                    batchId).stream().filter(message -> !message.isBlank()).toList();
            if (!storageErrors.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể publish vì có dòng vượt giới hạn lưu trữ. Hãy bấm kiểm tra lại trong preview, "
                                + "sửa các dòng được báo lỗi rồi publish lại. "
                                + String.join(" ", storageErrors));
            }
            refreshVocabularyPreview(batchId);
        }

        List<ResolvedDuplicate> sameBatchAdditions = jdbcTemplate.query(
                "SELECT id, dedupe_key, normalized_data FROM import_items "
                        + "WHERE import_batch_id = ? AND status IN ('DUPLICATE', 'VALID') "
                        + "AND duplicate_resolution = 'ADD_MEANING' AND duplicate_of_content_id IS NULL "
                        + "ORDER BY row_number FOR UPDATE",
                (rs, rowNum) -> new ResolvedDuplicate(rs.getObject("id", UUID.class), null,
                        rs.getString("dedupe_key"), readJson(rs.getString("normalized_data"))),
                batchId);
        for (ResolvedDuplicate addition : sameBatchAdditions) {
            UUID targetId = jdbcTemplate.queryForObject(
                    "SELECT id FROM import_items WHERE import_batch_id = ? AND id <> ? "
                            + "AND dedupe_key = ? AND status = 'VALID' ORDER BY row_number LIMIT 1 FOR UPDATE",
                    (rs, rowNum) -> rs.getObject("id", UUID.class),
                    batchId, addition.id(), addition.dedupeKey());
            ObjectNode targetRaw = jdbcTemplate.queryForObject(
                    "SELECT raw_data FROM import_items WHERE id = ?",
                    (rs, rowNum) -> (ObjectNode) readJson(rs.getString(1)), targetId);
            ObjectNode targetNormalized = jdbcTemplate.queryForObject(
                    "SELECT normalized_data FROM import_items WHERE id = ?",
                    (rs, rowNum) -> (ObjectNode) readJson(rs.getString(1)), targetId);
            String meaning = addition.normalizedData().path("meaning").asText();
            appendMeaning(targetRaw, meaning);
            appendMeaning(targetNormalized, meaning);
            jdbcTemplate.update(
                    "UPDATE import_items SET raw_data = ?::jsonb, normalized_data = ?::jsonb WHERE id = ?",
                    toJson(targetRaw), toJson(targetNormalized), targetId);
        }

        String itemsFilterClause = overwriteDuplicates
                ? "(status = 'VALID' OR (status = 'DUPLICATE' AND COALESCE(jsonb_array_length(validation_errors), 0) = 0)) "
                : "status = 'VALID' ";
        List<PublishableItem> validItems = jdbcTemplate.query(
                "SELECT id, dedupe_key, title, normalized_data FROM import_items "
                        + "WHERE import_batch_id = ? AND " + itemsFilterClause
                        + "AND duplicate_resolution IS DISTINCT FROM 'ADD_MEANING' "
                        + "ORDER BY row_number FOR UPDATE",
                (rs, rowNum) -> new PublishableItem(rs.getObject("id", UUID.class), rs.getString("dedupe_key"),
                        rs.getString("title"), readJson(rs.getString("normalized_data"))),
                batchId);
        int publishedCount = 0;
        for (PublishableItem item : validItems) {
            JsonNode publishData = withReleaseAt(item.normalizedData(), batch.releaseAt());
            int inserted;
            if (batch.contentType() == ContentType.GRAMMAR) {
                inserted = jdbcTemplate.update(
                        "INSERT INTO imported_content (content_type, dedupe_key, title, payload_json, "
                                + "source_import_item_id, created_by) VALUES (?, ?, ?, ?::jsonb, ?, ?) "
                                + "ON CONFLICT (content_type, dedupe_key) DO UPDATE SET "
                                + "title = EXCLUDED.title, payload_json = EXCLUDED.payload_json, "
                                + "source_import_item_id = EXCLUDED.source_import_item_id, "
                                + "created_by = EXCLUDED.created_by, published_at = now() "
                                + "WHERE NOT EXISTS (SELECT 1 FROM grammar_topics g "
                                + "WHERE (NULLIF(EXCLUDED.payload_json ->> 'code', '') IS NOT NULL "
                                + "AND g.code = EXCLUDED.payload_json ->> 'code') "
                                + "OR lower(g.title) = lower(EXCLUDED.payload_json ->> 'title'))",
                        batch.contentType().name(), item.dedupeKey(), item.title(),
                        toJson(item.normalizedData()), item.id(), publishedBy);
            } else if (batch.contentType() == ContentType.VOCABULARY) {
                inserted = jdbcTemplate.update(
                        """
                        INSERT INTO imported_content (content_type, dedupe_key, title, payload_json,
                                source_import_item_id, created_by)
                        VALUES (?, ?, ?, ?::jsonb, ?, ?)
                        ON CONFLICT (content_type, dedupe_key) DO UPDATE SET
                            title = EXCLUDED.title,
                            payload_json = EXCLUDED.payload_json,
                            source_import_item_id = EXCLUDED.source_import_item_id,
                            created_by = EXCLUDED.created_by,
                            published_at = now()
                        WHERE NOT EXISTS (
                            SELECT 1 FROM vocabulary_items vi
                            WHERE lower(trim(vi.word)) = lower(trim(EXCLUDED.payload_json ->> 'word'))
                              AND vi.deleted_at IS NULL
                        )
                        """,
                        batch.contentType().name(), item.dedupeKey(), item.title(),
                        toJson(publishData), item.id(), publishedBy);
            } else if (batch.contentType() == ContentType.LISTENING) {
                inserted = jdbcTemplate.update(
                        "INSERT INTO imported_content (content_type, dedupe_key, title, payload_json, "
                                + "source_import_item_id, created_by) VALUES (?, ?, ?, ?::jsonb, ?, ?) "
                                + "ON CONFLICT (content_type, dedupe_key) DO UPDATE SET "
                                + "title = EXCLUDED.title, payload_json = EXCLUDED.payload_json, "
                                + "source_import_item_id = EXCLUDED.source_import_item_id, "
                                + "created_by = EXCLUDED.created_by, published_at = now()",
                        batch.contentType().name(), item.dedupeKey(), item.title(),
                        toJson(item.normalizedData()), item.id(), publishedBy);
            } else if (batch.contentType() == ContentType.QUESTION) {
                inserted = jdbcTemplate.update(
                        "INSERT INTO imported_content (content_type, dedupe_key, title, payload_json, "
                                + "source_import_item_id, created_by) VALUES (?, ?, ?, ?::jsonb, ?, ?) "
                                + "ON CONFLICT (content_type, dedupe_key) DO NOTHING",
                        batch.contentType().name(), item.dedupeKey(), item.title(),
                        toJson(publishData), item.id(), publishedBy);
            } else {
                inserted = jdbcTemplate.update(
                        "INSERT INTO imported_content (content_type, dedupe_key, title, payload_json, "
                                + "source_import_item_id, created_by) VALUES (?, ?, ?, ?::jsonb, ?, ?) "
                                + "ON CONFLICT (content_type, dedupe_key) DO NOTHING",
                        batch.contentType().name(), item.dedupeKey(), item.title(),
                        toJson(publishData), item.id(), publishedBy);
            }
            if (inserted == 1) {
                if (batch.contentType() == ContentType.GRAMMAR) {
                    grammarService.syncFromImportItem(item.normalizedData());
                } else if (batch.contentType() == ContentType.VOCABULARY) {
                    vocabularyService.syncFromImportItem(publishData);
                } else if (batch.contentType() == ContentType.READING && readingService != null) {
                    readingService.syncFromImportItem(item.normalizedData());
                } else if (batch.contentType() == ContentType.LISTENING && listeningService != null) {
                    listeningService.syncFromImportItem(item.normalizedData());
                    if (alsoSyncListeningQuestionsToBank && questionBankService != null) {
                        questionBankService.syncFromListeningImportItem(item.normalizedData());
                    }
                } else if (batch.contentType() == ContentType.QUESTION && questionBankService != null) {
                    questionBankService.syncFromImportItem(item.normalizedData());
                }
                jdbcTemplate.update("UPDATE import_items SET status = 'PUBLISHED' WHERE id = ?", item.id());
                publishedCount++;
            } else {
                if (batch.contentType() == ContentType.GRAMMAR) {
                    grammarService.syncFromImportItem(item.normalizedData());
                } else if (batch.contentType() == ContentType.VOCABULARY) {
                    vocabularyService.syncFromImportItem(publishData);
                } else if (batch.contentType() == ContentType.READING && readingService != null) {
                    readingService.syncFromImportItem(item.normalizedData());
                } else if (batch.contentType() == ContentType.LISTENING && listeningService != null) {
                    listeningService.syncFromImportItem(item.normalizedData());
                    if (alsoSyncListeningQuestionsToBank && questionBankService != null) {
                        questionBankService.syncFromListeningImportItem(item.normalizedData());
                    }
                }
                UUID duplicateId = findContentId(batch.contentType(), item.dedupeKey());
                jdbcTemplate.update(
                        "UPDATE import_items SET status = 'DUPLICATE', duplicate_of_content_id = ? WHERE id = ?",
                        duplicateId, item.id());
            }
        }

        List<ResolvedDuplicate> meaningAdditions = jdbcTemplate.query(
                "SELECT id, duplicate_of_content_id, normalized_data FROM import_items "
                        + "WHERE import_batch_id = ? AND status IN ('DUPLICATE', 'VALID') "
                        + "AND duplicate_resolution = 'ADD_MEANING' ORDER BY row_number FOR UPDATE",
                (rs, rowNum) -> new ResolvedDuplicate(rs.getObject("id", UUID.class),
                        rs.getObject("duplicate_of_content_id", UUID.class), null,
                        readJson(rs.getString("normalized_data"))),
                batchId);
        for (ResolvedDuplicate addition : meaningAdditions) {
            if (addition.existingContentId() != null) {
                JsonNode existingPayload = jdbcTemplate.queryForObject(
                        "SELECT payload_json FROM imported_content WHERE id = ? FOR UPDATE",
                        (rs, rowNum) -> readJson(rs.getString(1)), addition.existingContentId());
                ObjectNode merged = existingPayload.deepCopy();
                appendMeaning(merged, addition.normalizedData().path("meaning").asText());
                if (batch.releaseAt() != null) {
                    merged.put("releaseAt", batch.releaseAt().toString());
                }
                jdbcTemplate.update("UPDATE imported_content SET payload_json = ?::jsonb WHERE id = ?",
                        toJson(merged), addition.existingContentId());
                vocabularyService.syncFromImportItem(merged);
            }
            jdbcTemplate.update("UPDATE import_items SET status = 'PUBLISHED' WHERE id = ?", addition.id());
            publishedCount++;
        }

        int skippedCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM import_items WHERE import_batch_id = ? AND status IN ('INVALID', 'DUPLICATE')",
                Integer.class, batchId);
        String finalStatus = publishedCount == 0 ? "NO_VALID_ROWS"
                : skippedCount == 0 && publishedCount == batch.totalRecords() ? "PUBLISHED" : "PARTIAL";
        jdbcTemplate.update(
                "UPDATE import_batches SET status = ?, success_count = ?, failed_count = ?, completed_at = now() "
                        + "WHERE id = ?",
                finalStatus, publishedCount, skippedCount, batchId);
        return getBatch(batchId, 0, PREVIEW_LIMIT).batch();
    }

    @Transactional
    public BatchSummary publishScheduledBatch(UUID batchId) {
        BatchForPublish batch;
        try {
            batch = jdbcTemplate.queryForObject(
                    "SELECT id, content_type, status, total_records, release_at, scheduled_by FROM import_batches WHERE id = ? FOR UPDATE",
                    (rs, rowNum) -> new BatchForPublish(rs.getObject("id", UUID.class),
                            ContentType.valueOf(rs.getString("content_type")), rs.getString("status"),
                            rs.getInt("total_records"),
                            rs.getTimestamp("release_at") == null ? null : rs.getTimestamp("release_at").toInstant(),
                            rs.getObject("scheduled_by", UUID.class)),
                    batchId);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy lô nhập đã lên lịch.");
        }
        if (!"SCHEDULED".equals(batch.status())) {
            return getBatch(batchId, 0, 1).batch();
        }
        jdbcTemplate.update("UPDATE import_batches SET status = 'PREVIEW' WHERE id = ?", batchId);
        return publish(batchId, batch.scheduledBy());
    }

    @Transactional(readOnly = true)
    public List<UUID> listScheduledBatches() {
        return jdbcTemplate.query(
                "SELECT id FROM import_batches WHERE status = 'SCHEDULED' "
                        + "ORDER BY release_at, id LIMIT 100",
                (rs, rowNum) -> rs.getObject("id", UUID.class));
    }

    @Transactional(readOnly = true)
    public List<PublishedContent> listPublished(ContentType type, int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, 100));
        String sql = "SELECT id, content_type, title, payload_json, published_at FROM imported_content "
                + (type == null ? "" : "WHERE content_type = ? ")
                + "ORDER BY published_at DESC LIMIT ?";
        if (type == null) {
            return jdbcTemplate.query(sql, (rs, rowNum) -> mapPublished(rs), limit);
        }
        return jdbcTemplate.query(sql, (rs, rowNum) -> mapPublished(rs), type.name(), limit);
    }

    private UUID findContentId(ContentType type, String dedupeKey) {
        List<UUID> ids = jdbcTemplate.query(
                "SELECT id FROM imported_content WHERE content_type = ? AND dedupe_key = ? LIMIT 1",
                (rs, rowNum) -> rs.getObject("id", UUID.class), type.name(), dedupeKey);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private Map<String, UUID> findContentIds(ContentType type, Collection<String> dedupeKeys) {
        if (dedupeKeys.isEmpty()) return Map.of();
        return namedParameterJdbcTemplate.query(
                "SELECT dedupe_key, id FROM imported_content "
                        + "WHERE content_type = :type AND dedupe_key IN (:keys)",
                Map.of("type", type.name(), "keys", dedupeKeys),
                rs -> {
                    Map<String, UUID> found = new java.util.HashMap<>();
                    while (rs.next()) found.put(rs.getString("dedupe_key"), rs.getObject("id", UUID.class));
                    return found;
                });
    }

    private Map<String, UUID> findExistingContentIds(ContentType type,
                    Collection<ContentPayloadValidator.ValidationResult> validations, Collection<String> dedupeKeys) {
                if (type == ContentType.GRAMMAR) {
                    if (dedupeKeys.isEmpty()) return Map.of();
                    return namedParameterJdbcTemplate.query(
                            "SELECT ic.dedupe_key, ic.id FROM imported_content ic "
                                    + "WHERE ic.content_type = 'GRAMMAR' AND ic.dedupe_key IN (:keys) "
                                    + "AND EXISTS (SELECT 1 FROM grammar_topics g "
                                    + "WHERE (NULLIF(ic.payload_json ->> 'code', '') IS NOT NULL "
                                    + "AND g.code = ic.payload_json ->> 'code') "
                                    + "OR lower(g.title) = lower(ic.payload_json ->> 'title'))",
                            Map.of("keys", dedupeKeys),
                            rs -> {
                                Map<String, UUID> found = new java.util.HashMap<>();
                                while (rs.next()) found.put(rs.getString("dedupe_key"),
                                        rs.getObject("id", UUID.class));
                                return found;
                            });
                }
                if (type == ContentType.LISTENING) {
                    if (dedupeKeys.isEmpty()) return Map.of();
                    return namedParameterJdbcTemplate.query(
                            "SELECT ic.dedupe_key, ic.id FROM imported_content ic "
                                    + "WHERE ic.content_type = 'LISTENING' AND ic.dedupe_key IN (:keys) "
                                    + "AND (EXISTS (SELECT 1 FROM listening_dictation_cards c WHERE lower(c.title) = lower(ic.payload_json ->> 'title')) "
                                    + "OR EXISTS (SELECT 1 FROM listening_part_units u WHERE lower(u.title) = lower(ic.payload_json ->> 'title')))",
                            Map.of("keys", dedupeKeys),
                            rs -> {
                                Map<String, UUID> found = new java.util.HashMap<>();
                                while (rs.next()) found.put(rs.getString("dedupe_key"),
                                        rs.getObject("id", UUID.class));
                                return found;
                            });
                }
                if (type != ContentType.VOCABULARY) return findContentIds(type, dedupeKeys);

                Set<String> words = validations.stream()
                        .filter(validation -> validation.valid())
                        .map(result -> result.normalizedData().path("word").asText().trim().toLowerCase(Locale.ROOT))
                        .filter(word -> !word.isBlank())
                        .collect(java.util.stream.Collectors.toSet());
                if (words.isEmpty() || dedupeKeys.isEmpty()) return Map.of();
                Map<String, UUID> found = new java.util.HashMap<>();
                Map<String, UUID> publishedWords = namedParameterJdbcTemplate.query(
                        """
                        SELECT lower(trim(ic.payload_json ->> 'word')) AS word, ic.dedupe_key, ic.id
                        FROM imported_content ic
                        WHERE ic.content_type = 'VOCABULARY'
                          AND (ic.dedupe_key IN (:keys)
                               OR lower(trim(ic.payload_json ->> 'word')) IN (:words))
                          AND EXISTS (
                              SELECT 1 FROM vocabulary_items vi
                              WHERE lower(trim(vi.word)) = lower(trim(ic.payload_json ->> 'word'))
                                AND vi.deleted_at IS NULL
                          )
                        ORDER BY ic.published_at, ic.id
                        """,
                        Map.of("keys", dedupeKeys, "words", words),
                        rs -> {
                            Map<String, UUID> byWord = new java.util.HashMap<>();
                            while (rs.next()) {
                                UUID id = rs.getObject("id", UUID.class);
                                found.putIfAbsent(rs.getString("dedupe_key"), id);
                                byWord.putIfAbsent(rs.getString("word"), id);
                            }
                            return byWord;
                        });
                for (ContentPayloadValidator.ValidationResult result : validations) {
                    if (result.valid()) {
                        UUID existingId = publishedWords.get(
                                result.normalizedData().path("word").asText().trim().toLowerCase(Locale.ROOT));
                        if (existingId != null) found.put(result.dedupeKey(), existingId);
                    }
                }
                return found;
    }

    private Set<String> findPublishedQuestionCodes(Set<String> codes) {
        if (codes.isEmpty()) return Set.of();
        return namedParameterJdbcTemplate.query(
                "SELECT DISTINCT lower(payload_json ->> 'code') AS code FROM imported_content "
                        + "WHERE content_type = 'QUESTION' AND lower(payload_json ->> 'code') IN (:codes)",
                Map.of("codes", codes),
                rs -> {
                    Set<String> found = new java.util.HashSet<>();
                    while (rs.next()) found.add(rs.getString("code"));
                    return found;
                });
    }

    private String batchSummarySql() {
        return "SELECT b.id, b.file_name, b.content_type, b.total_records, b.status, b.created_at, "
                + "b.completed_at, b.release_at, count(*) FILTER (WHERE i.status = 'VALID' "
                + "OR (i.status = 'DUPLICATE' AND i.duplicate_resolution = 'ADD_MEANING')) AS valid_count, "
                + "count(*) FILTER (WHERE i.status = 'INVALID') AS invalid_count, "
                + "count(*) FILTER (WHERE i.status = 'DUPLICATE' AND i.duplicate_resolution IS NULL) AS duplicate_count, "
                + "count(*) FILTER (WHERE i.status = 'PUBLISHED') AS published_count "
                + "FROM import_batches b LEFT JOIN import_items i ON i.import_batch_id = b.id";
    }

    private BatchSummary mapBatchSummary(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new BatchSummary(rs.getObject("id", UUID.class), rs.getString("file_name"),
                ContentType.valueOf(rs.getString("content_type")), rs.getInt("total_records"),
                rs.getInt("valid_count"), rs.getInt("invalid_count"), rs.getInt("duplicate_count"),
                rs.getInt("published_count"), rs.getString("status"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant(),
                rs.getTimestamp("release_at") == null ? null : rs.getTimestamp("release_at").toInstant());
    }

    private PublishedContent mapPublished(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PublishedContent(rs.getObject("id", UUID.class),
                ContentType.valueOf(rs.getString("content_type")), rs.getString("title"),
                readJson(rs.getString("payload_json")), rs.getTimestamp("published_at").toInstant());
    }

    private String sourceType(String fileName) {
        String extension = fileExtension(fileName);
        return switch (extension) {
            case "csv" -> "CSV";
            case "xlsx", "xls" -> "EXCEL";
            case "json" -> "JSON";
            case "pdf" -> "PDF";
            case "doc", "docx" -> "WORD";
            default -> "MANUAL";
        };
    }

    private String truncateByCodePoints(String value, int maxLength) {
        int codePointCount = value.codePointCount(0, value.length());
        return codePointCount <= maxLength
                ? value
                : value.substring(0, value.offsetByCodePoints(0, maxLength));
    }

    private Timestamp parseReleaseAt(ContentType type, String value) {
        if (value == null || value.isBlank()) return null;
        if (type != ContentType.VOCABULARY) {
            throw new IllegalArgumentException("Chỉ lô import từ vựng hỗ trợ lên lịch phát hành.");
        }
        try {
            String normalized = value.trim();
            Instant instant = normalized.endsWith("Z") || normalized.matches(".*[+-]\\d{2}:\\d{2}$")
                    ? java.time.OffsetDateTime.parse(normalized).toInstant()
                    : LocalDateTime.parse(normalized).atZone(ZoneId.systemDefault()).toInstant();
            return Timestamp.from(instant);
        } catch (java.time.format.DateTimeParseException exception) {
            throw new IllegalArgumentException("Thời gian phát hành không đúng định dạng.", exception);
        }
    }

    private static String fileExtension(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String safeFileName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            throw new IllegalArgumentException("Không xác định được tên file.");
        }
        String basename = originalName.replace('\\', '/');
        basename = basename.substring(basename.lastIndexOf('/') + 1).trim();
        if (basename.isBlank()) {
            throw new IllegalArgumentException("Tên file không hợp lệ.");
        }
        return basename.length() > 500 ? basename.substring(basename.length() - 500) : basename;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Không thể lưu dữ liệu import JSON.", exception);
        }
    }

    private JsonNode readJson(String value) {
        if (value == null) return objectMapper.getNodeFactory().nullNode();
        try {
            return objectMapper.readTree(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Dữ liệu JSON trong lô import không hợp lệ.", exception);
        }
    }

    private List<String> readStringList(String value) {
        JsonNode node = readJson(value);
        List<String> result = new ArrayList<>();
        if (node.isArray()) node.forEach(item -> result.add(item.asText()));
        return result;
    }

    Map<String, Object> readJsonObject(String value) {
        if (value == null) return new LinkedHashMap<>();
        try {
            // Parse directly from JSON string to ensure plain Java types (String, Integer, List, Map)
            // rather than Jackson JsonNode objects which serialize incorrectly via Spring MVC.
            return objectMapper.readValue(value, new TypeReference<Map<String, Object>>() { });
        } catch (JsonProcessingException exception) {
            return new LinkedHashMap<>();
        }
    }

    private record BatchForPublish(UUID id, ContentType contentType, String status, int totalRecords,
            Instant releaseAt, UUID scheduledBy) { }
    private record VocabularyBatchTarget(String setId, String setName) { }
    private record EditableBatch(ContentType contentType, String status) { }
    private record PreviewRevalidation(UUID id, JsonNode rawData, String duplicateResolution) { }
    private record DuplicatePreviewItem(JsonNode rawData, JsonNode normalizedData,
            String dedupeKey, String status) { }
    private record ResolvedDuplicate(UUID id, UUID existingContentId, String dedupeKey, JsonNode normalizedData) { }
    private record PublishableItem(UUID id, String dedupeKey, String title, JsonNode normalizedData) { }
    private record PreparedImportRow(ParsedImportRow row,
            ContentPayloadValidator.ValidationResult result, List<String> errors) { }

    public record BatchSummary(UUID id, String fileName, ContentType contentType, int totalRecords,
            int validCount, int invalidCount, int duplicateCount, int publishedCount, String status,
            Instant createdAt, Instant completedAt, Instant releaseAt) { }
    public record PreviewItem(UUID id, int rowNumber, String status, Map<String, Object> rawData,
            Map<String, Object> normalizedData, List<String> errors, UUID duplicateOfContentId,
            String duplicateOfTitle, Map<String, Object> duplicateOfData, Integer duplicateOfRowNumber,
            String duplicateSource, String duplicateResolution) { }
    public record VocabularyPreviewItemUpdate(UUID itemId, Map<String, Object> data) { }
    public record BatchDetails(BatchSummary batch, List<PreviewItem> items, int offset,
            int limit, long totalMatchingRecords, boolean hasMore, PreviewFilterCounts filterCounts) { }
    public record PreviewFilterCounts(long all, long missingFields, long uncertain,
            long autoFilledValid, long autoFilledInvalid) { }
    public record PublishedContent(UUID id, ContentType contentType, String title,
            JsonNode payload, Instant publishedAt) { }
}
