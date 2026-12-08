package com.toeic.ai.toeic_api.contentimport;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.jsoup.Jsoup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Component
public class ImportFileParser {
    static final int MAX_ROWS = 5_000;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public List<ParsedImportRow> parse(MultipartFile file) {
        return parse(file, null);
    }

    public List<ParsedImportRow> parse(MultipartFile file, ContentType type) {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Không xác định được tên file.");
        }
        String extension = extension(name);
        try {
            return switch (extension) {
                case "json" -> parseJson(file, type);
                case "csv" -> maybeNormalizeListeningRows(maybeGroupReadingQuestionRows(
                        type == ContentType.QUESTION ? parseQuestionCsv(file) : parseCsv(file), name, type), name, type);
                case "xlsx", "xls" -> maybeNormalizeListeningRows(maybeGroupReadingQuestionRows(
                        type == ContentType.QUESTION ? parseQuestionWorkbook(file, name) : parseXlsx(file), name, type), name, type);
                default -> throw new IllegalArgumentException("Chỉ hỗ trợ file CSV, XLSX hoặc JSON.");
            };
        } catch (IOException exception) {
            throw new IllegalArgumentException("Không đọc được file. Hãy kiểm tra định dạng và thử lại.");
        }
    }

    private List<ParsedImportRow> parseJson(MultipartFile file, ContentType type) throws IOException {
        JsonNode root = objectMapper.readTree(file.getInputStream());
        JsonNode rows = root != null && root.isObject() && root.path("items").isArray()
                ? mapWrappedItems(root.path("items"), type) : rowsForKnownSource(root, type);
        if (rows == null) {
            throw new IllegalArgumentException("JSON không có dữ liệu.");
        }
        List<ParsedImportRow> result = new ArrayList<>();
        if (rows.isArray()) {
            for (JsonNode row : rows) {
                addRow(result, row, result.size() + 1);
            }
        } else {
            addRow(result, rows, 1);
        }
        return requireRows(result);
    }

    private ArrayNode mapWrappedItems(JsonNode items, ContentType type) {
        ArrayNode rows = objectMapper.createArrayNode();
        for (JsonNode item : items) {
            JsonNode mapped = rowsForKnownSource(item, type);
            if (mapped.isArray()) {
                rows.addAll((ArrayNode) mapped);
            } else {
                rows.add(mapped);
            }
        }
        return rows;
    }

    private JsonNode rowsForKnownSource(JsonNode root, ContentType type) {
        if (root == null || type == null) {
            return root;
        }
        if (type == ContentType.GRAMMAR) {
            return mapGrammarSource(root);
        }
        if (!root.isObject()) return root;
        return switch (type) {
            case VOCABULARY -> root.path("words").isArray() ? mapVocabularyRows(root) : root;
            case GRAMMAR -> root;
            case LISTENING -> mapListeningSource(root);
            case READING -> mapReadingSource(root);
            case QUESTION -> root.path("questions").isArray() ? mapQuestionRows(root) : root;
            case MOCK_TEST -> isEtsTest(root) ? mapMockTestRow(root) : root;
        };
    }

    private ArrayNode mapVocabularyRows(JsonNode root) {
        ArrayNode rows = objectMapper.createArrayNode();
        for (JsonNode source : root.path("words")) {
            ObjectNode row = objectMapper.createObjectNode();
            copyText(source, row, "word", "word");
            copyFirstText(source, row, "meaning", "meaningVi", "meaning", "definitionEn");
            copyFirstText(source, row, "pos", "partOfSpeech", "pos");
            copyText(source, row, "ipa", "ipa");
            copyText(source, row, "level", "level");
            copyUrl(source, row, "audioUrl", "audioUrl", "audioURL", "audio", "audioFile");
            copyFirstText(source, row, "topic", "topic", "themeEn", "tag");
            if (!row.has("topic")) copyFirstText(root, row, "topic", "topic", "themeEn", "tag");
            copyFirstText(source, row, "category", "category", "setName");
            if (!row.has("category")) copyFirstText(root, row, "category", "setName");
            copyFirstText(source, row, "setId", "setId", "setCode");
            if (!row.has("setId")) copyFirstText(root, row, "setId", "setId", "setCode");
            JsonNode examples = source.path("examples");
            if (examples.isArray() && !examples.isEmpty()) {
                copyFirstText(examples.get(0), row, "exampleEn", "sentenceEn", "exampleEn", "sentence");
                copyFirstText(examples.get(0), row, "exampleVi", "sentenceVi", "exampleVi", "translation");
            }
            rows.add(row);
        }
        return rows;
    }

    private JsonNode mapGrammarSource(JsonNode source) {
        if (source.isArray()) {
            return mapGrammarEntries(source);
        }
        if (!source.isObject()) {
            return source;
        }
        if (isGrammarTopic(source)) {
            return mapGrammarRow(source);
        }
        for (String field : List.of(
                "grammarTopics", "topics", "chapters", "lessons", "units", "sections",
                "entries", "records", "items", "list", "data", "result", "payload", "grammar", "content",
                "chuyenDe", "chuDe", "baiHoc", "phan", "danhSach",
                "chuyên đề", "chủ đề", "bài học", "phần", "danh sách")) {
            JsonNode nested = source.get(field);
            if (nested != null && (nested.isArray() || nested.isObject())) {
                JsonNode rows = mapGrammarSource(nested);
                if (rows.isArray() && !rows.isEmpty()) {
                    return rows;
                }
            }
        }
        return source;
    }

    private ArrayNode mapGrammarEntries(JsonNode entries) {
        ArrayNode rows = objectMapper.createArrayNode();
        for (JsonNode entry : entries) {
            JsonNode mapped = mapGrammarSource(entry);
            if (mapped.isArray()) {
                rows.addAll((ArrayNode) mapped);
            } else {
                rows.add(mapped);
            }
        }
        return rows;
    }

    private boolean isGrammarTopic(JsonNode source) {
        boolean hasTitle = hasAnyField(source,
                "title", "titleVi", "titleEn", "englishTitle", "topic", "topicName",
                "topicTitle", "name", "heading", "lessonTitle", "chapterTitle", "topicCode",
                "ten", "tenChuDe", "tenChuyenDe", "tenBai", "tieuDe",
                "tên", "tên chủ đề", "tên chuyên đề", "tên bài", "tiêu đề");
        boolean hasContent = hasAnyField(source,
                "coreTheory", "rule", "formula", "structure", "pattern", "grammarRule",
                "ruleText", "theory", "description", "explanation", "summary", "content",
                "details", "body", "text", "questions", "gradedQuestions", "exercises",
                "lyThuyet", "congThuc", "cauTruc", "quyTac", "noiDung", "giaiThich",
                "baiTap", "cauHoi", "lý thuyết", "công thức", "cấu trúc",
                "quy tắc", "nội dung", "giải thích", "bài tập", "câu hỏi");
        return hasContent && (hasTitle || hasAnyField(source, "coreTheory", "topicCode"));
    }

    private boolean hasAnyField(JsonNode source, String... fields) {
        for (String field : fields) {
            if (source.hasNonNull(field)) {
                return true;
            }
        }
        return false;
    }

    private ObjectNode mapGrammarRow(JsonNode source) {
        ObjectNode row = objectMapper.createObjectNode();
        copyGrammarValue(source, row, "title",
                "titleVi", "title", "topicTitle", "topicName", "topic", "name", "heading",
                "lessonTitle", "chapterTitle", "titleEn",
                "tenChuyenDe", "tenChuDe", "tenBai", "ten", "tieuDe",
                "tên chuyên đề", "tên chủ đề", "tên bài", "tên", "tiêu đề");
        copyGrammarValue(source, row, "rule",
                "rule", "formula", "structure", "pattern", "grammarRule", "ruleText", "theory",
                "lyThuyet", "congThuc", "cauTruc", "quyTac",
                "lý thuyết", "công thức", "cấu trúc", "quy tắc", "coreTheory");
        copyGrammarValue(source, row, "coreTheory", "coreTheory");
        copyGrammarValue(source, row, "explanation",
                "description", "explanation", "summary", "content", "details", "body", "text", "theory",
                "noiDung", "giaiThich", "moTa", "chiTiet", "viDu",
                "nội dung", "giải thích", "mô tả", "chi tiết", "ví dụ");
        if (!row.has("rule") && row.has("title")) {
            row.set("rule", row.path("title").deepCopy());
        }
        if (!row.has("explanation") && row.has("rule")) {
            row.set("explanation", row.path("rule").deepCopy());
        }
        copyGrammarValue(source, row, "englishTitle",
                "titleEn", "englishTitle", "english_title", "tenTiengAnh", "tieuDeTiengAnh",
                "tên tiếng Anh", "tiêu đề tiếng Anh");
        copyFirstText(source, row, "code", "topicCode", "code");
        copyFirstText(source, row, "codeName", "codeName");
        copyFirstText(source, row, "category", "category");
        copyGrammarValue(source, row, "signalClues",
                "signalClues", "signalWords", "signals", "keywords", "indicators", "dauHieu", "tuNhanBiet",
                "dấu hiệu", "từ nhận biết");
        copyGrammarValue(source, row, "tipsAndTricks", "tipsAndTricks", "tips", "notes", "meo", "mẹo");
        copyGrammarValue(source, row, "commonTraps",
                "commonTraps", "traps", "commonMistakes", "bayThuongGap", "loiThuongGap",
                "bẫy thường gặp", "lỗi thường gặp");
        copyGrammarValue(source, row, "summaryTable", "summaryTable", "summary_table");
        copyFirstText(source, row, "reference", "reference");
        copyUrl(source, row, "imageUrl", "imageUrl", "imageURL", "image");
        copyUrl(source, row, "audioUrl", "audioUrl", "audioURL", "audio");
        JsonNode questions = firstArray(source,
                "gradedQuestions", "questions", "exercises", "quiz", "practiceQuestions",
                "baiTap", "cauHoi", "bài tập", "câu hỏi");
        if (questions != null) {
            row.set("questions", questions.deepCopy());
        }
        JsonNode theory = source.get("theory");
        if (theory != null && theory.isObject()) {
            row.set("theory", theory.deepCopy());
        }
        return row;
    }

    private JsonNode firstArray(JsonNode source, String... fields) {
        for (String field : fields) {
            JsonNode value = source.get(field);
            if (value != null && value.isArray()) {
                return value;
            }
        }
        return null;
    }

    private void copyGrammarValue(JsonNode source, ObjectNode target, String targetField, String... sourceFields) {
        for (String sourceField : sourceFields) {
            JsonNode value = source.get(sourceField);
            if (value != null && !value.isNull()) {
                String text = grammarValueAsText(value);
                if (!text.isBlank()) {
                    target.put(targetField, text);
                    return;
                }
            }
        }
    }

    private String grammarValueAsText(JsonNode value) {
        if (value.isValueNode()) {
            return value.asText("").trim();
        }
        if (value.isArray()) {
            List<String> entries = new ArrayList<>();
            value.forEach(entry -> {
                String text = grammarValueAsText(entry);
                if (!text.isBlank()) entries.add(text);
            });
            return String.join("\n", entries);
        }
        if (value.isObject()) {
            List<String> entries = new ArrayList<>();
            value.properties().forEach(entry -> {
                String text = grammarValueAsText(entry.getValue());
                if (!text.isBlank()) entries.add(entry.getKey() + ": " + text);
            });
            return String.join("\n", entries);
        }
        return "";
    }

    private JsonNode mapListeningSource(JsonNode root) {
        JsonNode units = root.path("audioUnits");
        if (!units.isArray()) {
            units = root.path("listening").path("audioContentUnits");
        }
        if (units.isArray()) {
            return mapListeningRows(root, units);
        }
        JsonNode listening = root.path("listening");
        if (listening.isObject()) {
            ArrayNode flattened = objectMapper.createArrayNode();
            for (int part = 1; part <= 4; part++) {
                JsonNode partRows = listening.path("part" + part);
                if (partRows.isArray()) {
                    partRows.forEach(flattened::add);
                }
            }
            if (!flattened.isEmpty()) {
                return mapListeningRows(root, flattened);
            }
        }
        return root;
    }

    private ArrayNode mapListeningRows(JsonNode root, JsonNode units) {
        ArrayNode rows = objectMapper.createArrayNode();
        for (JsonNode source : units) {
            ObjectNode row = objectMapper.createObjectNode();
            String testCode = source.path("testCode").asText(root.path("testCode").asText("ETS"));
            String unitId = source.path("unitId").asText(source.path("questionNumber").asText(""));
            row.put("title", testCode + " - " + (unitId.isBlank() ? "Listening" : unitId));
            String part = source.path("partNumber").asText(partNumber(source.path("part").asText("")));
            if (!part.isBlank()) {
                row.put("part", "PART_" + part);
            }
            copyFirstText(source, row, "transcript", "transcriptEn", "transcript", "transcriptVi");
            copyUrl(source, row, "audioUrl", "audioUrl", "audioURL");
            copyFirstText(source, row, "source", "audioFile", "audioFileAbsolute", "source");
            copyText(source, row, "difficulty", "difficulty");
            if (!row.has("difficulty")) {
                row.put("difficulty", difficultyFor(source.path("difficultySummary")));
            }
            copyText(source, row, "durationSeconds", "durationSeconds");
            rows.add(row);
        }
        return rows;
    }

    private JsonNode mapReadingSource(JsonNode root) {
        JsonNode reading = root.path("reading");
        JsonNode passages = reading.path("passages");
        if (!passages.isArray()) {
            boolean isSingleReadingCard = root.has("questions") || root.has("sampleQuestions") || root.has("title");
            if (!isSingleReadingCard) {
                passages = root.path("passages");
            }
        }
        if (passages.isArray()) {
            return mapReadingRows(root, passages);
        }
        if (reading.isObject() && hasReadingQuestions(reading)) {
            throw new IllegalArgumentException(
                    "File này chứa danh sách câu hỏi ETS, không có nội dung đoạn văn Reading. "
                            + "Hãy chọn loại Câu hỏi để nhập các câu hỏi, hoặc tải PDF để trích xuất văn bản.");
        }
        return root;
    }

    private boolean hasReadingQuestions(JsonNode reading) {
        for (int part = 5; part <= 7; part++) {
            if (reading.path("part" + part).isArray()) {
                return true;
            }
        }
        return false;
    }

    private ArrayNode mapReadingRows(JsonNode root, JsonNode passages) {
        ArrayNode rows = objectMapper.createArrayNode();
        for (JsonNode source : passages) {
            ObjectNode row = objectMapper.createObjectNode();
            String testCode = root.path("testCode").asText("Reading");
            String passageId = source.path("id").asText(source.path("passageId").asText(""));
            row.put("title", source.path("title").asText(
                    testCode + (passageId.isBlank() ? " Reading passage" : " - " + passageId)));
            copyFirstText(source, row, "content", "content", "text", "passage", "passageText", "body");
            copyFirstText(source, row, "passageTextVi", "passageTextVi");
            copyFirstText(source, row, "part", "part");
            copyFirstText(source, row, "category", "category");
            copyFirstText(source, row, "subCategory", "subCategory");
            copyFirstText(source, row, "subtitle", "subtitle");
            copyFirstText(source, row, "tag", "tag");
            copyFirstText(source, row, "topic", "topic", "type");
            copyFirstText(source, row, "difficulty", "difficulty");
            copyFirstText(source, row, "source", "source", "testCode");
            copyUrl(source, row, "audioUrl", "audioUrl", "audioURL");
            copyUrl(source, row, "imageUrl", "imageUrl", "imageURL", "image");
            if (source.has("totalQuestions") && source.path("totalQuestions").isInt()) {
                row.put("totalQuestions", source.path("totalQuestions").asInt());
            }
            if (source.has("questions") && source.path("questions").isArray()) {
                row.set("questions", source.path("questions").deepCopy());
            } else if (source.has("sampleQuestions") && source.path("sampleQuestions").isArray()) {
                row.set("questions", source.path("sampleQuestions").deepCopy());
            }
            if (source.has("theory") && source.path("theory").isObject()) {
                row.set("theory", source.path("theory").deepCopy());
            }
            if (source.has("vocabList") && source.path("vocabList").isArray()) {
                row.set("vocabList", source.path("vocabList").deepCopy());
            } else if (source.has("vocabulary") && source.path("vocabulary").isArray()) {
                row.set("vocabList", source.path("vocabulary").deepCopy());
            }
            rows.add(row);
        }
        return rows;
    }

    private ArrayNode mapQuestionRows(JsonNode root) {
        ArrayNode rows = objectMapper.createArrayNode();
        String testCode = root.path("testCode").asText("");
        for (JsonNode source : root.path("questions")) {
            ObjectNode row = objectMapper.createObjectNode();
            String part = partNumber(source.path("part").asText(""));
            if (!part.isBlank()) {
                row.put("part", "PART_" + part);
            }
            copyFirstText(source, row, "questionText", "questionEn", "questionText", "question");
            copyText(source, row, "correctAnswer", "correctAnswer");
            copyFirstText(source, row, "explanation", "explanation", "solutionMethod");
            copyFirstText(source, row, "sourceQuestionKey",
                    "sourceQuestionKey", "sourceItemKey", "externalCode", "id");
            copyFirstText(source, row, "sourceDocumentTitle",
                    "sourceDocumentTitle", "documentTitle", "sourceTitle", "sourceName");
            copyFirstText(source, row, "sourceDocumentVersion",
                    "sourceDocumentVersion", "documentVersion", "sourceVersion");
            copyFirstText(source, row, "sourcePage", "sourcePage", "pageNumber", "page");
            copyFirstText(source, row, "sourceLocation", "sourceLocation", "location", "position");
            copyFirstText(source, row, "sourceQuestionNumber",
                    "sourceQuestionNumber", "questionNumber", "questionNo", "sequence", "order");
            copyFirstText(source, row, "translation", "translation", "questionTranslation");
            copyFirstText(source, row, "transcript", "transcript");
            copyFirstText(source, row, "bilingualPassage", "bilingualPassage");
            copyFirstText(source, row, "trapNote", "trapNote");
            if (!row.has("sourceDocumentTitle")) {
                copyFirstText(root, row, "sourceDocumentTitle", "sourceDocumentTitle", "documentTitle", "sourceTitle", "sourceName");
            }
            if (!row.has("sourceDocumentVersion")) {
                copyFirstText(root, row, "sourceDocumentVersion", "sourceDocumentVersion", "documentVersion", "sourceVersion");
            }
            row.put("skill", skillForPart(part));
            row.put("difficulty", difficultyFor(source.path("difficultyLevel")));
            copyFirstText(source, row, "passage", "passage", "passageText");
            copyUrl(source, row, "audioUrl", "audioUrl", "audioURL");
            copyUrl(source, row, "imageUrl", "imageUrl", "imageURL");
            copyText(source, row, "audioFile", "audioFile");
            copyText(source, row, "imageFile", "imageFile");
            if (!testCode.isBlank() && source.hasNonNull("questionNumber")) {
                row.put("code", testCode + "_" + source.path("questionNumber").asText());
            }
            mapOptions(source.path("options"), row);
            rows.add(row);
        }
        return rows;
    }

    private boolean isEtsTest(JsonNode root) {
        return root.isObject() && root.hasNonNull("testCode") && root.path("questions").isArray();
    }

    private ObjectNode mapMockTestRow(JsonNode root) {
        ObjectNode row = objectMapper.createObjectNode();
        copyFirstText(root, row, "title", "title", "testCode");
        copyFirstText(root, row, "description", "description", "title");
        JsonNode duration = root.path("durationMinutes");
        row.put("durationMinutes", duration.isNumber() ? duration.asInt() : 120);
        ArrayNode questionCodes = objectMapper.createArrayNode();
        String testCode = root.path("testCode").asText("ETS");
        for (JsonNode question : root.path("questions")) {
            if (question.hasNonNull("questionNumber")) {
                questionCodes.add(testCode + "_" + question.path("questionNumber").asText());
            }
        }
        if (questionCodes.isEmpty() && root.path("questionCodes").isArray()) {
            questionCodes = (ArrayNode) root.path("questionCodes").deepCopy();
        }
        row.set("questionCodes", questionCodes);
        copyText(root, row, "level", "level");
        return row;
    }

    private void mapOptions(JsonNode source, ObjectNode row) {
        if (source.isArray()) {
            row.set("options", source.deepCopy());
            return;
        }
        if (!source.isObject()) {
            return;
        }
        ArrayNode options = objectMapper.createArrayNode();
        source.properties().forEach(entry -> {
            ObjectNode option = objectMapper.createObjectNode();
            option.put("id", entry.getKey());
            option.put("text", entry.getValue().asText(""));
            options.add(option);
        });
        row.set("options", options);
    }

    private void copyFirstText(JsonNode source, ObjectNode target, String targetField, String... sourceFields) {
        for (String sourceField : sourceFields) {
            JsonNode value = source.get(sourceField);
            if (value != null && !value.isNull() && value.isValueNode() && !value.asText().isBlank()) {
                target.put(targetField, value.asText());
                return;
            }
        }
    }

    private void copyText(JsonNode source, ObjectNode target, String targetField, String sourceField) {
        JsonNode value = source.get(sourceField);
        if (value != null && !value.isNull() && value.isValueNode()) {
            target.put(targetField, value.asText());
        }
    }

    private void copyUrl(JsonNode source, ObjectNode target, String targetField, String... sourceFields) {
        for (String sourceField : sourceFields) {
            JsonNode value = source.get(sourceField);
            if (value == null || !value.isTextual()) {
                continue;
            }
            String candidate = value.asText().trim();
            if (candidate.matches("(?i)^https?://.+")
                    || (candidate.startsWith("/") && !candidate.startsWith("//"))
                    || candidate.matches("(?i).+\\.(mp3|wav|ogg|m4a|jpg|jpeg|png|webp|svg)")) {
                target.put(targetField, candidate);
                return;
            }
        }
    }

    private String partNumber(String source) {
        var matcher = java.util.regex.Pattern.compile("(?i)part\\s*([1-7])").matcher(source);
        if (matcher.find()) {
            return matcher.group(1);
        }
        String trimmed = source.trim();
        return trimmed.matches("[1-7]") ? trimmed : "";
    }

    private String skillForPart(String part) {
        if (part.isBlank()) {
            return "TOEIC";
        }
        int number = Integer.parseInt(part);
        return number <= 4 ? "Listening" : number == 5 ? "Grammar" : "Reading";
    }

    private String difficultyFor(JsonNode level) {
        int value = level.path("level").asInt(0);
        if (value == 1) {
            return "EASY";
        }
        if (value >= 4) {
            return "HARD";
        }
        return "MEDIUM";
    }

    private List<ParsedImportRow> parseCsv(MultipartFile file) throws IOException {
        try (var reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8);
                CSVParser parser = CSVFormat.DEFAULT.builder()
                        .setHeader()
                        .setSkipHeaderRecord(true)
                        .setIgnoreEmptyLines(true)
                        .setTrim(true)
                        .get()
                        .parse(reader)) {
            List<String> headers = normalizeHeaders(parser.getHeaderNames());
            List<ParsedImportRow> result = new ArrayList<>();
            for (var record : parser) {
                if (record.size() != headers.size()) {
                    throw new IllegalArgumentException(
                            "Dòng " + (record.getRecordNumber() + 1) + " có số cột không khớp tiêu đề.");
                }
                ObjectNode data = objectMapper.createObjectNode();
                boolean hasValue = false;
                for (int i = 0; i < headers.size(); i++) {
                    String value = record.get(i);
                    data.put(headers.get(i), value);
                    hasValue |= !value.isBlank();
                }
                if (hasValue) {
                    addRow(result, data, (int) record.getRecordNumber() + 1);
                }
            }
            return requireRows(result);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("CSV không hợp lệ hoặc thiếu hàng tiêu đề.");
        }
    }

    private List<ParsedImportRow> parseQuestionCsv(MultipartFile file) throws IOException {
        try (var reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8);
                CSVParser parser = CSVFormat.DEFAULT.builder().setIgnoreEmptyLines(true).setTrim(true).get().parse(reader)) {
            List<List<String>> records = parser.getRecords().stream().map(record -> {
                List<String> values = new ArrayList<>();
                record.forEach(values::add);
                return values;
            }).toList();
            int headerIndex = -1;
            List<String> headers = List.of();
            for (int index = 0; index < records.size(); index++) {
                List<String> candidate = records.get(index).stream().map(this::canonicalQuestionHeader).toList();
                if (candidate.contains("part")) {
                    headerIndex = index;
                    headers = candidate;
                    break;
                }
            }
            if (headerIndex < 0) throw new IllegalArgumentException("Không tìm thấy hàng tiêu đề cột câu hỏi trong CSV.");
            List<ParsedImportRow> rows = new ArrayList<>();
            for (int index = headerIndex + 1; index < records.size(); index++) {
                List<String> cells = records.get(index);
                if (cells.stream().allMatch(cell -> cell.isBlank())) continue;
                if (cells.size() > headers.size()) {
                    throw new IllegalArgumentException("Dòng " + (index + 1) + " có số cột không khớp tiêu đề.");
                }
                ObjectNode data = objectMapper.createObjectNode();
                for (int column = 0; column < headers.size(); column++) {
                    String header = headers.get(column);
                    String value = column < cells.size() ? cells.get(column).trim() : "";
                    if (!header.isBlank() && !header.equals("stt") && !value.isBlank()) data.put(header, value);
                }
                ArrayNode options = objectMapper.createArrayNode();
                for (String id : List.of("A", "B", "C", "D")) {
                    String value = data.path("option" + id).asText("");
                    if (!value.isBlank()) {
                        ObjectNode option = options.addObject();
                        option.put("id", id);
                        option.put("text", value);
                    }
                    data.remove("option" + id);
                }
                if (!options.isEmpty()) data.set("options", options);
                rows.add(new ParsedImportRow(index + 1, data));
                if (rows.size() > MAX_ROWS) throw new IllegalArgumentException("Mỗi file chỉ được chứa tối đa " + MAX_ROWS + " dòng dữ liệu.");
            }
            return requireRows(rows);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("CSV câu hỏi không hợp lệ hoặc thiếu hàng tiêu đề.");
        }
    }

    private List<ParsedImportRow> parseQuestionWorkbook(MultipartFile file, String fileName) throws IOException {
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".xls")) {
            byte[] bytes = file.getBytes();
            String prefix = new String(bytes, 0, Math.min(bytes.length, 256), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
            if (prefix.contains("<html") || prefix.contains("<!doctype html")) {
                var document = Jsoup.parse(file.getInputStream(), StandardCharsets.UTF_8.name(), "");
                List<org.jsoup.nodes.Element> tableRows = document.select("table tr");
                int headerIndex = -1;
                List<String> headers = List.of();
                for (int index = 0; index < tableRows.size(); index++) {
                    List<String> candidate = tableRows.get(index).select("th,td").eachText()
                            .stream().map(this::canonicalQuestionHeader).toList();
                    if (candidate.contains("part")) { headerIndex = index; headers = candidate; break; }
                }
                if (headerIndex < 0) throw new IllegalArgumentException("Không tìm thấy hàng tiêu đề cột câu hỏi trong file Excel.");
                List<ParsedImportRow> rows = new ArrayList<>();
                for (int index = headerIndex + 1; index < tableRows.size(); index++) {
                    List<String> cells = tableRows.get(index).select("th,td").eachText();
                    if (cells.stream().allMatch(cell -> cell.isBlank())) continue;
                    rows.add(questionRow(headers, cells, index + 1));
                }
                return requireRows(rows);
            }
        }
        return normalizeQuestionTabularRows(parseXlsx(file));
    }

    private ParsedImportRow questionRow(List<String> headers, List<String> cells, int rowNumber) {
        ObjectNode data = objectMapper.createObjectNode();
        for (int column = 0; column < headers.size(); column++) {
            String header = headers.get(column);
            String value = column < cells.size() ? cells.get(column).trim() : "";
            if (!header.isBlank() && !header.equals("stt") && !value.isBlank()) data.put(header, value);
        }
        ArrayNode options = objectMapper.createArrayNode();
        for (String id : List.of("A", "B", "C", "D")) {
            String value = data.path("option" + id).asText("");
            if (!value.isBlank()) {
                ObjectNode option = options.addObject();
                option.put("id", id);
                option.put("text", value);
            }
            data.remove("option" + id);
        }
        if (!options.isEmpty()) data.set("options", options);
        return new ParsedImportRow(rowNumber, data);
    }

    private List<ParsedImportRow> normalizeQuestionTabularRows(List<ParsedImportRow> sourceRows) {
        List<ParsedImportRow> result = new ArrayList<>();
        for (ParsedImportRow source : sourceRows) {
            ObjectNode data = objectMapper.createObjectNode();
            source.data().properties().forEach(field -> {
                String canonical = canonicalQuestionHeader(field.getKey());
                if (!canonical.isBlank() && !canonical.equals("stt") && !field.getValue().isNull()) {
                    data.set(canonical, field.getValue().deepCopy());
                }
            });
            ArrayNode options = objectMapper.createArrayNode();
            for (String id : List.of("A", "B", "C", "D")) {
                String value = data.path("option" + id).asText("");
                if (!value.isBlank()) {
                    ObjectNode option = options.addObject();
                    option.put("id", id);
                    option.put("text", value);
                }
                data.remove("option" + id);
            }
            if (!options.isEmpty() && !data.has("options")) data.set("options", options);
            result.add(new ParsedImportRow(source.rowNumber(), data));
        }
        return result;
    }

    private String canonicalQuestionHeader(String header) {
        String normalized = Normalizer.normalize(header.replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9]", "");
        return switch (normalized) {
            case "stt", "index", "no" -> "stt";
            case "code", "macau", "questioncode" -> "code";
            case "part", "phanthi" -> "part";
            case "skill", "kynang" -> "skill";
            case "difficulty", "dokho" -> "difficulty";
            case "questiontext", "question", "noidungcauhoi" -> "questionText";
            case "passage", "doanvan" -> "passage";
            case "opta", "optiona", "luachona" -> "optionA";
            case "optb", "optionb", "luachonb" -> "optionB";
            case "optc", "optionc", "luachonc" -> "optionC";
            case "optd", "optiond", "luachond" -> "optionD";
            case "correctanswer", "answer", "dapan", "dapandung" -> "correctAnswer";
            case "explanation", "giaithich", "loigiaiphantichbay" -> "explanation";
            case "status", "trangthai" -> "status";
            case "imageurl", "image", "anh" -> "imageUrl";
            case "audiourl", "audio", "amthanh" -> "audioUrl";
            default -> normalized;
        };
    }

    private List<ParsedImportRow> parseXlsx(MultipartFile file) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new IllegalArgumentException("File XLSX không có trang tính.");
            }
            var sheet = workbook.getSheetAt(0);
            var headerRow = sheet.getRow(sheet.getFirstRowNum());
            if (headerRow == null) {
                throw new IllegalArgumentException("File XLSX cần có hàng tiêu đề đầu tiên.");
            }
            if (sheet.getLastRowNum() - headerRow.getRowNum() > MAX_ROWS) {
                throw new IllegalArgumentException("Mỗi file chỉ được chứa tối đa " + MAX_ROWS + " dòng dữ liệu.");
            }
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            List<String> rawHeaders = new ArrayList<>();
            for (int column = 0; column < headerRow.getLastCellNum(); column++) {
                rawHeaders.add(formatter.formatCellValue(headerRow.getCell(column), evaluator));
            }
            List<String> headers = normalizeHeaders(rawHeaders);
            List<ParsedImportRow> result = new ArrayList<>();
            for (int rowIndex = headerRow.getRowNum() + 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                var row = sheet.getRow(rowIndex);
                if (row == null) {
                    continue;
                }
                for (int column = headers.size(); column < row.getLastCellNum(); column++) {
                    if (!formatter.formatCellValue(row.getCell(column), evaluator).isBlank()) {
                        throw new IllegalArgumentException(
                                "Dòng " + (rowIndex + 1) + " có dữ liệu ngoài các cột tiêu đề.");
                    }
                }
                ObjectNode data = objectMapper.createObjectNode();
                boolean hasValue = false;
                for (int column = 0; column < headers.size(); column++) {
                    String value = formatter.formatCellValue(row.getCell(column), evaluator);
                    data.put(headers.get(column), value);
                    hasValue |= !value.isBlank();
                }
                if (hasValue) {
                    addRow(result, data, rowIndex + 1);
                }
            }
            return requireRows(result);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("XLSX không hợp lệ hoặc thiếu hàng tiêu đề.");
        }
    }

    private List<String> normalizeHeaders(List<String> rawHeaders) {
        if (rawHeaders.isEmpty()) {
            throw new IllegalArgumentException("File cần có hàng tiêu đề.");
        }
        List<String> headers = new ArrayList<>();
        Set<String> distinct = new HashSet<>();
        for (int i = 0; i < rawHeaders.size(); i++) {
            String header = rawHeaders.get(i).replace("\uFEFF", "").trim();
            if (header.isEmpty()) {
                throw new IllegalArgumentException("Tên cột không được để trống (cột " + (i + 1) + ").");
            }
            if (!distinct.add(header)) {
                throw new IllegalArgumentException("Tên cột bị trùng: " + header + ".");
            }
            headers.add(header);
        }
        return headers;
    }

    private void addRow(List<ParsedImportRow> rows, JsonNode data, int rowNumber) {
        if (!data.isObject()) {
            throw new IllegalArgumentException("Dòng " + rowNumber + " phải là một object JSON.");
        }
        if (rows.size() >= MAX_ROWS) {
            throw new IllegalArgumentException("Mỗi file chỉ được chứa tối đa " + MAX_ROWS + " dòng dữ liệu.");
        }
        rows.add(new ParsedImportRow(rowNumber, data.deepCopy()));
    }

    private List<ParsedImportRow> requireRows(List<ParsedImportRow> rows) {
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("File không có dòng dữ liệu.");
        }
        return rows;
    }

    private List<ParsedImportRow> maybeGroupReadingQuestionRows(
            List<ParsedImportRow> rows, String fileName, ContentType type) {
        if (type != ContentType.READING || rows.isEmpty()) {
            return rows;
        }
        boolean hasQuestionColumns = rows.stream().anyMatch(r ->
                !extractFieldByAliases(r.data(), "debaitienganh", "questiontext", "question", "debai").isBlank()
                        && (!extractFieldByAliases(r.data(), "dapana", "optiona", "a").isBlank()
                                || !extractFieldByAliases(r.data(), "dapandungabcd", "dapandung", "correctanswer", "answer", "key").isBlank()));
        boolean hasCardStructure = rows.stream().anyMatch(r -> {
            JsonNode d = r.data();
            return d.has("questions") || d.has("sampleQuestions") || d.has("passages")
                    || (!hasQuestionColumns && d.has("title") && (d.has("content") || d.has("passageText") || d.has("passage")));
        });
        if (hasCardStructure || !hasQuestionColumns) {
            return rows;
        }

        ArrayNode questions = objectMapper.createArrayNode();
        String title = "";
        String rawPart = "";
        String tag = "";
        String passageText = "";
        String passageTextVi = "";

        for (int i = 0; i < rows.size(); i++) {
            JsonNode rowData = rows.get(i).data();
            if (title.isBlank()) title = extractFieldByAliases(rowData, "tieude", "title");
            if (rawPart.isBlank()) rawPart = extractFieldByAliases(rowData, "phanthi", "part", "category");
            if (tag.isBlank()) tag = extractFieldByAliases(rowData, "the", "tag", "topic");
            if (passageText.isBlank()) passageText = extractFieldByAliases(rowData, "doanvan", "passagetext", "passage", "content");
            if (passageTextVi.isBlank()) passageTextVi = extractFieldByAliases(rowData, "bandichdoanvan", "passagetextvi");

            String qText = extractFieldByAliases(rowData, "debaitienganh", "questiontext", "question", "debai");
            if (qText.isBlank()) continue;

            ObjectNode qObj = objectMapper.createObjectNode();
            String qNum = extractFieldByAliases(rowData, "causo", "questionnum", "stt", "no");
            qObj.put("questionNum", qNum.isBlank() ? String.valueOf(101 + questions.size()) : qNum);
            qObj.put("question", qText);

            String bilingual = extractFieldByAliases(rowData, "bandichtiengviet", "bilingual", "translation", "dichcau", "dich");
            if (!bilingual.isBlank()) qObj.put("bilingual", bilingual);

            ObjectNode opts = objectMapper.createObjectNode();
            opts.put("A", extractFieldByAliases(rowData, "dapana", "optiona", "a"));
            opts.put("B", extractFieldByAliases(rowData, "dapanb", "optionb", "b"));
            opts.put("C", extractFieldByAliases(rowData, "dapanc", "optionc", "c"));
            opts.put("D", extractFieldByAliases(rowData, "dapand", "optiond", "d"));
            qObj.set("options", opts);

            String correctRaw = extractFieldByAliases(rowData, "dapandungabcd", "dapandung", "correctanswer", "answer", "key")
                    .trim().toUpperCase(Locale.ROOT);
            String correctLetter = correctRaw.isEmpty() ? "A" : correctRaw.substring(0, 1);
            if (!Set.of("A", "B", "C", "D").contains(correctLetter)) correctLetter = "A";
            qObj.put("correctAnswer", correctLetter);

            String exp = extractFieldByAliases(rowData, "giaithichchitiet", "giaithich", "explanation", "loigiai");
            if (!exp.isBlank()) qObj.put("explanation", exp);

            String vocabRaw = extractFieldByAliases(rowData, "tuvung", "vocab", "vocabulary");
            if (!vocabRaw.isBlank()) {
                ArrayNode vocabArr = parseTabularVocabList(vocabRaw);
                if (!vocabArr.isEmpty()) qObj.set("vocabList", vocabArr);
            }
            questions.add(qObj);
        }

        if (questions.isEmpty()) {
            return rows;
        }

        ObjectNode card = objectMapper.createObjectNode();
        card.put("title", title.isBlank() ? stripFileExtension(fileName) : title);
        String resolvedPart = resolveReadingPart(rawPart, !passageText.isBlank(), questions);
        card.put("part", resolvedPart);
        if (!tag.isBlank()) card.put("tag", tag);
        if (!passageText.isBlank()) {
            card.put("content", passageText);
        } else if ("PART_5".equals(resolvedPart)) {
            card.put("content", "Directions: A word or phrase is missing in each of the sentences below. Four answer choices are given below each sentence. Select the best answer to complete the sentence.");
        }
        if (!passageTextVi.isBlank()) card.put("passageTextVi", passageTextVi);
        card.set("questions", questions);
        card.put("totalQuestions", questions.size());
        return List.of(new ParsedImportRow(1, card));
    }

    private List<ParsedImportRow> maybeNormalizeListeningRows(
            List<ParsedImportRow> rows, String fileName, ContentType type) {
        if (type != ContentType.LISTENING || rows.isEmpty()) {
            return rows;
        }
        boolean needsMapping = rows.stream().anyMatch(r -> {
            JsonNode d = r.data();
            return !d.has("transcript") || d.has("optionA") || d.has("Đáp án A") || d.has("Tiêu đề");
        });
        if (!needsMapping) {
            return rows;
        }

        List<ParsedImportRow> normalized = new ArrayList<>(rows.size());
        for (ParsedImportRow row : rows) {
            JsonNode d = row.data();
            ObjectNode out = objectMapper.createObjectNode();

            String title = extractFieldByAliases(d, "title", "tieude", "tenbainghe", "chudiem");
            if (!title.isBlank()) out.put("title", title);
            else if (!fileName.isBlank()) out.put("title", stripFileExtension(fileName));

            String part = extractFieldByAliases(d, "part", "phanthi");
            if (!part.isBlank()) out.put("part", part);

            String recordType = extractFieldByAliases(d, "recordtype", "mode", "hinhthuc");
            if (!recordType.isBlank()) out.put("recordType", recordType);

            String unitType = extractFieldByAliases(d, "unittype", "type", "loai");
            if (!unitType.isBlank()) out.put("unitType", unitType);

            String testNumber = extractFieldByAliases(d, "testnumber", "testso", "test");
            if (!testNumber.isBlank()) out.put("testNumber", testNumber);

            String year = extractFieldByAliases(d, "year", "nam");
            if (!year.isBlank()) out.put("year", year);

            String targetLevel = extractFieldByAliases(d, "targetlevel", "muctieu", "band");
            if (!targetLevel.isBlank()) out.put("targetLevel", targetLevel);

            String transcript = extractFieldByAliases(d, "transcript", "fulltranscript", "loithoai", "noidungnghe");
            if (!transcript.isBlank()) out.put("transcript", transcript);

            String translation = extractFieldByAliases(d, "vietnamesetranslation", "translation", "dichnghia", "bandich");
            if (!translation.isBlank()) out.put("vietnameseTranslation", translation);

            String audioUrl = extractFieldByAliases(d, "audiourl", "audio", "linkaudio", "mp3");
            if (!audioUrl.isBlank()) out.put("audioUrl", audioUrl);

            String imageUrl = extractFieldByAliases(d, "imageurl", "image", "hinhanh");
            if (!imageUrl.isBlank()) out.put("imageUrl", imageUrl);

            String question = extractFieldByAliases(d, "question", "questiontext", "cauhoi", "debai");
            if (!question.isBlank()) out.put("question", question);

            String optA = extractFieldByAliases(d, "optiona", "dapana", "a");
            String optB = extractFieldByAliases(d, "optionb", "dapanb", "b");
            String optC = extractFieldByAliases(d, "optionc", "dapanc", "c");
            String optD = extractFieldByAliases(d, "optiond", "dapand", "d");
            if (!optA.isBlank() || !optB.isBlank() || !optC.isBlank() || !optD.isBlank()) {
                ObjectNode opts = objectMapper.createObjectNode();
                if (!optA.isBlank()) opts.put("A", optA);
                if (!optB.isBlank()) opts.put("B", optB);
                if (!optC.isBlank()) opts.put("C", optC);
                if (!optD.isBlank()) opts.put("D", optD);
                out.set("options", opts);
            } else if (d.has("options")) {
                out.set("options", d.get("options"));
            }

            String correctAnswer = extractFieldByAliases(d, "correctanswer", "dapandung", "answer", "key");
            if (!correctAnswer.isBlank()) out.put("correctAnswer", correctAnswer);

            String explanation = extractFieldByAliases(d, "explanation", "giaithich");
            if (!explanation.isBlank()) out.put("explanation", explanation);

            String trapNote = extractFieldByAliases(d, "trapnote", "bay", "luuybay");
            if (!trapNote.isBlank()) out.put("trapNote", trapNote);

            String theorySummary = extractFieldByAliases(d, "theorysummary", "lythuyet", "tomtat");
            if (!theorySummary.isBlank()) out.put("theorySummary", theorySummary);

            String rules = extractFieldByAliases(d, "rules", "quytac", "meo");
            if (!rules.isBlank()) out.put("rules", rules);

            String durationSeconds = extractFieldByAliases(d, "durationseconds", "thoiluong");
            if (!durationSeconds.isBlank()) out.put("durationSeconds", durationSeconds);

            String difficulty = extractFieldByAliases(d, "difficulty", "dokho");
            if (!difficulty.isBlank()) out.put("difficulty", difficulty);

            String source = extractFieldByAliases(d, "source", "nguon");
            if (!source.isBlank()) out.put("source", source);

            String vocabRaw = extractFieldByAliases(d, "vocablist", "vocabbag", "tuvung", "vocab");
            if (!vocabRaw.isBlank()) {
                if (vocabRaw.trim().startsWith("[")) {
                    out.put("vocabList", vocabRaw);
                } else {
                    ArrayNode vocabArr = parseTabularVocabList(vocabRaw);
                    if (!vocabArr.isEmpty()) out.set("vocabList", vocabArr);
                }
            }

            normalized.add(new ParsedImportRow(row.rowNumber(), out));
        }
        return normalized;
    }

    private String extractFieldByAliases(JsonNode rowData, String... aliases) {
        if (rowData == null || !rowData.isObject()) return "";
        Map<String, String> byKey = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : rowData.properties()) {
            byKey.put(normalizeHeaderKey(entry.getKey()), entry.getValue().asText(""));
        }
        for (String alias : aliases) {
            String exact = byKey.get(alias);
            if (exact != null && !exact.isBlank()) return exact.trim();
        }
        for (String alias : aliases) {
            if (alias.length() < 4) continue;
            for (Map.Entry<String, String> entry : byKey.entrySet()) {
                if (entry.getKey().contains(alias) && entry.getValue() != null && !entry.getValue().isBlank()) {
                    return entry.getValue().trim();
                }
            }
        }
        return "";
    }

    private ArrayNode parseTabularVocabList(String raw) {
        ArrayNode arr = objectMapper.createArrayNode();
        Pattern ipaPat = Pattern.compile("/([^/]+)/");
        Pattern posPat = Pattern.compile("(?i)\\((n|v|adj|adv|prep|conj|pron|n,\\s*v)[^\\)]*\\)");
        for (String seg : raw.split("[,;]")) {
            String trimmed = seg.trim();
            if (trimmed.isEmpty()) continue;
            String ipa = "";
            Matcher ipaM = ipaPat.matcher(trimmed);
            if (ipaM.find()) ipa = "/" + ipaM.group(1).trim() + "/";
            String pos = "n";
            Matcher posM = posPat.matcher(trimmed);
            if (posM.find()) pos = posM.group(1).trim().toLowerCase(Locale.ROOT);
            String cleaned = trimmed
                    .replaceAll("\\(\\s*/[^/]+/\\s*\\)", "")
                    .replaceAll("/[^/]+/", "")
                    .replaceAll("(?i)\\((?:n|v|adj|adv|prep|conj|pron|n,\\s*v)[^\\)]*\\)", "")
                    .replaceAll("\\(\\s*\\)", "")
                    .trim();
            String[] parts = cleaned.split("[:\\-=]\\s*", 2);
            String word = parts[0].replaceAll("[\\(\\)\\[\\]]", "").trim();
            if (word.isEmpty() || !word.matches("^[A-Za-z][A-Za-z\\s'\\-]*$")) continue;
            ObjectNode v = objectMapper.createObjectNode();
            v.put("word", word);
            if (!ipa.isEmpty()) v.put("ipa", ipa);
            v.put("pos", pos);
            v.put("meaning", (parts.length >= 2 && !parts[1].isBlank()) ? parts[1].trim() : "Từ vựng trọng tâm");
            v.put("level", "B1");
            arr.add(v);
        }
        return arr;
    }

    private String resolveReadingPart(String rawPart, boolean hasPassage, ArrayNode questions) {
        String lower = rawPart.toLowerCase(Locale.ROOT);
        if (lower.contains("6") || lower.contains("part 6") || lower.contains("part6")) return "PART_6";
        if (lower.contains("7") || lower.contains("part 7") || lower.contains("part7")) return "PART_7";
        if (lower.contains("5") || lower.contains("part 5") || lower.contains("part5")) return "PART_5";

        if (!questions.isEmpty()) {
            for (JsonNode q : questions) {
                String numStr = q.path("questionNum").asText("");
                String text = q.path("question").asText("");
                if (text.matches(".*\\[1[3-4]\\d\\].*") || (text.contains("___") && hasPassage && questions.size() <= 16)) {
                    return "PART_6";
                }
                try {
                    int n = Integer.parseInt(numStr.replaceAll("\\D+", ""));
                    if (n >= 147 && n <= 200) return "PART_7";
                    if (n >= 131 && n <= 146) return "PART_6";
                    if (n >= 101 && n <= 130) return "PART_5";
                } catch (NumberFormatException ignored) {
                }
            }
            String firstNum = questions.get(0).path("questionNum").asText("101");
            try {
                int n = Integer.parseInt(firstNum.replaceAll("\\D+", ""));
                if (n >= 147) return "PART_7";
                if (n >= 131) return "PART_6";
                if (n >= 101) return "PART_5";
            } catch (NumberFormatException ignored) {
            }
        }
        if (hasPassage) {
            return questions.size() <= 16 ? "PART_6" : "PART_7";
        }
        return "PART_5";
    }

    private String normalizeHeaderKey(String raw) {
        if (raw == null) return "";
        String noBom = raw.replace("\uFEFF", "").replace('đ', 'd').replace('Đ', 'D');
        String decomposed = Normalizer.normalize(noBom, Normalizer.Form.NFD).replaceAll("[\\p{InCombiningDiacriticalMarks}]", "");
        return decomposed.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "");
    }

    private String stripFileExtension(String fileName) {
        if (fileName == null || fileName.isBlank()) return "Reading Practice";
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return base.replace('_', ' ').replace('-', ' ').trim();
    }

    private String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
