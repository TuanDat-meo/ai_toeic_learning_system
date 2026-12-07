package com.toeic.ai.toeic_api.contentimport;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.toeic.ai.toeic_api.vocabulary.VocabularyPartOfSpeech;

@Component
public class ContentPayloadValidator {
    private static final Pattern INLINE_GRAMMAR_OPTION_MARKER =
            Pattern.compile("(?:^|\\s)([A-D])[.)]\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNDERLINE_MARKER = Pattern.compile(
            "(?is)<(?:u|ins)\\b[^>]*>(.+?)</(?:u|ins)>|__(.+?)__");
    private static final String DICTIONARY_AUTO_FILLED_FIELD = "_dictionaryAutoFilled";
    private static final String MANUAL_APPROVED_FIELD = "_manualApproved";
    private static final Set<String> VOCABULARY_FIELDS = Set.of(
            "word", "meaning", "pos", "partOfSpeech", "ipa", "example", "exampleEn",
            "exampleVi", "topic", "category", "setName", "setId", "set_id", "level", "synonyms", "antonyms",
            "collocations", "audioUrl", "imageUrl", "senses", "subCategory", "sub_category",
            "wordFamily", "word_family", DocumentContentRecognizer.RECOGNITION_ISSUE_FIELD,
            DocumentContentRecognizer.RECOGNITION_SOURCE_FIELD);
    private static final Set<String> GRAMMAR_FIELDS = Set.of(
            "title", "titleVi", "titleEn", "englishTitle", "english_title",
            "code", "topicCode", "codeName", "category",
            "rule", "coreTheory", "formula", "explanation", "description", "summary",
            "part", "level", "targetScore", "target_score",
            "examples", "signalWords", "signal_words", "signalClues", "traps", "commonTraps",
            "tipsAndTricks", "summaryTable", "reference", "questions", "gradedQuestions",
            "imageUrl", "audioUrl", "grammarGroup", "grammar_group",
            "parentTitleVi", "parent_title_vi", "parentTopicId", "parent_topic_id",
            "toeicParts", "toeic_parts", "difficulty", "status", "theory", "metadata",
            "sourceNotes", "source_notes", "wordFamilyWords", "word_family_words");
    private static final Set<String> LISTENING_FIELDS = Set.of(
            "id", "recordType", "mode", "unitType", "type", "title", "part", "testNumber", "year",
            "targetLevel", "totalQuestions", "transcript", "fullTranscript", "vietnameseTranslation",
            "translation", "audioUrl", "imageUrl", "durationSeconds", "source", "difficulty",
            "question", "questionText", "options", "optionTranslations", "correctAnswer",
            "explanation", "trapNote", "vocabList", "vocabBag", "theorySummary", "rules", "questions");
    private static final Set<String> READING_FIELDS = Set.of(
            "id", "title", "part", "category", "content", "passage", "passageText", "text", "body",
            "subtitle", "topic", "difficulty", "source", "audioUrl", "imageUrl",
            "questions", "sampleQuestions", "passages", "passageTextVi", "theory",
            "subCategory", "tag", "totalQuestions", "directionsEn", "directionsVi",
            "vocabList", "vocabulary", "keywords");
    private static final Set<String> QUESTION_FIELDS = Set.of(
            "part", "questionText", "passage", "options", "correctAnswer", "explanation",
            "skill", "difficulty", "imageUrl", "audioUrl", "code", "status",
            "sourceQuestionKey", "sourceDocumentTitle", "sourceDocumentVersion", "sourcePage",
            "sourceLocation", "sourceQuestionNumber", "translation", "questionTranslation",
            "optionTranslations", "transcript", "bilingualPassage", "trapNote", "vocabList", "tags");
    private static final Set<String> MOCK_TEST_FIELDS = Set.of(
            "title", "description", "durationMinutes", "questionCodes", "level");

    private final ObjectMapper objectMapper = new ObjectMapper();

    public ValidationResult validate(ContentType type, JsonNode raw) {
        ObjectNode normalized = objectMapper.createObjectNode();
        List<String> errors = new ArrayList<>();
        Set<String> allowedFields = fieldsFor(type);
        raw.fieldNames().forEachRemaining(field -> {
            if (!allowedFields.contains(field)
                    && !(type == ContentType.VOCABULARY
                            && Set.of(DICTIONARY_AUTO_FILLED_FIELD, MANUAL_APPROVED_FIELD).contains(field))) {
                errors.add("Không nhận diện được cột \"" + field + "\".");
            }
        });

        switch (type) {
            case VOCABULARY -> normalizeVocabulary(raw, normalized, errors);
            case GRAMMAR -> normalizeGrammar(raw, normalized, errors);
            case LISTENING -> normalizeListening(raw, normalized, errors);
            case READING -> normalizeReading(raw, normalized, errors);
            case QUESTION -> normalizeQuestion(raw, normalized, errors);
            case MOCK_TEST -> normalizeMockTest(raw, normalized, errors);
        }

        String title = titleFor(type, normalized);
        int titleCodePoints = title.codePointCount(0, title.length());
        if (titleCodePoints > 500) {
            errors.add("Tiêu đề không được vượt quá 500 ký tự.");
            title = title.substring(0, title.offsetByCodePoints(0, 500));
        }
        return new ValidationResult(normalized, List.copyOf(errors), digest(identityFor(type, normalized)), title);
    }

    public void validateFileShape(ContentType type, List<ParsedImportRow> rows) {
        Set<String> signatureFields = signatureFieldsFor(type);
        boolean hasMatchingShape = rows.stream().anyMatch(row -> {
            JsonNode data = row.data();
            for (String field : signatureFields) {
                if (data.has(field)) return true;
            }
            return false;
        });
        if (!hasMatchingShape) {
            throw new IllegalArgumentException("Nội dung file không đúng chuẩn cho mục \"" + labelFor(type)
                    + "\". Hãy kiểm tra loại dữ liệu đã chọn và cấu trúc file.");
        }
    }

    private Set<String> signatureFieldsFor(ContentType type) {
        return switch (type) {
            case VOCABULARY -> Set.of("word", "meaning", "meaningVi", "definitionEn");
            case GRAMMAR -> Set.of(
                    "title", "titleVi", "rule", "formula", "coreTheory", "englishTitle", "topicCode");
            case LISTENING -> Set.of(
                    "transcript", "transcriptEn", "fullTranscript", "audioUrl", "audioURL", "durationSeconds",
                    "recordType", "unitType", "theorySummary", "questions", "testNumber");
            case READING -> Set.of(
                    "content", "text", "passage", "body", "passageText", "passages", "questions", "sampleQuestions");
            case QUESTION -> Set.of("questionText", "questionEn", "question", "options", "correctAnswer");
            case MOCK_TEST -> Set.of("questionCodes", "questions", "durationMinutes", "testCode");
        };
    }

    private String labelFor(ContentType type) {
        return switch (type) {
            case VOCABULARY -> "Từ vựng";
            case GRAMMAR -> "Ngữ pháp";
            case LISTENING -> "Listening";
            case READING -> "Reading";
            case QUESTION -> "Câu hỏi";
            case MOCK_TEST -> "Đề thi thử";
        };
    }

