package com.toeic.ai.toeic_api.grammar;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionRequestedEvent;
import com.toeic.ai.toeic_api.vocabulary.VocabularyExtractionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GrammarService {

    private static final Pattern CATEGORY_CODE = Pattern.compile("^[a-z][a-z0-9_]{1,63}$");
    private static final List<String> TOEIC_PARTS = List.of("Part 5", "Part 6", "Part 7");
    private static final List<String> TARGET_SCORES = List.of("350_500", "500_750", "750_PLUS", "ALL");
    private static final List<String> DIFFICULTIES = List.of("EASY", "MEDIUM", "HARD");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private VocabularyExtractionService vocabularyExtractionService;

    @Autowired(required = false)
    private com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService questionBankAggregationService;

    public GrammarService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<GrammarTopic> listTopics(UUID userId) {
        return listTopics(userId, false);
    }

    public List<GrammarTopic> listAdminTopics(UUID userId) {
        return listTopics(userId, true);
    }

    private List<GrammarTopic> listTopics(UUID userId, boolean includeArchived) {
        String sql = """
                SELECT g.id, g.code, g.title, g.english_title, g.part, g.target_score, g.status,
                       g.summary, g.formula, g.source_url, g.source_notes,
                       g.grammar_group, g.parent_topic_id, g.toeic_parts::text AS toeic_parts,
                       g.difficulty, g.theory::text AS theory, g.metadata::text AS metadata,
                       g.signal_words::text AS signal_words,
                       g.traps::text AS traps,
                       g.examples::text AS examples,
                       g.questions::text AS questions,
                       COALESCE((
                           SELECT jsonb_agg(jsonb_build_object(
                               'vocabularyItemId', v.id,
                               'word', v.word,
                               'partOfSpeech', l.part_of_speech,
                               'meaning', v.meaning
                           ) ORDER BY l.order_index)
                           FROM grammar_topic_vocabulary_words l
                           JOIN vocabulary_items v ON v.id = l.vocabulary_item_id
                               AND v.deleted_at IS NULL
                               AND (? OR v.approval_status = 'APPROVED')
                               AND (? OR v.set_id IS NULL OR EXISTS (
                                   SELECT 1 FROM vocabulary_test_sets vs
                                   WHERE vs.id = v.set_id AND vs.deleted_at IS NULL
                                     AND vs.status = 'PUBLISHED'
                                     AND (vs.release_at IS NULL OR vs.release_at <= now())
                               ))
                           WHERE l.topic_id = g.id
                       ), '[]'::jsonb)::text AS word_family_words,
                       COALESCE(p.completed_questions, 0) AS completed_questions,
                       COALESCE(jsonb_array_length(g.questions), 0) AS total_questions,
                       (SELECT COUNT(*) FROM grammar_topic_questions linked WHERE linked.topic_id = g.id) AS linked_toeic_question_count,
                       COALESCE(p.status, 'Chưa học') AS user_status,
                       CASE
                           WHEN g.status = 'ARCHIVED' OR g.status = 'DRAFT' THEN 'TẠM NGƯNG'
                           WHEN EXISTS (
                               SELECT 1 FROM grammar_review_schedule s
                               WHERE s.user_id = ? AND s.due_at <= now()
                                 AND s.question_id IN (
                                     SELECT elem->>'id' FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                                 )
                           ) THEN 'CẦN ÔN LẠI'
                           WHEN COALESCE(p.status, '') = 'COMPLETED' THEN 'ĐÃ ĐẠT'
                           WHEN p.completed_questions > 0 THEN 'ĐANG HỌC'
                           ELSE 'CHƯA HỌC'
                       END AS learning_status,
                       (SELECT count(*) FROM grammar_review_schedule s
                        WHERE s.user_id = ? AND s.due_at <= now()
                          AND s.question_id IN (
                              SELECT elem->>'id' FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                          )) AS due_count,
                       (SELECT count(DISTINCT a.question_id) FROM grammar_attempt a
                        WHERE a.user_id = ? AND a.topic_id = g.id AND NOT a.is_correct) AS wrong_count,
                       (SELECT count(*) FROM grammar_bookmark b
                        WHERE b.user_id = ? AND b.target_type = 'TOPIC' AND b.target_id = g.id) AS saved_count,
                       (SELECT elem->>'id'
                        FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                        WHERE NOT EXISTS (
                            SELECT 1 FROM grammar_attempt a
                            WHERE a.user_id = ? AND a.topic_id = g.id
                              AND a.question_id = elem->>'id'
                        )
                        LIMIT 1) AS resume_question_id,
                       CASE WHEN g.parent_topic_id IS NOT NULL AND EXISTS (
                           SELECT 1 FROM user_grammar_progress pp
                           JOIN grammar_topics parent ON parent.id = pp.topic_id
                           WHERE pp.user_id = ? AND pp.topic_id = g.parent_topic_id
                             AND pp.status <> 'COMPLETED'
                       ) THEN true ELSE false END AS locked_soft,
                       COALESCE((
                           SELECT jsonb_agg(parent.title ORDER BY parent.title)
                           FROM grammar_topics parent
                           JOIN user_grammar_progress pp ON pp.topic_id = parent.id
                           WHERE pp.user_id = ? AND parent.id = g.parent_topic_id
                             AND pp.status <> 'COMPLETED'
                       ), '[]'::jsonb)::text AS prerequisite_names,
                       (SELECT count(DISTINCT r.id)
                        FROM grammar_rule r
                        JOIN grammar_question_rule qr ON qr.rule_id = r.id
                        JOIN grammar_attempt a ON a.question_id = qr.question_id
                        WHERE r.topic_id = g.id AND a.user_id = ? AND NOT a.is_correct) AS weak_rule_count,
                       COALESCE((
                           SELECT round(100.0 * count(*) FILTER (WHERE s.streak >= 3) / NULLIF(count(*), 0))
                           FROM grammar_review_schedule s
                           WHERE s.user_id = ? AND s.question_id IN (
                               SELECT elem->>'id' FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                           )
                       ), 0) AS mastery_percent,
                       g.created_at, g.updated_at, g.archived_at
                FROM grammar_topics g
                LEFT JOIN user_grammar_progress p ON p.topic_id = g.id AND p.user_id = ?
                WHERE g.deleted_at IS NULL AND (? OR g.status <> 'ARCHIVED')
                ORDER BY g.order_index ASC, g.id ASC
                """;

        Object[] args = new Object[13];
        args[0] = includeArchived;
        args[1] = includeArchived;
        args[2] = userId;
        for (int i = 3; i <= 11; i++) args[i] = userId;
        args[12] = includeArchived;
        return jdbc.query(sql, this::mapTopicFull, args);
    }

    public GrammarTopic getTopic(String topicId, UUID userId) {
        return getTopic(topicId, userId, false);
    }

    public GrammarTopic getTopic(String topicId, UUID userId, boolean includeUnapproved) {
        String sql = """
                SELECT g.id, g.code, g.title, g.english_title, g.part, g.target_score, g.status,
                       g.summary, g.formula, g.source_url, g.source_notes,
                       g.grammar_group, g.parent_topic_id, g.toeic_parts::text AS toeic_parts,
                       g.difficulty, g.theory::text AS theory, g.metadata::text AS metadata,
                       g.signal_words::text AS signal_words,
                       g.traps::text AS traps,
                       g.examples::text AS examples,
                       g.questions::text AS questions,
                       COALESCE((
                           SELECT jsonb_agg(jsonb_build_object(
                               'vocabularyItemId', v.id,
                               'word', v.word,
                               'partOfSpeech', l.part_of_speech,
                               'meaning', v.meaning
                           ) ORDER BY l.order_index)
                           FROM grammar_topic_vocabulary_words l
                           JOIN vocabulary_items v ON v.id = l.vocabulary_item_id
                               AND v.deleted_at IS NULL
                               AND (? OR v.approval_status = 'APPROVED')
                               AND (? OR v.set_id IS NULL OR EXISTS (
                                   SELECT 1 FROM vocabulary_test_sets vs
                                   WHERE vs.id = v.set_id AND vs.deleted_at IS NULL
                                     AND vs.status = 'PUBLISHED'
                                     AND (vs.release_at IS NULL OR vs.release_at <= now())
                               ))
                           WHERE l.topic_id = g.id
                       ), '[]'::jsonb)::text AS word_family_words,
                       COALESCE(p.completed_questions, 0) AS completed_questions,
                       COALESCE(jsonb_array_length(g.questions), 0) AS total_questions,
                       (SELECT COUNT(*) FROM grammar_topic_questions linked WHERE linked.topic_id = g.id) AS linked_toeic_question_count,
                       COALESCE(p.status, 'Chưa học') AS user_status,
                       CASE
                           WHEN g.status = 'ARCHIVED' OR g.status = 'DRAFT' THEN 'TẠM NGƯNG'
                           WHEN EXISTS (
                               SELECT 1 FROM grammar_review_schedule s
                               WHERE s.user_id = ? AND s.due_at <= now()
                                 AND s.question_id IN (
                                     SELECT elem->>'id' FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                                 )
                           ) THEN 'CẦN ÔN LẠI'
                           WHEN COALESCE(p.status, '') = 'COMPLETED' THEN 'ĐÃ ĐẠT'
                           WHEN p.completed_questions > 0 THEN 'ĐANG HỌC'
                           ELSE 'CHƯA HỌC'
                       END AS learning_status,
                       (SELECT count(*) FROM grammar_review_schedule s
                        WHERE s.user_id = ? AND s.due_at <= now()
                          AND s.question_id IN (
                              SELECT elem->>'id' FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                          )) AS due_count,
                       (SELECT count(DISTINCT a.question_id) FROM grammar_attempt a
                        WHERE a.user_id = ? AND a.topic_id = g.id AND NOT a.is_correct) AS wrong_count,
                       (SELECT count(*) FROM grammar_bookmark b
                        WHERE b.user_id = ? AND b.target_type = 'TOPIC' AND b.target_id = g.id) AS saved_count,
                       (SELECT elem->>'id'
                        FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                        WHERE NOT EXISTS (
                            SELECT 1 FROM grammar_attempt a
                            WHERE a.user_id = ? AND a.topic_id = g.id
                              AND a.question_id = elem->>'id'
                        )
                        LIMIT 1) AS resume_question_id,
                       CASE WHEN g.parent_topic_id IS NOT NULL AND EXISTS (
                           SELECT 1 FROM user_grammar_progress pp
                           WHERE pp.user_id = ? AND pp.topic_id = g.parent_topic_id
                             AND pp.status <> 'COMPLETED'
                       ) THEN true ELSE false END AS locked_soft,
                       COALESCE((
                           SELECT jsonb_agg(parent.title ORDER BY parent.title)
                           FROM grammar_topics parent
                           JOIN user_grammar_progress pp ON pp.topic_id = parent.id
                           WHERE pp.user_id = ? AND parent.id = g.parent_topic_id
                             AND pp.status <> 'COMPLETED'
                       ), '[]'::jsonb)::text AS prerequisite_names,
                       (SELECT count(DISTINCT r.id)
                        FROM grammar_rule r
                        JOIN grammar_question_rule qr ON qr.rule_id = r.id
                        JOIN grammar_attempt a ON a.question_id = qr.question_id
                        WHERE r.topic_id = g.id AND a.user_id = ? AND NOT a.is_correct) AS weak_rule_count,
                       COALESCE((
                           SELECT round(100.0 * count(*) FILTER (WHERE s.streak >= 3) / NULLIF(count(*), 0))
                           FROM grammar_review_schedule s
                           WHERE s.user_id = ? AND s.question_id IN (
                               SELECT elem->>'id' FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb)) elem
                           )
                       ), 0) AS mastery_percent,
                       g.created_at, g.updated_at, g.archived_at
                FROM grammar_topics g
                LEFT JOIN user_grammar_progress p ON p.topic_id = g.id AND p.user_id = ?
                WHERE g.id = ? AND g.status <> 'ARCHIVED' AND g.deleted_at IS NULL
                """;

        Object[] args = new Object[13];
        args[0] = includeUnapproved;
        args[1] = includeUnapproved;
        args[2] = userId;
        for (int i = 3; i <= 11; i++) args[i] = userId;
        args[12] = topicId;
        List<GrammarTopic> topics = jdbc.query(sql, this::mapTopicFull, args);
        if (topics.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm ngữ pháp: " + topicId);
        }
        return topics.get(0);
    }

    public List<GrammarCategory> listCategories() {
        return jdbc.query("""
                SELECT code, name, field_definitions::text AS field_definitions, is_system
                FROM grammar_categories
                ORDER BY is_system DESC, name ASC
                """, (rs, rowNum) -> new GrammarCategory(
                rs.getString("code"),
                rs.getString("name"),
                parseMapList(rs.getString("field_definitions")),
                rs.getBoolean("is_system")));
    }

    @Transactional
    public GrammarCategory createCategory(GrammarCategoryRequest request) {
        validateCategoryRequest(request);
        try {
            jdbc.update("""
                    INSERT INTO grammar_categories (code, name, field_definitions, is_system)
                    VALUES (?, ?, ?::jsonb, false)
                    """, request.code().trim(), request.name().trim(), toJsonString(request.fieldDefinitions()));
        } catch (org.springframework.dao.DuplicateKeyException exception) {
            throw badRequest("Mã nhóm ngữ pháp đã tồn tại.");
        }
        return findCategory(request.code().trim());
    }

    @Transactional
    public GrammarCategory updateCategory(String code, GrammarCategoryRequest request) {
        if (request == null) {
            throw badRequest("Dữ liệu nhóm ngữ pháp không hợp lệ.");
        }
        validateCategoryRequest(new GrammarCategoryRequest(code, request.name(), request.fieldDefinitions()));
        int updated = jdbc.update("""
                UPDATE grammar_categories
                SET name = ?, field_definitions = ?::jsonb, updated_at = now()
                WHERE code = ?
                """, request.name().trim(), toJsonString(request.fieldDefinitions()), code);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhóm ngữ pháp.");
        }
        return findCategory(code);
    }

    @Transactional
    public void deleteCategory(String code) {
        Boolean isSystem = jdbc.query(
                "SELECT is_system FROM grammar_categories WHERE code = ?",
                rs -> rs.next() ? rs.getBoolean(1) : null,
                code);
        if (isSystem == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhóm ngữ pháp.");
        }
        if (isSystem) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Không thể xóa nhóm ngữ pháp tích hợp.");
        }
        Integer topicCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM grammar_topics WHERE grammar_group = ?", Integer.class, code);
        if (topicCount != null && topicCount > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Nhóm đang được chủ điểm sử dụng, không thể xóa.");
        }
        jdbc.update("DELETE FROM grammar_categories WHERE code = ?", code);
    }

    @Transactional
    public GrammarTopic createTopic(CreateGrammarTopicRequest req) {
        lockGrammarHierarchy();
        if (req == null) {
            throw badRequest("Dữ liệu chuyên đề không hợp lệ.");
        }
        String title = req.titleVi() != null && !req.titleVi().isBlank() ? req.titleVi()
                : (req.title() != null && !req.title().isBlank() ? req.title() : "Chủ điểm ngữ pháp");
        String englishTitle = req.titleEn() != null && !req.titleEn().isBlank() ? req.titleEn()
                : (req.englishTitle() != null && !req.englishTitle().isBlank() ? req.englishTitle() : title);
        String code = req.code() != null && !req.code().isBlank() ? req.code().trim()
                : generateTopicCode(title);
        String part = req.part() != null && !req.part().isBlank() ? formatPart(req.part()) : "Part 5";
        String targetScore = normalizeTargetScore(req.targetScore() != null && !req.targetScore().isBlank()
                ? req.targetScore() : "350-500");
        String status = req.status() != null && !req.status().isBlank() ? req.status() : "DRAFT";
        if ("ARCHIVED".equalsIgnoreCase(status)) {
            throw badRequest("Hãy sử dụng chức năng lưu trữ để lưu trữ chủ điểm.");
        }
        String summary = req.summary() != null ? req.summary() : "";
        String formula = req.formula() != null ? req.formula() : "";
        String id = "g-" + UUID.randomUUID();
        String sourceUrl = normalizeBritishCouncilUrl(req.sourceUrl());
        String grammarGroup = req.grammarGroup() != null && !req.grammarGroup().isBlank()
                ? req.grammarGroup().trim() : "other";
        String parentTopicId = blankToNull(req.parentTopicId());
        String difficulty = req.difficulty() != null && !req.difficulty().isBlank() ? req.difficulty() : "MEDIUM";
        List<String> toeicParts = req.toeicParts() != null ? req.toeicParts() : List.of(part);
        Map<String, String> theory = req.theory() != null ? req.theory() : Map.of();
        Map<String, Object> metadata = req.metadata() != null ? req.metadata() : Map.of();
        validateSourceNotes(req.sourceNotes());
        validateTopic(title, englishTitle, part, targetScore, status, summary, formula, grammarGroup,
                parentTopicId, difficulty, toeicParts, theory, metadata, req.examples(), req.wordFamilyWords());
        validatePublishableTopic(status, req.questions(), id);
        String signalWords = toJsonString(req.signalWords() != null ? req.signalWords() : List.of());
        String traps = toJsonString(req.traps() != null ? req.traps() : List.of());
        String examples = toJsonString(req.examples() != null ? req.examples() : List.of());
        String questions = toJsonString(req.questions() != null ? req.questions() : List.of());

        Integer maxOrder = jdbc.queryForObject("SELECT COALESCE(MAX(order_index) + 1, 0) FROM grammar_topics", Integer.class);
        int orderIndex = req.orderIndex() != null ? req.orderIndex() : (maxOrder != null ? maxOrder : 0);

        String insertSql = """
                INSERT INTO grammar_topics (
                    id, code, title, english_title, part, target_score, status, summary, formula,
                    signal_words, traps, examples, questions, order_index, source_url, source_notes,
                    grammar_group, parent_topic_id, toeic_parts, difficulty, theory, metadata, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?, ?::jsonb, ?, ?::jsonb, ?::jsonb, now(), now())
                """;
        jdbc.update(insertSql, id, code, title, englishTitle, part, targetScore, status, summary, formula,
                signalWords, traps, examples, questions, orderIndex, sourceUrl,
                safeText(req.sourceNotes()), grammarGroup, parentTopicId, toJsonString(toeicParts), difficulty,
                toJsonString(theory), toJsonString(metadata));
        if (req.wordFamilyWords() != null) {
            syncWordFamilyWords(id, req.wordFamilyWords());
        }
        if (vocabularyExtractionService != null) {
            vocabularyExtractionService.updateSourceTitleIfUnlocked(
                    VocabularyExtractionService.SOURCE_GRAMMAR_TOPIC,
                    id,
                    title
            );
        }
        publishGrammarTopicVocabExtraction(id, title);
        publishGrammarQuestionBankAggregation(id, title);

        return getTopic(id, null);
    }

    @Transactional
    public GrammarTopicHierarchy createTopicWithNewParent(CreateGrammarTopicWithParentRequest request) {
        if (request == null || request.child() == null) {
            throw badRequest("Dữ liệu chủ điểm cha và chủ điểm con không hợp lệ.");
        }
        String parentTitleVi = request.parentTitleVi() == null ? "" : request.parentTitleVi().trim();
        String parentTitleEn = request.parentTitleEn() == null ? "" : request.parentTitleEn().trim();
        if (parentTitleVi.isBlank() || parentTitleVi.length() > 120
                || parentTitleEn.isBlank() || parentTitleEn.length() > 120) {
            throw badRequest("Tên chủ điểm cha bằng tiếng Việt và tiếng Anh là bắt buộc, tối đa 120 ký tự.");
        }

        CreateGrammarTopicRequest child = request.child();
        CreateGrammarTopicRequest parent = new CreateGrammarTopicRequest(
                null, parentTitleVi, parentTitleEn, parentTitleVi, parentTitleEn,
                child.part(), child.targetScore(), "DRAFT",
                "Chủ điểm tổng hợp, tập hợp các chủ điểm con liên quan.",
                "Xem công thức và nội dung chi tiết tại từng chủ điểm con.",
                null, null, child.grammarGroup(), null, child.toeicParts(),
                child.difficulty(), Map.of(), Map.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), null);
        GrammarTopic createdParent = createTopic(parent);
        CreateGrammarTopicRequest childWithParent = new CreateGrammarTopicRequest(
                child.code(), child.titleVi(), child.titleEn(), child.title(), child.englishTitle(),
                child.part(), child.targetScore(), child.status(), child.summary(), child.formula(),
                child.sourceUrl(), child.sourceNotes(), child.grammarGroup(), createdParent.id(),
                child.toeicParts(), child.difficulty(), child.theory(), child.metadata(),
                child.wordFamilyWords(), child.signalWords(), child.traps(), child.examples(),
                child.questions(), child.orderIndex());
        GrammarTopic createdChild = createTopic(childWithParent);
        return new GrammarTopicHierarchy(createdParent, createdChild);
    }

    @Transactional
    public GrammarTopic updateTopic(String id, UpdateGrammarTopicRequest req) {
        lockGrammarHierarchy();
        if (req == null) {
            throw badRequest("Dữ liệu chuyên đề không hợp lệ.");
        }
        GrammarTopic existing = getTopic(id, null);
        if ("ARCHIVED".equals(existing.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể chỉnh sửa chủ điểm đã lưu trữ. Hãy khôi phục trước.");
        }
        String title = firstNonBlank(req.titleVi(), req.title(), existing.title());
        String englishTitle = firstNonBlank(req.titleEn(), req.englishTitle(), existing.englishTitle());
        String code = firstNonBlank(req.code(), existing.code());
        String part = req.part() != null ? formatPart(req.part()) : formatPart(existing.part());
        String targetScore = req.targetScore() != null ? normalizeTargetScore(req.targetScore()) : existing.targetScore();
        String status = req.status() != null ? req.status() : existing.status();
        if ("ARCHIVED".equalsIgnoreCase(status)) {
            throw badRequest("Hãy sử dụng chức năng lưu trữ để lưu trữ chủ điểm.");
        }
        String summary = req.summary() != null ? req.summary() : existing.summary();
        String formula = req.formula() != null ? req.formula() : existing.formula();
        String sourceUrl = normalizeBritishCouncilUrl(req.sourceUrl());
        if (req.sourceUrl() == null) {
            sourceUrl = existing.sourceUrl();
        }
        String sourceNotes = req.sourceNotes() != null ? req.sourceNotes() : existing.sourceNotes();
        validateSourceNotes(sourceNotes);
        String grammarGroup = req.grammarGroup() != null ? req.grammarGroup() : existing.grammarGroup();
        String parentTopicId = req.parentTopicId() != null ? blankToNull(req.parentTopicId()) : existing.parentTopicId();
        String difficulty = req.difficulty() != null ? req.difficulty() : existing.difficulty();
        List<String> toeicParts = req.toeicParts() != null ? req.toeicParts() : existing.toeicParts();
        Map<String, String> theory = req.theory() != null ? req.theory() : existing.theory();
        Map<String, Object> metadata = req.metadata() != null ? req.metadata() : existing.metadata();
        List<Map<String, Object>> topicExamples = req.examples() != null ? req.examples() : existing.examples();
        List<Map<String, Object>> topicQuestions = req.questions() != null ? req.questions() : existing.questions();
        validateTopic(title, englishTitle, part, targetScore, status, summary, formula, grammarGroup,
                parentTopicId, difficulty, toeicParts, theory, metadata, topicExamples, req.wordFamilyWords());
        validatePublishableTopic(status, topicQuestions, id);
        validateNoParentCycle(id, parentTopicId);
        String signalWords = toJsonString(req.signalWords() != null ? req.signalWords() : existing.signalWords());
        String traps = toJsonString(req.traps() != null ? req.traps() : existing.traps());
        String examples = toJsonString(topicExamples);

        String updateSql = """
                UPDATE grammar_topics SET
                    title = ?,
                    english_title = ?,
                    code = ?,
                    part = ?,
                    target_score = ?,
                    status = ?,
                    summary = ?,
                    formula = ?,
                    source_url = ?,
                    source_notes = ?,
                    grammar_group = ?,
                    parent_topic_id = ?,
                    toeic_parts = ?::jsonb,
                    difficulty = ?,
                    theory = ?::jsonb,
                    metadata = ?::jsonb,
                    signal_words = ?::jsonb,
                    traps = ?::jsonb,
                    examples = ?::jsonb,
                    questions = ?::jsonb,
                    updated_at = now()
                WHERE id = ?
                """;
        int rows = jdbc.update(updateSql, title, englishTitle, code, part, targetScore, status, summary, formula,
                sourceUrl, sourceNotes, grammarGroup, parentTopicId, toJsonString(toeicParts), difficulty,
                toJsonString(theory), toJsonString(metadata), signalWords, traps, examples,
                toJsonString(topicQuestions), id);
        if (rows == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm: " + id);
        }
        if (req.wordFamilyWords() != null) {
            syncWordFamilyWords(id, req.wordFamilyWords());
        }
        if (vocabularyExtractionService != null) {
            vocabularyExtractionService.updateSourceTitleIfUnlocked(
                    VocabularyExtractionService.SOURCE_GRAMMAR_TOPIC,
                    id,
                    title
            );
        }
        publishGrammarTopicVocabExtraction(id, title);
        publishGrammarQuestionBankAggregation(id, title);
        return getTopic(id, null);
    }

    @Transactional
    public void deleteTopic(String id) {
        deleteTopic(id, new DeleteTopicRequest("NONE", null));
    }

    @Transactional
    public TopicLifecycleImpact getTopicLifecycleImpact(String id) {
        return loadTopicLifecycleImpact(id);
    }

    @Transactional
    public void deleteTopic(String id, DeleteTopicRequest request) {
        lockGrammarHierarchy();
        String status = findTopicStatusForUpdate(id);
        if ("ARCHIVED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Chủ điểm đã lưu trữ. Hãy khôi phục trước khi xóa.");
        }
        TopicLifecycleImpact impact = loadTopicLifecycleImpact(id);
        String action = request == null || request.childAction() == null
                ? "NONE" : request.childAction().trim().toUpperCase(Locale.ROOT);
        String targetParentId = request == null ? null : request.targetParentId();
        if (impact.childCount() > 0) {
            if (!"ROOTS".equals(action) && !"MOVE".equals(action)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Chủ điểm còn " + impact.childCount()
                                + " chủ điểm con. Hãy chuyển con thành chủ điểm độc lập hoặc sang chủ điểm cha khác.");
            }
            String destinationId = null;
            if ("MOVE".equals(action)) {
                destinationId = blankToNull(targetParentId);
                if (destinationId == null) {
                    throw badRequest("Cần chọn chủ điểm cha đích.");
                }
                if (id.equals(destinationId)) {
                    throw badRequest("Không thể chuyển chủ điểm con vào chính chủ điểm đang xóa.");
                }
                String destinationStatus = findTopicStatusForUpdate(destinationId);
                if ("ARCHIVED".equals(destinationStatus)) {
                    throw badRequest("Không thể chuyển chủ điểm vào một chủ điểm cha đã lưu trữ.");
                }
                for (ChildTopicSummary child : impact.children()) {
                    validateNoParentCycle(child.id(), destinationId);
                }
            }
            jdbc.update("UPDATE grammar_topics SET parent_topic_id = ?, updated_at = now() WHERE parent_topic_id = ?",
                    destinationId, id);
        } else if (!"NONE".equals(action)) {
            throw badRequest("Chủ điểm không có con cần chuyển.");
        }

        if (impact.toeicQuestionLinkCount() > 0 || impact.learningPathLinkCount() > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể xóa chủ điểm đang có câu hỏi TOEIC hoặc liên kết lộ trình. Hãy lưu trữ để bảo toàn dữ liệu.");
        }
        if (impact.userProgressCount() == 0 && impact.wordFamilyLinkCount() == 0) {
            try {
                if (vocabularyExtractionService != null) {
                    vocabularyExtractionService.markSourceOrphaned(VocabularyExtractionService.SOURCE_GRAMMAR_TOPIC, id);
                }
                int rows = jdbc.update("DELETE FROM grammar_topics WHERE id = ?", id);
                if (rows == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy chủ điểm: " + id);
                return;
            } catch (DataIntegrityViolationException exception) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể xóa cứng chủ điểm đang có dữ liệu liên kết.",
                        exception);
            }
        }
        jdbc.update("""
                UPDATE grammar_topics
                SET deleted_at = COALESCE(deleted_at, now()),
                    original_parent_id = COALESCE(original_parent_id, parent_topic_id),
                    parent_topic_id = NULL,
                    status = 'ARCHIVED',
                    archived_from_status = COALESCE(archived_from_status, 'PUBLISHED'),
                    archived_at = COALESCE(archived_at, now()),
                    updated_at = now()
                WHERE id = ?
                """, id);
        if (questionBankAggregationService != null) {
            questionBankAggregationService.markSourceOrphaned(
                    com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_GRAMMAR_TOPIC,
                    id);
        }
    }

    @Transactional
    public void archiveTopic(String id) {
        lockGrammarHierarchy();
        String status = findTopicStatusForUpdate(id);
        if ("ARCHIVED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chủ điểm đã được lưu trữ.");
        }
        jdbc.update("UPDATE grammar_topics SET parent_topic_id = NULL, updated_at = now() WHERE parent_topic_id = ?", id);
        int rows = jdbc.update("""
                UPDATE grammar_topics
                SET archived_from_status = status, status = 'ARCHIVED', archived_at = now(), updated_at = now()
                WHERE id = ? AND status <> 'ARCHIVED'
                """, id);
        if (rows == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm: " + id);
        }
        if (questionBankAggregationService != null) {
            questionBankAggregationService.markSourceOrphaned(
                    com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_GRAMMAR_TOPIC,
                    id);
        }
    }

    @Transactional
    public GrammarTopic restoreTopic(String id) {
        lockGrammarHierarchy();
        jdbc.update("""
                UPDATE grammar_topics
                SET deleted_at = NULL,
                    parent_topic_id = COALESCE(parent_topic_id, original_parent_id),
                    original_parent_id = NULL,
                    updated_at = now()
                WHERE id = ?
                """, id);
        int rows = jdbc.update("""
                UPDATE grammar_topics
                SET status = COALESCE(NULLIF(archived_from_status, 'ARCHIVED'), 'DRAFT'),
                    archived_from_status = NULL, archived_at = NULL, updated_at = now()
                WHERE id = ? AND status = 'ARCHIVED'
                """, id);
        if (rows == 0) {
            String status = findTopicStatus(id);
            if (status == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm: " + id);
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Chủ điểm chưa được lưu trữ.");
        }
        GrammarTopic restored = getTopic(id, null);
        publishGrammarQuestionBankAggregation(id, restored.title());
        return restored;
    }

    @Transactional
    public GrammarTopic addQuestion(String topicId, Map<String, Object> question) {
        GrammarTopic topic = getTopic(topicId, null);
        validateQuestion(question);
        List<Map<String, Object>> currentQuestions = new ArrayList<>(topic.questions());
        if (!question.containsKey("id") || question.get("id") == null || question.get("id").toString().isBlank()) {
            question.put("id", topicId + "-q-" + UUID.randomUUID());
        }
        currentQuestions.add(question);
        String questionsJson = toJsonString(currentQuestions);

        jdbc.update("UPDATE grammar_topics SET questions = ?::jsonb, updated_at = now() WHERE id = ?", questionsJson, topicId);
        publishGrammarTopicVocabExtraction(topicId, topic.title());
        publishGrammarQuestionBankAggregation(topicId, topic.title());
        return getTopic(topicId, null);
    }

    @Transactional
    public GrammarTopic updateQuestion(String topicId, String questionId, Map<String, Object> question) {
        GrammarTopic topic = getTopic(topicId, null);
        validateQuestion(question);
        List<Map<String, Object>> currentQuestions = new ArrayList<>(topic.questions());
        int questionIndex = -1;
        for (int i = 0; i < currentQuestions.size(); i++) {
            if (questionId.equals(String.valueOf(currentQuestions.get(i).get("id")))) {
                questionIndex = i;
                break;
            }
        }
        if (questionIndex < 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy câu hỏi: " + questionId);
        }

        Map<String, Object> updatedQuestion = new java.util.LinkedHashMap<>(currentQuestions.get(questionIndex));
        updatedQuestion.putAll(question);
        updatedQuestion.put("id", questionId);
        currentQuestions.set(questionIndex, updatedQuestion);
        jdbc.update("UPDATE grammar_topics SET questions = ?::jsonb, updated_at = now() WHERE id = ?",
                toJsonString(currentQuestions), topicId);
        publishGrammarTopicVocabExtraction(topicId, topic.title());
        publishGrammarQuestionBankAggregation(topicId, topic.title());
        return getTopic(topicId, null);
    }

    @Transactional
    public GrammarTopic deleteQuestion(String topicId, String questionId) {
        GrammarTopic topic = getTopic(topicId, null);
        List<Map<String, Object>> currentQuestions = new ArrayList<>(topic.questions());
        if ("PUBLISHED".equals(topic.status()) && currentQuestions.size() == 1
                && !hasChildTopics(topicId) && !hasLinkedToeicQuestions(topicId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể xóa câu hỏi cuối cùng của chủ điểm đang phát hành. Hãy chuyển chủ điểm về bản nháp trước.");
        }
        boolean removed = currentQuestions.removeIf(question ->
                questionId.equals(String.valueOf(question.get("id"))));
        if (!removed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy câu hỏi: " + questionId);
        }
        jdbc.update("UPDATE grammar_topics SET questions = ?::jsonb, updated_at = now() WHERE id = ?",
                toJsonString(currentQuestions), topicId);
        publishGrammarTopicVocabExtraction(topicId, topic.title());
        publishGrammarQuestionBankAggregation(topicId, topic.title());
        return getTopic(topicId, null);
    }

    private void validateQuestion(Map<String, Object> question) {
        if (question == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dữ liệu câu hỏi không hợp lệ.");
        }
        Object questionText = question.get("questionText");
        if (questionText == null || questionText.toString().isBlank()) {
            questionText = question.get("question");
        }
        if (questionText == null || questionText.toString().isBlank()) {
            questionText = question.get("stem");
        }
        String explanation = questionExplanation(question);
        Object correctAnswer = question.get("correctAnswer");
        Object options = question.get("options");
        if (questionText == null || questionText.toString().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nội dung câu hỏi là bắt buộc.");
        }
        if (!(options instanceof Map<?, ?> optionMap)
                || List.of("A", "B", "C", "D").stream()
                        .anyMatch(key -> optionMap.get(key) == null || optionMap.get(key).toString().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần nhập đầy đủ phương án A, B, C và D.");
        }
        if (correctAnswer == null
                || !List.of("A", "B", "C", "D").contains(correctAnswer.toString().toUpperCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Đáp án đúng phải là A, B, C hoặc D.");
        }
        if (explanation.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giải thích câu hỏi là bắt buộc.");
        }
        Object part = question.get("part");
        if (part == null || !List.of("PART_5", "PART_6", "PART_7", "Part 5", "Part 6", "Part 7")
                .contains(part.toString())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Phần thi phải là Part 5, Part 6 hoặc Part 7.");
        }
    }

    private String questionExplanation(Map<String, Object> question) {
        return firstNonBlank(
                stringValue(question.get("explanation")),
                stringValue(question.get("solutionMethod")));
    }

    private String normalizeBritishCouncilUrl(String sourceUrl) {
        if (sourceUrl == null || sourceUrl.isBlank()) return null;
        try {
            java.net.URI uri = java.net.URI.create(sourceUrl.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !"learnenglish.britishcouncil.org".equalsIgnoreCase(uri.getHost())
                    || uri.getUserInfo() != null
                    || uri.getPort() != -1 && uri.getPort() != 443) {
                throw new IllegalArgumentException();
            }
            return uri.toString();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Nguồn tham khảo phải là liên kết HTTPS thuộc learnenglish.britishcouncil.org.");
        }
    }

    @Transactional
    public void bulkUpdateStatus(List<String> ids, String status) {
        if (ids == null || ids.isEmpty()) return;
        if (!List.of("DRAFT", "IN_REVIEW", "PUBLISHED").contains(status)) {
            throw badRequest("Trạng thái chỉ có thể là bản nháp hoặc đã phát hành.");
        }
        if ("PUBLISHED".equals(status)) {
            for (String id : ids) {
                String existingStatus = findTopicStatus(id);
                if (existingStatus == null) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm: " + id);
                }
                if ("ARCHIVED".equals(existingStatus)) continue;
                GrammarTopic topic = getTopic(id, null);
                validatePublishableTopic(status, topic.questions(), id);
            }
        }
        for (String id : ids) {
            jdbc.update("UPDATE grammar_topics SET status = ?, updated_at = now() WHERE id = ? AND status <> 'ARCHIVED'", status, id);
            String title = jdbc.query(
                    "SELECT title FROM grammar_topics WHERE id = ? AND status <> 'ARCHIVED'",
                    rs -> rs.next() ? rs.getString("title") : null, id);
            if (title != null) {
                publishGrammarQuestionBankAggregation(id, title);
            }
        }
    }

    @Transactional
    public void returnTopicToDraft(String id) {
        String currentStatus = findTopicStatusForUpdate(id);
        if ("ARCHIVED".equals(currentStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Không thể chuyển chủ điểm đã lưu trữ về bản nháp. Hãy khôi phục trước.");
        }
        jdbc.update("UPDATE grammar_topics SET status = 'DRAFT', updated_at = now() WHERE id = ?", id);
        String title = jdbc.query("SELECT title FROM grammar_topics WHERE id = ?", rs -> rs.next() ? rs.getString("title") : null, id);
        publishGrammarQuestionBankAggregation(id, title);
    }

    private void validatePublishableTopic(String status, List<Map<String, Object>> questions, String topicId) {
        if (!"PUBLISHED".equals(status)) return;
        if ((questions == null || questions.isEmpty())
                && !hasChildTopics(topicId) && !hasLinkedToeicQuestions(topicId)) {
            throw badRequest("Chủ điểm chưa có câu hỏi. Hãy thêm ít nhất một câu hỏi trước khi phát hành.");
        }
        Integer minQuestions = jdbc.queryForObject("""
                SELECT COALESCE(
                    (SELECT min_questions_to_publish FROM grammar_learning_config WHERE topic_id = ?),
                    (SELECT min_questions_to_publish FROM grammar_learning_config WHERE topic_id IS NULL),
                    10
                )
                """, Integer.class, topicId);
        int questionCount = questions == null ? 0 : questions.size();
        if (questionCount < (minQuestions == null ? 10 : minQuestions)
                && !hasChildTopics(topicId) && !hasLinkedToeicQuestions(topicId)) {
            throw badRequest("Chủ điểm lá cần ít nhất " + minQuestions + " câu hỏi để phát hành.");
        }
        if (questions != null) {
            for (Map<String, Object> question : questions) {
                validateQuestion(question);
                String explanation = questionExplanation(question);
                if (explanation.length() < 20) {
                    throw badRequest("Câu hỏi cần giải thích ít nhất 20 ký tự trước khi phát hành.");
                }
                String sourceType = String.valueOf(question.getOrDefault("sourceType", "UNKNOWN")).toUpperCase();
                String reviewerId = String.valueOf(question.getOrDefault("reviewerId", ""));
                if (List.of("AI_ASSISTED", "IMPORTED").contains(sourceType)
                        && reviewerId.isBlank()) {
                    throw badRequest("Câu AI/nhập ngoài phải có người duyệt trước khi phát hành.");
                }
                if ("LICENSED".equals(sourceType)
                        && String.valueOf(question.getOrDefault("licenseNote", "")).isBlank()) {
                    throw badRequest("Câu có nguồn LICENSED phải khai báo license_note.");
                }
            }
        }
        if (topicId != null) {
            List<String> parts = jdbc.queryForList(
                    "SELECT value FROM jsonb_array_elements_text(COALESCE((SELECT toeic_parts FROM grammar_topics WHERE id = ?), '[]'::jsonb)) value",
                    String.class, topicId);
            if (parts.contains("Part 6") || parts.contains("Part 7") || parts.contains("6") || parts.contains("7")) {
                Integer passages = jdbc.queryForObject("""
                        SELECT count(*) FROM grammar_question_passage qp
                        JOIN grammar_topics g ON g.id = ?
                        WHERE qp.question_id IN (
                            SELECT question_value
                            FROM jsonb_array_elements(COALESCE(g.questions, '[]'::jsonb))
                            CROSS JOIN LATERAL jsonb_extract_path_text(value, 'id') AS question_value
                        )
                        """, Integer.class, topicId);
                if (passages == null || passages == 0) {
                    throw badRequest("Câu Part 6/7 phải được gắn đoạn văn trước khi phát hành.");
                }
            }
        }
    }

    private boolean hasChildTopics(String topicId) {
        return Boolean.TRUE.equals(jdbc.query(
                "SELECT EXISTS(SELECT 1 FROM grammar_topics WHERE parent_topic_id = ?)",
                rs -> rs.next() && rs.getBoolean(1), topicId));
    }

    private boolean hasLinkedToeicQuestions(String topicId) {
        return Boolean.TRUE.equals(jdbc.query(
                "SELECT EXISTS(SELECT 1 FROM grammar_topic_questions WHERE topic_id = ?)",
                rs -> rs.next() && rs.getBoolean(1), topicId));
    }

    @Transactional
    public void bulkDelete(List<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        lockGrammarHierarchy();
        for (String id : ids) {
            TopicLifecycleImpact impact = loadTopicLifecycleImpact(id);
            if ("ARCHIVED".equals(impact.status())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể xóa chủ điểm đã lưu trữ bằng thao tác hàng loạt. Hãy khôi phục trước.");
            }
            if (impact.childCount() > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể xóa hàng loạt chủ điểm đang có con. Hãy dùng thao tác xóa riêng để chọn cách chuyển con.");
            }
            if (impact.userProgressCount() > 0 || impact.wordFamilyLinkCount() > 0
                    || impact.toeicQuestionLinkCount() > 0 || impact.learningPathLinkCount() > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể xóa hàng loạt vì có dữ liệu liên kết. Hãy lưu trữ chủ điểm để bảo toàn dữ liệu.");
            }
            if (vocabularyExtractionService != null) {
                vocabularyExtractionService.markSourceOrphaned(VocabularyExtractionService.SOURCE_GRAMMAR_TOPIC, id);
            }
            if (questionBankAggregationService != null) {
                questionBankAggregationService.markSourceOrphaned(
                        com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_GRAMMAR_TOPIC, id);
            }
            jdbc.update("DELETE FROM grammar_topics WHERE id = ?", id);
        }
    }

    @Transactional
    public GrammarAttemptResult saveAttempt(UUID userId, SaveGrammarAttemptRequest request) {
        if (userId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if (request == null || isBlank(request.topicId()) || isBlank(request.questionId())
                || isBlank(request.clientEventId())) {
            throw badRequest("Thiếu topicId, questionId hoặc clientEventId.");
        }
        Integer topicCount = jdbc.queryForObject(
                "SELECT count(*) FROM grammar_topics WHERE id = ?", Integer.class, request.topicId());
        if (topicCount == null || topicCount == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm.");
        }

        Integer existing = jdbc.queryForObject(
                "SELECT count(*) FROM grammar_attempt WHERE user_id = ? AND client_event_id = ?",
                Integer.class, userId, request.clientEventId());
        if (existing != null && existing > 0) {
            return calculateAttemptResult(userId, request.topicId(), request.questionId());
        }

        JsonNode question = findQuestion(request.topicId(), request.questionId());
        if (question == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy câu hỏi.");
        String correct = question.path("correctAnswer").asText("");
        boolean isCorrect = !correct.isBlank()
                && correct.equalsIgnoreCase(request.selectedOption());
        String mode = normalizeAttemptMode(request.mode());
        int attemptNo = jdbc.queryForObject(
                "SELECT count(*) FROM grammar_attempt WHERE user_id = ? AND question_id = ?",
                Integer.class, userId, request.questionId()) + 1;

        try {
            jdbc.update("""
                    INSERT INTO grammar_attempt
                    (user_id, question_id, topic_id, selected_option, is_correct, attempt_no, mode, time_spent_ms, client_event_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, userId, request.questionId(), request.topicId(), request.selectedOption(),
                    isCorrect, attemptNo, mode, Math.max(0, request.timeSpentMs()), request.clientEventId());
        } catch (DataIntegrityViolationException exception) {
            return calculateAttemptResult(userId, request.topicId(), request.questionId());
        }

        updateDerivedProgress(userId, request.topicId());
        updateReviewSchedule(userId, request.questionId(), isCorrect);
        return calculateAttemptResult(userId, request.topicId(), request.questionId());
    }

    public Map<String, Object> getResumeIndex(UUID userId, String topicId) {
        if (userId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        List<String> rawQuestions = jdbc.query(
                "SELECT COALESCE(questions::text, '[]') FROM grammar_topics WHERE id = ?",
                (rs, rowNum) -> rs.getString(1), topicId);
        if (rawQuestions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm.");
        List<String> answered = jdbc.query(
                "SELECT DISTINCT question_id FROM grammar_attempt WHERE user_id = ? AND topic_id = ?",
                (rs, rowNum) -> rs.getString(1), userId, topicId);
        Set<String> answeredSet = new java.util.HashSet<>(answered);
        try {
            JsonNode questions = objectMapper.readTree(rawQuestions.get(0));
            if (questions.isArray()) {
                for (int index = 0; index < questions.size(); index++) {
                    String id = questions.get(index).path("id").asText("");
                    if (!id.isBlank() && !answeredSet.contains(id)) {
                        return Map.of("startIndex", index, "answeredQuestions", answeredSet.size());
                    }
                }
            }
        } catch (Exception exception) {
            throw badRequest("Dữ liệu câu hỏi ngữ pháp không hợp lệ.");
        }
        return Map.of("startIndex", 0, "answeredQuestions", answeredSet.size());
    }

    private JsonNode findQuestion(String topicId, String questionId) {
        List<String> rawQuestions = jdbc.query(
                "SELECT COALESCE(questions::text, '[]') FROM grammar_topics WHERE id = ?",
                (rs, rowNum) -> rs.getString(1), topicId);
        if (rawQuestions.isEmpty()) return null;
        try {
            JsonNode questions = objectMapper.readTree(rawQuestions.get(0));
            if (questions.isArray()) {
                for (JsonNode question : questions) {
                    if (questionId.equals(question.path("id").asText(""))) return question;
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private void updateDerivedProgress(UUID userId, String topicId) {
        Integer total = jdbc.queryForObject(
                "SELECT COALESCE(jsonb_array_length(questions), 0) FROM grammar_topics WHERE id = ?",
                Integer.class, topicId);
        Integer answered = jdbc.queryForObject(
                "SELECT count(DISTINCT question_id) FROM grammar_attempt WHERE user_id = ? AND topic_id = ?",
                Integer.class, userId, topicId);
        Double firstAccuracy = jdbc.queryForObject("""
                SELECT COALESCE(AVG(CASE WHEN first_attempt.is_correct THEN 1.0 ELSE 0.0 END), 0)
                FROM (
                    SELECT DISTINCT ON (question_id) is_correct
                    FROM grammar_attempt
                    WHERE user_id = ? AND topic_id = ?
                    ORDER BY question_id, created_at ASC, id ASC
                ) first_attempt
                """, Double.class, userId, topicId);
        Integer threshold = jdbc.queryForObject("""
                SELECT COALESCE(
                    (SELECT pass_threshold FROM grammar_learning_config WHERE topic_id = ?),
                    (SELECT pass_threshold FROM grammar_learning_config WHERE topic_id IS NULL),
                    80
                )
                """, Integer.class, topicId);
        String status = total != null && answered != null && answered >= total
                && firstAccuracy != null && firstAccuracy * 100 >= threshold
                ? "COMPLETED" : "IN_PROGRESS";
        jdbc.update("""
                INSERT INTO user_grammar_progress
                (user_id, topic_id, completed_questions, total_questions, status, updated_at)
                VALUES (?, ?, ?, ?, ?, now())
                ON CONFLICT (user_id, topic_id) DO UPDATE SET
                    completed_questions = EXCLUDED.completed_questions,
                    total_questions = EXCLUDED.total_questions,
                    status = EXCLUDED.status,
                    updated_at = now()
                """, userId, topicId, answered == null ? 0 : answered,
                total == null ? 0 : total, status);
    }

    private GrammarAttemptResult calculateAttemptResult(UUID userId, String topicId, String questionId) {
        Boolean current = jdbc.query(
                "SELECT is_correct FROM grammar_attempt WHERE user_id = ? AND question_id = ? ORDER BY created_at DESC, id DESC LIMIT 1",
                rs -> rs.next() ? rs.getBoolean("is_correct") : null,
                userId, questionId);
        Integer answered = jdbc.queryForObject(
                "SELECT count(DISTINCT question_id) FROM grammar_attempt WHERE user_id = ? AND topic_id = ?",
                Integer.class, userId, topicId);
        Integer total = jdbc.queryForObject(
                "SELECT COALESCE(jsonb_array_length(questions), 0) FROM grammar_topics WHERE id = ?",
                Integer.class, topicId);
        Double firstAccuracy = jdbc.queryForObject("""
                SELECT COALESCE(AVG(CASE WHEN first_attempt.is_correct THEN 1.0 ELSE 0.0 END), 0)
                FROM (
                    SELECT DISTINCT ON (question_id) is_correct
                    FROM grammar_attempt
                    WHERE user_id = ? AND topic_id = ?
                    ORDER BY question_id, created_at ASC, id ASC
                ) first_attempt
                """, Double.class, userId, topicId);
        return new GrammarAttemptResult(
                Boolean.TRUE.equals(current),
                answered == null ? 0 : answered,
                total == null ? 0 : total,
                firstAccuracy == null ? 0.0 : firstAccuracy);
    }

    private void updateReviewSchedule(UUID userId, String questionId, boolean isCorrect) {
        Integer initialDays = jdbc.queryForObject("""
                SELECT COALESCE(
                    (SELECT srs_initial_days FROM grammar_learning_config
                     WHERE topic_id = (SELECT topic_id FROM grammar_attempt WHERE user_id = ? AND question_id = ? ORDER BY created_at DESC LIMIT 1)),
                    (SELECT srs_initial_days FROM grammar_learning_config WHERE topic_id IS NULL),
                    3
                )
                """, Integer.class, userId, questionId);
        List<Map<String, Object>> currentRows = jdbc.queryForList(
                "SELECT interval_days, ease, streak FROM grammar_review_schedule WHERE user_id = ? AND question_id = ?",
                userId, questionId);
        Map<String, Object> current = currentRows.isEmpty() ? Collections.emptyMap() : currentRows.get(0);
        int interval = current.isEmpty()
                ? (initialDays == null ? 3 : initialDays)
                : isCorrect
                    ? Math.max(1, ((Number) current.get("interval_days")).intValue() * 2)
                    : 1;
        double ease = current.isEmpty() ? 2.5 : ((Number) current.get("ease")).doubleValue();
        ease = isCorrect ? Math.min(3.0, ease + 0.05) : Math.max(1.3, ease - 0.2);
        int streak = isCorrect
                ? (current.isEmpty() ? 1 : ((Number) current.get("streak")).intValue() + 1)
                : 0;
        jdbc.update("""
                INSERT INTO grammar_review_schedule
                (user_id, question_id, due_at, interval_days, ease, streak, last_result, updated_at)
                VALUES (?, ?, now() + (? * INTERVAL '1 day'), ?, ?, ?, ?, now())
                ON CONFLICT (user_id, question_id) DO UPDATE SET
                    due_at = now() + (EXCLUDED.interval_days * INTERVAL '1 day'),
                    interval_days = EXCLUDED.interval_days,
                    ease = EXCLUDED.ease,
                    streak = EXCLUDED.streak,
                    last_result = EXCLUDED.last_result,
                    updated_at = now()
                """, userId, questionId, interval, interval, ease, streak, isCorrect);
    }

    private String normalizeAttemptMode(String mode) {
        if (mode == null) return "PRACTICE";
        return switch (mode.toUpperCase(Locale.ROOT)) {
            case "RETRY_WRONG", "EXAM", "REVIEW", "MIXED" -> mode.toUpperCase(Locale.ROOT);
            default -> "PRACTICE";
        };
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public GrammarLearningConfig getLearningConfig(String topicId) {
        List<GrammarLearningConfig> rows = jdbc.query("""
                SELECT pass_threshold, srs_initial_days, shuffle_questions, shuffle_options,
                       show_explanation_immediately, exam_mode, min_questions_to_publish,
                       mastery_streak, mastery_min_gap_days, difficulty_low_threshold,
                       report_auto_hide_threshold, behavior_retention_days
                FROM grammar_learning_config
                WHERE topic_id IS NOT DISTINCT FROM CAST(? AS VARCHAR)
                """, (rs, rowNum) -> new GrammarLearningConfig(
                        rs.getInt("pass_threshold"),
                        rs.getInt("srs_initial_days"),
                        rs.getBoolean("shuffle_questions"),
                        rs.getBoolean("shuffle_options"),
                        rs.getBoolean("show_explanation_immediately"),
                        rs.getBoolean("exam_mode"),
                        rs.getInt("min_questions_to_publish"),
                        rs.getInt("mastery_streak"),
                        rs.getInt("mastery_min_gap_days"),
                        rs.getDouble("difficulty_low_threshold"),
                        rs.getInt("report_auto_hide_threshold"),
                        rs.getInt("behavior_retention_days")),
                topicId);
        if (!rows.isEmpty()) return rows.get(0);

        if (topicId != null && !topicId.isBlank()) {
            List<GrammarLearningConfig> inherited = jdbc.query("""
                    SELECT pass_threshold, srs_initial_days, shuffle_questions, shuffle_options,
                           show_explanation_immediately, exam_mode, min_questions_to_publish,
                           mastery_streak, mastery_min_gap_days, difficulty_low_threshold,
                           report_auto_hide_threshold, behavior_retention_days
                    FROM grammar_learning_config WHERE topic_id IS NULL
                    """, (rs, rowNum) -> mapLearningConfig(rs));
            if (!inherited.isEmpty()) return inherited.get(0);
        }
        return new GrammarLearningConfig(80, 3, true, true, true, false, 10, 3, 2, 0.40, 3, 365);
    }

    @Transactional
    public GrammarLearningConfig putLearningConfig(String topicId, GrammarLearningConfig config, UUID actorId) {
        if (config == null) throw badRequest("Thiếu cấu hình.");
        if (topicId != null && !topicId.isBlank()
                && jdbc.queryForObject("SELECT count(*) FROM grammar_topics WHERE id = ?", Integer.class, topicId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm.");
        }
        jdbc.update("""
                INSERT INTO grammar_learning_config
                (topic_id, pass_threshold, srs_initial_days, shuffle_questions, shuffle_options,
                 show_explanation_immediately, exam_mode, min_questions_to_publish, mastery_streak,
                 mastery_min_gap_days, difficulty_low_threshold, report_auto_hide_threshold,
                 behavior_retention_days, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                ON CONFLICT (topic_id) DO UPDATE SET
                 pass_threshold = EXCLUDED.pass_threshold,
                 srs_initial_days = EXCLUDED.srs_initial_days,
                 shuffle_questions = EXCLUDED.shuffle_questions,
                 shuffle_options = EXCLUDED.shuffle_options,
                 show_explanation_immediately = EXCLUDED.show_explanation_immediately,
                 exam_mode = EXCLUDED.exam_mode,
                 min_questions_to_publish = EXCLUDED.min_questions_to_publish,
                 mastery_streak = EXCLUDED.mastery_streak,
                 mastery_min_gap_days = EXCLUDED.mastery_min_gap_days,
                 difficulty_low_threshold = EXCLUDED.difficulty_low_threshold,
                 report_auto_hide_threshold = EXCLUDED.report_auto_hide_threshold,
                 behavior_retention_days = EXCLUDED.behavior_retention_days,
                 updated_at = now()
                """, topicId, config.passThreshold(), config.srsInitialDays(), config.shuffleQuestions(),
                config.shuffleOptions(), config.showExplanationImmediately(), config.examMode(),
                config.minQuestionsToPublish(), config.masteryStreak(), config.masteryMinGapDays(),
                config.difficultyLowThreshold(), config.reportAutoHideThreshold(), config.behaviorRetentionDays());
        jdbc.update("""
                INSERT INTO grammar_audit_log(actor_id, action, entity_type, entity_id, before_json, after_json)
                VALUES (?, 'UPDATE_CONFIG', 'GRAMMAR_CONFIG', ?, NULL, ?::jsonb)
                """, actorId, topicId == null ? "GLOBAL" : topicId,
                toJsonString(config));
        return getLearningConfig(topicId);
    }

    private GrammarLearningConfig mapLearningConfig(ResultSet rs) throws SQLException {
        return new GrammarLearningConfig(
                rs.getInt("pass_threshold"), rs.getInt("srs_initial_days"),
                rs.getBoolean("shuffle_questions"), rs.getBoolean("shuffle_options"),
                rs.getBoolean("show_explanation_immediately"), rs.getBoolean("exam_mode"),
                rs.getInt("min_questions_to_publish"), rs.getInt("mastery_streak"),
                rs.getInt("mastery_min_gap_days"), rs.getDouble("difficulty_low_threshold"),
                rs.getInt("report_auto_hide_threshold"), rs.getInt("behavior_retention_days"));
    }

    @Transactional
    public void syncFromImportItem(JsonNode data) {
        lockGrammarHierarchy();
        if (data == null) return;
        String title = data.path("title").asText("").trim();
        if (title.isBlank()) return;

        String englishTitle = data.has("englishTitle") && !data.path("englishTitle").asText("").isBlank()
                ? data.path("englishTitle").asText("").trim()
                : title;
        String rawPart = data.path("part").asText("Part 5").trim();
        String part = formatPart(rawPart);
        String rawTargetScore = data.has("targetScore") && !data.path("targetScore").asText("").isBlank()
                ? data.path("targetScore").asText().trim()
                : data.path("level").asText("350-500").trim();
        String targetScore = normalizeTargetScore(rawTargetScore);
        String status = data.path("status").asText("PUBLISHED").trim().toUpperCase(Locale.ROOT);
        if (!List.of("DRAFT", "IN_REVIEW", "PUBLISHED").contains(status)) {
            throw badRequest("Trạng thái chủ điểm nhập vào không hợp lệ.");
        }
        String summary = data.has("summary") && !data.path("summary").asText("").isBlank()
                ? data.path("summary").asText().trim()
                : data.path("explanation").asText("").trim();
        String formula = data.has("formula") && !data.path("formula").asText("").isBlank()
                ? data.path("formula").asText().trim()
                : data.path("rule").asText("").trim().equals(data.path("coreTheory").asText("").trim())
                        ? ""
                        : data.path("rule").asText("").trim();

        String code = data.has("code") && !data.path("code").asText("").isBlank()
                ? data.path("code").asText("").trim()
                : generateTopicCode(title);
        String signalWords = serializeImportedTextArray(data.get("signalWords"), data.get("signalClues"));
        String traps = serializeImportedTextArray(data.get("traps"), data.get("commonTraps"));
        String examples = formatExamples(data.get("examples"));
        String questions = serializeImportedQuestions(data.get("questions"), part);
        String grammarGroup = data.path("grammarGroup").asText("other").trim();
        String difficulty = data.path("difficulty").asText("MEDIUM").trim().toUpperCase(Locale.ROOT);
        String sourceNotes = data.path("sourceNotes").asText("");
        if (sourceNotes.length() > 3000) {
            throw badRequest("Ghi chú nguồn không được vượt quá 3.000 ký tự.");
        }
        JsonNode toeicPartsNode = data.get("toeicParts");
        String toeicParts = toeicPartsNode != null && toeicPartsNode.isArray()
                ? toeicPartsNode.toString()
                : objectMapper.createArrayNode().add(part).toString();
        String theory = serializeImportedTheory(data);
        String metadata = data.has("metadata") && data.path("metadata").isObject()
                ? data.path("metadata").toString() : "{}";
        String parentTopicId = resolveImportParent(data);
        String wordFamilyWordsJson = data.has("wordFamilyWords") && data.path("wordFamilyWords").isArray()
                ? data.path("wordFamilyWords").toString() : null;
        if (hasStructuredTopicFields(data)) {
            List<String> topicParts = toeicPartsNode != null && toeicPartsNode.isArray()
                    ? convertImportValue(toeicPartsNode, new TypeReference<List<String>>() {},
                            "Danh sách Part TOEIC không hợp lệ.")
                    : List.of(part);
            Map<String, String> theoryFields = data.path("theory").isObject()
                    ? convertImportValue(data.path("theory"), new TypeReference<Map<String, String>>() {},
                            "Nội dung lý thuyết không hợp lệ.")
                    : Map.of();
            Map<String, Object> metadataFields = data.path("metadata").isObject()
                    ? convertImportValue(data.path("metadata"), new TypeReference<Map<String, Object>>() {},
                            "Metadata ngữ pháp không hợp lệ.")
                    : Map.of();
            List<Map<String, Object>> exampleFields = data.path("examples").isArray()
                    ? convertImportValue(data.path("examples"), new TypeReference<List<Map<String, Object>>>() {},
                            "Danh sách ví dụ không hợp lệ.")
                    : List.of();
            List<Map<String, Object>> wordFamilyWords = data.path("wordFamilyWords").isArray()
                    ? readWordFamilyWords(data.path("wordFamilyWords")) : List.of();
            validateTopic(title, englishTitle, part, targetScore, status, summary, formula, grammarGroup,
                    parentTopicId, difficulty, topicParts, theoryFields, metadataFields, exampleFields,
                    wordFamilyWords);
        } else {
            validateGrammarGroup(grammarGroup);
        }

        List<String> existing = jdbc.query(
                "SELECT id FROM grammar_topics WHERE code = ? OR LOWER(title) = LOWER(?) "
                        + "ORDER BY CASE WHEN code = ? THEN 0 ELSE 1 END LIMIT 1",
                (rs, rowNum) -> rs.getString("id"),
                code, title, code);

        if (!existing.isEmpty()) {
            String topicId = existing.get(0);
            String existingStatus = findTopicStatus(topicId);
            if ("ARCHIVED".equals(existingStatus)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Không thể ghi đè chủ điểm đã lưu trữ bằng dữ liệu nhập. Hãy khôi phục trước.");
            }
            validateNoParentCycle(topicId, parentTopicId);
            String updateSql = """
                    UPDATE grammar_topics SET
                        title = ?,
                        english_title = COALESCE(?, english_title),
                        part = ?,
                        target_score = ?,
                        status = ?,
                        summary = ?,
                        formula = ?,
                        signal_words = ?::jsonb,
                        traps = ?::jsonb,
                        examples = ?::jsonb,
                        questions = CASE WHEN ?::jsonb != '[]'::jsonb THEN ?::jsonb ELSE questions END,
                        grammar_group = CASE WHEN ? THEN ? ELSE grammar_group END,
                        parent_topic_id = CASE WHEN ? THEN ? ELSE parent_topic_id END,
                        toeic_parts = CASE WHEN ? THEN ?::jsonb ELSE toeic_parts END,
                        difficulty = CASE WHEN ? THEN ? ELSE difficulty END,
                        theory = CASE WHEN ? THEN ?::jsonb ELSE theory END,
                        metadata = CASE WHEN ? THEN ?::jsonb ELSE metadata END,
                        source_notes = CASE WHEN ? THEN ? ELSE source_notes END,
                        updated_at = now()
                    WHERE id = ?
                    """;
            jdbc.update(updateSql, title, englishTitle, part, targetScore, status, summary, formula,
                    signalWords, traps, examples, questions, questions,
                    data.has("grammarGroup"), grammarGroup,
                    data.has("parentTitleVi") || data.has("parentTopicId"), parentTopicId,
                    data.has("toeicParts"), toeicParts,
                    data.has("difficulty"), difficulty,
                    data.has("theory") || hasImportedTheoryFields(data), theory,
                    data.has("metadata"), metadata,
                    data.has("sourceNotes"), sourceNotes, topicId);
            if (wordFamilyWordsJson != null) {
                syncWordFamilyWords(topicId, readWordFamilyWords(data.path("wordFamilyWords")));
            }
            publishGrammarTopicVocabExtraction(topicId, title);
            publishGrammarQuestionBankAggregation(topicId, title);
        } else {
            Integer maxOrder = jdbc.queryForObject(
                    "SELECT COALESCE(MAX(order_index) + 1, 0) FROM grammar_topics", Integer.class);
            int orderIndex = maxOrder != null ? maxOrder : 0;
            String topicId = "g-" + slugify(code) + "-" + UUID.randomUUID().toString().substring(0, 8);
            String insertSql = """
                    INSERT INTO grammar_topics (
                        id, code, title, english_title, part, target_score, status, summary, formula,
                        signal_words, traps, examples, questions, order_index, grammar_group,
                        parent_topic_id, toeic_parts, difficulty, theory, metadata, source_notes,
                        created_at, updated_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb, ?,
                            ?, ?, ?::jsonb, ?, ?::jsonb, ?::jsonb, ?, now(), now())
                    """;
            jdbc.update(insertSql, topicId, code, title, englishTitle, part, targetScore, status, summary,
                    formula, signalWords, traps, examples, questions, orderIndex, grammarGroup,
                    parentTopicId, toeicParts, difficulty, theory, metadata, sourceNotes);
            if (wordFamilyWordsJson != null) {
                syncWordFamilyWords(topicId, readWordFamilyWords(data.path("wordFamilyWords")));
            }
            publishGrammarTopicVocabExtraction(topicId, title);
            publishGrammarQuestionBankAggregation(topicId, title);
        }
    }

    private void publishGrammarQuestionBankAggregation(String topicId, String title) {
        if (eventPublisher == null || questionBankAggregationService == null || topicId == null || topicId.isBlank()) {
            return;
        }
        List<com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SourceQuestion> qbQuestions =
                questionBankAggregationService.extractGrammarQuestionsFromTopic(topicId);
        if (qbQuestions.isEmpty()) return;
        if (questionBankAggregationService.areSourceQuestionsUnchanged(
                com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_GRAMMAR_TOPIC,
                topicId, qbQuestions)) {
            return;
        }
        eventPublisher.publishEvent(new com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationRequestedEvent(
                com.toeic.ai.toeic_api.questionbank.QuestionBankAggregationService.SOURCE_GRAMMAR_TOPIC,
                topicId,
                title,
                qbQuestions
        ));
    }

    private void publishGrammarTopicVocabExtraction(String topicId, String title) {
        if (eventPublisher == null || vocabularyExtractionService == null || topicId == null || topicId.isBlank()) {
            return;
        }
        vocabularyExtractionService.updateSourceTitleIfUnlocked(
                VocabularyExtractionService.SOURCE_GRAMMAR_TOPIC, topicId, title);
        List<String> wordIds = jdbc.queryForList(
                "SELECT vocabulary_item_id FROM grammar_topic_vocabulary_words WHERE topic_id = ? ORDER BY order_index",
                String.class, topicId);
        List<VocabularyExtractionService.ExtractedWord> extracted = new ArrayList<>();
        List<String> qJsonList = jdbc.query(
                "SELECT questions::text FROM grammar_topics WHERE id = ?",
                (rs, rowNum) -> rs.getString(1), topicId);
        if (!qJsonList.isEmpty() && qJsonList.getFirst() != null) {
            try {
                JsonNode qArr = objectMapper.readTree(qJsonList.getFirst());
                if (qArr.isArray()) {
                    for (JsonNode q : qArr) {
                        JsonNode vocabNode = q.path("vocabList");
                        if (vocabNode.isArray()) {
                            List<Map<String, Object>> vocabMaps = objectMapper.convertValue(
                                    vocabNode, new TypeReference<List<Map<String, Object>>>() {});
                            String context = q.path("questionText").asText(q.path("question").asText(""));
                            extracted.addAll(vocabularyExtractionService.extractFromMapList(vocabMaps, context));
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (!wordIds.isEmpty() || !extracted.isEmpty()) {
            eventPublisher.publishEvent(new VocabularyExtractionRequestedEvent(
                    VocabularyExtractionService.SOURCE_GRAMMAR_TOPIC,
                    topicId,
                    title,
                    extracted,
                    wordIds
            ));
        }
    }

    private boolean hasStructuredTopicFields(JsonNode data) {
        return data.has("grammarGroup") || data.has("parentTitleVi") || data.has("parentTopicId")
                || data.has("toeicParts") || data.has("difficulty") || data.has("status")
                || data.has("theory") || data.has("metadata") || data.has("wordFamilyWords");
    }

    private <T> T convertImportValue(JsonNode value, TypeReference<T> type, String errorMessage) {
        try {
            return objectMapper.convertValue(value, type);
        } catch (IllegalArgumentException exception) {
            throw badRequest(errorMessage);
        }
    }

    private String resolveImportParent(JsonNode data) {
        String parentTitle = data.path("parentTitleVi").asText("").trim();
        String parentTopicId = data.path("parentTopicId").asText("").trim();
        if (parentTitle.isBlank() && parentTopicId.isBlank()) return null;

        List<String> parents;
        if (!parentTopicId.isBlank()) {
            parents = jdbc.query("SELECT id FROM grammar_topics WHERE id = ?",
                    (rs, rowNum) -> rs.getString("id"), parentTopicId);
        } else {
            parents = jdbc.query("SELECT id FROM grammar_topics WHERE LOWER(TRIM(title)) = LOWER(TRIM(?))",
                    (rs, rowNum) -> rs.getString("id"), parentTitle);
        }
        if (parents.isEmpty()) {
            throw badRequest("Không tìm thấy chủ điểm cha trong file nhập: "
                    + (parentTitle.isBlank() ? parentTopicId : parentTitle));
        }
        if (parents.size() > 1) {
            throw badRequest("Tên chủ điểm cha bị trùng, không thể xác định duy nhất: " + parentTitle);
        }
        String resolvedId = parents.getFirst();
        if ("ARCHIVED".equals(findTopicStatus(resolvedId))) {
            throw badRequest("Không thể gắn chủ điểm con mới vào chủ điểm cha đã lưu trữ.");
        }
        if (!parentTopicId.isBlank() && !parentTitle.isBlank()) {
            Boolean titleMatches = jdbc.query(
                    "SELECT EXISTS(SELECT 1 FROM grammar_topics WHERE id = ? AND LOWER(TRIM(title)) = LOWER(TRIM(?)))",
                    rs -> rs.next() && rs.getBoolean(1), resolvedId, parentTitle);
            if (!Boolean.TRUE.equals(titleMatches)) {
                throw badRequest("Mã chủ điểm cha và tên chủ điểm cha không khớp.");
            }
        }
        return resolvedId;
    }

    private List<Map<String, Object>> readWordFamilyWords(JsonNode words) {
        try {
            return objectMapper.convertValue(words, new TypeReference<List<Map<String, Object>>>() {});
        } catch (IllegalArgumentException exception) {
            throw badRequest("Liên kết Word Family không hợp lệ.");
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void syncPublishedImports() {
        try {
            List<String> publishedJson = jdbc.query(
                    "SELECT payload_json::text FROM imported_content WHERE content_type = 'GRAMMAR'",
                    (rs, rowNum) -> rs.getString(1));
            for (String json : publishedJson) {
                try {
                    JsonNode node = objectMapper.readTree(json);
                    syncFromImportItem(node);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private GrammarTopic mapTopicFull(ResultSet rs, int rowNum) throws SQLException {
        return new GrammarTopic(
                rs.getString("id"),
                rs.getString("code"),
                rs.getString("title"),
                rs.getString("english_title"),
                rs.getString("part"),
                rs.getString("target_score"),
                rs.getString("status"),
                rs.getString("summary"),
                rs.getString("formula"),
                rs.getString("source_url"),
                rs.getString("source_notes"),
                rs.getString("grammar_group"),
                rs.getString("parent_topic_id"),
                parseStringList(rs.getString("toeic_parts")),
                rs.getString("difficulty"),
                parseStringMap(rs.getString("theory")),
                parseObjectMap(rs.getString("metadata")),
                parseMapList(rs.getString("word_family_words")),
                parseStringList(rs.getString("signal_words")),
                parseStringList(rs.getString("traps")),
                parseMapList(rs.getString("examples")),
                parseMapList(rs.getString("questions")),
                rs.getInt("completed_questions"),
                rs.getInt("total_questions"),
                rs.getInt("linked_toeic_question_count"),
                rs.getString("user_status"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(),
                rs.getTimestamp("archived_at") == null ? null : rs.getTimestamp("archived_at").toInstant(),
                rs.getString("learning_status"),
                rs.getInt("due_count"),
                rs.getInt("wrong_count"),
                rs.getInt("saved_count"),
                rs.getString("resume_question_id"),
                rs.getBoolean("locked_soft"),
                parseStringList(rs.getString("prerequisite_names")),
                rs.getInt("weak_rule_count"),
                rs.getInt("mastery_percent")
        );
    }

    private TopicLifecycleImpact loadTopicLifecycleImpact(String id) {
        TopicLifecycleImpact impact = jdbc.query("""
                WITH RECURSIVE target AS (
                    SELECT *
                    FROM grammar_topics
                    WHERE id = ?
                ),
                topic_tree(id, questions, examples, theory, metadata, grammar_group, path) AS (
                    SELECT target.id, target.questions, target.examples, target.theory,
                           target.metadata, target.grammar_group,
                           ARRAY[target.id]::varchar[]
                    FROM target
                    UNION ALL
                    SELECT child.id, child.questions, child.examples, child.theory,
                           child.metadata, child.grammar_group,
                           topic_tree.path || child.id
                    FROM grammar_topics child
                    JOIN topic_tree ON child.parent_topic_id = topic_tree.id
                    WHERE NOT child.id = ANY(topic_tree.path)
                ),
                subtree_counts AS (
                    SELECT
                        COALESCE(SUM(CASE WHEN jsonb_typeof(questions) = 'array'
                                          THEN jsonb_array_length(questions) ELSE 0 END), 0) AS question_count,
                        COALESCE(SUM(CASE WHEN jsonb_typeof(examples) = 'array'
                                          THEN jsonb_array_length(examples) ELSE 0 END), 0) AS example_count,
                        COALESCE(SUM(
                            (SELECT COUNT(*) FROM jsonb_each_text(
                                CASE WHEN jsonb_typeof(theory) = 'object'
                                     THEN theory ELSE '{}'::jsonb END) field
                             WHERE btrim(field.value) <> '')
                            +
                            (SELECT COUNT(*) FROM jsonb_each_text(
                                CASE WHEN jsonb_typeof(metadata->'groupValues'->grammar_group) = 'object'
                                     THEN metadata->'groupValues'->grammar_group ELSE '{}'::jsonb END) field
                             WHERE btrim(field.value) <> '')
                        ), 0) AS theory_field_count
                    FROM topic_tree
                )
                SELECT g.id, g.title, g.status,
                       (SELECT COUNT(*) FROM grammar_topics child WHERE child.parent_topic_id = g.id) AS child_count,
                       CASE WHEN jsonb_typeof(g.questions) = 'array'
                            THEN jsonb_array_length(g.questions) ELSE 0 END AS question_count,
                       CASE WHEN jsonb_typeof(g.examples) = 'array'
                            THEN jsonb_array_length(g.examples) ELSE 0 END AS example_count,
                       (SELECT COUNT(*) FROM jsonb_each_text(
                            CASE WHEN jsonb_typeof(g.theory) = 'object'
                                 THEN g.theory ELSE '{}'::jsonb END) field
                        WHERE btrim(field.value) <> '')
                       +
                       (SELECT COUNT(*) FROM jsonb_each_text(
                            CASE WHEN jsonb_typeof(g.metadata->'groupValues'->g.grammar_group) = 'object'
                                 THEN g.metadata->'groupValues'->g.grammar_group ELSE '{}'::jsonb END) field
                        WHERE btrim(field.value) <> '') AS theory_field_count,
                       (SELECT COUNT(*) FROM grammar_topic_vocabulary_words link WHERE link.topic_id = g.id) AS word_family_link_count,
                       (SELECT COUNT(*) FROM grammar_topic_questions link WHERE link.topic_id = g.id) AS toeic_question_link_count,
                       (SELECT COUNT(*) FROM user_grammar_progress progress WHERE progress.topic_id = g.id) AS user_progress_count,
                       0 AS learning_path_link_count,
                       subtree_counts.question_count AS subtree_question_count,
                       subtree_counts.example_count AS subtree_example_count,
                       subtree_counts.theory_field_count AS subtree_theory_field_count,
                       (SELECT COUNT(*) FROM grammar_topic_vocabulary_words link
                        JOIN topic_tree ON topic_tree.id = link.topic_id) AS subtree_word_family_link_count,
                       (SELECT COUNT(*) FROM grammar_topic_questions link
                        JOIN topic_tree ON topic_tree.id = link.topic_id) AS subtree_toeic_question_link_count,
                       (SELECT COUNT(*) FROM user_grammar_progress progress
                        JOIN topic_tree ON topic_tree.id = progress.topic_id) AS subtree_user_progress_count,
                       0 AS subtree_learning_path_link_count
                FROM target g
                CROSS JOIN subtree_counts
                """, rs -> {
            if (!rs.next()) return null;
            return new TopicLifecycleImpact(
                    rs.getString("id"),
                    rs.getString("title"),
                    rs.getString("status"),
                    rs.getInt("child_count"),
                    rs.getInt("question_count"),
                    rs.getInt("example_count"),
                    rs.getInt("theory_field_count"),
                    rs.getInt("word_family_link_count"),
                    rs.getInt("toeic_question_link_count"),
                    rs.getInt("user_progress_count"),
                    rs.getInt("learning_path_link_count"),
                    rs.getInt("subtree_question_count"),
                    rs.getInt("subtree_example_count"),
                    rs.getInt("subtree_theory_field_count"),
                    rs.getInt("subtree_word_family_link_count"),
                    rs.getInt("subtree_toeic_question_link_count"),
                    rs.getInt("subtree_user_progress_count"),
                    rs.getInt("subtree_learning_path_link_count"),
                    List.of());
        }, id);
        if (impact == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm: " + id);
        }
        List<ChildTopicSummary> children = jdbc.query("""
                SELECT id, code, title, status
                FROM grammar_topics
                WHERE parent_topic_id = ?
                ORDER BY order_index, id
                """, (rs, rowNum) -> new ChildTopicSummary(
                rs.getString("id"), rs.getString("code"), rs.getString("title"), rs.getString("status")), id);
        return new TopicLifecycleImpact(
                impact.topicId(), impact.title(), impact.status(), impact.childCount(),
                impact.questionCount(), impact.exampleCount(), impact.theoryFieldCount(),
                impact.wordFamilyLinkCount(), impact.toeicQuestionLinkCount(),
                impact.userProgressCount(), impact.learningPathLinkCount(),
                impact.subtreeQuestionCount(), impact.subtreeExampleCount(), impact.subtreeTheoryFieldCount(),
                impact.subtreeWordFamilyLinkCount(), impact.subtreeToeicQuestionLinkCount(),
                impact.subtreeUserProgressCount(), impact.subtreeLearningPathLinkCount(), children);
    }

    private void lockGrammarHierarchy() {
        jdbc.execute("LOCK TABLE grammar_topics IN SHARE ROW EXCLUSIVE MODE");
    }

    private String findTopicStatusForUpdate(String id) {
        lockGrammarHierarchy();
        String status = findTopicStatus(id);
        if (status == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy chủ điểm: " + id);
        }
        return status;
    }

    private String findTopicStatus(String id) {
        List<String> statuses = jdbc.query(
                "SELECT status FROM grammar_topics WHERE id = ?",
                (rs, rowNum) -> rs.getString("status"), id);
        return statuses.isEmpty() ? null : statuses.get(0);
    }

    private GrammarCategory findCategory(String code) {
        List<GrammarCategory> result = jdbc.query("""
                SELECT code, name, field_definitions::text AS field_definitions, is_system
                FROM grammar_categories WHERE code = ?
                """, (rs, rowNum) -> new GrammarCategory(
                rs.getString("code"),
                rs.getString("name"),
                parseMapList(rs.getString("field_definitions")),
                rs.getBoolean("is_system")), code);
        if (result.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhóm ngữ pháp.");
        }
        return result.get(0);
    }

    private void validateCategoryRequest(GrammarCategoryRequest request) {
        if (request == null || request.code() == null || !CATEGORY_CODE.matcher(request.code().trim()).matches()) {
            throw badRequest("Mã nhóm phải bắt đầu bằng chữ thường và chỉ chứa chữ thường, số hoặc dấu gạch dưới.");
        }
        if (request.name() == null || request.name().isBlank() || request.name().trim().length() > 120) {
            throw badRequest("Tên nhóm ngữ pháp là bắt buộc và tối đa 120 ký tự.");
        }
        List<Map<String, Object>> definitions = request.fieldDefinitions() != null
                ? request.fieldDefinitions() : List.of();
        if (definitions.size() > 30) {
            throw badRequest("Mỗi nhóm ngữ pháp chỉ được có tối đa 30 trường đặc thù.");
        }
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (Map<String, Object> definition : definitions) {
            if (definition == null) {
                throw badRequest("Danh sách trường đặc thù không hợp lệ.");
            }
            Object keyValue = definition.get("key");
            Object labelValue = definition.get("label");
            Object optionsValue = definition.get("options");
            if (!(keyValue instanceof String key)
                    || !key.matches("^[a-zA-Z][a-zA-Z0-9_]{0,63}$")
                    || !(labelValue instanceof String label)
                    || label.isBlank() || label.length() > 120
                    || !keys.add(key)) {
                throw badRequest("Danh sách trường đặc thù không hợp lệ.");
            }
            if (optionsValue != null && (!(optionsValue instanceof List<?> options)
                    || options.size() > 100
                    || options.stream().anyMatch(option -> !(option instanceof String value)
                            || value.isBlank() || value.length() > 120))) {
                throw badRequest("Danh sách lựa chọn của trường đặc thù không hợp lệ.");
            }
        }
    }

    private void validateTopic(
            String title,
            String englishTitle,
            String part,
            String targetScore,
            String status,
            String summary,
            String formula,
            String grammarGroup,
            String parentTopicId,
            String difficulty,
            List<String> toeicParts,
            Map<String, String> theory,
            Map<String, Object> metadata,
            List<Map<String, Object>> examples,
            List<Map<String, Object>> wordFamilyWords) {
        if (title == null || title.isBlank() || title.trim().length() > 120
                || englishTitle == null || englishTitle.isBlank() || englishTitle.trim().length() > 120) {
            throw badRequest("Tên chủ điểm tiếng Việt và tiếng Anh là bắt buộc, tối đa 120 ký tự.");
        }
        if (summary == null || summary.isBlank() || summary.length() > 1000) {
            throw badRequest("Tóm tắt là bắt buộc và tối đa 1.000 ký tự.");
        }
        if (formula != null && formula.length() > 5000) {
            throw badRequest("Công thức / cấu trúc tối đa 5.000 ký tự.");
        }
        if (!TARGET_SCORES.contains(targetScore)) {
            throw badRequest("Mục tiêu điểm TOEIC không hợp lệ.");
        }
        if (!List.of("DRAFT", "IN_REVIEW", "PUBLISHED", "ARCHIVED").contains(status)) {
            throw badRequest("Trạng thái chủ điểm không hợp lệ.");
        }
        if (!DIFFICULTIES.contains(difficulty)) {
            throw badRequest("Độ khó không hợp lệ.");
        }
        if (part == null || !TOEIC_PARTS.contains(formatPart(part))) {
            throw badRequest("Part TOEIC không hợp lệ.");
        }
        validateGrammarGroup(grammarGroup);
        if (toeicParts == null || toeicParts.size() > TOEIC_PARTS.size()
                || toeicParts.stream().anyMatch(value -> !TOEIC_PARTS.contains(value))
                || toeicParts.stream().distinct().count() != toeicParts.size()) {
            throw badRequest("Các Part TOEIC phải là Part 5, Part 6 hoặc Part 7.");
        }

        if (parentTopicId != null) {
            if (parentTopicId.isBlank()
                    || !Boolean.TRUE.equals(jdbc.query(
                            "SELECT EXISTS(SELECT 1 FROM grammar_topics WHERE id = ?)",
                            rs -> rs.next() && rs.getBoolean(1), parentTopicId))) {
                throw badRequest("Chủ điểm cha không tồn tại.");
            }
        }
        if (theory != null && (theory.size() > 30
                || theory.values().stream().anyMatch(value -> value != null && value.length() > 5000))) {
            throw badRequest("Nội dung lý thuyết vượt giới hạn cho phép.");
        }
        if (metadata != null) {
            if (metadata.size() > 30 || toJsonString(metadata).length() > 50000) {
                throw badRequest("Metadata ngữ pháp vượt giới hạn cho phép.");
            }
            validateGroupMetadata(grammarGroup, metadata);
        }
        if (examples != null) {
            if (examples.size() > 50 || examples.stream().anyMatch(example -> example == null
                    || textValue(example, "sentence").isBlank()
                            || textValue(example, "sentence").length() > 1000
                            || textValue(example, "translation").isBlank()
                            || textValue(example, "translation").length() > 1000
                            || textValue(example, "analysis").length() > 2000
                            || textValue(example, "focusWord").length() > 200)) {
                throw badRequest("Mỗi ví dụ cần có câu tiếng Anh và bản dịch hợp lệ.");
            }
            if (examples.stream().anyMatch(example -> !validExampleAnnotations(example))) {
                throw badRequest("Chú giải ví dụ không hợp lệ hoặc vượt quá giới hạn cho phép.");
            }
        }
        if (wordFamilyWords != null) {
            if (!"parts_of_speech".equals(grammarGroup) && !wordFamilyWords.isEmpty()) {
                throw badRequest("Word Family chỉ áp dụng cho nhóm Từ loại.");
            }
            if (wordFamilyWords.size() > 100) {
                throw badRequest("Một Word Family không được vượt quá 100 từ.");
            }
        }
    }

    private void validateGrammarGroup(String grammarGroup) {
        if (grammarGroup == null || grammarGroup.isBlank()
                || !Boolean.TRUE.equals(jdbc.query(
                        "SELECT EXISTS(SELECT 1 FROM grammar_categories WHERE code = ?)",
                        rs -> rs.next() && rs.getBoolean(1), grammarGroup))) {
            throw badRequest("Chọn một nhóm ngữ pháp đang tồn tại.");
        }
    }

    private boolean validExampleAnnotations(Map<String, Object> example) {
        Object rawAnnotations = example.get("annotations");
        if (rawAnnotations == null) return true;
        if (!(rawAnnotations instanceof List<?> annotations)
                || annotations.size() > 100
                || toJsonString(annotations).length() > 50000) return false;

        String sentence = textValue(example, "sentence");
        for (Object rawAnnotation : annotations) {
            if (!(rawAnnotation instanceof Map<?, ?> annotation)) return false;
            Object rawStart = annotation.get("start");
            Object rawEnd = annotation.get("end");
            if (!(rawStart instanceof Number startValue) || !(rawEnd instanceof Number endValue)) return false;

            int start = startValue.intValue();
            int end = endValue.intValue();
            String selectedText = stringValue(annotation.get("selectedText"));
            String kind = stringValue(annotation.get("kind"));
            String label = stringValue(annotation.get("label"));
            String color = stringValue(annotation.get("color"));
            if (startValue.doubleValue() != start || endValue.doubleValue() != end
                    || start < 0 || end <= start || end > sentence.length()
                    || !sentence.substring(start, end).equals(selectedText)
                    || selectedText.length() > 1000
                    || !List.of("grammar", "highlight", "note").contains(kind)
                    || label.isBlank() || label.length() > 80
                    || !List.of("blue", "emerald", "amber", "violet", "rose").contains(color)
                    || stringValue(annotation.get("explanation")).length() > 500
                    || stringValue(annotation.get("partOfSpeech")).length() > 80
                    || stringValue(annotation.get("number")).length() > 40
                    || stringValue(annotation.get("countability")).length() > 40
                    || stringValue(annotation.get("role")).length() > 80
                    || stringValue(annotation.get("phraseType")).length() > 80) {
                return false;
            }
        }
        return true;
    }

    private String stringValue(Object value) {
        return value instanceof String text ? text : "";
    }

    private void validateGroupMetadata(String grammarGroup, Map<String, Object> metadata) {
        Object rawGroups = metadata.get("groupValues");
        if (!(rawGroups instanceof Map<?, ?> groupValues)) return;
        Object rawCurrent = groupValues.get(grammarGroup);
        if (!(rawCurrent instanceof Map<?, ?> currentValues)) return;
        for (Map.Entry<?, ?> entry : currentValues.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !key.matches("^[a-zA-Z][a-zA-Z0-9_]{0,63}$")
                    || entry.getValue() != null && (!(entry.getValue() instanceof String value) || value.length() > 5000)) {
                throw badRequest("Trường đặc thù không khớp với nhóm ngữ pháp đã chọn.");
            }
        }
    }

    private void syncWordFamilyWords(String topicId, List<Map<String, Object>> words) {
        jdbc.update("DELETE FROM grammar_topic_vocabulary_words WHERE topic_id = ?", topicId);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int index = 0; index < words.size(); index++) {
            Map<String, Object> word = words.get(index);
            if (word == null) {
                throw badRequest("Liên kết Word Family không hợp lệ.");
            }
            Object rawId = word.get("vocabularyItemId");
            Object rawPartOfSpeech = word.get("partOfSpeech");
            if (!(rawId instanceof String vocabularyItemId) || vocabularyItemId.isBlank()
                    || !seen.add(vocabularyItemId)
                    || !(rawPartOfSpeech instanceof String partOfSpeech)
                    || partOfSpeech.isBlank() || partOfSpeech.length() > 64) {
                throw badRequest("Liên kết Word Family không hợp lệ.");
            }
            Boolean exists = jdbc.query(
                    "SELECT EXISTS(SELECT 1 FROM vocabulary_items WHERE id = ? AND deleted_at IS NULL)",
                    rs -> rs.next() && rs.getBoolean(1), vocabularyItemId);
            if (!Boolean.TRUE.equals(exists)) {
                throw badRequest("Không tìm thấy từ vựng được liên kết: " + vocabularyItemId);
            }
            jdbc.update("""
                    INSERT INTO grammar_topic_vocabulary_words (topic_id, vocabulary_item_id, part_of_speech, order_index)
                    VALUES (?, ?, ?, ?)
                    """, topicId, vocabularyItemId, partOfSpeech, index);
        }
    }

    private String textValue(Map<String, Object> item, String key) {
        Object value = item.get(key);
        return value instanceof String text ? text : "";
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) return candidate.trim();
        }
        return "";
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String safeText(String value) {
        return value == null ? "" : value.trim();
    }

    private String normalizeTargetScore(String value) {
        if (value == null || value.isBlank()) return value;
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace("+", "_PLUS");
        if (List.of("350_500", "500_750", "750_PLUS", "ALL").contains(normalized)) return normalized;
        if (normalized.contains("750") || normalized.contains("850")) return "750_PLUS";
        if (normalized.contains("500") || normalized.contains("650")) return "500_750";
        if (normalized.contains("350") || normalized.contains("450")) return "350_500";
        return normalized;
    }

    private void validateSourceNotes(String sourceNotes) {
        if (sourceNotes != null && sourceNotes.length() > 3000) {
            throw badRequest("Ghi chú nguồn không được vượt quá 3.000 ký tự.");
        }
    }

    private void validateNoParentCycle(String topicId, String parentTopicId) {
        if (parentTopicId == null) return;
        Boolean cycle = jdbc.query("""
                WITH RECURSIVE ancestors(id, parent_topic_id) AS (
                    SELECT id, parent_topic_id FROM grammar_topics WHERE id = ?
                    UNION ALL
                    SELECT parent.id, parent.parent_topic_id
                    FROM grammar_topics parent
                    JOIN ancestors child ON parent.id = child.parent_topic_id
                )
                SELECT EXISTS(SELECT 1 FROM ancestors WHERE id = ?)
                """, rs -> rs.next() && rs.getBoolean(1), parentTopicId, topicId);
        if (Boolean.TRUE.equals(cycle)) {
            throw badRequest("Chủ điểm cha không được tạo vòng lặp phân cấp.");
        }
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) return Collections.emptyList();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private List<Map<String, Object>> parseMapList(String json) {
        if (json == null || json.isBlank()) return Collections.emptyList();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private Map<String, String> parseStringMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Map<String, Object> parseObjectMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String toJsonString(Object obj) {
        if (obj == null) return "[]";
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nội dung chuyên đề không thể chuyển thành JSON hợp lệ.", e);
        }
    }

    private String serializeJsonArray(JsonNode node) {
        if (node == null || node.isNull() || node.isEmpty()) return "[]";
        return node.toString();
    }

    private String serializeImportedTextArray(JsonNode array, JsonNode textFallback) {
        if (array != null && array.isArray() && !array.isEmpty()) {
            return array.toString();
        }
        String text = textFallback == null || textFallback.isNull() ? "" : textFallback.asText("").trim();
        ArrayNode values = objectMapper.createArrayNode();
        if (!text.isBlank()) {
            for (String line : text.split("\\R|\\|")) {
                String value = line.replaceFirst("^[\\s>*•\\-]+", "").trim();
                if (!value.isBlank()) values.add(value);
            }
        }
        return values.toString();
    }

    private String serializeImportedTheory(JsonNode data) {
        ObjectNode theory = data.path("theory").isObject()
                ? ((ObjectNode) data.path("theory")).deepCopy()
                : objectMapper.createObjectNode();
        copyImportedTheoryField(data, theory, "signalClues");
        copyImportedTheoryField(data, theory, "tipsAndTricks");
        copyImportedTheoryField(data, theory, "commonTraps");
        copyImportedTheoryField(data, theory, "coreTheory");
        copyImportedTheoryField(data, theory, "summaryTable");
        copyImportedTheoryField(data, theory, "reference");
        return theory.toString();
    }

    private String serializeImportedQuestions(JsonNode questions, String topicPart) {
        if (questions == null || !questions.isArray()) {
            return "[]";
        }
        ArrayNode normalized = objectMapper.createArrayNode();
        String fallbackPart = normalizeImportedQuestionPart(topicPart);
        for (JsonNode question : questions) {
            if (!question.isObject()) {
                normalized.add(question.deepCopy());
                continue;
            }
            ObjectNode questionCopy = ((ObjectNode) question).deepCopy();
            JsonNode partNode = questionCopy.get("part");
            String questionPart = partNode == null || partNode.isNull() ? "" : partNode.asText("").trim();
            if (questionPart.isBlank()) {
                questionCopy.put("part", fallbackPart);
            } else {
                String normalizedPart = normalizeImportedQuestionPart(questionPart);
                if (!normalizedPart.equals(questionPart)) {
                    questionCopy.put("part", normalizedPart);
                }
            }
            normalized.add(questionCopy);
        }
        return normalized.toString();
    }

    private String normalizeImportedQuestionPart(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(?:PART[\\s_-]*)?([5-7])$")
                .matcher(normalized);
        return matcher.matches() ? "PART_" + matcher.group(1) : value;
    }

    private void copyImportedTheoryField(JsonNode data, ObjectNode theory, String field) {
        String value = data.path(field).asText("").trim();
        if (!value.isBlank()) {
            theory.put(field, value);
        }
    }

    private boolean hasImportedTheoryFields(JsonNode data) {
        return List.of("signalClues", "tipsAndTricks", "commonTraps", "coreTheory", "summaryTable", "reference")
                .stream().anyMatch(field -> !data.path(field).asText("").isBlank());
    }

    private String formatExamples(JsonNode examplesNode) {
        if (examplesNode == null || examplesNode.isNull() || examplesNode.isEmpty()) {
            return "[]";
        }
        if (examplesNode.isArray()) {
            ArrayNode arr = objectMapper.createArrayNode();
            for (JsonNode item : examplesNode) {
                if (item.isObject()) {
                    arr.add(item);
                } else if (item.isValueNode()) {
                    ObjectNode obj = objectMapper.createObjectNode();
                    obj.put("sentence", item.asText());
                    obj.put("translation", "");
                    obj.put("analysis", "");
                    arr.add(obj);
                }
            }
            return arr.toString();
        }
        return "[]";
    }

    private String formatPart(String part) {
        if (part == null || part.isBlank()) return "Part 5";
        String upper = part.trim().toUpperCase(Locale.ROOT);
        if (upper.startsWith("PART_")) {
            return "Part " + upper.substring(5);
        }
        if (upper.startsWith("PART ")) {
            return "Part " + upper.substring(5);
        }
        return part.trim();
    }

    private String generateTopicCode(String title) {
        String slug = slugify(title).toUpperCase(Locale.ROOT).replace("-", "");
        if (slug.length() > 8) slug = slug.substring(0, 8);
        if (slug.isBlank()) slug = "GT";
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
        return "GT-" + slug + "-" + suffix;
    }

    private String slugify(String input) {
        if (input == null) return "";
        String normalized = java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        return normalized.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
    }

    public record GrammarTopic(
            String id,
            String code,
            String title,
            String englishTitle,
            String part,
            String targetScore,
            String status,
            String summary,
            String formula,
            String sourceUrl,
            String sourceNotes,
            String grammarGroup,
            String parentTopicId,
            List<String> toeicParts,
            String difficulty,
            Map<String, String> theory,
            Map<String, Object> metadata,
            List<Map<String, Object>> wordFamilyWords,
            List<String> signalWords,
            List<String> traps,
            List<Map<String, Object>> examples,
            List<Map<String, Object>> questions,
            int completedQuestions,
            int totalQuestions,
            int linkedToeicQuestionCount,
            String userStatus,
            java.time.Instant createdAt,
            java.time.Instant updatedAt,
            java.time.Instant archivedAt,
            String learningStatus,
            int dueCount,
            int wrongCount,
            int savedCount,
            String resumeQuestionId,
            boolean lockedSoft,
            List<String> prerequisiteNames,
            int weakRuleCount,
            int masteryPercent
    ) {}

    public record ChildTopicSummary(String id, String code, String title, String status) {}

    public record TopicLifecycleImpact(
            String topicId,
            String title,
            String status,
            int childCount,
            int questionCount,
            int exampleCount,
            int theoryFieldCount,
            int wordFamilyLinkCount,
            int toeicQuestionLinkCount,
            int userProgressCount,
            int learningPathLinkCount,
            int subtreeQuestionCount,
            int subtreeExampleCount,
            int subtreeTheoryFieldCount,
            int subtreeWordFamilyLinkCount,
            int subtreeToeicQuestionLinkCount,
            int subtreeUserProgressCount,
            int subtreeLearningPathLinkCount,
            List<ChildTopicSummary> children
    ) {}

    public record DeleteTopicRequest(String childAction, String targetParentId) {}

    public record CreateGrammarTopicRequest(
            String code,
            String titleVi,
            String titleEn,
            String title,
            String englishTitle,
            String part,
            String targetScore,
            String status,
            String summary,
            String formula,
            String sourceUrl,
            String sourceNotes,
            String grammarGroup,
            String parentTopicId,
            List<String> toeicParts,
            String difficulty,
            Map<String, String> theory,
            Map<String, Object> metadata,
            List<Map<String, Object>> wordFamilyWords,
            List<String> signalWords,
            List<String> traps,
            List<Map<String, Object>> examples,
            List<Map<String, Object>> questions,
            Integer orderIndex
    ) {}

    public record CreateGrammarTopicWithParentRequest(
            String parentTitleVi,
            String parentTitleEn,
            CreateGrammarTopicRequest child
    ) {}

    public record GrammarTopicHierarchy(GrammarTopic parent, GrammarTopic child) {}

    public record UpdateGrammarTopicRequest(
            String code,
            String titleVi,
            String titleEn,
            String title,
            String englishTitle,
            String part,
            String targetScore,
            String status,
            String summary,
            String formula,
            String sourceUrl,
            String sourceNotes,
            String grammarGroup,
            String parentTopicId,
            List<String> toeicParts,
            String difficulty,
            Map<String, String> theory,
            Map<String, Object> metadata,
            List<Map<String, Object>> wordFamilyWords,
            List<String> signalWords,
            List<String> traps,
            List<Map<String, Object>> examples,
            List<Map<String, Object>> questions,
            Integer orderIndex
    ) {}

    public record SaveGrammarProgressRequest(
            String topicId,
            int completedQuestions,
            int totalQuestions,
            String status
    ) {}

    public record SaveGrammarAttemptRequest(
            String topicId,
            String questionId,
            String selectedOption,
            String mode,
            long timeSpentMs,
            String clientEventId
    ) {}

    public record GrammarAttemptResult(
            boolean isCorrect,
            int answeredQuestions,
            int totalQuestions,
            double firstAttemptAccuracy
    ) {}

    public record GrammarLearningConfig(
            int passThreshold,
            int srsInitialDays,
            boolean shuffleQuestions,
            boolean shuffleOptions,
            boolean showExplanationImmediately,
            boolean examMode,
            int minQuestionsToPublish,
            int masteryStreak,
            int masteryMinGapDays,
            double difficultyLowThreshold,
            int reportAutoHideThreshold,
            int behaviorRetentionDays
    ) {}

    public record BulkStatusRequest(
            List<String> ids,
            String status
    ) {}

    public record BulkDeleteRequest(
            List<String> ids
    ) {}

    public record GrammarCategory(
            String code,
            String name,
            List<Map<String, Object>> fieldDefinitions,
            boolean system
    ) {}

    public record GrammarCategoryRequest(
            String code,
            String name,
            List<Map<String, Object>> fieldDefinitions
    ) {}
}
