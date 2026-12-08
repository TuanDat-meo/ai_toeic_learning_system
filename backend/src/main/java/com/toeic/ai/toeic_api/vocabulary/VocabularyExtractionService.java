package com.toeic.ai.toeic_api.vocabulary;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Year;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class VocabularyExtractionService {

    private static final Logger log = LoggerFactory.getLogger(VocabularyExtractionService.class);

    public static final String SOURCE_READING_CARD = "READING_CARD";
    public static final String SOURCE_LISTENING_CARD = "LISTENING_CARD";
    public static final String SOURCE_LISTENING_UNIT = "LISTENING_UNIT";
    public static final String SOURCE_MOCK_TEST = "MOCK_TEST";
    public static final String SOURCE_GRAMMAR_TOPIC = "GRAMMAR_TOPIC";

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    public VocabularyExtractionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record ExtractedWord(
            String word,
            String ipa,
            String pos,
            String meaning,
            String example,
            String exampleMeaning,
            String contextSentence
    ) {}

    public record ExtractionResult(
            String setId,
            boolean createdSet,
            int createdWords,
            int reusedWords,
            int skippedSoftDeletedLinks
    ) {}

    public record BackfillReport(
            boolean dryRun,
            int totalSourcesScanned,
            int setsToCreateOrUpdate,
            int newWordsCount,
            int reusedWordsCount,
            List<String> details,
            List<String> errors
    ) {}

    @Transactional
    public ExtractionResult extract(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<ExtractedWord> rawWords) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()) {
            return new ExtractionResult(null, false, 0, 0, 0);
        }
        List<ExtractedWord> validWords = sanitizeWords(rawWords);
        if (validWords.isEmpty()) {
            return new ExtractionResult(null, false, 0, 0, 0);
        }

        String origin = resolveOrigin(sourceType);
        String formattedTitle = formatSetTitle(origin, sourceTitle, sourceId);
        SetResolution setRes = findOrCreateSourceSet(sourceType, sourceId, origin, formattedTitle);
        String setId = setRes.setId();

        int createdWords = 0;
        int reusedWords = 0;
        int skippedDeleted = 0;

        for (ExtractedWord item : validWords) {
            String lemma = normalizeLemma(item.word());
            String pos = normalizePos(item.pos());
            String posKey = VocabularyPartOfSpeech.normalizeCanonicalPosKey(pos);

            ExistingWordCandidate existing = findReusableWord(lemma, posKey);
            String wordId;
            if (existing != null) {
                wordId = existing.id();
                reusedWords++;
                if (!existing.editedByAdmin() && "DRAFT".equalsIgnoreCase(existing.approvalStatus())) {
                    fillEmptyFieldsOnDraftWord(wordId, item, pos);
                }
            } else {
                wordId = insertDraftWord(setId, item, lemma, pos, posKey);
                createdWords++;
            }

            LinkOutcome outcome = linkWordToSetIfNotRemoved(setId, wordId, item.contextSentence());
            if (outcome == LinkOutcome.SKIPPED_SOFT_DELETED) {
                skippedDeleted++;
            }
        }

        syncSetWordCount(setId);
        return new ExtractionResult(setId, setRes.created(), createdWords, reusedWords, skippedDeleted);
    }

    @Transactional
    public ExtractionResult extractExistingWords(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<String> existingWordIds) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()
                || existingWordIds == null || existingWordIds.isEmpty()) {
            return new ExtractionResult(null, false, 0, 0, 0);
        }
        List<String> validIds = existingWordIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(value -> value.trim())
                .distinct()
                .toList();
        if (validIds.isEmpty()) {
            return new ExtractionResult(null, false, 0, 0, 0);
        }

        String origin = resolveOrigin(sourceType);
        String formattedTitle = formatSetTitle(origin, sourceTitle, sourceId);
        SetResolution setRes = findOrCreateSourceSet(sourceType, sourceId, origin, formattedTitle);
        String setId = setRes.setId();

        int reusedWords = 0;
        int skippedDeleted = 0;
        for (String wordId : validIds) {
            Integer exists = jdbc.queryForObject(
                    "SELECT count(*) FROM vocabulary_items WHERE id = ? AND deleted_at IS NULL",
                    Integer.class, wordId);
            if (exists == null || exists == 0) continue;

            LinkOutcome outcome = linkWordToSetIfNotRemoved(setId, wordId, null);
            if (outcome == LinkOutcome.SKIPPED_SOFT_DELETED) {
                skippedDeleted++;
            } else {
                reusedWords++;
            }
        }

        syncSetWordCount(setId);
        return new ExtractionResult(setId, setRes.created(), 0, reusedWords, skippedDeleted);
    }

    @Transactional
    public void updateSourceTitleIfUnlocked(String sourceType, String sourceId, String newTitle) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()
                || newTitle == null || newTitle.isBlank()) {
            return;
        }
        String origin = resolveOrigin(sourceType);
        String formattedTitle = formatSetTitle(origin, newTitle, sourceId);
        jdbc.update("""
                UPDATE vocabulary_test_sets
                SET title = ?,
                    updated_at = now()
                WHERE source_type = ?
                  AND source_id = ?
                  AND deleted_at IS NULL
                  AND name_locked = FALSE
                  AND title IS DISTINCT FROM ?
                """, formattedTitle, sourceType, sourceId, formattedTitle);
    }

    @Transactional
    public ExtractionResult reExtractSourceSet(String setId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, source_type, source_id, source_status, auto_generated
                FROM vocabulary_test_sets
                WHERE id = ? AND deleted_at IS NULL
                """, setId);
        if (rows.isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "Không tìm thấy bộ từ vựng: " + setId);
        }
        Map<String, Object> setRow = rows.getFirst();
        if (!Boolean.TRUE.equals(setRow.get("auto_generated"))) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Chỉ hỗ trợ trích lại cho bộ từ tự động.");
        }
        String sourceType = asString(setRow.get("source_type"));
        String sourceId = asString(setRow.get("source_id"));
        String sourceStatus = asString(setRow.get("source_status"));
        if (sourceType == null || sourceId == null || !"ACTIVE".equalsIgnoreCase(sourceStatus)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Bộ từ đang ở trạng thái mồ côi hoặc thiếu nguồn.");
        }
        return switch (sourceType) {
            case SOURCE_READING_CARD -> {
                List<Map<String, Object>> cards = jdbc.queryForList("""
                        SELECT title, theory::text AS theory_json, sample_questions::text AS questions_json
                        FROM reading_exercise_cards WHERE id = ?
                        """, sourceId);
                if (cards.isEmpty()) {
                    markSourceOrphaned(sourceType, sourceId);
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_REQUEST, "Nguồn bài đọc không còn tồn tại.");
                }
                Map<String, Object> c = cards.getFirst();
                yield extract(sourceType, sourceId, asString(c.get("title")),
                        extractFromReadingJson(asString(c.get("theory_json")), asString(c.get("questions_json"))));
            }
            case SOURCE_LISTENING_UNIT -> {
                List<Map<String, Object>> units = jdbc.queryForList("""
                        SELECT title, vocab_bag::text AS vocab_bag_json, questions::text AS questions_json
                        FROM listening_part_units WHERE id = ?
                        """, sourceId);
                if (units.isEmpty()) {
                    markSourceOrphaned(sourceType, sourceId);
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_REQUEST, "Nguồn chủ điểm nghe không còn tồn tại.");
                }
                Map<String, Object> u = units.getFirst();
                yield extract(sourceType, sourceId, asString(u.get("title")),
                        extractFromListeningUnitJson(asString(u.get("vocab_bag_json")), asString(u.get("questions_json"))));
            }
            case SOURCE_LISTENING_CARD -> {
                List<Map<String, Object>> cards = jdbc.queryForList("""
                        SELECT c.title,
                               COALESCE((SELECT jsonb_agg(q.vocab_list) FROM listening_dictation_questions q WHERE q.card_id = c.id), '[]'::jsonb)::text AS q_vocab_json
                        FROM listening_dictation_cards c WHERE c.id = ?
                        """, sourceId);
                if (cards.isEmpty()) {
                    markSourceOrphaned(sourceType, sourceId);
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_REQUEST, "Nguồn bài nghe chép chính tả không còn tồn tại.");
                }
                Map<String, Object> c = cards.getFirst();
                yield extract(sourceType, sourceId, asString(c.get("title")),
                        extractFromNestedJsonArrays(asString(c.get("q_vocab_json"))));
            }
            case SOURCE_MOCK_TEST -> {
                Integer mId = Integer.parseInt(sourceId);
                List<Map<String, Object>> mocks = jdbc.queryForList("""
                        SELECT m.title, m.key_vocab::text AS key_vocab_json,
                               COALESCE((SELECT jsonb_agg(b.vocab_list)
                                         FROM mock_test_question_links l
                                         JOIN toeic_question_bank b ON b.id = l.question_id
                                         WHERE l.test_id = m.id AND b.deleted_at IS NULL), '[]'::jsonb)::text AS q_vocab_json
                        FROM mock_test_items m WHERE m.id = ?
                        """, mId);
                if (mocks.isEmpty()) {
                    markSourceOrphaned(sourceType, sourceId);
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_REQUEST, "Nguồn đề thi thử không còn tồn tại.");
                }
                Map<String, Object> m = mocks.getFirst();
                List<ExtractedWord> words = new ArrayList<>();
                words.addAll(extractFromJsonArray(asString(m.get("key_vocab_json"))));
                words.addAll(extractFromNestedJsonArrays(asString(m.get("q_vocab_json"))));
                yield extract(sourceType, sourceId, asString(m.get("title")), words);
            }
            case SOURCE_GRAMMAR_TOPIC -> {
                List<Map<String, Object>> topics = jdbc.queryForList(
                        "SELECT title FROM grammar_topics WHERE id = ? AND deleted_at IS NULL", sourceId);
                if (topics.isEmpty()) {
                    markSourceOrphaned(sourceType, sourceId);
                    throw new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_REQUEST, "Nguồn chủ điểm ngữ pháp không còn tồn tại.");
                }
                List<String> wordIds = jdbc.queryForList(
                        "SELECT vocabulary_item_id FROM grammar_topic_vocabulary_words WHERE topic_id = ? ORDER BY order_index",
                        String.class, sourceId);
                yield extractExistingWords(sourceType, sourceId, asString(topics.getFirst().get("title")), wordIds);
            }
            default -> throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Loại nguồn không hỗ trợ trích lại: " + sourceType);
        };
    }

    @Transactional
    public void markSourceOrphaned(String sourceType, String sourceId) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()) {
            return;
        }
        jdbc.update("""
                UPDATE vocabulary_test_sets
                SET source_status = 'ORPHANED',
                    updated_at = now()
                WHERE source_type = ?
                  AND source_id = ?
                  AND deleted_at IS NULL
                  AND source_status <> 'ORPHANED'
                """, sourceType, sourceId);
    }

    public BackfillReport backfillExistingSources() {
        return backfillExistingSources(true, 1000, 0);
    }

    public BackfillReport backfillExistingSources(boolean dryRun) {
        return backfillExistingSources(dryRun, 1000, 0);
    }

    public BackfillReport backfillExistingSources(boolean dryRun, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        int safeOffset = Math.max(0, offset);
        List<BackfillTask> tasks = new ArrayList<>();

        // 1. Reading cards
        List<Map<String, Object>> readingRows = jdbc.queryForList("""
                SELECT id, title, theory::text AS theory_json, sample_questions::text AS questions_json
                FROM reading_exercise_cards
                ORDER BY id
                """);
        for (Map<String, Object> row : readingRows) {
            String id = String.valueOf(row.get("id"));
            String title = String.valueOf(row.getOrDefault("title", id));
            List<ExtractedWord> words = extractFromReadingJson(
                    asString(row.get("theory_json")), asString(row.get("questions_json")));
            if (!words.isEmpty()) {
                tasks.add(new BackfillTask(SOURCE_READING_CARD, id, title, "[Reading] " + title, words, null));
            }
        }

        // 2. Listening units
        List<Map<String, Object>> unitRows = jdbc.queryForList("""
                SELECT id, title, vocab_bag::text AS vocab_bag_json, questions::text AS questions_json
                FROM listening_part_units
                ORDER BY id
                """);
        for (Map<String, Object> row : unitRows) {
            String id = String.valueOf(row.get("id"));
            String title = String.valueOf(row.getOrDefault("title", id));
            List<ExtractedWord> words = extractFromListeningUnitJson(
                    asString(row.get("vocab_bag_json")), asString(row.get("questions_json")));
            if (!words.isEmpty()) {
                tasks.add(new BackfillTask(SOURCE_LISTENING_UNIT, id, title, "[Listening Unit] " + title, words, null));
            }
        }

        // 3. Listening dictation cards
        List<Map<String, Object>> cardRows = jdbc.queryForList("""
                SELECT c.id, c.title,
                       COALESCE((
                           SELECT jsonb_agg(q.vocab_list)
                           FROM listening_dictation_questions q
                           WHERE q.card_id = c.id
                       ), '[]'::jsonb)::text AS q_vocab_json
                FROM listening_dictation_cards c
                ORDER BY c.id
                """);
        for (Map<String, Object> row : cardRows) {
            String id = String.valueOf(row.get("id"));
            String title = String.valueOf(row.getOrDefault("title", id));
            List<ExtractedWord> words = sanitizeWords(extractFromNestedJsonArrays(asString(row.get("q_vocab_json"))));
            if (!words.isEmpty()) {
                tasks.add(new BackfillTask(SOURCE_LISTENING_CARD, id, title, "[Listening Card] " + title, words, null));
            }
        }

        // 4. Mock tests
        List<Map<String, Object>> mockRows = jdbc.queryForList("""
                SELECT m.id, m.title, m.key_vocab::text AS key_vocab_json,
                       COALESCE((
                           SELECT jsonb_agg(b.vocab_list)
                           FROM mock_test_question_links l
                           JOIN toeic_question_bank b ON b.id = l.question_id
                           WHERE l.test_id = m.id AND b.deleted_at IS NULL
                       ), '[]'::jsonb)::text AS q_vocab_json
                FROM mock_test_items m
                ORDER BY m.id
                """);
        for (Map<String, Object> row : mockRows) {
            String id = String.valueOf(row.get("id"));
            String title = String.valueOf(row.getOrDefault("title", id));
            List<ExtractedWord> words = new ArrayList<>();
            words.addAll(extractFromJsonArray(asString(row.get("key_vocab_json"))));
            words.addAll(extractFromNestedJsonArrays(asString(row.get("q_vocab_json"))));
            words = sanitizeWords(words);
            if (!words.isEmpty()) {
                tasks.add(new BackfillTask(SOURCE_MOCK_TEST, id, title, "[Mock] " + title, words, null));
            }
        }

        // 5. Grammar topics
        List<Map<String, Object>> grammarRows = jdbc.queryForList("""
                SELECT g.id, g.title
                FROM grammar_topics g
                WHERE g.deleted_at IS NULL
                  AND EXISTS (SELECT 1 FROM grammar_topic_vocabulary_words l WHERE l.topic_id = g.id)
                ORDER BY g.id
                """);
        for (Map<String, Object> row : grammarRows) {
            String id = String.valueOf(row.get("id"));
            String title = String.valueOf(row.getOrDefault("title", id));
            List<String> wordIds = jdbc.queryForList(
                    "SELECT vocabulary_item_id FROM grammar_topic_vocabulary_words WHERE topic_id = ? ORDER BY order_index",
                    String.class, id);
            if (!wordIds.isEmpty()) {
                tasks.add(new BackfillTask(SOURCE_GRAMMAR_TOPIC, id, title, "[Grammar] " + title, List.of(), wordIds));
            }
        }

        int endIdx = Math.min(tasks.size(), safeOffset + safeLimit);
        List<BackfillTask> slice = safeOffset >= tasks.size() ? List.of() : tasks.subList(safeOffset, endIdx);

        int totalSources = slice.size();
        int setsToCreateOrUpdate = 0;
        int newWords = 0;
        int reusedWords = 0;
        List<String> details = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (BackfillTask task : slice) {
            try {
                BackfillPreview preview = runBackfillTaskIsolated(dryRun, task);
                setsToCreateOrUpdate += preview.setAffected() ? 1 : 0;
                newWords += preview.newWords();
                reusedWords += preview.reusedWords();
                details.add(task.label() + " -> new=" + preview.newWords() + ", reused=" + preview.reusedWords());
            } catch (Exception ex) {
                log.error("Backfill error for {} ({}): {}", task.sourceType(), task.sourceId(), ex.getMessage(), ex);
                errors.add(task.label() + ": " + ex.getMessage());
            }
        }

        return new BackfillReport(dryRun, totalSources, setsToCreateOrUpdate, newWords, reusedWords, details, errors);
    }

    private BackfillPreview runBackfillTaskIsolated(boolean dryRun, BackfillTask task) {
        if (dryRun) {
            if (task.existingWordIds() != null && !task.existingWordIds().isEmpty()) {
                boolean existsSet = hasActiveSourceSet(task.sourceType(), task.sourceId());
                return new BackfillPreview(!existsSet, 0, task.existingWordIds().size());
            }
            return previewExtract(task.sourceType(), task.sourceId(), task.words());
        }
        if (transactionManager != null) {
            TransactionTemplate tpl = new TransactionTemplate(transactionManager);
            tpl.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            BackfillPreview result = tpl.execute(status -> executeBackfillTask(task));
            return result != null ? result : new BackfillPreview(false, 0, 0);
        }
        return executeBackfillTask(task);
    }

    private BackfillPreview executeBackfillTask(BackfillTask task) {
        if (task.existingWordIds() != null && !task.existingWordIds().isEmpty()) {
            ExtractionResult res = extractExistingWords(task.sourceType(), task.sourceId(), task.sourceTitle(), task.existingWordIds());
            return new BackfillPreview(res.createdSet(), 0, res.reusedWords());
        }
        return applyBackfillExtract(task.sourceType(), task.sourceId(), task.sourceTitle(), task.words());
    }

    public List<ExtractedWord> extractFromReadingJson(String theoryJson, String sampleQuestionsJson) {
        List<ExtractedWord> out = new ArrayList<>();
        try {
            if (theoryJson != null && !theoryJson.isBlank()) {
                JsonNode theory = objectMapper.readTree(theoryJson);
                out.addAll(parseVocabArrayNode(theory.path("vocabList")));
            }
            if (sampleQuestionsJson != null && !sampleQuestionsJson.isBlank()) {
                JsonNode questions = objectMapper.readTree(sampleQuestionsJson);
                if (questions.isArray()) {
                    for (JsonNode q : questions) {
                        String fallbackContext = q.path("question").asText(q.path("questionText").asText(""));
                        out.addAll(parseVocabArrayNode(q.path("vocabList"), fallbackContext));
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Could not parse reading vocab JSON: {}", ex.getMessage());
        }
        return sanitizeWords(out);
    }

    public List<ExtractedWord> extractFromListeningUnitJson(String vocabBagJson, String questionsJson) {
        List<ExtractedWord> out = new ArrayList<>();
        out.addAll(extractFromJsonArray(vocabBagJson));
        try {
            if (questionsJson != null && !questionsJson.isBlank()) {
                JsonNode questions = objectMapper.readTree(questionsJson);
                if (questions.isArray()) {
                    for (JsonNode q : questions) {
                        String fallbackContext = q.path("fullTranscript").asText(q.path("question").asText(""));
                        out.addAll(parseVocabArrayNode(q.path("vocabList"), fallbackContext));
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Could not parse listening unit vocab JSON: {}", ex.getMessage());
        }
        return sanitizeWords(out);
    }

    public List<ExtractedWord> extractFromMapList(List<Map<String, Object>> items, String fallbackContext) {
        if (items == null || items.isEmpty()) return List.of();
        List<ExtractedWord> out = new ArrayList<>();
        for (Map<String, Object> item : items) {
            if (item == null) continue;
            try {
                JsonNode node = objectMapper.valueToTree(item);
                ExtractedWord parsed = parseVocabItemNode(node, fallbackContext);
                if (parsed != null) out.add(parsed);
            } catch (Exception ex) {
                log.warn("Skipping malformed vocab map item: {}", ex.getMessage());
            }
        }
        return sanitizeWords(out);
    }

    private List<ExtractedWord> extractFromJsonArray(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return parseVocabArrayNode(objectMapper.readTree(json));
        } catch (Exception ex) {
            log.warn("Skipping malformed vocab JSON array: {}", ex.getMessage());
            return List.of();
        }
    }

    private List<ExtractedWord> extractFromNestedJsonArrays(String json) {
        if (json == null || json.isBlank()) return List.of();
        List<ExtractedWord> out = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root.isArray()) {
                for (JsonNode child : root) {
                    out.addAll(parseVocabArrayNode(child));
                }
            }
        } catch (Exception ex) {
            log.warn("Skipping malformed nested vocab JSON array: {}", ex.getMessage());
        }
        return out;
    }

    private List<ExtractedWord> parseVocabArrayNode(JsonNode arrayNode) {
        return parseVocabArrayNode(arrayNode, null);
    }

    private List<ExtractedWord> parseVocabArrayNode(JsonNode arrayNode, String fallbackContext) {
        if (arrayNode == null || !arrayNode.isArray()) return List.of();
        List<ExtractedWord> out = new ArrayList<>();
        for (JsonNode node : arrayNode) {
            ExtractedWord parsed = parseVocabItemNode(node, fallbackContext);
            if (parsed != null) out.add(parsed);
        }
        return out;
    }

    private ExtractedWord parseVocabItemNode(JsonNode node, String fallbackContext) {
        if (node == null || node.isNull()) return null;
        if (node.isTextual()) {
            String w = node.asText("").trim();
            return w.isBlank() ? null : new ExtractedWord(w, null, null, null, null, null, fallbackContext);
        }
        if (!node.isObject()) return null;
        String word = firstNonBlank(node, "word", "term", "text", "lemma");
        if (word == null || word.isBlank()) return null;

        String ipa = firstNonBlank(node, "ipa", "phonetic");
        String pos = firstNonBlank(node, "pos", "partOfSpeech", "part_of_speech");
        String meaning = firstNonBlank(node, "meaning", "meaningVi", "meaning_vi", "vi", "definition");
        String example = firstNonBlank(node, "example", "exampleEn", "example_en");
        String exampleMeaning = firstNonBlank(node, "exampleMeaning", "exampleVi", "example_vi");
        String contextSentence = firstNonBlank(node, "contextSentence", "context_sentence", "context");
        if (contextSentence == null) contextSentence = fallbackContext;
        if (contextSentence != null && contextSentence.length() > 1000) {
            contextSentence = contextSentence.substring(0, 1000);
        }

        return new ExtractedWord(word, ipa, pos, meaning, example, exampleMeaning, contextSentence);
    }

    private List<ExtractedWord> sanitizeWords(List<ExtractedWord> rawWords) {
        if (rawWords == null || rawWords.isEmpty()) return List.of();
        Map<String, ExtractedWord> deduped = new LinkedHashMap<>();
        for (ExtractedWord item : rawWords) {
            if (item == null || item.word() == null || item.word().isBlank()) continue;
            String lemma = normalizeLemma(item.word());
            if (lemma.isBlank() || lemma.length() > 120) continue;
            String posKey = VocabularyPartOfSpeech.normalizeCanonicalPosKey(item.pos());
            String key = lemma + "|" + posKey;
            deduped.putIfAbsent(key, new ExtractedWord(
                    item.word().trim().replaceAll("\\s+", " "),
                    blankToNull(item.ipa()),
                    normalizePos(item.pos()),
                    blankToNull(item.meaning()),
                    blankToNull(item.example()),
                    blankToNull(item.exampleMeaning()),
                    blankToNull(item.contextSentence())
            ));
        }
        return new ArrayList<>(deduped.values());
    }

    private SetResolution findOrCreateSourceSet(String sourceType, String sourceId, String origin, String formattedTitle) {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement(
                    "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                statement.setString(1, "vocabulary-source-set:" + sourceType + ":" + sourceId);
                statement.execute();
            }
            return null;
        });

        // Check soft-deleted set first so we can restore it cleanly
        List<Map<String, Object>> deletedSets = jdbc.queryForList("""
                SELECT id, name_locked
                FROM vocabulary_test_sets
                WHERE source_type = ? AND source_id = ? AND deleted_at IS NOT NULL
                ORDER BY created_at ASC
                LIMIT 1
                """, sourceType, sourceId);
        if (!deletedSets.isEmpty()) {
            String id = String.valueOf(deletedSets.getFirst().get("id"));
            boolean nameLocked = Boolean.TRUE.equals(deletedSets.getFirst().get("name_locked"));
            jdbc.update("""
                    UPDATE vocabulary_test_sets
                    SET source_status = 'ACTIVE',
                        deleted_at = NULL,
                        title = CASE WHEN ? THEN title ELSE ? END,
                        updated_at = now()
                    WHERE id = ?
                    """, nameLocked, formattedTitle, id);
            return new SetResolution(id, false);
        }

        boolean existedBefore = hasActiveSourceSet(sourceType, sourceId);
        String candidateSetId = buildSourceSetId(sourceType, sourceId);
        String currentYear = String.valueOf(Year.now().getValue());
        String resolvedId = jdbc.queryForObject("""
                INSERT INTO vocabulary_test_sets (
                    id, title, year, category, word_count, status,
                    origin, source_type, source_id, source_status,
                    auto_generated, name_locked, created_at, updated_at
                ) VALUES (?, ?, ?, ?, 0, 'DRAFT', ?, ?, ?, 'ACTIVE', TRUE, FALSE, now(), now())
                ON CONFLICT (source_type, source_id)
                    WHERE source_type IS NOT NULL AND source_id IS NOT NULL AND deleted_at IS NULL
                DO UPDATE SET
                    source_status = 'ACTIVE',
                    title = CASE WHEN vocabulary_test_sets.name_locked THEN vocabulary_test_sets.title ELSE EXCLUDED.title END,
                    updated_at = now()
                RETURNING id
                """, String.class, candidateSetId, formattedTitle, currentYear, origin, origin, sourceType, sourceId);
        return new SetResolution(resolvedId, !existedBefore);
    }

    private ExistingWordCandidate findReusableWord(String lemma, String posKey) {
        List<ExistingWordCandidate> rows = jdbc.query("""
                SELECT id, approval_status, edited_by_admin
                FROM vocabulary_items
                WHERE deleted_at IS NULL
                  AND (lemma = ? OR lower(regexp_replace(trim(word), '\\s+', ' ', 'g')) = ?)
                  AND pos_norm = ?
                ORDER BY edited_by_admin DESC,
                         CASE WHEN approval_status = 'APPROVED' THEN 0 ELSE 1 END,
                         created_at ASC,
                         id ASC
                LIMIT 1
                """, (rs, rowNum) -> new ExistingWordCandidate(
                        rs.getString("id"),
                        rs.getString("approval_status"),
                        rs.getBoolean("edited_by_admin")),
                lemma, lemma, posKey);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void fillEmptyFieldsOnDraftWord(String wordId, ExtractedWord item, String pos) {
        jdbc.update("""
                UPDATE vocabulary_items
                SET ipa = COALESCE(NULLIF(ipa, ''), ?),
                    meaning = COALESCE(NULLIF(meaning, ''), ?),
                    example = COALESCE(NULLIF(example, ''), ?),
                    example_meaning = COALESCE(NULLIF(example_meaning, ''), ?),
                    part_of_speech = COALESCE(NULLIF(part_of_speech, ''), ?),
                    pos_norm = CASE WHEN pos_norm = '' THEN ? ELSE pos_norm END,
                    updated_at = now()
                WHERE id = ?
                  AND deleted_at IS NULL
                  AND edited_by_admin = FALSE
                  AND approval_status = 'DRAFT'
                """,
                item.ipa(),
                item.meaning() == null ? "" : item.meaning(),
                item.example(),
                item.exampleMeaning(),
                pos,
                VocabularyPartOfSpeech.normalizeCanonicalPosKey(pos),
                wordId);
    }

    private String insertDraftWord(String setId, ExtractedWord item, String lemma, String pos, String posKey) {
        String wordSlug = lemma.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (wordSlug.isBlank()) wordSlug = "word";
        String wordId = "w-" + wordSlug.substring(0, Math.min(wordSlug.length(), 48))
                + "-" + UUID.randomUUID().toString().substring(0, 8);
        String meaning = item.meaning() != null ? item.meaning() : "";

        jdbc.update("""
                INSERT INTO vocabulary_items (
                    id, set_id, word, lemma, ipa, part_of_speech, pos_norm, meaning, meaning_source, meaning_edited,
                    example, example_meaning, level, approval_status, edited_by_admin, starred, order_index,
                    created_at, updated_at
                ) VALUES (
                    ?, ?, ?, ?, ?, ?, ?, ?, 'AUTO_EXTRACT', FALSE,
                    ?, ?, 'B1', 'DRAFT', FALSE, FALSE,
                    (SELECT COALESCE(MAX(order_index) + 1, 0) FROM vocabulary_set_words WHERE set_id = ?),
                    now(), now()
                )
                """,
                wordId, setId, item.word(), lemma, item.ipa(), pos, posKey, meaning,
                item.example(), item.exampleMeaning(), setId);

        if (!meaning.isBlank()) {
            jdbc.update("""
                    INSERT INTO vocabulary_item_senses (vocabulary_item_id, part_of_speech, meaning, example, example_meaning, order_index)
                    VALUES (?, ?, ?, ?, ?, 0)
                    """, wordId, pos, meaning, item.example(), item.exampleMeaning());
        }
        return wordId;
    }

    private LinkOutcome linkWordToSetIfNotRemoved(String setId, String wordId, String contextSentence) {
        List<Map<String, Object>> existingLinks = jdbc.queryForList("""
                SELECT deleted_at
                FROM vocabulary_set_words
                WHERE set_id = ? AND word_id = ?
                """, setId, wordId);

        if (!existingLinks.isEmpty()) {
            if (existingLinks.getFirst().get("deleted_at") != null) {
                return LinkOutcome.SKIPPED_SOFT_DELETED;
            }
            if (contextSentence != null && !contextSentence.isBlank()) {
                jdbc.update("""
                        UPDATE vocabulary_set_words
                        SET context_sentence = COALESCE(NULLIF(context_sentence, ''), ?)
                        WHERE set_id = ? AND word_id = ? AND deleted_at IS NULL
                        """, contextSentence, setId, wordId);
            }
            return LinkOutcome.ALREADY_LINKED;
        }

        Integer maxOrder = jdbc.queryForObject(
                "SELECT COALESCE(MAX(order_index) + 1, 0) FROM vocabulary_set_words WHERE set_id = ? AND deleted_at IS NULL",
                Integer.class, setId);
        int orderIndex = maxOrder != null ? maxOrder : 0;
        jdbc.update("""
                INSERT INTO vocabulary_set_words (set_id, word_id, order_index, context_sentence, deleted_at, created_at)
                VALUES (?, ?, ?, ?, NULL, now())
                ON CONFLICT (set_id, word_id) DO NOTHING
                """, setId, wordId, orderIndex, contextSentence);
        return LinkOutcome.CREATED;
    }

    private void syncSetWordCount(String setId) {
        jdbc.update("""
                UPDATE vocabulary_test_sets
                SET word_count = (
                    SELECT count(*)
                    FROM vocabulary_set_words sw
                    JOIN vocabulary_items w ON w.id = sw.word_id
                    WHERE sw.set_id = ? AND sw.deleted_at IS NULL AND w.deleted_at IS NULL
                ),
                    updated_at = now()
                WHERE id = ? AND deleted_at IS NULL
                """, setId, setId);
    }

    private boolean hasActiveSourceSet(String sourceType, String sourceId) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_test_sets WHERE source_type = ? AND source_id = ?",
                Integer.class, sourceType, sourceId);
        return count != null && count > 0;
    }

    private BackfillPreview previewExtract(String sourceType, String sourceId, List<ExtractedWord> words) {
        boolean setAffected = !hasActiveSourceSet(sourceType, sourceId);
        int newCount = 0;
        int reusedCount = 0;
        for (ExtractedWord item : words) {
            String posKey = VocabularyPartOfSpeech.normalizeCanonicalPosKey(normalizePos(item.pos()));
            ExistingWordCandidate existing = findReusableWord(normalizeLemma(item.word()), posKey);
            if (existing != null) reusedCount++;
            else newCount++;
        }
        return new BackfillPreview(setAffected, newCount, reusedCount);
    }

    private BackfillPreview applyBackfillExtract(String sourceType, String sourceId, String title, List<ExtractedWord> words) {
        ExtractionResult res = extract(sourceType, sourceId, title, words);
        return new BackfillPreview(res.createdSet(), res.createdWords(), res.reusedWords());
    }

    private String resolveOrigin(String sourceType) {
        return switch (sourceType) {
            case SOURCE_READING_CARD -> "READING";
            case SOURCE_LISTENING_CARD, SOURCE_LISTENING_UNIT -> "LISTENING";
            case SOURCE_MOCK_TEST -> "MOCK_TEST";
            case SOURCE_GRAMMAR_TOPIC -> "GRAMMAR";
            default -> "MANUAL";
        };
    }

    private String formatSetTitle(String origin, String sourceTitle, String sourceId) {
        String cleanTitle = sourceTitle != null && !sourceTitle.isBlank()
                ? sourceTitle.trim().replaceAll("\\s+", " ")
                : sourceId;
        String prefix = switch (origin) {
            case "READING" -> "[Reading] ";
            case "LISTENING" -> "[Listening] ";
            case "MOCK_TEST" -> "[Mock] ";
            case "GRAMMAR" -> "[Grammar] ";
            default -> "";
        };
        if (!prefix.isEmpty() && cleanTitle.startsWith(prefix)) {
            return cleanTitle.length() > 255 ? cleanTitle.substring(0, 255) : cleanTitle;
        }
        String full = prefix + cleanTitle;
        return full.length() > 255 ? full.substring(0, 255) : full;
    }

    private String buildSourceSetId(String sourceType, String sourceId) {
        String raw = ("src-" + sourceType + "-" + sourceId)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9-]+", "-")
                .replaceAll("^-+|-+$", "");
        if (raw.length() <= 64) {
            Integer exists = jdbc.queryForObject("SELECT count(*) FROM vocabulary_test_sets WHERE id = ?", Integer.class, raw);
            if (exists == null || exists == 0) return raw;
        }
        String hash = shortHash(sourceType + ":" + sourceId);
        String prefix = raw.substring(0, Math.min(raw.length(), 51));
        return prefix + "-" + hash;
    }

    private String shortHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (Exception e) {
            return UUID.nameUUIDFromBytes(input.getBytes(StandardCharsets.UTF_8)).toString().substring(0, 12);
        }
    }

    private String normalizeLemma(String word) {
        return word == null ? "" : word.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private String normalizePos(String pos) {
        if (pos == null || pos.isBlank()) return "Noun";
        String normalized = VocabularyPartOfSpeech.normalize(pos);
        return (normalized == null || normalized.isBlank()) ? "Noun" : normalized.trim();
    }

    private String firstNonBlank(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode v = node.path(key);
            if (v.isTextual()) {
                String text = v.asText("").trim();
                if (!text.isBlank()) return text;
            }
        }
        return null;
    }

    private String blankToNull(String val) {
        return val == null || val.isBlank() ? null : val.trim();
    }

    private String asString(Object val) {
        return val == null ? null : String.valueOf(val);
    }

    private enum LinkOutcome { CREATED, ALREADY_LINKED, SKIPPED_SOFT_DELETED }
    private record SetResolution(String setId, boolean created) {}
    private record ExistingWordCandidate(String id, String approvalStatus, boolean editedByAdmin) {}
    private record BackfillPreview(boolean setAffected, int newWords, int reusedWords) {}
    private record BackfillTask(
            String sourceType,
            String sourceId,
            String sourceTitle,
            String label,
            List<ExtractedWord> words,
            List<String> existingWordIds
    ) {}
}