    private void normalizeVocabulary(JsonNode raw, ObjectNode out, List<String> errors) {
        copyText(raw, out, "word", errors, true);
        copyText(raw, out, "meaning", errors, false);
        copyText(raw, out, "pos", errors, false);
        if (!raw.has("pos")) copyText(raw, out, "partOfSpeech", errors, false);
        normalizeVocabularySenses(raw, out, errors);
        if (out.path("meaning").asText().isBlank() && out.path("senses").isArray()
                && !out.path("senses").isEmpty()) {
            out.put("meaning", out.path("senses").get(0).path("meaning").asText());
        }
        if (out.path("meaning").asText().isBlank()) {
            errors.add("Thiếu trường bắt buộc \"meaning\" hoặc một nghĩa trong \"senses\".");
        }
        if (out.path("pos").asText().isBlank() && out.path("senses").isArray()
                && !out.path("senses").isEmpty()) {
            out.put("pos", out.path("senses").get(0).path("partOfSpeech").asText());
        }
        if (out.has("pos")) {
            out.put("pos", VocabularyPartOfSpeech.normalize(out.path("pos").asText()));
        }
        copyText(raw, out, "ipa", errors, false);
        copyText(raw, out, "example", errors, false);
        copyText(raw, out, "exampleEn", errors, false);
        copyText(raw, out, "exampleVi", errors, false);
        validateVocabularyTextColumns(out, errors);
        copyText(raw, out, "subCategory", errors, false);
        if (!raw.has("subCategory")) copyText(raw, out, "sub_category", errors, false);
        if (out.has("sub_category")) out.put("subCategory", out.remove("sub_category").asText());
        copyText(raw, out, "wordFamily", errors, false);
        if (!raw.has("wordFamily")) copyText(raw, out, "word_family", errors, false);
        if (out.has("word_family")) out.put("wordFamily", out.remove("word_family").asText());
        copyText(raw, out, "topic", errors, false);
        if (raw.has("category")) copyText(raw, out, "category", errors, false);
        if (raw.has("setName")) copyText(raw, out, "setName", errors, false);
        if (raw.has("setId")) {
            copyText(raw, out, "setId", errors, false);
        } else if (raw.has("set_id")) {
            copyText(raw, out, "set_id", errors, false);
            if (out.has("set_id")) out.put("setId", out.remove("set_id").asText());
        }
        copyText(raw, out, "level", errors, false);
        normalizeStringArray(raw, out, "synonyms", errors);
        normalizeStringArray(raw, out, "antonyms", errors);
        normalizeStringArray(raw, out, "collocations", errors);
        copyText(raw, out, "audioUrl", errors, false);
        copyText(raw, out, "imageUrl", errors, false);
        errors.addAll(vocabularyPersistenceErrors(out));
    }

    public List<String> vocabularyPersistenceErrors(JsonNode vocabulary) {
        List<String> errors = new ArrayList<>();
        validateStorageLength(vocabulary, "word", 128, errors);
        validateStorageLength(vocabulary, "ipa", 128, errors);
        validateStorageLength(vocabulary, "pos", 64, errors);
        validateStorageLength(vocabulary, "setId", 64, errors);
        validateStorageLength(vocabulary, "category", 255, errors);
        validateStorageLength(vocabulary, "setName", 255, errors);
        JsonNode senses = vocabulary.path("senses");
        if (senses.isArray()) {
            for (int index = 0; index < senses.size(); index++) {
                JsonNode sense = senses.get(index);
                validateStorageLength(sense, "partOfSpeech", 64, "senses[" + index + "].partOfSpeech", errors);
                validateStorageLength(sense, "subCategory", 128, "senses[" + index + "].subCategory", errors);
            }
        }
        return List.copyOf(errors);
    }

    private void validateStorageLength(JsonNode data, String field, int maxCodePoints, List<String> errors) {
        validateStorageLength(data, field, maxCodePoints, field, errors);
    }

    private void validateStorageLength(
            JsonNode data, String field, int maxCodePoints, String label, List<String> errors) {
        JsonNode value = data.path(field);
        if (!value.isTextual()) return;
        String text = value.asText();
        int length = text.codePointCount(0, text.length());
        if (length > maxCodePoints) {
            errors.add("Trường \"" + label + "\" vượt giới hạn lưu trữ " + maxCodePoints + " ký tự.");
        }
    }

    private void validateVocabularyTextColumns(ObjectNode vocabulary, List<String> errors) {
        String meaning = vocabulary.path("meaning").asText();
        if (meaning.matches("(?is).*\\((?:n|v|adj|adv|prep|conj|pron|interj)\\).*")) {
            errors.add("Trường \"meaning\" có nhãn từ loại lẫn trong nội dung; hãy rà soát lại các cột đã trích xuất.");
        }

        if (containsVietnameseDiacritics(meaning) && containsEnglishSentenceMarker(meaning)) {
            errors.add("Trường \"meaning\" có dấu hiệu chứa câu tiếng Anh; hãy rà soát lại việc tách cột.");
        }
        String exampleVi = vocabulary.path("exampleVi").asText();
        if (containsVietnameseDiacritics(exampleVi) && containsEnglishSentenceMarker(exampleVi)) {
            errors.add("Trường \"exampleVi\" có dấu hiệu chứa nội dung tiếng Anh; hãy rà soát lại việc tách cột.");
        }
        if (containsVietnameseDiacritics(vocabulary.path("exampleEn").asText())) {
            errors.add("Trường \"exampleEn\" có dấu hiệu chứa nội dung tiếng Việt; hãy rà soát lại việc tách cột.");
        }
    }

