package com.toeic.ai.toeic_api.reading;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionRequestedEvent;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReadingService {

    private static final Logger log = LoggerFactory.getLogger(ReadingService.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private VocabularyExtractionService vocabularyExtractionService;

    @Autowired(required = false)
    private com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService questionBankAggregationService;

    public ReadingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ReadingExerciseCard> listCards(String category, UUID userId) {
        return listCards(category, userId, false);
    }

    public List<ReadingExerciseCard> listAdminCards(String category, UUID userId) {
        return listCards(category, userId, true);
    }

    private List<ReadingExerciseCard> listCards(String category, UUID userId, boolean includeDrafts) {
        String sql;
        List<Object> params = new ArrayList<>();
        if (includeDrafts) {
            // Admin view aggregates learning progress across all students per card
            sql = """
                    SELECT r.id, r.title, r.category, r.sub_category, r.subtitle, r.tag, r.status,
                           r.total_questions,
                           COALESCE((SELECT SUM(p.studied_questions) FROM user_reading_progress p WHERE p.exercise_id = r.id), 0)::int AS studied_questions,
                           COALESCE((SELECT SUM(p.correct_answers) FROM user_reading_progress p WHERE p.exercise_id = r.id), 0)::int AS correct_answers,
                           COALESCE((SELECT SUM(p.wrong_answers) FROM user_reading_progress p WHERE p.exercise_id = r.id), 0)::int AS wrong_answers,
                           false AS bookmarked,
                           r.passage_text, r.passage_text_vi,
                           '[]' AS passages,
                           '{}' AS theory,
                           '[]' AS sample_questions,
                           r.created_at, r.updated_at
                    FROM reading_exercise_cards r
                    """;
            if (category != null && !category.isBlank() && !"all".equalsIgnoreCase(category)) {
                sql += " WHERE r.category = ?";
                params.add(category);
            }
        } else {
            sql = """
                    SELECT r.id, r.title, r.category, r.sub_category, r.subtitle, r.tag, r.status,
                           r.total_questions,
                           COALESCE(p.studied_questions, 0) AS studied_questions,
                           COALESCE(p.correct_answers, 0) AS correct_answers,
                           COALESCE(p.wrong_answers, 0) AS wrong_answers,
                           COALESCE(p.bookmarked, false) AS bookmarked,
                           r.passage_text, r.passage_text_vi,
                           '[]' AS passages,
                           '{}' AS theory,
                           '[]' AS sample_questions,
                           r.created_at, r.updated_at
                    FROM reading_exercise_cards r
                    LEFT JOIN user_reading_progress p ON p.exercise_id = r.id AND p.user_id = ?
                    """;
            params.add(userId);
            if (category != null && !category.isBlank() && !"all".equalsIgnoreCase(category)) {
                sql += " WHERE r.status = 'published' AND r.category = ?";
                params.add(category);
            } else {
                sql += " WHERE r.status = 'published'";
            }
        }
        sql += " ORDER BY r.order_index ASC, r.id ASC";
        return jdbc.query(sql, this::mapCardSummary, params.toArray());
    }

    public ReadingExerciseCard getCard(String cardId, UUID userId) {
        return getCard(cardId, userId, false);
    }

    public ReadingExerciseCard getAdminCard(String cardId, UUID userId) {
        return getCard(cardId, userId, true);
    }

    private ReadingExerciseCard getCard(String cardId, UUID userId, boolean includeDrafts) {
        String sql = """
                SELECT r.id, r.title, r.category, r.sub_category, r.subtitle, r.tag, r.status,
                       r.total_questions,
                       COALESCE(p.studied_questions, 0) AS studied_questions,
                       COALESCE(p.correct_answers, 0) AS correct_answers,
                       COALESCE(p.wrong_answers, 0) AS wrong_answers,
                       COALESCE(p.bookmarked, false) AS bookmarked,
                       r.passage_text, r.passage_text_vi,
                       r.passages::text AS passages,
                       r.theory::text AS theory,
                       r.sample_questions::text AS sample_questions,
                       r.created_at, r.updated_at
                FROM reading_exercise_cards r
                LEFT JOIN user_reading_progress p ON p.exercise_id = r.id AND p.user_id = ?
                WHERE r.id = ? AND (? OR r.status = 'published')
                """;

        List<ReadingExerciseCard> cards = jdbc.query(sql, this::mapCardFull, userId, cardId, includeDrafts);
        if (cards.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bài đọc: " + cardId);
        }
        return cards.get(0);
    }

    @Transactional
    public void saveProgress(UUID userId, String exerciseId, int studied, int correct, int wrong, Boolean bookmarked) {
        if (userId == null) return;

        String upsert = """
                INSERT INTO user_reading_progress (user_id, exercise_id, studied_questions, correct_answers, wrong_answers, bookmarked, updated_at)
                VALUES (?, ?, ?, ?, ?, COALESCE(?, false), now())
                ON CONFLICT (user_id, exercise_id) DO UPDATE SET
                    studied_questions = EXCLUDED.studied_questions,
                    correct_answers = EXCLUDED.correct_answers,
                    wrong_answers = EXCLUDED.wrong_answers,
                    bookmarked = COALESCE(?, user_reading_progress.bookmarked),
                    updated_at = now()
                """;

        jdbc.update(upsert, userId, exerciseId, studied, correct, wrong, bookmarked, bookmarked);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void syncPublishedImportsOnStartup() {
        syncPublishedImports();
    }

    @Transactional
    public void syncPublishedImports() {
        try {
            List<String> payloads = jdbc.queryForList(
                    "SELECT payload_json::text FROM imported_content WHERE content_type = 'READING' ORDER BY published_at ASC, id ASC",
                    String.class);
            for (String rawJson : payloads) {
                if (rawJson == null || rawJson.isBlank()) continue;
                try {
                    JsonNode node = objectMapper.readTree(rawJson);
                    String cardId = node.path("id").asText("").trim();
                    String title = node.path("title").asText("").trim();
                    String category = node.path("category").asText("").trim();
                    boolean existsById = !cardId.isBlank() && Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT EXISTS (SELECT 1 FROM reading_exercise_cards WHERE id = ?)",
                            Boolean.class, clamp(cardId, 64)));
                    if (existsById || (!title.isBlank() && !category.isBlank()
                            && findExistingCardIdByTitleAndCategory(title, category) != null)) {
                        continue;
                    }
                    syncFromImportItem(node);
                } catch (Exception ex) {
                    log.warn("Skipped syncing reading import payload: {}", ex.getMessage());
                }
            }
        } catch (Exception ex) {
            log.debug("Skipped syncPublishedImports on startup: {}", ex.getMessage());
        }
    }

    @Transactional
    public ReadingExerciseCard createCard(Map<String, Object> body, UUID userId) {
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu bài đọc không hợp lệ.");
        }
        JsonNode node = objectMapper.valueToTree(body);
        String id = upsertFromNode(node, null);
        if (id == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu tiêu đề bài đọc.");
        }
        return getAdminCard(id, userId);
    }

    @Transactional
    public ReadingExerciseCard updateCard(String cardId, Map<String, Object> body, UUID userId) {
        if (body == null || cardId == null || cardId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu cập nhật bài đọc không hợp lệ.");
        }
        JsonNode node = objectMapper.valueToTree(body);
        String id = upsertFromNode(node, cardId);
        if (id == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu tiêu đề bài đọc.");
        }
        return getAdminCard(id, userId);
    }

    @Transactional
    public void deleteCard(String cardId) {
        String clampedId = clamp(cardId, 64);
        if (vocabularyExtractionService != null) {
            vocabularyExtractionService.markSourceOrphaned(VocabularyExtractionService.SOURCE_READING_CARD, clampedId);
        }
        if (questionBankAggregationService != null) {
            questionBankAggregationService.markSourceOrphaned(
                    com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_READING_CARD,
                    clampedId);
        }
        int deleted = jdbc.update("DELETE FROM reading_exercise_cards WHERE id = ?", clampedId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy bài đọc để xóa: " + cardId);
        }
    }

    public Map<String, Object> normalizeCardForPreview(JsonNode data) {
        NormalizedReadingCard card = normalizeCardData(data, null);
        if (card == null) {
            throw new IllegalArgumentException("Không thể chuẩn hóa dữ liệu bài đọc từ file.");
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("id", card.id());
        out.put("title", card.title());
        out.put("category", card.category());
        out.put("subCategory", card.subCategory());
        out.put("subtitle", card.subtitle());
        out.put("tag", card.tag());
        out.put("status", card.status());
        out.put("totalQuestions", card.totalQuestions());
        out.put("passageText", card.passageText());
        out.put("passageTextVi", card.passageTextVi());
        out.put("passages", objectMapper.convertValue(card.passages(), new TypeReference<List<Map<String, Object>>>() {}));
        out.put("theory", objectMapper.convertValue(card.theory(), new TypeReference<Map<String, Object>>() {}));
        if (card.theory().has("vocabList")) {
            out.put("vocabList", objectMapper.convertValue(card.theory().path("vocabList"), new TypeReference<List<Map<String, Object>>>() {}));
        }
        out.put("sampleQuestions", objectMapper.convertValue(card.sampleQuestions(), new TypeReference<List<Map<String, Object>>>() {}));
        return out;
    }

    private ReadingExerciseCard mapCardSummary(ResultSet rs, int rowNum) throws SQLException {
        return new ReadingExerciseCard(
                rs.getString("id"),
                rs.getString("title"),
                rs.getString("category"),
                rs.getString("sub_category"),
                rs.getString("subtitle"),
                rs.getString("tag"),
                rs.getString("status"),
                rs.getInt("total_questions"),
                rs.getInt("studied_questions"),
                rs.getInt("correct_answers"),
                rs.getInt("wrong_answers"),
                rs.getBoolean("bookmarked"),
                rs.getString("passage_text"),
                rs.getString("passage_text_vi"),
                Collections.emptyList(),
                Collections.emptyMap(),
                Collections.emptyList(),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }

    private ReadingExerciseCard mapCardFull(ResultSet rs, int rowNum) throws SQLException {
        return new ReadingExerciseCard(
                rs.getString("id"),
                rs.getString("title"),
                rs.getString("category"),
                rs.getString("sub_category"),
                rs.getString("subtitle"),
                rs.getString("tag"),
                rs.getString("status"),
                rs.getInt("total_questions"),
                rs.getInt("studied_questions"),
                rs.getInt("correct_answers"),
                rs.getInt("wrong_answers"),
                rs.getBoolean("bookmarked"),
                rs.getString("passage_text"),
                rs.getString("passage_text_vi"),
                parseList(rs.getString("passages")),
                parseMap(rs.getString("theory")),
                parseList(rs.getString("sample_questions")),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()
        );
    }

    private List<Map<String, Object>> parseList(String json) {
        if (json == null || json.isBlank()) return Collections.emptyList();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    @Transactional
    public void syncFromImportItem(JsonNode data) {
        upsertFromNode(data, null, true);
    }

    public String findExistingCardIdByTitleAndCategory(String title, String category) {
        if (title == null || title.isBlank() || category == null || category.isBlank()) {
            return null;
        }
        String cleanTitle = title.trim().replaceAll("\\s+", " ");
        List<String> exact = jdbc.queryForList(
                "SELECT id FROM reading_exercise_cards WHERE category = ? AND lower(trim(regexp_replace(title, '\\s+', ' ', 'g'))) = lower(?) LIMIT 1",
                String.class, category.trim().toLowerCase(Locale.ROOT), cleanTitle);
        if (!exact.isEmpty()) {
            return exact.getFirst();
        }
        String baseOnly = cleanTitle.replaceAll("(?i)\\s*\\(c[âa]u\\s*\\d+\\s*-\\s*\\d+\\)\\s*$", "").trim();
        if (!baseOnly.isBlank()) {
            List<String> byPrefix = jdbc.queryForList(
                    "SELECT id FROM reading_exercise_cards WHERE category = ? AND lower(trim(regexp_replace(title, '\\s+', ' ', 'g'))) LIKE lower(?) LIMIT 1",
                    String.class, category.trim().toLowerCase(Locale.ROOT), baseOnly + "%");
            if (!byPrefix.isEmpty()) {
                return byPrefix.getFirst();
            }
        }
        return null;
    }

    @Transactional
    public String syncCardFromMockTest(Map<String, Object> body) {
        if (body == null) return null;
        JsonNode node = objectMapper.valueToTree(body);
        String title = firstText(node, "title");
        String category = firstText(node, "category").toLowerCase(Locale.ROOT);
        String existingId = findExistingCardIdByTitleAndCategory(title, category);
        String cardId = upsertFromNode(node, existingId, false);
        if (cardId != null) publishQuestionBankAggregation(cardId, title);
        return cardId;
    }

    private String upsertFromNode(JsonNode data, String forcedId) {
        return upsertFromNode(data, forcedId, true);
    }

    private String upsertFromNode(JsonNode data, String forcedId, boolean publishVocabExtraction) {
        NormalizedReadingCard card = normalizeCardData(data, forcedId);
        if (card == null) return null;

        // Guard: when updating an existing card with a summary-only payload (empty questions/passages/passageText),
        // preserve existing DB sample_questions, passages, passage_text and theory instead of wiping them.
        boolean summaryPayload = forcedId != null
                && card.sampleQuestions().isEmpty()
                && card.passages().isEmpty()
                && (card.passageText() == null || card.passageText().isBlank());

        if (!summaryPayload && !card.sampleQuestions().isEmpty()) {
            preserveExistingReadingQuestionIds(card.id(), card.category(), card.sampleQuestions());
        }

        String upsert = summaryPayload ? """
                INSERT INTO reading_exercise_cards (
                    id, title, category, sub_category, subtitle, tag, status,
                    total_questions, passage_text, passage_text_vi,
                    passages, theory, sample_questions, order_index, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, 0, now())
                ON CONFLICT (id) DO UPDATE SET
                    title = EXCLUDED.title,
                    category = EXCLUDED.category,
                    sub_category = EXCLUDED.sub_category,
                    subtitle = EXCLUDED.subtitle,
                    tag = EXCLUDED.tag,
                    status = EXCLUDED.status,
                    total_questions = CASE WHEN jsonb_array_length(reading_exercise_cards.sample_questions) > 0 THEN reading_exercise_cards.total_questions ELSE EXCLUDED.total_questions END,
                    updated_at = now()
                """ : """
                INSERT INTO reading_exercise_cards (
                    id, title, category, sub_category, subtitle, tag, status,
                    total_questions, passage_text, passage_text_vi,
                    passages, theory, sample_questions, order_index, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, 0, now())
                ON CONFLICT (id) DO UPDATE SET
                    title = EXCLUDED.title,
                    category = EXCLUDED.category,
                    sub_category = EXCLUDED.sub_category,
                    subtitle = EXCLUDED.subtitle,
                    tag = EXCLUDED.tag,
                    status = EXCLUDED.status,
                    total_questions = EXCLUDED.total_questions,
                    passage_text = EXCLUDED.passage_text,
                    passage_text_vi = EXCLUDED.passage_text_vi,
                    passages = EXCLUDED.passages,
                    theory = EXCLUDED.theory,
                    sample_questions = EXCLUDED.sample_questions,
                    updated_at = now()
                """;

        jdbc.update(upsert,
                card.id(), card.title(), card.category(), card.subCategory(),
                card.subtitle(), card.tag(), card.status(), card.totalQuestions(),
                card.passageText(), card.passageTextVi(),
                toJson(card.passages()), toJson(card.theory()), toJson(card.sampleQuestions()));

        if (data.hasNonNull("originTestId") && data.path("originTestId").isInt()) {
            jdbc.update("UPDATE reading_exercise_cards SET origin_test_id = ? WHERE id = ?",
                    data.path("originTestId").asInt(), card.id());
        }

        if (publishVocabExtraction && eventPublisher != null && vocabularyExtractionService != null) {
            vocabularyExtractionService.updateSourceTitleIfUnlocked(
                    VocabularyExtractionService.SOURCE_READING_CARD,
                    card.id(),
                    card.title()
            );
            List<VocabularyExtractionService.ExtractedWord> extracted = vocabularyExtractionService.extractFromReadingJson(
                    toJson(card.theory()), toJson(card.sampleQuestions()));
            if (!extracted.isEmpty()) {
                eventPublisher.publishEvent(new VocabularyExtractionRequestedEvent(
                        VocabularyExtractionService.SOURCE_READING_CARD,
                        card.id(),
                        card.title(),
                        extracted
                ));
            }
        }
        if (publishVocabExtraction) publishQuestionBankAggregation(card.id(), card.title());

        return card.id();
    }

    private void publishQuestionBankAggregation(String cardId, String title) {
        if (eventPublisher == null || questionBankAggregationService == null) return;
        List<com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SourceQuestion> questions =
                questionBankAggregationService.extractReadingQuestionsFromCard(cardId);
        if (questions.isEmpty()) return;
        if (questionBankAggregationService.areSourceQuestionsUnchanged(
                com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_READING_CARD,
                cardId, questions)) return;
        eventPublisher.publishEvent(new com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationRequestedEvent(
                com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_READING_CARD,
                cardId, title, questions));
    }

    private void preserveExistingReadingQuestionIds(
            String cardId,
            String category,
            ArrayNode incomingQuestions) {
        List<String> existingJsonList = jdbc.query(
                "SELECT sample_questions::text FROM reading_exercise_cards WHERE id = ?",
                (rs, rowNum) -> rs.getString(1), cardId);
        Map<String, String> byId = new LinkedHashMap<>();
        Map<String, String> byNumAndHash = new LinkedHashMap<>();
        Map<String, String> byHash = new LinkedHashMap<>();
        String bankPart = "part6".equalsIgnoreCase(category) ? "PART_6"
                : "part7".equalsIgnoreCase(category) ? "PART_7" : "PART_5";

        if (!existingJsonList.isEmpty() && existingJsonList.getFirst() != null) {
            try {
                JsonNode existingArr = objectMapper.readTree(existingJsonList.getFirst());
                if (existingArr.isArray()) {
                    for (JsonNode oldQ : existingArr) {
                        String oldId = oldQ.path("id").asText("").trim();
                        if (oldId.isBlank()) continue;
                        byId.put(oldId, oldId);
                        String qNum = oldQ.path("questionNum").asText("").trim();
                        String hash = computeReadingQuestionHash(bankPart, oldQ);
                        if (!qNum.isBlank()) {
                            byNumAndHash.putIfAbsent(qNum + "|" + hash, oldId);
                        }
                        byHash.putIfAbsent(hash, oldId);
                    }
                }
            } catch (Exception ignored) {
                // Fallback to generating new UUIDs if existing JSON cannot be parsed
            }
        }

        java.util.Set<String> claimedIds = new java.util.HashSet<>();
        for (JsonNode qNode : incomingQuestions) {
            if (!(qNode instanceof ObjectNode out)) continue;
            String id = out.path("id").asText("").trim();
            if (!id.isBlank() && claimedIds.add(id)) {
                continue;
            }
            String qNum = out.path("questionNum").asText("").trim();
            String hash = computeReadingQuestionHash(bankPart, out);
            String matched = null;
            if (!id.isBlank() && byId.containsKey(id) && !claimedIds.contains(id)) {
                matched = id;
            } else if (!qNum.isBlank()) {
                String cand = byNumAndHash.get(qNum + "|" + hash);
                if (cand != null && !claimedIds.contains(cand)) matched = cand;
            }
            if (matched == null) {
                String cand = byHash.get(hash);
                if (cand != null && !claimedIds.contains(cand)) matched = cand;
            }
            String finalId = matched != null ? matched : UUID.randomUUID().toString();
            claimedIds.add(finalId);
            out.put("id", finalId);
        }
    }

    private String computeReadingQuestionHash(String bankPart, JsonNode q) {
        Map<String, String> opts = new LinkedHashMap<>();
        JsonNode optsArr = q.path("options");
        List<String> letters = List.of("A", "B", "C", "D");
        if (optsArr.isArray()) {
            for (int i = 0; i < Math.min(4, optsArr.size()); i++) {
                opts.put(letters.get(i), optsArr.get(i).asText(""));
            }
        }
        int correctIdx = q.path("correctIndex").asInt(0);
        String ans = correctIdx >= 0 && correctIdx < 4 ? letters.get(correctIdx) : "A";
        return com.toeic.ai.toeic_api.questionbank.QuestionBankHashUtil.computeContentHash(
                bankPart,
                q.path("passageText").asText(null),
                null,
                q.path("question").asText(""),
                opts,
                ans,
                null,
                null);
    }

    private NormalizedReadingCard normalizeCardData(JsonNode data, String forcedId) {
        if (data == null || data.isNull()) return null;
        String title = data.path("title").asText("").trim();
        if (title.isBlank()) return null;

        String rawPart = data.path("part").asText("").trim();
        String rawCategory = data.path("category").asText("").trim().toLowerCase(Locale.ROOT);
        String category = "part5";
        if (rawPart.equalsIgnoreCase("PART_6") || rawPart.equalsIgnoreCase("part6") || rawCategory.equals("part6")) {
            category = "part6";
        } else if (rawPart.equalsIgnoreCase("PART_7") || rawPart.equalsIgnoreCase("part7") || rawCategory.equals("part7")) {
            category = "part7";
        } else if (rawCategory.equals("grammar")) {
            category = "grammar";
        } else if (rawPart.equalsIgnoreCase("PART_5") || rawPart.equalsIgnoreCase("part5") || rawCategory.equals("part5")) {
            category = "part5";
        }

        String defaultSubCategory = category.equals("part5") ? "word_types"
                : category.equals("part6") ? "text_types" : "levels";
        String subCategory = firstText(data, "subCategory");
        if (subCategory.isBlank()) subCategory = defaultSubCategory;

        String defaultTag = category.equals("part5") ? "Part 5 - Câu đơn"
                : category.equals("part6") ? "Part 6 - Điền đoạn"
                : category.equals("grammar") ? "Ngữ pháp Reading" : "Part 7 - Đọc hiểu";
        String tag = firstText(data, "tag", "topic");
        if (tag.isBlank()) tag = defaultTag;
        String status = firstText(data, "status");
        if (status.isBlank()) status = "published";
        if (!"draft".equals(status) && !"published".equals(status)) {
            throw new IllegalArgumentException("Trạng thái Reading phải là draft hoặc published.");
        }

        ArrayNode passagesNode = data.path("passages").isArray()
                ? (ArrayNode) data.path("passages").deepCopy()
                : objectMapper.createArrayNode();

        String passageText = firstText(data, "content", "passageText", "passage", "text", "body");
        if (passageText.isBlank() && !passagesNode.isEmpty()) {
            StringBuilder joined = new StringBuilder();
            for (JsonNode p : passagesNode) {
                String pText = firstText(p, "text", "content", "passage", "passageText");
                if (!pText.isBlank()) {
                    if (joined.length() > 0) joined.append("\n\n");
                    joined.append(pText);
                }
            }
            passageText = joined.toString();
        }
        String passageTextVi = firstText(data, "passageTextVi");

        JsonNode rawQuestions = data.has("sampleQuestions") ? data.path("sampleQuestions") : data.path("questions");
        ArrayNode normalizedQuestions = objectMapper.createArrayNode();
        if (rawQuestions.isArray()) {
            for (int i = 0; i < rawQuestions.size(); i++) {
                normalizedQuestions.add(normalizeSampleQuestion(
                        rawQuestions.get(i), i, passageText, passageTextVi));
            }
        }

        ObjectNode theoryNode = data.path("theory").isObject()
                ? (ObjectNode) data.path("theory").deepCopy()
                : objectMapper.createObjectNode();
        JsonNode cardVocabRaw = data.path("vocabList").isArray() ? data.path("vocabList")
                : data.path("vocabulary").isArray() ? data.path("vocabulary")
                : theoryNode.path("vocabList");
        if (cardVocabRaw.isArray() && !cardVocabRaw.isEmpty()) {
            ArrayNode normalizedCardVocab = normalizeVocabArray(cardVocabRaw);
            if (!normalizedCardVocab.isEmpty()) {
                theoryNode.set("vocabList", normalizedCardVocab);
            }
        }

        int defaultQCount = !normalizedQuestions.isEmpty() ? normalizedQuestions.size()
                : (category.equals("part5") ? 30 : category.equals("part6") ? 16 : 54);
        int totalQuestions = data.path("totalQuestions").asInt(defaultQCount);
        if (totalQuestions <= 0) totalQuestions = defaultQCount;

        String rawId = (forcedId != null && !forcedId.isBlank()) ? forcedId.trim()
                : data.path("id").asText("").trim();
        if (rawId.isBlank()) {
            rawId = "reading-" + category + "-" + Math.abs((long) title.hashCode());
        }
        String subtitle = firstText(data, "subtitle");
        if (subtitle.isBlank()) subtitle = "Luyện tập chuyên đề " + title;

        return new NormalizedReadingCard(
                clamp(rawId, 64),
                clamp(title, 255),
                clamp(category, 32),
                clamp(subCategory, 64),
                clamp(subtitle, 255),
                clamp(tag, 64),
                status,
                totalQuestions,
                passageText,
                passageTextVi,
                passagesNode,
                theoryNode,
                normalizedQuestions
        );
    }

    private ObjectNode normalizeSampleQuestion(
            JsonNode q, int idx, String fallbackPassage, String fallbackPassageVi) {
        ObjectNode out = objectMapper.createObjectNode();
        String existingId = firstText(q, "id");
        if (!existingId.isBlank()) {
            out.put("id", existingId);
        }
        String qNum = firstText(q, "questionNum", "questionNumber");
        out.put("questionNum", qNum.isBlank() ? String.valueOf(101 + idx) : qNum);
        out.put("question", firstText(q, "question", "questionText", "questionEn"));
        String bilingual = firstText(q, "bilingual", "questionVi");
        if (bilingual.isBlank() && q.path("translation").isObject()) {
            bilingual = firstText(q.path("translation"), "questionVi", "vi");
        }
        if (!bilingual.isBlank()) out.put("bilingual", bilingual);

        List<String> optsList = new ArrayList<>(List.of("", "", "", ""));
        int correctFromOptionObj = -1;
        JsonNode optsNode = q.path("options");
        if (optsNode.isArray()) {
            for (int i = 0; i < Math.min(4, optsNode.size()); i++) {
                JsonNode item = optsNode.get(i);
                if (item.isObject()) {
                    String optId = item.path("id").asText("").trim().toUpperCase(Locale.ROOT);
                    int targetIdx = optId.length() == 1 && optId.charAt(0) >= 'A' && optId.charAt(0) <= 'D'
                            ? optId.charAt(0) - 'A' : i;
                    optsList.set(targetIdx, item.path("text").asText(""));
                    if (item.path("isCorrect").asBoolean(false)) correctFromOptionObj = targetIdx;
                } else {
                    optsList.set(i, item.asText(""));
                }
            }
        } else if (optsNode.isObject()) {
            optsList.set(0, firstText(optsNode, "A", "a"));
            optsList.set(1, firstText(optsNode, "B", "b"));
            optsList.set(2, firstText(optsNode, "C", "c"));
            optsList.set(3, firstText(optsNode, "D", "d"));
        }
        ArrayNode optsArray = objectMapper.createArrayNode();
        optsList.forEach(optsArray::add);
        out.set("options", optsArray);

        int correctIdx = -1;
        if (q.has("correctIndex") && q.path("correctIndex").isInt()) {
            int candidate = q.path("correctIndex").asInt(0);
            if (candidate >= 0 && candidate <= 3) correctIdx = candidate;
        }
        if (correctIdx < 0 && q.has("correctAnswer")) {
            String letter = q.path("correctAnswer").asText("").trim().toUpperCase(Locale.ROOT);
            if (!letter.isEmpty() && letter.charAt(0) >= 'A' && letter.charAt(0) <= 'D') {
                correctIdx = letter.charAt(0) - 'A';
            }
        }
        if (correctIdx < 0) correctIdx = Math.max(0, correctFromOptionObj);
        out.put("correctIndex", correctIdx);

        out.put("explanation", firstText(q, "explanation", "solutionMethod"));
        if (q.path("optionMeanings").isArray()) out.set("optionMeanings", q.path("optionMeanings").deepCopy());
        if (q.path("steps").isArray()) out.set("steps", q.path("steps").deepCopy());

        String qPassage = firstText(q, "passageText", "passage");
        if (!qPassage.isBlank()) out.put("passageText", qPassage);
        else if (!fallbackPassage.isBlank()) out.put("passageText", fallbackPassage);

        String qPassageVi = firstText(q, "passageTextVi");
        if (!qPassageVi.isBlank()) out.put("passageTextVi", qPassageVi);
        else if (!fallbackPassageVi.isBlank()) out.put("passageTextVi", fallbackPassageVi);

        JsonNode qVocab = q.path("vocabList").isArray() ? q.path("vocabList") : q.path("vocabulary");
        if (qVocab.isArray()) {
            ArrayNode normalizedQVocab = normalizeVocabArray(qVocab);
            if (!normalizedQVocab.isEmpty()) out.set("vocabList", normalizedQVocab);
        }
        return out;
    }

    private ArrayNode normalizeVocabArray(JsonNode arrNode) {
        ArrayNode out = objectMapper.createArrayNode();
        if (arrNode == null || !arrNode.isArray()) return out;
        for (JsonNode entry : arrNode) {
            if (!entry.isObject()) continue;
            String word = firstText(entry, "word");
            if (word.isBlank()) continue;
            ObjectNode item = objectMapper.createObjectNode();
            item.put("word", word);
            String pos = firstText(entry, "pos", "partOfSpeech");
            item.put("pos", pos.isBlank() ? "n" : pos);
            String level = firstText(entry, "level");
            item.put("level", level.isBlank() ? "B1" : level);
            item.put("ipa", firstText(entry, "ipa", "phonetic"));
            String meaning = firstText(entry, "meaning", "meaningVi");
            item.put("meaning", meaning.isBlank() ? "Từ vựng trọng tâm" : meaning);
            if (entry.path("example").isObject()) {
                item.set("example", entry.path("example").deepCopy());
            }
            if (entry.path("collocations").isArray()) {
                item.set("collocations", entry.path("collocations").deepCopy());
            }
            if (entry.path("synonyms").isArray()) {
                item.set("synonyms", entry.path("synonyms").deepCopy());
            }
            if (entry.path("antonyms").isArray()) {
                item.set("antonyms", entry.path("antonyms").deepCopy());
            }
            if (entry.path("wordFamily").isArray()) {
                item.set("wordFamily", entry.path("wordFamily").deepCopy());
            }
            out.add(item);
        }
        return out;
    }

    private String firstText(JsonNode node, String... fields) {
        if (node == null || node.isNull()) return "";
        for (String field : fields) {
            JsonNode val = node.get(field);
            if (val != null && val.isValueNode()) {
                String txt = val.asText("").trim();
                if (!txt.isBlank()) return txt;
            }
        }
        return "";
    }

    private String clamp(String value, int maxLen) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    private record NormalizedReadingCard(
            String id,
            String title,
            String category,
            String subCategory,
            String subtitle,
            String tag,
            String status,
            int totalQuestions,
            String passageText,
            String passageTextVi,
            ArrayNode passages,
            ObjectNode theory,
            ArrayNode sampleQuestions) {
    }

    private String toJson(Object obj) {
        if (obj == null) return "{}";
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }
}