    private boolean containsVietnameseDiacritics(String value) {
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD);
        return decomposed.matches("(?s).*\\p{M}.*") || value.matches("(?s).*[đĐ].*");
    }

    private boolean containsEnglishSentenceMarker(String value) {
        return value.matches("(?iuU).*\\b(?:the|a|an|to|of|is|are|was|were|and|with|for|by|have|has)\\b.*");
    }

    private void normalizeVocabularySenses(JsonNode raw, ObjectNode out, List<String> errors) {
        if (!raw.has("senses")) return;
        JsonNode input = raw.path("senses");
        if (!input.isArray()) {
            errors.add("Trường \"senses\" phải là một mảng.");
            return;
        }
        ArrayNode senses = objectMapper.createArrayNode();
        int index = 0;
        for (JsonNode value : input) {
            if (!value.isObject()) {
                errors.add("Mỗi phần tử trong \"senses\" phải là object.");
                index++;
                continue;
            }
            String partOfSpeech = VocabularyPartOfSpeech.normalize(
                    firstText(value, "partOfSpeech", "part_of_speech", "pos"));
            String meaning = firstText(value, "meaning", "meaningVi", "meaning_vi");
            if (partOfSpeech.isBlank()) {
                errors.add("Nghĩa thứ " + (index + 1) + " cần có \"partOfSpeech\".");
            }
            if (meaning.isBlank()) {
                errors.add("Nghĩa thứ " + (index + 1) + " cần có \"meaning\".");
            }
            ObjectNode sense = objectMapper.createObjectNode();
            if (!partOfSpeech.isBlank()) sense.put("partOfSpeech", partOfSpeech);
            if (!meaning.isBlank()) sense.put("meaning", meaning);
            String subCategory = firstText(value, "subCategory", "sub_category");
            String example = firstText(value, "example", "exampleEn", "example_en");
            if (!subCategory.isBlank()) sense.put("subCategory", subCategory);
            if (!example.isBlank()) sense.put("example", example);
            senses.add(sense);
            index++;
        }
        out.set("senses", senses);
    }

    private String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && value.isValueNode()) {
                String text = normalizeText(value.asText());
                if (!text.isBlank()) return text;
            }
        }
        return "";
    }

    private void normalizeGrammar(JsonNode raw, ObjectNode out, List<String> errors) {
        if (raw.has("title")) {
            copyText(raw, out, "title", errors, true);
        } else if (raw.has("titleVi")) {
            copyText(raw, out, "titleVi", errors, true);
            if (out.has("titleVi")) {
                out.put("title", out.remove("titleVi").asText());
            }
        } else {
            errors.add("Thiếu trường bắt buộc \"title\".");
        }

        if (raw.has("englishTitle")) {
            copyText(raw, out, "englishTitle", errors, false);
        } else if (raw.has("english_title")) {
            copyText(raw, out, "english_title", errors, false);
            if (out.has("english_title")) {
                out.put("englishTitle", out.remove("english_title").asText());
            }
        } else if (raw.has("titleEn")) {
            copyText(raw, out, "titleEn", errors, false);
            if (out.has("titleEn")) {
                out.put("englishTitle", out.remove("titleEn").asText());
            }
        }

        copyText(raw, out, "code", errors, false);
        if (!out.has("code")) copyText(raw, out, "topicCode", errors, false);
        copyText(raw, out, "codeName", errors, false);
        copyText(raw, out, "category", errors, false);

        if (raw.has("rule")) {
            copyText(raw, out, "rule", errors, true);
        } else if (raw.has("formula")) {
            copyText(raw, out, "formula", errors, true);
            if (out.has("formula")) {
                out.put("rule", out.remove("formula").asText());
            }
        } else if (raw.has("coreTheory")) {
            copyText(raw, out, "coreTheory", errors, true);
            if (out.has("coreTheory")) {
                out.put("rule", out.remove("coreTheory").asText());
            }
        } else {
            errors.add("Thiếu trường bắt buộc \"rule\", \"formula\" hoặc \"coreTheory\".");
        }
        copyText(raw, out, "coreTheory", errors, false);

        if (raw.has("explanation")) {
            copyText(raw, out, "explanation", errors, true);
        } else if (raw.has("summary")) {
            copyText(raw, out, "summary", errors, true);
            if (out.has("summary")) {
                out.put("explanation", out.remove("summary").asText());
            }
        } else if (raw.has("description")) {
            copyText(raw, out, "description", errors, true);
            if (out.has("description")) {
                out.put("explanation", out.remove("description").asText());
            }
        } else {
            errors.add("Thiếu trường bắt buộc \"explanation\" hoặc \"summary\".");
        }
        if (raw.has("summary") && raw.has("explanation")) {
            copyText(raw, out, "summary", errors, false);
        }

        copyText(raw, out, "part", errors, false);
        if (out.has("part")) normalizePart(out, "part", errors);

        if (raw.has("level")) {
            copyText(raw, out, "level", errors, false);
        } else if (raw.has("targetScore")) {
            copyText(raw, out, "targetScore", errors, false);
            if (out.has("targetScore")) {
                out.put("level", out.path("targetScore").asText());
            }
        } else if (raw.has("target_score")) {
            copyText(raw, out, "target_score", errors, false);
            if (out.has("target_score")) {
                out.put("targetScore", out.path("target_score").asText());
                out.put("level", out.path("target_score").asText());
                out.remove("target_score");
            }
        }
        if (raw.has("targetScore") && !out.has("targetScore")) {
            copyText(raw, out, "targetScore", errors, false);
        }
        if (raw.has("targetScore") && out.has("targetScore") && !out.has("level")) {
            out.put("level", out.path("targetScore").asText());
        }

        normalizeExamples(raw, out, errors);

        if (raw.has("signalWords")) {
            normalizeStringArray(raw, out, "signalWords", errors);
        } else if (raw.has("signal_words")) {
            normalizeStringArray(raw, out, "signal_words", errors);
            if (out.has("signal_words")) {
                out.set("signalWords", out.remove("signal_words"));
            }
        }

        normalizeStringArray(raw, out, "traps", errors);
        copyGrammarTextAlias(raw, out, "grammarGroup", "grammar_group", errors);
        copyGrammarTextAlias(raw, out, "parentTitleVi", "parent_title_vi", errors);
        copyGrammarTextAlias(raw, out, "parentTopicId", "parent_topic_id", errors);
        copyGrammarTextAlias(raw, out, "sourceNotes", "source_notes", errors);
        copyText(raw, out, "difficulty", errors, false);
        if (out.has("difficulty")) normalizeDifficulty(out, "difficulty", errors);
        copyText(raw, out, "status", errors, false);
        if (out.has("status")) {
            String status = out.path("status").asText().toUpperCase(Locale.ROOT);
            if (!Set.of("DRAFT", "PUBLISHED", "ARCHIVED").contains(status)) {
                errors.add("Trường \"status\" chỉ nhận DRAFT, PUBLISHED hoặc ARCHIVED.");
            } else {
                out.put("status", status);
            }
        }
        normalizeJsonObjectField(raw, out, "theory", errors);
        normalizeJsonObjectField(raw, out, "metadata", errors);
        if (raw.has("toeicParts")) {
            normalizeJsonArrayField(raw, out, "toeicParts", errors);
        } else if (raw.has("toeic_parts")) {
            normalizeJsonArrayField(raw, out, "toeic_parts", errors);
            if (out.has("toeic_parts")) out.set("toeicParts", out.remove("toeic_parts"));
        }
        if (raw.has("wordFamilyWords")) {
            normalizeJsonArrayField(raw, out, "wordFamilyWords", errors);
        } else if (raw.has("word_family_words")) {
            normalizeJsonArrayField(raw, out, "word_family_words", errors);
            if (out.has("word_family_words")) out.set("wordFamilyWords", out.remove("word_family_words"));
        }
        copyText(raw, out, "signalClues", errors, false);
        copyText(raw, out, "tipsAndTricks", errors, false);
        copyText(raw, out, "commonTraps", errors, false);
        copyText(raw, out, "summaryTable", errors, false);
        copyText(raw, out, "reference", errors, false);
        copyText(raw, out, "imageUrl", errors, false);
        copyText(raw, out, "audioUrl", errors, false);
        validateUrl(out, "imageUrl", errors);
        validateUrl(out, "audioUrl", errors);

        if (raw.has("questions")) {
            normalizeJsonArrayField(raw, out, "questions", errors);
            normalizeGrammarQuestionParts(out, errors);
        } else if (raw.has("gradedQuestions")) {
            JsonNode questions = raw.deepCopy();
            ((ObjectNode) questions).set("questions", raw.path("gradedQuestions"));
            normalizeJsonArrayField(questions, out, "questions", errors);
            normalizeGrammarQuestionParts(out, errors);
        }
    }

    private void normalizeGrammarQuestionParts(ObjectNode topic, List<String> errors) {
        JsonNode questions = topic.path("questions");
        if (!questions.isArray()) return;

        ArrayNode normalizedQuestions = (ArrayNode) questions.deepCopy();
        topic.set("questions", normalizedQuestions);
        String fallbackPart = topic.path("part").asText("PART_5");
        for (JsonNode question : normalizedQuestions) {
            if (!question.isObject()) continue;
            ObjectNode questionObject = (ObjectNode) question;
            if (!questionObject.hasNonNull("part") || questionObject.path("part").asText().isBlank()) {
                questionObject.put("part", fallbackPart);
            }
            normalizePart(questionObject, "part", errors);
            normalizeInlineGrammarOptions(questionObject);
            normalizePronunciationQuestion(questionObject, topic);
        }
    }

    private void normalizeInlineGrammarOptions(ObjectNode question) {
        String textField = question.hasNonNull("questionText") ? "questionText"
                : question.hasNonNull("question") ? "question" : null;
        if (textField == null) return;

        String text = question.path(textField).asText();
        Matcher matcher = INLINE_GRAMMAR_OPTION_MARKER.matcher(text);
        List<int[]> markers = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        while (matcher.find()) {
            markers.add(new int[] { matcher.start(), matcher.end() });
            labels.add(matcher.group(1).toUpperCase(Locale.ROOT));
        }

        for (int start = 0; start + 2 < labels.size(); start++) {
            if (!"A".equals(labels.get(start))
                    || !"B".equals(labels.get(start + 1))
                    || !"C".equals(labels.get(start + 2))) {
                continue;
            }
            int optionCount = start + 3 < labels.size() && "D".equals(labels.get(start + 3)) ? 4 : 3;
            if (start + optionCount != labels.size()) continue;

            int questionEnd = markers.get(start)[0];
            String questionText = text.substring(0, questionEnd).trim();
            if (questionText.isEmpty()) return;

            ObjectNode inlineOptions = objectMapper.createObjectNode();
            for (int offset = 0; offset < optionCount; offset++) {
                int markerIndex = start + offset;
                int optionStart = markers.get(markerIndex)[1];
                int optionEnd = markerIndex + 1 < markers.size()
                        ? markers.get(markerIndex + 1)[0] : text.length();
                String optionText = text.substring(optionStart, optionEnd).trim();
                if (optionText.isEmpty()) return;
                inlineOptions.put(labels.get(markerIndex), optionText);
            }

            question.put(textField, questionText);
            JsonNode currentOptions = question.path("options");
            ObjectNode mergedOptions = currentOptions.isObject()
                    ? (ObjectNode) currentOptions.deepCopy()
                    : objectMapper.createObjectNode();
            inlineOptions.fields().forEachRemaining(entry -> {
                if (!mergedOptions.hasNonNull(entry.getKey())
                        || mergedOptions.path(entry.getKey()).asText().isBlank()) {
                    mergedOptions.set(entry.getKey(), entry.getValue().deepCopy());
                }
            });
            if (!mergedOptions.isEmpty()) {
                question.set("options", mergedOptions);
            }
            return;
        }
    }

    private void normalizePronunciationQuestion(ObjectNode question, ObjectNode topic) {
        JsonNode optionsNode = question.path("options");
        if (!optionsNode.isObject() || optionsNode.isEmpty()) return;

        ObjectNode options = (ObjectNode) optionsNode;
        ObjectNode underlinedParts = question.path("underlinedParts").isObject()
                ? (ObjectNode) question.path("underlinedParts").deepCopy()
                : objectMapper.createObjectNode();

        options.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isTextual()) return;
            Matcher underlineMatcher = UNDERLINE_MARKER.matcher(entry.getValue().asText());
            if (!underlineMatcher.find()) return;

            String markedText = underlineMatcher.group(1) != null ? underlineMatcher.group(1) : underlineMatcher.group(2);
            String plainText = underlineMatcher.replaceAll("$1$2").trim();
            if (!markedText.isBlank()) {
                underlinedParts.put(entry.getKey(), markedText.trim());
                options.put(entry.getKey(), plainText);
            }
        });

        String underliningSource = question.path("underliningSource").asText("");
        if (!underlinedParts.isEmpty() && !underliningSource.equalsIgnoreCase("INFERRED")) {
            question.set("underlinedParts", underlinedParts);
            question.put("underliningSource",
                    underliningSource.equalsIgnoreCase("MANUAL") ? "MANUAL" : "SOURCE");
            return;
        }

        if (underliningSource.equalsIgnoreCase("MANUAL")
                && question.path("underlinedParts").isObject()) {
            return;
        }

        if (underliningSource.equalsIgnoreCase("INFERRED")) {
            question.remove("underlinedParts");
        }
        Map<String, String> inferredParts = inferPronunciationParts(question, topic, options);
        if (inferredParts.isEmpty()) {
            if (isPronunciationQuestion(question, topic)) {
                question.put("underliningSource", "NEEDS_REVIEW");
            }
            return;
        }

        ObjectNode inferred = objectMapper.createObjectNode();
        inferredParts.forEach(inferred::put);
        question.set("underlinedParts", inferred);
        question.put("underliningSource", "INFERRED");
    }

    private Map<String, String> inferPronunciationParts(ObjectNode question, ObjectNode topic, ObjectNode options) {
        JsonNode translation = question.path("translation");
        String translationContext = translation.isObject()
                ? String.join(" ", translation.path("questionVi").asText(""),
                        translation.path("fullSentenceVi").asText(""))
                : translation.asText("");
        String context = String.join(" ",
                question.path("question").asText(""),
                question.path("questionText").asText(""),
                question.path("signalInQuestion").asText(""),
                question.path("solutionMethod").asText(""),
                question.path("explanation").asText(""),
                question.path("formulaApplied").asText(""),
                translationContext,
                topic.path("title").asText(""),
                topic.path("titleVi").asText(""),
                topic.path("category").asText(""));
        String normalizedContext = context.toLowerCase(Locale.ROOT);
        Map<String, String> inferred = new java.util.LinkedHashMap<>();
        if (!isPronunciationQuestion(question, topic)) return inferred;
        if (hasDuplicateOptionTexts(options)) return inferred;

        if (normalizedContext.contains("-ed") || normalizedContext.matches("(?s).*\\+\\s*ed\\b.*")) {
            addOptionSuffixes(options, inferred, "ed");
        }
        if (inferred.isEmpty() && (normalizedContext.contains("-es") || normalizedContext.contains("-s")
                || normalizedContext.contains("đuôi") && normalizedContext.matches("(?s).*\\bs\\b.*"))) {
            addOptionSuffixes(options, inferred, "e?s");
        }
        if (inferred.isEmpty() && (normalizedContext.contains("nguyên âm") || normalizedContext.contains("vowel")
                || normalizedContext.contains("'ee'") || normalizedContext.contains("'ea'"))) {
            options.fields().forEachRemaining(entry -> {
                if (!entry.getValue().isTextual()) return;
                Matcher vowelGroup = Pattern.compile("(?i)[aeiou]{1,3}")
                        .matcher(entry.getValue().asText());
                String lastGroup = null;
                while (vowelGroup.find()) lastGroup = vowelGroup.group();
                if (lastGroup != null && lastGroup.length() > 1) inferred.put(entry.getKey(), lastGroup);
            });
        }
        if (inferred.isEmpty() && (normalizedContext.contains("/θ/") || normalizedContext.contains("/ð/"))) {
            addOptionMatches(options, inferred, "(?i)th");
        }
        if (inferred.isEmpty() && (normalizedContext.contains("chữ 'h'") || normalizedContext.contains("chữ cái đầu 'h'")
                || normalizedContext.contains("h câm"))) {
            addOptionMatches(options, inferred, "(?i)^h");
        }
        if (inferred.isEmpty() && (normalizedContext.contains("chữ 'b'") || normalizedContext.contains("b câm")
                || normalizedContext.contains("chữ cái 'b'"))) {
            addOptionMatches(options, inferred, "(?i)b");
        }
        if (inferred.isEmpty() && (normalizedContext.contains("gh") || normalizedContext.contains("sh")
                || normalizedContext.contains("ss"))) {
            addOptionMatches(options, inferred, "(?i)(gh|sh|ss)");
        }
        return inferred;
    }

    private boolean isPronunciationQuestion(ObjectNode question, ObjectNode topic) {
        String context = String.join(" ",
                question.path("question").asText(""),
                question.path("questionText").asText(""),
                question.path("signalInQuestion").asText(""),
                topic.path("title").asText(""),
                topic.path("titleVi").asText(""),
                topic.path("titleEn").asText(""),
                topic.path("category").asText(""))
                .toLowerCase(Locale.ROOT);
        return context.contains("phát âm") || context.contains("pronunciation")
                || context.contains("phonetic") || context.contains("gạch chân");
    }

    private boolean hasDuplicateOptionTexts(ObjectNode options) {
        List<String> values = new ArrayList<>();
        options.fields().forEachRemaining(entry -> {
            if (entry.getValue().isTextual()) {
                values.add(entry.getValue().asText().trim().toLowerCase(Locale.ROOT));
            }
        });
        return values.size() != values.stream().distinct().count();
    }

    private void addOptionSuffixes(ObjectNode options, Map<String, String> result, String suffixPattern) {
        Pattern pattern = Pattern.compile("(?i)(" + suffixPattern + ")$");
        options.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isTextual()) return;
            Matcher matcher = pattern.matcher(entry.getValue().asText());
            if (matcher.find()) result.put(entry.getKey(), matcher.group(1));
        });
    }

    private void addOptionMatches(ObjectNode options, Map<String, String> result, String expression) {
        Pattern pattern = Pattern.compile(expression);
        options.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isTextual()) return;
            Matcher matcher = pattern.matcher(entry.getValue().asText());
            if (matcher.find()) result.put(entry.getKey(), matcher.group());
        });
    }

    private void copyGrammarTextAlias(JsonNode raw, ObjectNode out, String field, String alias,
            List<String> errors) {
        String sourceField = raw.has(field) ? field : alias;
        if (raw.has(sourceField)) {
            copyText(raw, out, sourceField, errors, false);
            if (!sourceField.equals(field) && out.has(sourceField)) {
                out.set(field, out.remove(sourceField));
            }
        }
    }

    private void normalizeJsonObjectField(JsonNode raw, ObjectNode out, String field, List<String> errors) {
        JsonNode value = raw.get(field);
        if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) return;
        JsonNode object = value;
        if (value.isTextual()) {
            try {
                object = objectMapper.readTree(value.asText().trim());
            } catch (Exception exception) {
                errors.add("Trường \"" + field + "\" phải là object JSON hợp lệ.");
                return;
            }
        }
        if (!object.isObject()) {
            errors.add("Trường \"" + field + "\" phải là object.");
            return;
        }
        out.set(field, object.deepCopy());
    }

    private void normalizeListening(JsonNode raw, ObjectNode out, List<String> errors) {
        copyText(raw, out, "id", errors, false);
        copyText(raw, out, "recordType", errors, false);
        if (!out.has("recordType") && raw.has("mode")) {
            copyText(raw, out, "mode", errors, false);
            if (out.has("mode")) out.put("recordType", out.remove("mode").asText());
        }
        copyText(raw, out, "unitType", errors, false);
        if (!out.has("unitType") && raw.has("type")) {
            copyText(raw, out, "type", errors, false);
            if (out.has("type")) out.put("unitType", out.remove("type").asText());
        }
        copyText(raw, out, "title", errors, true);
        copyText(raw, out, "part", errors, true);

        JsonNode firstQuestion = raw.path("questions").isArray() && !raw.path("questions").isEmpty()
                ? raw.path("questions").get(0) : null;

        String resolvedTranscript = firstText(raw, "transcript", "fullTranscript");
        if (resolvedTranscript.isBlank() && firstQuestion != null) {
            resolvedTranscript = firstText(firstQuestion, "fullTranscript", "transcript", "question");
        }
        if (resolvedTranscript.isBlank()) {
            errors.add("Thiếu trường bắt buộc \"transcript\".");
        } else {
            out.put("transcript", resolvedTranscript);
        }

        String resolvedAudioUrl = firstText(raw, "audioUrl");
        if (resolvedAudioUrl.isBlank() && firstQuestion != null) {
            resolvedAudioUrl = firstText(firstQuestion, "audioUrl");
        }
        if (resolvedAudioUrl.isBlank()) {
            errors.add("Thiếu trường bắt buộc \"audioUrl\".");
        } else {
            out.put("audioUrl", resolvedAudioUrl);
        }

        copyText(raw, out, "imageUrl", errors, false);
        String resolvedTranslation = firstText(raw, "vietnameseTranslation", "translation");
        if (!resolvedTranslation.isBlank()) {
            out.put("vietnameseTranslation", resolvedTranslation);
        }
        String resolvedQuestion = firstText(raw, "question", "questionText");
        if (!resolvedQuestion.isBlank()) {
            out.put("question", resolvedQuestion);
        }
        copyText(raw, out, "correctAnswer", errors, false);
        copyText(raw, out, "explanation", errors, false);
        copyText(raw, out, "trapNote", errors, false);
        copyText(raw, out, "targetLevel", errors, false);
        copyText(raw, out, "year", errors, false);
        copyText(raw, out, "theorySummary", errors, false);
        copyInteger(raw, out, "testNumber", errors, false, 1, 100);
        copyInteger(raw, out, "totalQuestions", errors, false, 1, 500);
        copyText(raw, out, "source", errors, false);
        copyText(raw, out, "difficulty", errors, false);
        if (out.has("part")) {
            normalizePart(out, "part", errors);
            String part = out.path("part").asText();
            if (part.matches("PART_[5-7]")) errors.add("Listening chỉ hỗ trợ Part 1 đến Part 4.");
        }
        if (out.has("difficulty")) normalizeDifficulty(out, "difficulty", errors);
        validateUrl(out, "audioUrl", errors);
        validateUrl(out, "imageUrl", errors);
        copyInteger(raw, out, "durationSeconds", errors, false, 1, 86_400);

        if (raw.has("options") && !raw.path("options").isNull()) {
            if (raw.path("options").isObject()) {
                normalizeJsonObjectField(raw, out, "options", errors);
            } else if (raw.path("options").isArray()) {
                normalizeJsonArrayField(raw, out, "options", errors);
            } else if (raw.path("options").isTextual()) {
                String txt = raw.path("options").asText().trim();
                if (txt.startsWith("{")) normalizeJsonObjectField(raw, out, "options", errors);
                else if (txt.startsWith("[")) normalizeJsonArrayField(raw, out, "options", errors);
            }
        }
        normalizeJsonObjectField(raw, out, "optionTranslations", errors);
        normalizeStringArray(raw, out, "rules", errors);
        normalizeJsonArrayField(raw, out, "vocabList", errors);
        normalizeJsonArrayField(raw, out, "vocabBag", errors);
        normalizeJsonArrayField(raw, out, "questions", errors);
    }

    private void normalizeReading(JsonNode raw, ObjectNode out, List<String> errors) {
        copyText(raw, out, "id", errors, false);
        copyText(raw, out, "title", errors, true);
        copyText(raw, out, "part", errors, false);
        copyText(raw, out, "category", errors, false);
        if (!out.has("part") && out.has("category")) {
            String cat = out.path("category").asText("").trim().toLowerCase(Locale.ROOT);
            if (cat.equals("part5") || cat.equals("part6") || cat.equals("part7")) {
                out.put("part", "PART_" + cat.charAt(4));
            }
        }
        if (out.has("part")) {
            normalizePart(out, "part", errors);
            if (!Set.of("PART_5", "PART_6", "PART_7").contains(out.path("part").asText())) {
                errors.add("Bài Reading chỉ hỗ trợ Part 5, Part 6 hoặc Part 7.");
            }
        }
        boolean isPart5 = "PART_5".equalsIgnoreCase(out.path("part").asText(""));
        boolean isGrammarCategory = "grammar".equalsIgnoreCase(out.path("category").asText(""));
        String resolvedContent = firstText(raw, "content", "passageText", "passage", "text", "body");
        if (resolvedContent.isBlank() && raw.has("passages") && raw.path("passages").isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode p : raw.path("passages")) {
                String pText = p.isObject()
                        ? firstText(p, "text", "content", "passage", "passageText")
                        : (p.isValueNode() ? normalizeText(p.asText()) : "");
                if (!pText.isBlank()) {
                    if (sb.length() > 0) sb.append("\n\n");
                    sb.append(pText);
                }
            }
            resolvedContent = sb.toString();
        }
        if (!resolvedContent.isBlank()) {
            out.put("content", resolvedContent);
        } else if (isPart5 || isGrammarCategory) {
            out.put("content", "Directions: A word or phrase is missing in each of the sentences below. Four answer choices are given below each sentence. Select the best answer to complete the sentence.");
        } else {
            errors.add("Thiếu trường bắt buộc \"content\".");
        }
        copyText(raw, out, "subtitle", errors, false);
        copyText(raw, out, "topic", errors, false);
        copyText(raw, out, "difficulty", errors, false);
        copyText(raw, out, "source", errors, false);
        copyText(raw, out, "audioUrl", errors, false);
        copyText(raw, out, "imageUrl", errors, false);
        copyText(raw, out, "subCategory", errors, false);
        copyText(raw, out, "tag", errors, false);
        copyText(raw, out, "passageTextVi", errors, false);
        copyText(raw, out, "directionsEn", errors, false);
        copyText(raw, out, "directionsVi", errors, false);
        if (raw.has("totalQuestions") && raw.path("totalQuestions").isInt()) {
            out.put("totalQuestions", raw.path("totalQuestions").asInt());
        } else if (raw.has("totalQuestions") && raw.path("totalQuestions").isTextual()) {
            copyInteger(raw, out, "totalQuestions", errors, false, 1, 500);
        }
        if (out.has("difficulty")) normalizeDifficulty(out, "difficulty", errors);
        validateUrl(out, "audioUrl", errors);
        validateUrl(out, "imageUrl", errors);

        if (raw.has("questions")) {
            normalizeJsonArrayField(raw, out, "questions", errors);
        } else if (raw.has("sampleQuestions")) {
            JsonNode q = raw.deepCopy();
            ((ObjectNode) q).set("questions", raw.path("sampleQuestions"));
            normalizeJsonArrayField(q, out, "questions", errors);
        }
        if (raw.has("passages")) {
            normalizeJsonArrayField(raw, out, "passages", errors);
        }
        normalizeJsonObjectField(raw, out, "theory", errors);
        if (raw.has("vocabList")) {
            normalizeJsonArrayField(raw, out, "vocabList", errors);
        } else if (raw.has("vocabulary")) {
            JsonNode v = raw.deepCopy();
            ((ObjectNode) v).set("vocabList", raw.path("vocabulary"));
            normalizeJsonArrayField(v, out, "vocabList", errors);
        } else if (raw.has("keywords")) {
            JsonNode v = raw.deepCopy();
            ((ObjectNode) v).set("vocabList", raw.path("keywords"));
            normalizeJsonArrayField(v, out, "vocabList", errors);
        }
    }

    private void normalizeQuestion(JsonNode raw, ObjectNode out, List<String> errors) {
        copyText(raw, out, "part", errors, true);
        copyText(raw, out, "questionText", errors, true);
        copyText(raw, out, "passage", errors, false);
        copyText(raw, out, "correctAnswer", errors, true);
        copyText(raw, out, "explanation", errors, false);
        copyText(raw, out, "skill", errors, true);
        copyText(raw, out, "difficulty", errors, true);
        copyText(raw, out, "imageUrl", errors, false);
        copyText(raw, out, "audioUrl", errors, false);
        copyText(raw, out, "code", errors, false);
        copyText(raw, out, "status", errors, false);
        for (String field : Set.of(
                "sourceQuestionKey", "sourceDocumentTitle", "sourceDocumentVersion", "sourcePage",
                "sourceLocation", "sourceQuestionNumber", "translation", "questionTranslation",
                "transcript", "bilingualPassage", "trapNote")) {
            copyText(raw, out, field, errors, false);
        }
        normalizeStringArray(raw, out, "tags", errors);
        JsonNode optionTranslationsNode = raw.get("optionTranslations");
        if (optionTranslationsNode != null && !optionTranslationsNode.isNull()) {
            if (optionTranslationsNode.isObject()) {
                out.set("optionTranslations", optionTranslationsNode);
            } else {
                errors.add("Trường \"optionTranslations\" phải là object dạng {\"A\": \"...\"}.");
            }
        }
        JsonNode vocabListNode = raw.get("vocabList");
        if (vocabListNode != null && !vocabListNode.isNull()) {
            if (vocabListNode.isArray()) {
                out.set("vocabList", vocabListNode);
            } else {
                errors.add("Trường \"vocabList\" phải là một mảng.");
            }
        }
        normalizeQuestionPart(out, errors);
        normalizeQuestionDifficulty(out, errors);
        String status = out.path("status").asText("DRAFT").toUpperCase(Locale.ROOT);
        if (!Set.of("DRAFT", "PUBLISHED").contains(status)) {
            errors.add("Trường \"status\" chỉ nhận DRAFT hoặc PUBLISHED.");
        } else {
            out.put("status", status);
        }
        validateUrl(out, "imageUrl", errors);
        validateUrl(out, "audioUrl", errors);
        normalizeOptions(raw, out, errors);
        String part = out.path("part").asText();
        if ("PART_1".equals(part) && out.path("imageUrl").asText().isBlank()) {
            errors.add("Part 1 cần có ảnh minh họa.");
        }
        if (Set.of("PART_1", "PART_2", "PART_3", "PART_4").contains(part)
                && out.path("audioUrl").asText().isBlank()) {
            errors.add("Part 1–4 cần có file âm thanh hoặc URL audio.");
        }
        if (Set.of("PART_3", "PART_4", "PART_6", "PART_7").contains(part)
                && out.path("passage").asText().isBlank()) {
            errors.add("Part 3, 4, 6 và 7 cần có đoạn văn hoặc transcript.");
        }
    }

    private void normalizeQuestionPart(ObjectNode out, List<String> errors) {
        if (!out.has("part")) return;
        String part = out.path("part").asText().trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        if (part.matches("[1-7]")) part = "PART_" + part;
        if (Set.of("GRAMMAR", "VOCABULARY").contains(part) || part.matches("PART_[1-7]")) {
            out.put("part", part);
        } else {
            errors.add("Trường \"part\" phải là Part 1 đến Part 7, Grammar hoặc Vocabulary.");
        }
    }

    private void normalizeQuestionDifficulty(ObjectNode out, List<String> errors) {
        if (!out.has("difficulty")) return;
        String value = out.path("difficulty").asText().trim().toUpperCase(Locale.ROOT);
        if (Set.of("450-550", "550-650", "650-750", "750-850", "850-900+", "EASY", "MEDIUM", "HARD").contains(value)) {
            out.put("difficulty", value);
        } else {
            errors.add("Độ khó phải là một trong các band 450-550, 550-650, 650-750, 750-850, 850-900+.");
        }
    }

    private void normalizeMockTest(JsonNode raw, ObjectNode out, List<String> errors) {
        copyText(raw, out, "title", errors, true);
        copyText(raw, out, "description", errors, true);
        copyText(raw, out, "level", errors, false);
        copyInteger(raw, out, "durationMinutes", errors, true, 1, 600);
        normalizeStringArray(raw, out, "questionCodes", errors);
        if (!out.has("questionCodes") || out.withArray("questionCodes").isEmpty()) {
            errors.add("Đề thi phải có ít nhất một mã câu hỏi.");
        } else {
            Set<String> uniqueCodes = new java.util.HashSet<>();
            out.withArray("questionCodes").forEach(code -> {
                if (!uniqueCodes.add(canonicalize(code.asText()))) {
                    errors.add("Mã câu hỏi trong đề thi bị lặp: " + code.asText() + ".");
                }
            });
        }
    }

    private void copyText(JsonNode raw, ObjectNode out, String field, List<String> errors, boolean required) {
        JsonNode value = raw.get(field);
        if (value == null && field.equals("pos")) value = raw.get("partOfSpeech");
        if (value == null || value.isNull()) {
            if (required) errors.add("Thiếu trường bắt buộc \"" + field + "\".");
            return;
        }
        if (!value.isValueNode()) {
            errors.add("Trường \"" + field + "\" phải là văn bản.");
            return;
        }
        String normalized = normalizeText(value.asText());
        if (normalized.isBlank()) {
            if (required) errors.add("Trường \"" + field + "\" không được để trống.");
            return;
        }
        out.put(field, normalized);
    }

    private void copyInteger(JsonNode raw, ObjectNode out, String field, List<String> errors,
            boolean required, int min, int max) {
        JsonNode value = raw.get(field);
        if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
            if (required) errors.add("Thiếu trường bắt buộc \"" + field + "\".");
            return;
        }
        try {
            int number = Integer.parseInt(value.asText().trim());
            if (number < min || number > max) {
                errors.add("Trường \"" + field + "\" phải nằm trong khoảng " + min + "–" + max + ".");
                return;
            }
            out.put(field, number);
        } catch (NumberFormatException exception) {
            errors.add("Trường \"" + field + "\" phải là số nguyên.");
        }
    }

    private void normalizeStringArray(JsonNode raw, ObjectNode out, String field, List<String> errors) {
        JsonNode value = raw.get(field);
        if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
            return;
        }
        JsonNode array = value;
        if (value.isTextual()) {
            String text = value.asText().trim();
            if (text.startsWith("[")) {
                try {
                    array = objectMapper.readTree(text);
                } catch (Exception exception) {
                    errors.add("Trường \"" + field + "\" phải là mảng JSON hợp lệ.");
                    return;
                }
            } else {
                ArrayNode split = objectMapper.createArrayNode();
                for (String part : text.split("\\|")) {
                    if (!part.isBlank()) split.add(part);
                }
                array = split;
            }
        }
        if (!array.isArray()) {
            errors.add("Trường \"" + field + "\" phải là một mảng.");
            return;
        }
        ArrayNode normalized = objectMapper.createArrayNode();
        for (JsonNode item : array) {
            if (!item.isValueNode()) {
                errors.add("Mỗi phần tử trong \"" + field + "\" phải là văn bản.");
                continue;
            }
            String text = normalizeText(item.asText());
            if (!text.isBlank()) normalized.add(text);
        }
        out.set(field, normalized);
    }

    private void normalizeExamples(JsonNode raw, ObjectNode out, List<String> errors) {
        JsonNode value = raw.get("examples");
        if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
            return;
        }
        JsonNode array = value;
        if (value.isTextual()) {
            String text = value.asText().trim();
            if (text.startsWith("[")) {
                try {
                    array = objectMapper.readTree(text);
                } catch (Exception exception) {
                    errors.add("Trường \"examples\" phải là mảng JSON hợp lệ.");
                    return;
                }
            } else {
                ArrayNode split = objectMapper.createArrayNode();
                for (String part : text.split("\\|")) {
                    if (!part.isBlank()) split.add(part);
                }
                array = split;
            }
        }
        if (!array.isArray()) {
            errors.add("Trường \"examples\" phải là một mảng.");
            return;
        }
        ArrayNode normalized = objectMapper.createArrayNode();
        for (JsonNode item : array) {
            if (item.isObject()) {
                ObjectNode obj = objectMapper.createObjectNode();
                if (item.has("sentence")) obj.put("sentence", normalizeText(item.path("sentence").asText()));
                if (item.has("translation")) obj.put("translation", normalizeText(item.path("translation").asText()));
                if (item.has("analysis")) obj.put("analysis", normalizeText(item.path("analysis").asText()));
                normalized.add(obj);
            } else if (item.isValueNode()) {
                String text = normalizeText(item.asText());
                if (!text.isBlank()) normalized.add(text);
            }
        }
        out.set("examples", normalized);
    }

    private void normalizeJsonArrayField(JsonNode raw, ObjectNode out, String field, List<String> errors) {
        JsonNode value = raw.get(field);
        if (value == null || value.isNull() || (value.isTextual() && value.asText().isBlank())) {
            return;
        }
        JsonNode array = value;
        if (value.isTextual()) {
            try {
                array = objectMapper.readTree(value.asText().trim());
            } catch (Exception exception) {
                errors.add("Trường \"" + field + "\" phải là mảng JSON hợp lệ.");
                return;
            }
        }
        if (!array.isArray()) {
            errors.add("Trường \"" + field + "\" phải là một mảng.");
            return;
        }
        out.set(field, array);
    }

    private void normalizeOptions(JsonNode raw, ObjectNode out, List<String> errors) {
        JsonNode options = raw.get("options");
        if (options == null || options.isNull()) {
            errors.add("Thiếu trường bắt buộc \"options\".");
            return;
        }
        if (options.isTextual()) {
            try {
                options = objectMapper.readTree(options.asText());
            } catch (Exception exception) {
                errors.add("Trường \"options\" phải là mảng JSON hợp lệ.");
                return;
            }
        }
        if (options.isObject()) {
            ArrayNode converted = objectMapper.createArrayNode();
            options.fields().forEachRemaining(entry -> {
                ObjectNode item = objectMapper.createObjectNode();
                item.put("id", entry.getKey());
                item.put("text", entry.getValue().asText());
                converted.add(item);
            });
            options = converted;
        }
        if (!options.isArray() || options.size() < 2 || options.size() > 4) {
            errors.add("Câu hỏi cần có từ 2 đến 4 lựa chọn.");
            return;
        }
        String answer = out.path("correctAnswer").asText().toUpperCase(Locale.ROOT);
        out.put("correctAnswer", answer);
        ArrayNode normalizedOptions = objectMapper.createArrayNode();
        Set<String> optionIds = new java.util.HashSet<>();
        int index = 0;
        for (JsonNode option : options) {
            if (!option.isObject()) {
                errors.add("Mỗi lựa chọn phải là object có id và text.");
                index++;
                continue;
            }
            String id = normalizeText(option.path("id").asText(String.valueOf((char) ('A' + index))))
                    .toUpperCase(Locale.ROOT);
            String text = normalizeText(option.path("text").asText());
            if (id.isBlank() || text.isBlank()) {
                errors.add("Mỗi lựa chọn cần có mã và nội dung.");
            }
            if (!optionIds.add(id)) {
                errors.add("Mã lựa chọn bị trùng: " + id + ".");
            }
            ObjectNode normalizedOption = objectMapper.createObjectNode();
            normalizedOption.put("id", id);
            normalizedOption.put("text", text);
            normalizedOption.put("isCorrect", id.equals(answer));
            normalizedOptions.add(normalizedOption);
            index++;
        }
        if (!optionIds.contains(answer)) {
            errors.add("Đáp án đúng phải khớp mã của một lựa chọn.");
        }
        out.set("options", normalizedOptions);
    }

    private void normalizePart(ObjectNode out, String field, List<String> errors) {
        if (!out.has(field)) return;
        String part = out.path(field).asText().toUpperCase(Locale.ROOT)
                .replaceAll("[\\s-]+", "_");
        if (part.matches("[1-7]")) part = "PART_" + part;
        if (!part.matches("PART_[1-7]")) {
            errors.add("Trường \"" + field + "\" phải là Part 1 đến Part 7.");
            return;
        }
        out.put(field, part);
    }

    private void normalizeDifficulty(ObjectNode out, String field, List<String> errors) {
        if (!out.has(field)) return;
        String value = out.path(field).asText().toUpperCase(Locale.ROOT);
        if (value.equals("EASY") || value.equals("MEDIUM") || value.equals("HARD")) {
            out.put(field, value);
        } else {
            errors.add("Trường \"" + field + "\" chỉ nhận EASY, MEDIUM hoặc HARD.");
        }
    }

    private void validateUrl(ObjectNode out, String field, List<String> errors) {
        if (!out.has(field)) return;
        String val = out.path(field).asText().trim();
        if (val.isEmpty()) {
            out.remove(field);
            return;
        }
        if (val.startsWith("/") || val.startsWith("./") || val.startsWith("data:")) {
            return;
        }
        try {
            var uri = java.net.URI.create(val);
            if (!Set.of("http", "https").contains(uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT))
                    || uri.getHost() == null) {
                errors.add("Trường \"" + field + "\" phải là URL http hoặc https hợp lệ.");
            }
        } catch (IllegalArgumentException exception) {
            errors.add("Trường \"" + field + "\" phải là URL http hoặc https hợp lệ.");
        }
    }

    private Set<String> fieldsFor(ContentType type) {
        return switch (type) {
            case VOCABULARY -> VOCABULARY_FIELDS;
            case GRAMMAR -> GRAMMAR_FIELDS;
            case LISTENING -> LISTENING_FIELDS;
            case READING -> READING_FIELDS;
            case QUESTION -> QUESTION_FIELDS;
            case MOCK_TEST -> MOCK_TEST_FIELDS;
        };
    }

    private String titleFor(ContentType type, ObjectNode data) {
        return switch (type) {
            case VOCABULARY -> data.path("word").asText("Từ vựng");
            case QUESTION -> data.path("questionText").asText("Câu hỏi");
            default -> data.path("title").asText(type.name());
        };
    }

    private String identityFor(ContentType type, ObjectNode data) {
        return switch (type) {
            case VOCABULARY -> data.path("word").asText();
            case GRAMMAR -> data.path("title").asText() + "|" + data.path("rule").asText();
            case LISTENING -> data.path("title").asText() + "|" + data.path("transcript").asText();
            case READING -> data.path("title").asText() + "|" + data.path("content").asText();
            case QUESTION -> {
                String code = data.path("code").asText();
                if (!code.isBlank()) yield "CODE|" + code;
                List<String> options = new ArrayList<>();
                data.path("options").forEach(option -> options.add(option.path("text").asText()));
                yield data.path("part").asText() + "|" + data.path("questionText").asText() + "|"
                        + String.join("|", options) + "|" + data.path("correctAnswer").asText();
            }
            case MOCK_TEST -> data.path("title").asText();
        };
    }

    private String digest(String identity) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(
                    canonicalize(identity).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", exception);
        }
    }

    private String canonicalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private String normalizeText(String value) {
        return Normalizer.normalize(value.replace("\r\n", "\n").replace('\r', '\n'),
                Normalizer.Form.NFC).trim();
    }

    public record ValidationResult(ObjectNode normalizedData, List<String> errors,
            String dedupeKey, String title) {
        public boolean valid() {
            return errors.isEmpty();
        }
    }
}
