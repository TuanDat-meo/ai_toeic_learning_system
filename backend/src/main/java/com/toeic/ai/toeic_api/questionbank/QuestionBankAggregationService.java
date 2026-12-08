package com.toeic.ai.toeic_api.questionbank;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuestionBankAggregationService {
    private static final Logger log = LoggerFactory.getLogger(QuestionBankAggregationService.class);
    private static final Pattern PASSAGE_HEADING =
            Pattern.compile("(?m)^\\s*===\\s*(.*?)\\s*===\\s*$");

    public static final String SOURCE_READING_CARD = "READING_CARD";
    public static final String SOURCE_LISTENING_DICTATION_CARD = "LISTENING_DICTATION_CARD";
    public static final String SOURCE_MOCK_TEST = "MOCK_TEST";
    public static final String SOURCE_GRAMMAR_TOPIC = "GRAMMAR_TOPIC";
    public static final String SOURCE_VOCAB_GAME = "VOCAB_GAME";
    public static final String SOURCE_VOCAB_WORD_QUIZ = "VOCAB_WORD_QUIZ";

    private final JdbcTemplate jdbc;
    private final QuestionBankService questionBankService;
    private final AuditLogService auditLogService;
    private final TransactionTemplate requiresNewTx;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public QuestionBankAggregationService(
            JdbcTemplate jdbc,
            QuestionBankService questionBankService,
            PlatformTransactionManager txManager,
            @Autowired(required = false) AuditLogService auditLogService) {
        this.jdbc = jdbc;
        this.questionBankService = questionBankService;
        this.auditLogService = auditLogService;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public boolean areSourceQuestionsUnchanged(
            String sourceType,
            String sourceId,
            List<SourceQuestion> questions) {
        if (questions == null || questions.isEmpty()) return false;
        Integer sourceCount = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE source_type = ? AND source_id = ? AND source_status = 'ACTIVE' AND deleted_at IS NULL
                """, Integer.class, sourceType, sourceId);
        if (sourceCount == null || sourceCount != questions.size()) return false;

        for (SourceQuestion question : questions) {
            String part = normalizeDbPart(question.part());
            Map<String, String> options = normalizeOptions(part, question.options());
            String answer = question.correctAnswer() == null
                    ? "" : question.correctAnswer().trim().toUpperCase(Locale.ROOT);
            String difficulty = normalizeDifficulty(question.difficulty());
            String skill = question.skill() == null || question.skill().isBlank()
                    ? (part.matches("PART_[1-4]") ? "Listening (Nghe hiểu)" : "Reading (Đọc hiểu)")
                    : question.skill().trim();
            Boolean unchanged = jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1
                        FROM question_bank_sources s
                        JOIN toeic_question_bank q ON q.id = s.question_id
                        LEFT JOIN question_bank_stimuli st ON st.id = q.stimulus_id
                        WHERE s.source_type = ? AND s.source_id = ?
                          AND s.source_question_key = ? AND s.source_status = 'ACTIVE'
                          AND s.deleted_at IS NULL AND q.deleted_at IS NULL
                          AND (
                              EXISTS (
                                  SELECT 1 FROM question_bank_conflicts c
                                  WHERE (c.question_id_a = q.id OR c.question_id_b = q.id)
                                    AND c.status = 'OPEN'
                              )
                              OR (
                                  s.source_metadata->>'published' = ?
                                  AND q.part = ? AND q.question_text = ?
                                  AND q.passage IS NOT DISTINCT FROM ?
                                  AND q.bilingual_passage IS NOT DISTINCT FROM ?
                                  AND q.audio_url IS NOT DISTINCT FROM ?
                                  AND q.image_url IS NOT DISTINCT FROM ?
                                  AND q.options = ?::jsonb
                                  AND q.option_translations = ?::jsonb
                                  AND q.correct_answer = ?
                                  AND q.explanation IS NOT DISTINCT FROM ?
                                  AND q.transcript IS NOT DISTINCT FROM ?
                                  AND q.translation IS NOT DISTINCT FROM ?
                                  AND q.question_translation IS NOT DISTINCT FROM ?
                                  AND q.trap_note IS NOT DISTINCT FROM ?
                                  AND q.vocab_list = ?::jsonb
                                  AND COALESCE(q.tags, '[]'::jsonb) = ?::jsonb
                                  AND COALESCE(st.passages, '[]'::jsonb) = ?::jsonb
                                  AND (q.difficulty_source = 'MANUAL' OR q.difficulty = ?)
                                  AND q.skill IS NOT DISTINCT FROM ?
                              )
                          )
                    )
                    """, Boolean.class,
                    sourceType, sourceId, question.sourceItemKey(),
                    Boolean.TRUE.equals(question.sourcePublished()) ? "true" : "false",
                    part, question.questionText() == null ? "" : question.questionText().trim(),
                    blankToNull(question.passage()), blankToNull(question.bilingualPassage()),
                    blankToNull(question.audioUrl()), blankToNull(question.imageUrl()),
                    writeJson(options), writeJson(question.optionTranslations() == null ? Map.of() : question.optionTranslations()),
                    answer, blankToNull(question.explanation()), blankToNull(question.transcript()),
                    blankToNull(question.translation()), blankToNull(question.questionTranslation()),
                    blankToNull(question.trapNote()),
                    writeJson(question.vocabList() == null ? List.of() : question.vocabList()),
                    writeJson(question.tags() == null ? List.of() : question.tags()),
                    writeJson(question.passages() == null ? List.of() : question.passages()),
                    difficulty, blankToNull(skill));
            if (!Boolean.TRUE.equals(unchanged)) return false;
            if (SOURCE_LISTENING_DICTATION_CARD.equalsIgnoreCase(sourceType)
                    && question.listeningDictationQuestionId() != null
                    && !isListeningQuestionLinkCurrent(
                            sourceId, question.sourceItemKey(), question.listeningDictationQuestionId())) {
                return false;
            }
        }
        return true;
    }

    private boolean isListeningQuestionLinkCurrent(String sourceId, String sourceQuestionKey, long listeningQuestionId) {
        Boolean linked = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM listening_dictation_questions lq
                    JOIN question_bank_sources s
                      ON s.source_type = ? AND s.source_id = ? AND s.source_question_key = ?
                     AND s.question_id = lq.bank_question_id
                     AND s.source_status = 'ACTIVE' AND s.deleted_at IS NULL
                    WHERE lq.id = ?
                )
                """, Boolean.class, SOURCE_LISTENING_DICTATION_CARD, sourceId, sourceQuestionKey, listeningQuestionId);
        return Boolean.TRUE.equals(linked);
    }

    private boolean isExistingQuestionUnchanged(long existingId, SourceQuestion sourceQuestion) {
        String part = normalizeDbPart(sourceQuestion.part());
        Map<String, String> options = normalizeOptions(part, sourceQuestion.options());
        String answer = sourceQuestion.correctAnswer() == null
                ? "" : sourceQuestion.correctAnswer().trim().toUpperCase(Locale.ROOT);
        String difficulty = normalizeDifficulty(sourceQuestion.difficulty());
        String skill = sourceQuestion.skill() == null || sourceQuestion.skill().isBlank()
                ? (part.matches("PART_[1-4]") ? "Listening (Nghe hiểu)" : "Reading (Đọc hiểu)")
                : sourceQuestion.skill().trim();

        Boolean unchanged = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1
                    FROM toeic_question_bank q
                    LEFT JOIN question_bank_stimuli st ON st.id = q.stimulus_id
                    WHERE q.id = ?
                      AND q.deleted_at IS NULL
                      AND q.part = ?
                      AND q.question_text = ?
                      AND q.passage IS NOT DISTINCT FROM ?
                      AND q.bilingual_passage IS NOT DISTINCT FROM ?
                      AND q.audio_url IS NOT DISTINCT FROM ?
                      AND q.image_url IS NOT DISTINCT FROM ?
                      AND q.options = ?::jsonb
                      AND q.option_translations = ?::jsonb
                      AND q.correct_answer = ?
                      AND q.explanation IS NOT DISTINCT FROM ?
                      AND q.transcript IS NOT DISTINCT FROM ?
                      AND q.translation IS NOT DISTINCT FROM ?
                      AND q.question_translation IS NOT DISTINCT FROM ?
                      AND q.trap_note IS NOT DISTINCT FROM ?
                      AND q.vocab_list = ?::jsonb
                      AND COALESCE(q.tags, '[]'::jsonb) = ?::jsonb
                      AND COALESCE(st.passages, '[]'::jsonb) = ?::jsonb
                      AND (q.difficulty_source = 'MANUAL' OR q.difficulty = ?)
                      AND q.skill IS NOT DISTINCT FROM ?
                )
                """, Boolean.class,
                existingId, part, sourceQuestion.questionText() == null ? "" : sourceQuestion.questionText().trim(),
                blankToNull(sourceQuestion.passage()), blankToNull(sourceQuestion.bilingualPassage()),
                blankToNull(sourceQuestion.audioUrl()), blankToNull(sourceQuestion.imageUrl()),
                writeJson(options),
                writeJson(sourceQuestion.optionTranslations() == null ? Map.of() : sourceQuestion.optionTranslations()),
                answer, blankToNull(sourceQuestion.explanation()), blankToNull(sourceQuestion.transcript()),
                blankToNull(sourceQuestion.translation()), blankToNull(sourceQuestion.questionTranslation()),
                blankToNull(sourceQuestion.trapNote()),
                writeJson(sourceQuestion.vocabList() == null ? List.of() : sourceQuestion.vocabList()),
                writeJson(sourceQuestion.tags() == null ? List.of() : sourceQuestion.tags()),
                writeJson(sourceQuestion.passages() == null ? List.of() : sourceQuestion.passages()),
                difficulty, blankToNull(skill));
        return Boolean.TRUE.equals(unchanged);
    }

    public record SourceQuestion(
            String sourceItemKey,
            String part,
            String questionText,
            String passage,
            String bilingualPassage,
            String audioUrl,
            String imageUrl,
            Map<String, String> options,
            Map<String, String> optionTranslations,
            String correctAnswer,
            String explanation,
            String transcript,
            String translation,
            String trapNote,
            List<Map<String, Object>> vocabList,
            String difficulty,
            String skill,
            Long bankQuestionId,
            Long listeningDictationQuestionId,
            Boolean sourcePublished,
            String statusReason,
            Map<String, Object> metadata,
            String questionTranslation,
            List<String> tags,
            List<Map<String, Object>> passages
    ) {
        public SourceQuestion(
                String sourceItemKey, String part, String questionText, String passage,
                String bilingualPassage, String audioUrl, String imageUrl,
                Map<String, String> options, Map<String, String> optionTranslations,
                String correctAnswer, String explanation, String transcript, String translation,
                String trapNote, List<Map<String, Object>> vocabList, String difficulty,
                String skill, Long bankQuestionId, Long listeningDictationQuestionId,
                Boolean sourcePublished, String statusReason, Map<String, Object> metadata,
                String questionTranslation, List<String> tags) {
            this(sourceItemKey, part, questionText, passage, bilingualPassage, audioUrl, imageUrl,
                    options, optionTranslations, correctAnswer, explanation, transcript, translation,
                    trapNote, vocabList, difficulty, skill, bankQuestionId, listeningDictationQuestionId,
                    sourcePublished, statusReason, metadata, questionTranslation, tags, List.of());
        }

        public SourceQuestion(
                String sourceItemKey, String part, String questionText, String passage,
                String bilingualPassage, String audioUrl, String imageUrl,
                Map<String, String> options, Map<String, String> optionTranslations,
                String correctAnswer, String explanation, String transcript, String translation,
                String trapNote, List<Map<String, Object>> vocabList, String difficulty,
                String skill, Long bankQuestionId, Long listeningDictationQuestionId) {
            this(sourceItemKey, part, questionText, passage, bilingualPassage, audioUrl, imageUrl,
                    options, optionTranslations, correctAnswer, explanation, transcript, translation,
                    trapNote, vocabList, difficulty, skill, bankQuestionId, listeningDictationQuestionId,
                    Boolean.TRUE, null, Map.of(), null, List.of(), List.of());
        }

        public SourceQuestion(
                String sourceItemKey, String part, String questionText, String passage,
                String bilingualPassage, String audioUrl, String imageUrl,
                Map<String, String> options, Map<String, String> optionTranslations,
                String correctAnswer, String explanation, String transcript, String translation,
                String trapNote, List<Map<String, Object>> vocabList, String difficulty,
                String skill, Long bankQuestionId, Long listeningDictationQuestionId,
                Boolean sourcePublished, String statusReason) {
            this(sourceItemKey, part, questionText, passage, bilingualPassage, audioUrl, imageUrl,
                    options, optionTranslations, correctAnswer, explanation, transcript, translation,
                    trapNote, vocabList, difficulty, skill, bankQuestionId, listeningDictationQuestionId,
                    sourcePublished, statusReason, Map.of(), null, List.of(), List.of());
        }

        public SourceQuestion(
                String sourceItemKey, String part, String questionText, String passage,
                String bilingualPassage, String audioUrl, String imageUrl,
                Map<String, String> options, Map<String, String> optionTranslations,
                String correctAnswer, String explanation, String transcript, String translation,
                String trapNote, List<Map<String, Object>> vocabList, String difficulty,
                String skill, Long bankQuestionId, Long listeningDictationQuestionId,
                Boolean sourcePublished, String statusReason, Map<String, Object> metadata) {
            this(sourceItemKey, part, questionText, passage, bilingualPassage, audioUrl, imageUrl,
                    options, optionTranslations, correctAnswer, explanation, transcript, translation,
                    trapNote, vocabList, difficulty, skill, bankQuestionId, listeningDictationQuestionId,
                    sourcePublished, statusReason, metadata, null, List.of(), List.of());
        }
    }

    public record RejectedQuestion(String sourceType, String sourceId, String sourceQuestionKey, String reason) {}

    private static final class RejectedCollector {
        private int total;
        private final List<RejectedQuestion> items = new ArrayList<>();

        void add(String sourceType, String sourceId, String sourceQuestionKey, String reason) {
            total++;
            if (items.size() < 200) {
                items.add(new RejectedQuestion(sourceType, sourceId, sourceQuestionKey, reason));
            }
        }

        int total() {
            return total;
        }

        List<RejectedQuestion> items() {
            return List.copyOf(items);
        }
    }

    public record SyncOutcome(
            String sourceType,
            String sourceId,
            boolean skippedByOriginTest,
            int createdCount,
            int updatedCount,
            int versionedCount,
            int skippedEditedCount,
            int skippedSoftDeletedCount,
            int orphanedCount,
            int invalidSkippedCount,
            Map<String, Integer> skippedByReason,
            List<Long> syncedQuestionIds,
            int rejectedTotal,
            List<RejectedQuestion> rejectedQuestions
    ) {}

    public record BackfillSourceError(String sourceType, String sourceId, String message) {}

    public record DuplicateDetail(String sourceType, String sourceId, String sourceItemKey, String part, String contentHash, Long matchedMockQuestionId, String questionPreview) {}

    public record BackfillReport(
            boolean dryRun,
            int totalSourcesScanned,
            int validQuestionsCount,
            int createdCount,
            int updatedCount,
            int versionedCount,
            int stimulusGroupsCount,
            int duplicateContentCount,
            Map<String, Integer> skippedByReason,
            List<BackfillSourceError> errors,
            String note,
            List<DuplicateDetail> duplicateDetails,
            int rejectedTotal,
            List<RejectedQuestion> rejectedQuestions
    ) {
        public BackfillReport(
                boolean dryRun, int totalSourcesScanned, int validQuestionsCount,
                int createdCount, int updatedCount, int stimulusGroupsCount,
                int duplicateContentCount, Map<String, Integer> skippedByReason,
                List<BackfillSourceError> errors, String note) {
            this(dryRun, totalSourcesScanned, validQuestionsCount, createdCount, updatedCount,
                    0, stimulusGroupsCount, duplicateContentCount, skippedByReason, errors, note, List.of(), 0, List.of());
        }

        public BackfillReport(
                boolean dryRun, int totalSourcesScanned, int validQuestionsCount,
                int createdCount, int updatedCount, int stimulusGroupsCount,
                int duplicateContentCount, Map<String, Integer> skippedByReason,
                List<BackfillSourceError> errors, String note, List<DuplicateDetail> duplicateDetails) {
            this(dryRun, totalSourcesScanned, validQuestionsCount, createdCount, updatedCount,
                    0, stimulusGroupsCount, duplicateContentCount, skippedByReason, errors, note,
                    duplicateDetails, 0, List.of());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public SyncOutcome syncInNewTx(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<SourceQuestion> questions) {
        return sync(sourceType, sourceId, sourceTitle, questions);
    }

    @Transactional
    public SyncOutcome sync(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<SourceQuestion> questions) {
        return sync(sourceType, sourceId, sourceTitle, questions, false);
    }

    @Transactional
    public SyncOutcome sync(
            String sourceType,
            String sourceId,
            String sourceTitle,
            List<SourceQuestion> questions,
            boolean overrideEdited) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sourceType và sourceId là bắt buộc.");
        }
        String normSourceType = sourceType.trim().toUpperCase(Locale.ROOT);
        jdbc.execute((java.sql.Connection connection) -> {
            try (java.sql.PreparedStatement statement = connection.prepareStatement(
                    "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                statement.setString(1, normSourceType + ":" + sourceId.trim());
                statement.execute();
            }
            return null;
        });
        String expectedOrigin = resolveOrigin(normSourceType);
        Map<String, Integer> skippedByReason = new LinkedHashMap<>();
        List<RejectedQuestion> rejectedQuestions = new ArrayList<>();
        int rejectedTotal = 0;

        List<SourceQuestion> safeQuestions = questions == null ? List.of() : questions;
        int created = 0;
        int updated = 0;
        int versioned = 0;
        int skippedEdited = 0;
        int skippedSoftDeleted = 0;
        int invalidSkipped = 0;
        Set<String> activeKeys = new HashSet<>();
        List<Long> syncedQuestionIds = new ArrayList<>();

        String prevGroupPart = null;
        String prevGroupKey = null;
        Long prevStimulusId = null;
        int groupOrder = 0;

        for (SourceQuestion sq : safeQuestions) {
            String invalidReason = validateSourceQuestion(sq);
            if (invalidReason != null) {
                invalidSkipped++;
                skippedByReason.merge(invalidReason, 1, QuestionBankAggregationService::sumCounts);
                rejectedTotal++;
                if (rejectedQuestions.size() < 200) {
                    rejectedQuestions.add(new RejectedQuestion(
                            normSourceType, sourceId, sq == null ? null : sq.sourceItemKey(), invalidReason));
                }
                log.debug("QB_AGGREGATION_SKIP_INVALID sourceType={} sourceId={} key={} reason={}",
                        normSourceType, sourceId, sq == null ? null : sq.sourceItemKey(), invalidReason);
                continue;
            }

            if (sq.bankQuestionId() != null) {
                List<String> existingOrigins = jdbc.query(
                        "SELECT origin FROM toeic_question_bank WHERE id = ?",
                        (rs, rowNum) -> rs.getString(1), sq.bankQuestionId());
                if (!existingOrigins.isEmpty()) {
                    String existingOrigin = existingOrigins.getFirst();
                    if (existingOrigin != null && !existingOrigin.equalsIgnoreCase(expectedOrigin)) {
                        invalidSkipped++;
                        skippedByReason.merge("SKIPPED_FOREIGN_ORIGIN", 1, QuestionBankAggregationService::sumCounts);
                        continue;
                    }
                }
            }

            String dbPart = normalizeDbPart(sq.part());
            String itemKey = sq.sourceItemKey().trim();
            activeKeys.add(itemKey);

            // Stimulus grouping: Listening PART_3/4 by audio hash (consecutive); Reading PART_6/7 by passage hash
            Long stimulusId = null;
            int itemGroupOrder = 0;
            String passagesJson = writeJson(sq.passages() == null ? List.of() : sq.passages());
            String groupKey = computeGroupKey(normSourceType, dbPart, sq.audioUrl(), sq.passage(), passagesJson);
            if (groupKey != null) {
                if (dbPart.equals(prevGroupPart) && groupKey.equals(prevGroupKey) && prevStimulusId != null) {
                    stimulusId = prevStimulusId;
                    groupOrder++;
                    itemGroupOrder = groupOrder;
                } else {
                    stimulusId = questionBankService.findOrCreateStimulus(
                            dbPart, sq.passage(), sq.bilingualPassage(), passagesJson,
                            sq.audioUrl(), sq.imageUrl(), sq.transcript(), sq.translation());
                    if (stimulusId != null) {
                        groupOrder = 1;
                        itemGroupOrder = 1;
                    }
                }
                prevGroupPart = dbPart;
                prevGroupKey = groupKey;
                prevStimulusId = stimulusId;
            } else {
                prevGroupPart = null;
                prevGroupKey = null;
                prevStimulusId = null;
                groupOrder = 0;
            }

            Map<String, String> cleanOpts = normalizeOptions(dbPart, sq.options());
            String ans = sq.correctAnswer().trim().toUpperCase(Locale.ROOT);
            String difficulty = normalizeDifficulty(sq.difficulty());
            String difficultySource = "VOCAB_AI_GENERATED".equals(normSourceType)
                    ? "AI_ESTIMATED"
                    : sq.difficulty() == null || sq.difficulty().isBlank() ? "RULE_BASED" : "SOURCE";
            String skill = (sq.skill() != null && !sq.skill().isBlank())
                    ? sq.skill().trim()
                    : (dbPart.matches("PART_[1-4]") ? "Listening (Nghe hiểu)" : "Reading (Đọc hiểu)");
            String contentHash = QuestionBankHashUtil.computeContentHash(
                    dbPart, sq.passage(), sq.transcript(), sq.questionText(), cleanOpts, ans, sq.audioUrl(), sq.imageUrl());

            List<Map<String, Object>> existingRows = jdbc.queryForList("""
                    SELECT id, external_code, version, edited_by_admin, content_hash, deleted_at,
                           approval_status, difficulty_source
                    FROM toeic_question_bank
                    WHERE source_type = ? AND source_id = ? AND source_item_key = ? AND is_current = TRUE
                    ORDER BY deleted_at NULLS FIRST, id DESC
                    LIMIT 1
                    """, normSourceType, sourceId, itemKey);

            if (existingRows.isEmpty()) {
                List<Long> previouslyLinked = jdbc.query("""
                        SELECT question_id
                        FROM question_bank_sources
                        WHERE source_type = ? AND source_id = ? AND source_question_key = ?
                          AND deleted_at IS NULL
                        """, (rs, rowNum) -> rs.getLong(1), normSourceType, sourceId, itemKey);
                if (!previouslyLinked.isEmpty()) {
                    long canonicalId = previouslyLinked.getFirst();
                    String canonicalHash = jdbc.queryForObject(
                            "SELECT content_hash FROM toeic_question_bank WHERE id = ? AND deleted_at IS NULL",
                            String.class, canonicalId);
                    if (Objects.equals(canonicalHash, contentHash)) {
                        linkDictationQuestionIfNeeded(sq, canonicalId);
                        reconcileSourceAndStatus(
                                normSourceType, sourceId, itemKey, expectedOrigin, sq, canonicalId, "ACTIVE");
                        syncedQuestionIds.add(canonicalId);
                        continue;
                    }
                    skippedByReason.merge("SOURCE_CONTENT_CHANGED_CONFLICT", 1, QuestionBankAggregationService::sumCounts);
                    continue;
                }
            }

            if (!existingRows.isEmpty()) {
                Map<String, Object> row = existingRows.getFirst();
                long existingId = ((Number) row.get("id")).longValue();
                if (row.get("deleted_at") != null) {
                    skippedSoftDeleted++;
                    continue;
                }
                if (hasOpenConflict(existingId)) {
                    skippedByReason.merge("OPEN_CONFLICT_PRESERVED", 1, QuestionBankAggregationService::sumCounts);
                    linkDictationQuestionIfNeeded(sq, existingId);
                    continue;
                }
                if (Boolean.TRUE.equals(row.get("edited_by_admin")) && !overrideEdited) {
                    jdbc.update("UPDATE toeic_question_bank SET source_status = 'ACTIVE', updated_at = now() WHERE id = ?", existingId);
                    skippedEdited++;
                    syncedQuestionIds.add(existingId);
                    linkDictationQuestionIfNeeded(sq, existingId);
                    reconcileSourceAndStatus(normSourceType, sourceId, itemKey, expectedOrigin, sq, existingId, "ACTIVE");
                    continue;
                }
                if (questionBankService.isQuestionLocked(existingId)
                        || (Boolean.TRUE.equals(row.get("edited_by_admin")) && overrideEdited)) {
                    int oldVersion = row.get("version") != null ? ((Number) row.get("version")).intValue() : 1;
                    int nextVersion = oldVersion + 1;
                    String oldCode = row.get("external_code") != null
                            ? String.valueOf(row.get("external_code"))
                            : buildExternalCode(normSourceType, sourceId, itemKey);
                    String newCode = QuestionBankService.buildVersionedExternalCode(oldCode, nextVersion);
                    String existingHash = row.get("content_hash") != null ? String.valueOf(row.get("content_hash")) : null;
                    if (Objects.equals(existingHash, contentHash)) {
                        jdbc.update("UPDATE toeic_question_bank SET source_status = 'ACTIVE', updated_at = now() WHERE id = ?", existingId);
                        syncedQuestionIds.add(existingId);
                        linkDictationQuestionIfNeeded(sq, existingId);
                        reconcileSourceAndStatus(normSourceType, sourceId, itemKey, expectedOrigin, sq, existingId, "ACTIVE");
                        continue;
                    }
                    jdbc.update("UPDATE toeic_question_bank SET is_current = FALSE, updated_at = now() WHERE id = ?", existingId);
                    Long newId = insertQuestion(
                            newCode, dbPart, sq, cleanOpts, ans, difficulty, skill,
                            expectedOrigin, normSourceType, sourceId, itemKey,
                            stimulusId, itemGroupOrder, contentHash, nextVersion, existingId);
                    if (newId != null) {
                        versioned++;
                        syncedQuestionIds.add(newId);
                        linkDictationQuestionIfNeeded(sq, newId);
                        reconcileSourceAndStatus(normSourceType, sourceId, itemKey, expectedOrigin, sq, newId, "ACTIVE");
                    }
                    continue;
                }

                if (isExistingQuestionUnchanged(existingId, sq)) {
                    syncedQuestionIds.add(existingId);
                    linkDictationQuestionIfNeeded(sq, existingId);
                    reconcileSourceAndStatus(
                            normSourceType, sourceId, itemKey, expectedOrigin, sq, existingId, "ACTIVE");
                    continue;
                }

                String existingHash = row.get("content_hash") != null ? String.valueOf(row.get("content_hash")) : null;
                boolean hashChanged = !Objects.equals(existingHash, contentHash);
                if (hashChanged) {
                    Long conflictingId = findStemConflict(
                            existingId, dbPart, sq.questionText(), sq.passage(), sq.transcript(),
                            sq.audioUrl(), sq.imageUrl(), cleanOpts, ans);
                    if (conflictingId != null) {
                        int oldVersion = row.get("version") == null ? 1 : ((Number) row.get("version")).intValue();
                        int nextVersion = oldVersion + 1;
                        String oldCode = row.get("external_code") == null
                                ? buildExternalCode(normSourceType, sourceId, itemKey)
                                : String.valueOf(row.get("external_code"));
                        jdbc.update("UPDATE toeic_question_bank SET is_current = FALSE WHERE id = ?", existingId);
                        Long conflictVersionId = insertQuestion(
                                QuestionBankService.buildVersionedExternalCode(oldCode, nextVersion),
                                dbPart, sq, cleanOpts, ans, difficulty, skill, expectedOrigin,
                                normSourceType, sourceId, itemKey, stimulusId, itemGroupOrder,
                                contentHash, nextVersion, existingId);
                        if (conflictVersionId != null) {
                            versioned++;
                            syncedQuestionIds.add(conflictVersionId);
                            linkDictationQuestionIfNeeded(sq, conflictVersionId);
                            reconcileSourceAndStatus(normSourceType, sourceId, itemKey, expectedOrigin, sq,
                                    conflictVersionId, "ACTIVE");
                            recordStemConflict(conflictVersionId, conflictingId);
                            skippedByReason.merge("STEM_OPTIONS_ANSWER_CONFLICT", 1, QuestionBankAggregationService::sumCounts);
                        }
                        continue;
                    }
                }
                jdbc.update("""
                        UPDATE toeic_question_bank
                        SET part = ?, question_text = ?, passage = ?, bilingual_passage = ?,
                            audio_url = ?, image_url = ?, options = ?::jsonb, option_translations = ?::jsonb,
                            correct_answer = ?, explanation = ?, transcript = ?, translation = ?, question_translation = ?, trap_note = ?,
                            vocab_list = ?::jsonb, tags = ?::jsonb,
                            ai_metadata = CASE WHEN ?::jsonb = '{}'::jsonb THEN ai_metadata ELSE ?::jsonb END,
                            difficulty = CASE WHEN difficulty_source = 'MANUAL' THEN difficulty ELSE ? END,
                            skill = ?,
                            source_status = 'ACTIVE',
                            difficulty_source = CASE WHEN difficulty_source = 'MANUAL' THEN 'MANUAL' ELSE ? END,
                            stimulus_id = ?, group_order = ?, content_hash = ?, updated_at = now()
                        WHERE id = ?
                        """,
                        dbPart, sq.questionText().trim(), blankToNull(sq.passage()), blankToNull(sq.bilingualPassage()),
                        blankToNull(sq.audioUrl()), blankToNull(sq.imageUrl()),
                        writeJson(cleanOpts), writeJson(sq.optionTranslations() == null ? Map.of() : sq.optionTranslations()),
                        ans, blankToNull(sq.explanation()), blankToNull(sq.transcript()),
                        blankToNull(sq.translation()), blankToNull(sq.questionTranslation()),
                        blankToNull(sq.trapNote()), writeJson(sq.vocabList() == null ? List.of() : sq.vocabList()),
                        writeJson(sq.tags() == null ? List.of() : sq.tags()),
                        writeJson(sq.metadata() == null ? Map.of() : sq.metadata()),
                        writeJson(sq.metadata() == null ? Map.of() : sq.metadata()),
                        difficulty, skill, difficultySource, stimulusId, itemGroupOrder, contentHash, existingId);
                updated++;
                syncedQuestionIds.add(existingId);
                linkDictationQuestionIfNeeded(sq, existingId);
                reconcileSourceAndStatus(normSourceType, sourceId, itemKey, expectedOrigin, sq, existingId, "ACTIVE");
                continue;
            }

            String externalCode = buildExternalCode(normSourceType, sourceId, itemKey);
            Long duplicateId = findExistingContentDuplicateId(contentHash);
            if (duplicateId != null) {
                linkDictationQuestionIfNeeded(sq, duplicateId);
                reconcileSourceAndStatus(
                        normSourceType, sourceId, itemKey, expectedOrigin, sq, duplicateId, "ACTIVE");
                syncedQuestionIds.add(duplicateId);
                String duplicateOrigin = jdbc.queryForObject(
                        "SELECT origin FROM toeic_question_bank WHERE id = ?", String.class, duplicateId);
                String reason = "MOCK_TEST".equalsIgnoreCase(duplicateOrigin)
                        && !SOURCE_MOCK_TEST.equals(normSourceType)
                        ? "SKIPPED_DUPLICATE_OF_MOCK_TEST"
                        : "LINKED_EXISTING_CONTENT";
                skippedByReason.merge(reason, 1, QuestionBankAggregationService::sumCounts);
                continue;
            }
            Long insertedId = insertQuestionIdempotent(
                    externalCode, dbPart, sq, cleanOpts, ans, difficulty, skill,
                    expectedOrigin, normSourceType, sourceId, itemKey,
                    stimulusId, itemGroupOrder, contentHash);
            if (insertedId != null) {
                created++;
                syncedQuestionIds.add(insertedId);
                linkDictationQuestionIfNeeded(sq, insertedId);
                reconcileSourceAndStatus(normSourceType, sourceId, itemKey, expectedOrigin, sq, insertedId, "ACTIVE");
                Long conflictingId = findStemConflict(
                        insertedId, dbPart, sq.questionText(), sq.passage(), sq.transcript(),
                        sq.audioUrl(), sq.imageUrl(), cleanOpts, ans);
                if (conflictingId != null) {
                    recordStemConflict(insertedId, conflictingId);
                    skippedByReason.merge("STEM_OPTIONS_ANSWER_CONFLICT", 1, QuestionBankAggregationService::sumCounts);
                }
            }
        }

        // Mark missing keys from this source as ORPHANED
        int orphaned = 0;
        List<Map<String, Object>> sourceLinks = jdbc.queryForList("""
                SELECT question_id, source_question_key
                FROM question_bank_sources
                WHERE source_type = ? AND source_id = ? AND deleted_at IS NULL AND source_status <> 'ORPHANED'
                """, normSourceType, sourceId);
        Set<Long> affectedQuestions = new HashSet<>();
        for (Map<String, Object> row : sourceLinks) {
            String key = asStr(row.get("source_question_key"));
            if (!activeKeys.contains(key)) {
                long orphanId = ((Number) row.get("question_id")).longValue();
                jdbc.update("""
                        UPDATE question_bank_sources
                        SET source_status = 'ORPHANED', synced_at = now()
                        WHERE source_type = ? AND source_id = ? AND source_question_key = ?
                        """, normSourceType, sourceId, key);
                affectedQuestions.add(orphanId);
                orphaned++;
            }
        }
        for (Long questionId : affectedQuestions) {
            recomputeQuestionStatusFromStoredRow(questionId);
        }
        enforceStimulusGroupStatus(normSourceType, sourceId);

        return new SyncOutcome(
                normSourceType, sourceId, false,
                created, updated, versioned, skippedEdited, skippedSoftDeleted,
                orphaned, invalidSkipped, skippedByReason, syncedQuestionIds, rejectedTotal, rejectedQuestions);
    }

    @Transactional
    public int markSourceOrphaned(String sourceType, String sourceId) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()) {
            return 0;
        }
        List<Long> questionIds = jdbc.query("""
                SELECT question_id FROM question_bank_sources
                WHERE source_type = ? AND source_id = ? AND source_status <> 'ORPHANED'
                """, (rs, rowNum) -> rs.getLong(1),
                sourceType.trim().toUpperCase(Locale.ROOT), sourceId.trim());
        int updated = jdbc.update("""
                UPDATE toeic_question_bank
                SET source_status = 'ORPHANED', updated_at = now()
                WHERE source_type = ? AND source_id = ? AND deleted_at IS NULL AND source_status <> 'ORPHANED'
                """, sourceType.trim().toUpperCase(Locale.ROOT), sourceId.trim());
        jdbc.update("""
                UPDATE question_bank_sources
                SET source_status = 'ORPHANED', synced_at = now()
                WHERE source_type = ? AND source_id = ?
                """, sourceType.trim().toUpperCase(Locale.ROOT), sourceId.trim());
        for (Long questionId : questionIds) {
            recomputeQuestionStatusFromStoredRow(questionId);
        }
        return updated;
    }

    @Transactional
    public BackfillReport backfillAllSources(boolean dryRun, int limit, int offset, UUID adminId) {
        return backfillSources(null, dryRun, limit, offset, adminId);
    }

    @Transactional
    public BackfillReport backfillOrigin(String origin, boolean dryRun, int limit, int offset, UUID adminId) {
        String sourceType = switch (origin == null ? "" : origin.trim().toUpperCase(Locale.ROOT)) {
            case "READING" -> SOURCE_READING_CARD;
            case "LISTENING" -> SOURCE_LISTENING_DICTATION_CARD;
            case "GRAMMAR" -> SOURCE_GRAMMAR_TOPIC;
            case "VOCABULARY" -> "VOCABULARY";
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Origin hiện hỗ trợ: READING, LISTENING, GRAMMAR, VOCABULARY.");
        };
        return backfillSources(sourceType, dryRun, limit, offset, adminId);
    }

    private BackfillReport backfillSources(
            String sourceTypeFilter, boolean dryRun, int limit, int offset, UUID adminId) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        int safeOffset = Math.max(0, offset);
        List<SourceDescriptor> sources = new ArrayList<>();

        List<Map<String, Object>> readingCards = jdbc.queryForList("""
                SELECT id, title, category, sub_category, tag, status, origin_test_id,
                       passage_text, passage_text_vi, passages::text AS passages_json,
                       sample_questions::text AS sq_json
                FROM reading_exercise_cards
                WHERE origin_test_id IS NULL
                ORDER BY id ASC
                """);
        for (Map<String, Object> r : readingCards) {
            sources.add(new SourceDescriptor(SOURCE_READING_CARD, String.valueOf(r.get("id")), String.valueOf(r.get("title")), r));
        }

        List<Map<String, Object>> listeningCards = jdbc.queryForList("""
                SELECT id, title, part, publication_status
                FROM listening_dictation_cards
                WHERE origin_test_id IS NULL
                ORDER BY id ASC
                """);
        for (Map<String, Object> l : listeningCards) {
            sources.add(new SourceDescriptor(SOURCE_LISTENING_DICTATION_CARD, String.valueOf(l.get("id")), String.valueOf(l.get("title")), l));
        }

        List<Map<String, Object>> grammarTopics = jdbc.queryForList("""
                SELECT id, title, grammar_group, status, difficulty, part, questions::text AS questions_json
                FROM grammar_topics
                WHERE status IS NULL OR status <> 'ARCHIVED'
                ORDER BY id ASC
                """);
        for (Map<String, Object> g : grammarTopics) {
            sources.add(new SourceDescriptor(SOURCE_GRAMMAR_TOPIC, String.valueOf(g.get("id")), String.valueOf(g.get("title")), g));
        }
        if ("VOCABULARY".equals(sourceTypeFilter)
                || SOURCE_VOCAB_GAME.equals(sourceTypeFilter)
                || sourceTypeFilter == null) {
            List<Map<String, Object>> vocabSessions = jdbc.queryForList("""
                    SELECT id::text AS id, set_id, game_type
                    FROM vocabulary_game_sessions
                    WHERE game_type = 'SENTENCE'
                    ORDER BY started_at DESC
                    """);
            for (Map<String, Object> session : vocabSessions) {
                sources.add(new SourceDescriptor(
                        SOURCE_VOCAB_GAME,
                        String.valueOf(session.get("id")),
                        "Vocabulary game " + session.get("set_id"),
                        session));
            }
            List<Map<String, Object>> vocabSets = jdbc.queryForList("""
                    SELECT id, title, status
                    FROM vocabulary_test_sets
                    WHERE deleted_at IS NULL AND status <> 'ARCHIVED'
                    ORDER BY id
                    """);
            for (Map<String, Object> set : vocabSets) {
                sources.add(new SourceDescriptor(
                        SOURCE_VOCAB_WORD_QUIZ,
                        String.valueOf(set.get("id")),
                        String.valueOf(set.get("title")),
                        set));
            }
        }

        if (sourceTypeFilter != null) {
            if ("VOCABULARY".equals(sourceTypeFilter)) {
                sources.removeIf(source -> !Set.of(SOURCE_VOCAB_GAME, SOURCE_VOCAB_WORD_QUIZ)
                        .contains(source.sourceType()));
            } else {
                sources.removeIf(source -> !sourceTypeFilter.equals(source.sourceType()));
            }
        }
        int end = Math.min(sources.size(), safeOffset + safeLimit);
        List<SourceDescriptor> slice = safeOffset >= sources.size() ? List.of() : sources.subList(safeOffset, end);

        int validCount = 0;
        int createdCount = 0;
        int updatedCount = 0;
        int versionedCount = 0;
        Set<String> groupKeys = new HashSet<>();
        Set<String> hashesSeen = new HashSet<>();
        int duplicateContentCount = 0;
        RejectedCollector rejected = new RejectedCollector();
        List<DuplicateDetail> duplicateDetails = new ArrayList<>();
        Map<String, Integer> skippedByReason = new LinkedHashMap<>();
        List<BackfillSourceError> errors = new ArrayList<>();

        for (SourceDescriptor src : slice) {
            try {
                List<SourceQuestion> parsed =
                        SOURCE_READING_CARD.equals(src.sourceType())
                                ? extractReadingQuestions(src.row(), skippedByReason, rejected)
                                : SOURCE_LISTENING_DICTATION_CARD.equals(src.sourceType())
                                        ? extractListeningQuestions(src.sourceId())
                                        : SOURCE_GRAMMAR_TOPIC.equals(src.sourceType())
                                                ? extractGrammarQuestions(src.row(), rejected)
                                                : SOURCE_VOCAB_GAME.equals(src.sourceType())
                                                        ? extractVocabularyGameQuestions(src.sourceId(), rejected)
                                                        : SOURCE_VOCAB_WORD_QUIZ.equals(src.sourceType())
                                                                ? extractVocabularyWordQuiz(src.sourceId(), rejected)
                                                                : List.of();

                if (areSourceQuestionsUnchanged(src.sourceType(), src.sourceId(), parsed)) {
                    continue;
                }

                if (dryRun) {
                    for (SourceQuestion sq : parsed) {
                        String reason = validateSourceQuestion(sq);
                        if (reason != null) {
                            skippedByReason.merge(reason, 1, QuestionBankAggregationService::sumCounts);
                            rejected.add(src.sourceType(), src.sourceId(), sq.sourceItemKey(), reason);
                            continue;
                        }
                        String dbPart = normalizeDbPart(sq.part());
                        String ch = QuestionBankHashUtil.computeContentHash(
                                dbPart, sq.passage(), sq.transcript(), sq.questionText(),
                                normalizeOptions(dbPart, sq.options()), sq.correctAnswer().trim().toUpperCase(Locale.ROOT),
                                sq.audioUrl(), sq.imageUrl());
                        List<Map<String, Object>> existingRows = jdbc.queryForList("""
                                SELECT s.question_id, COALESCE(q.edited_by_admin, false) AS edited_by_admin,
                                       q.source_type AS question_source_type,
                                       q.source_id AS question_source_id,
                                       q.source_item_key AS question_source_item_key,
                                       q.content_hash AS question_content_hash,
                                       q.deleted_at AS question_deleted_at
                                FROM question_bank_sources s
                                JOIN toeic_question_bank q ON q.id = s.question_id
                                WHERE s.source_type = ? AND s.source_id = ? AND s.source_question_key = ?
                                  AND s.deleted_at IS NULL
                                ORDER BY s.id DESC LIMIT 1
                                """, src.sourceType(), src.sourceId(), sq.sourceItemKey());
                        if (!existingRows.isEmpty()) {
                            Map<String, Object> existing = existingRows.getFirst();
                            long existingId = ((Number) existing.get("question_id")).longValue();
                            boolean sameOwner = src.sourceType().equals(existing.get("question_source_type"))
                                    && src.sourceId().equals(existing.get("question_source_id"))
                                    && sq.sourceItemKey().equals(existing.get("question_source_item_key"));
                            if (!sameOwner) {
                                if (Objects.equals(existing.get("question_content_hash"), ch)) {
                                    validCount++;
                                } else {
                                    skippedByReason.merge("SOURCE_CONTENT_CHANGED_CONFLICT", 1, QuestionBankAggregationService::sumCounts);
                                }
                                continue;
                            }
                            if (existing.get("question_deleted_at") != null) {
                                skippedByReason.merge("SOFT_DELETED_QUESTION", 1, QuestionBankAggregationService::sumCounts);
                                continue;
                            }
                            if (hasOpenConflict(existingId)) {
                                skippedByReason.merge("OPEN_CONFLICT_PRESERVED", 1, QuestionBankAggregationService::sumCounts);
                                continue;
                            }
                            if (Boolean.TRUE.equals(existing.get("edited_by_admin"))) {
                                validCount++;
                                skippedByReason.merge("EDITED_BY_ADMIN_PRESERVED", 1, QuestionBankAggregationService::sumCounts);
                                continue;
                            }
                            boolean locked = questionBankService.isQuestionLocked(existingId);
                            if (locked) {
                                validCount++;
                                if (!Objects.equals(existing.get("question_content_hash"), ch)) {
                                    versionedCount++;
                                }
                                continue;
                            }
                            if (isExistingQuestionUnchanged(existingId, sq)) {
                                validCount++;
                                continue;
                            }
                            validCount++;
                            boolean hashChanged = !Objects.equals(existing.get("question_content_hash"), ch);
                            Long conflictingId = hashChanged
                                    ? findStemConflict(
                                            existingId, dbPart, sq.questionText(), sq.passage(), sq.transcript(),
                                            sq.audioUrl(), sq.imageUrl(), normalizeOptions(dbPart, sq.options()),
                                            sq.correctAnswer().trim().toUpperCase(Locale.ROOT))
                                    : null;
                            if (conflictingId == null) {
                                updatedCount++;
                            } else {
                                versionedCount++;
                            }
                            hashesSeen.add(ch);
                            String gk = computeGroupKey(src.sourceType(), dbPart, sq.audioUrl(), sq.passage(),
                                    writeJson(sq.passages() == null ? List.of() : sq.passages()));
                            if (gk != null) groupKeys.add(src.sourceId() + "|" + dbPart + "|" + gk);
                            continue;
                        }
                        Long mockDupId = findExistingMockDuplicateId(ch);
                        if (mockDupId != null) {
                            skippedByReason.merge("SKIPPED_DUPLICATE_OF_MOCK_TEST", 1, QuestionBankAggregationService::sumCounts);
                            duplicateContentCount++;
                            if (duplicateDetails.size() < 25) {
                                duplicateDetails.add(new DuplicateDetail(
                                        src.sourceType(), src.sourceId(), sq.sourceItemKey(), dbPart, ch, mockDupId,
                                        sq.questionText().length() > 80 ? sq.questionText().substring(0, 80) : sq.questionText()));
                            }
                            continue;
                        }
                        if (hashesSeen.contains(ch)) {
                            validCount++;
                            duplicateContentCount++;
                            skippedByReason.merge("LINKED_EXISTING_CONTENT", 1, QuestionBankAggregationService::sumCounts);
                            continue;
                        }
                        Long contentDupId = findExistingContentDuplicateId(ch);
                        if (contentDupId != null) {
                            validCount++;
                            duplicateContentCount++;
                            skippedByReason.merge("LINKED_EXISTING_CONTENT", 1, QuestionBankAggregationService::sumCounts);
                            if (duplicateDetails.size() < 25) {
                                duplicateDetails.add(new DuplicateDetail(
                                        src.sourceType(), src.sourceId(), sq.sourceItemKey(), dbPart, ch, contentDupId,
                                        sq.questionText().length() > 80 ? sq.questionText().substring(0, 80) : sq.questionText()));
                            }
                            continue;
                        }
                        validCount++;
                        createdCount++;
                        hashesSeen.add(ch);
                        String gk = computeGroupKey(src.sourceType(), dbPart, sq.audioUrl(), sq.passage(),
                                writeJson(sq.passages() == null ? List.of() : sq.passages()));
                        if (gk != null) groupKeys.add(src.sourceId() + "|" + dbPart + "|" + gk);
                    }
                } else {
                    SyncOutcome outcome = requiresNewTx.execute(status ->
                            sync(src.sourceType(), src.sourceId(), src.title(), parsed));
                    if (outcome != null) {
                        createdCount += outcome.createdCount();
                        updatedCount += outcome.updatedCount();
                        versionedCount += outcome.versionedCount();
                        validCount += outcome.syncedQuestionIds().size();
                        for (RejectedQuestion item : outcome.rejectedQuestions()) {
                            rejected.add(item.sourceType(), item.sourceId(),
                                    item.sourceQuestionKey(), item.reason());
                        }
                        outcome.skippedByReason().forEach((k, v) ->
                                skippedByReason.merge(k, v, QuestionBankAggregationService::sumCounts));
                        if (outcome.skippedEditedCount() > 0) {
                            skippedByReason.merge("EDITED_BY_ADMIN_PRESERVED", outcome.skippedEditedCount(), QuestionBankAggregationService::sumCounts);
                        }
                        if (outcome.skippedSoftDeletedCount() > 0) {
                            skippedByReason.merge("SOFT_DELETED_QUESTION", outcome.skippedSoftDeletedCount(), QuestionBankAggregationService::sumCounts);
                        }
                    }
                }
            } catch (Exception ex) {
                errors.add(new BackfillSourceError(src.sourceType(), src.sourceId(), ex.getMessage()));
            }
        }

        if (!dryRun) {
            recordAuditRequired(adminId, "QB_AGGREGATION_BACKFILL", null,
                    "Backfill sources=" + slice.size() + " created=" + createdCount + " updated=" + updatedCount);
        }

        return new BackfillReport(
                dryRun,
                slice.size(),
                validCount,
                createdCount,
                updatedCount,
                versionedCount,
                groupKeys.size(),
                duplicateContentCount,
                skippedByReason,
                errors,
                "Part 7 được tách theo dữ liệu passages hoặc tiêu đề === Văn bản N ===; văn bản phẳng không có dấu phân tách được giữ thành một đoạn.",
                duplicateDetails,
                rejected.total(),
                rejected.items());
    }

    public record ListeningLegacyKeyMatchItem(
            long bankQuestionId,
            String sourceId,
            String legacySourceItemKey,
            String matchedStableKey,
            String matchStatus,
            String contentHash
    ) {}

    public record ListeningKeyReconcileReport(
            boolean dryRun,
            int legacyNumericRowsCount,
            int matchedCount,
            int ambiguousCount,
            int unmatchedCount,
            List<ListeningLegacyKeyMatchItem> items
    ) {}

    /**
     * Dry-run reconciliation for legacy LISTENING bank rows keyed by numeric dictation IDs.
     * Matches against current listening_dictation_questions.stable_key by (card_id, content_hash).
     * Never deletes or mutates rows.
     */
    public ListeningKeyReconcileReport reconcileListeningLegacyKeysDryRun() {
        List<Map<String, Object>> legacyBankRows = jdbc.queryForList("""
                SELECT id, source_id, source_item_key, content_hash
                FROM toeic_question_bank
                WHERE source_type = 'LISTENING_DICTATION_CARD'
                  AND deleted_at IS NULL
                  AND source_item_key ~ '^[0-9]+$'
                ORDER BY id ASC
                """);

        int matched = 0;
        int ambiguous = 0;
        int unmatched = 0;
        List<ListeningLegacyKeyMatchItem> items = new ArrayList<>();

        Map<String, Map<String, List<String>>> cardHashToStableKeys = new HashMap<>();
        for (Map<String, Object> row : legacyBankRows) {
            long bankId = ((Number) row.get("id")).longValue();
            String cardId = asStr(row.get("source_id"));
            String legacyKey = asStr(row.get("source_item_key"));
            String hash = asStr(row.get("content_hash"));
            if (cardId.isBlank() || hash.isBlank()) {
                unmatched++;
                items.add(new ListeningLegacyKeyMatchItem(bankId, cardId, legacyKey, null, "UNMATCHED", hash));
                continue;
            }
            Map<String, List<String>> hashMap = cardHashToStableKeys.computeIfAbsent(cardId, cid -> {
                Map<String, List<String>> map = new HashMap<>();
                for (SourceQuestion sq : extractListeningQuestions(cid)) {
                    String dbPart = normalizeDbPart(sq.part());
                    String ch = QuestionBankHashUtil.computeContentHash(
                            dbPart, sq.passage(), sq.transcript(), sq.questionText(),
                            normalizeOptions(dbPart, sq.options()),
                            sq.correctAnswer() != null ? sq.correctAnswer().trim().toUpperCase(Locale.ROOT) : "",
                            sq.audioUrl(), sq.imageUrl());
                    map.computeIfAbsent(ch, k -> new ArrayList<>()).add(sq.sourceItemKey());
                }
                return map;
            });
            List<String> candidates = hashMap.getOrDefault(hash, List.of());
            if (candidates.size() == 1) {
                matched++;
                items.add(new ListeningLegacyKeyMatchItem(
                        bankId, cardId, legacyKey, candidates.getFirst(), "MATCHED", hash));
            } else if (candidates.size() > 1) {
                ambiguous++;
                items.add(new ListeningLegacyKeyMatchItem(
                        bankId, cardId, legacyKey, null, "AMBIGUOUS", hash));
            } else {
                unmatched++;
                items.add(new ListeningLegacyKeyMatchItem(
                        bankId, cardId, legacyKey, null, "UNMATCHED", hash));
            }
        }
        return new ListeningKeyReconcileReport(
                true, legacyBankRows.size(), matched, ambiguous, unmatched, items);
    }

    private Long findExistingMockDuplicateId(String contentHash) {
        if (contentHash == null || contentHash.isBlank()) return null;
        List<Long> ids = jdbc.query("""
                SELECT id FROM toeic_question_bank
                WHERE content_hash = ? AND origin = 'MOCK_TEST' AND is_current = TRUE AND deleted_at IS NULL
                ORDER BY id ASC LIMIT 1
                """, (rs, rowNum) -> rs.getLong(1), contentHash);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private boolean hasOpenConflict(long questionId) {
        Boolean exists = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM question_bank_conflicts
                    WHERE status = 'OPEN' AND (question_id_a = ? OR question_id_b = ?))
                """, Boolean.class, questionId, questionId);
        return Boolean.TRUE.equals(exists);
    }

    private Long findStemConflict(
            long excludedQuestionId,
            String part,
            String questionText,
            String passage,
            String transcript,
            String audioUrl,
            String imageUrl,
            Map<String, String> options,
            String correctAnswer) {
        boolean requiresSharedContext = Set.of("PART_3", "PART_4", "PART_6", "PART_7").contains(part);
        String contextText = blankToNull(passage) != null ? passage.trim() : (blankToNull(transcript) != null ? transcript.trim() : "");
        if (requiresSharedContext) {
            if (contextText.isBlank()) {
                return null;
            }
            List<Long> matches = jdbc.query("""
                    SELECT id
                    FROM toeic_question_bank
                    WHERE id <> ? AND part = ?
                      AND lower(regexp_replace(trim(question_text), '\\s+', ' ', 'g'))
                          = lower(regexp_replace(trim(?), '\\s+', ' ', 'g'))
                      AND lower(regexp_replace(trim(COALESCE(NULLIF(passage, ''), NULLIF(transcript, ''), '')), '\\s+', ' ', 'g'))
                          = lower(regexp_replace(trim(?), '\\s+', ' ', 'g'))
                      AND is_current = TRUE AND deleted_at IS NULL AND status <> 'ARCHIVED'
                      AND approval_status <> 'REJECTED' AND merged_into_id IS NULL
                      AND (correct_answer IS DISTINCT FROM ?
                           OR options IS DISTINCT FROM ?::jsonb)
                      AND NOT EXISTS (
                          SELECT 1 FROM question_bank_duplicate_exclusions e
                          WHERE e.question_id_a = LEAST(toeic_question_bank.id, ?)
                            AND e.question_id_b = GREATEST(toeic_question_bank.id, ?))
                    ORDER BY id ASC LIMIT 1
                    """, (rs, rowNum) -> rs.getLong(1), excludedQuestionId, part, questionText, contextText,
                    correctAnswer, writeJson(options), excludedQuestionId, excludedQuestionId);
            return matches.isEmpty() ? null : matches.getFirst();
        }
        boolean isPart1Or2 = "PART_1".equals(part) || "PART_2".equals(part);
        if (isPart1Or2) {
            String audioId = QuestionBankHashUtil.extractMediaIdentity(audioUrl);
            String imageId = QuestionBankHashUtil.extractMediaIdentity(imageUrl);
            if (audioId.isBlank() && imageId.isBlank()) {
                return null;
            }
            List<Map<String, Object>> candidates = jdbc.queryForList("""
                    SELECT id, audio_url, image_url
                    FROM toeic_question_bank
                    WHERE id <> ? AND part = ?
                      AND lower(regexp_replace(trim(question_text), '\\s+', ' ', 'g'))
                          = lower(regexp_replace(trim(?), '\\s+', ' ', 'g'))
                      AND is_current = TRUE AND deleted_at IS NULL AND status <> 'ARCHIVED'
                      AND approval_status <> 'REJECTED' AND merged_into_id IS NULL
                      AND (correct_answer IS DISTINCT FROM ?
                           OR options IS DISTINCT FROM ?::jsonb)
                      AND NOT EXISTS (
                          SELECT 1 FROM question_bank_duplicate_exclusions e
                          WHERE e.question_id_a = LEAST(toeic_question_bank.id, ?)
                            AND e.question_id_b = GREATEST(toeic_question_bank.id, ?))
                    ORDER BY id ASC
                    """, excludedQuestionId, part, questionText,
                    correctAnswer, writeJson(options), excludedQuestionId, excludedQuestionId);
            for (Map<String, Object> cand : candidates) {
                String candAudio = QuestionBankHashUtil.extractMediaIdentity(asStr(cand.get("audio_url")));
                String candImage = QuestionBankHashUtil.extractMediaIdentity(asStr(cand.get("image_url")));
                boolean audioMatch = !audioId.isBlank() && audioId.equals(candAudio);
                boolean imageMatch = !"PART_1".equals(part) || (!imageId.isBlank() && imageId.equals(candImage));
                if (audioMatch && imageMatch) {
                    return ((Number) cand.get("id")).longValue();
                }
            }
            return null;
        }
        List<Long> matches = jdbc.query("""
                SELECT id
                FROM toeic_question_bank
                WHERE id <> ? AND part = ?
                  AND lower(regexp_replace(trim(question_text), '\\s+', ' ', 'g'))
                      = lower(regexp_replace(trim(?), '\\s+', ' ', 'g'))
                  AND is_current = TRUE AND deleted_at IS NULL AND status <> 'ARCHIVED'
                  AND approval_status <> 'REJECTED' AND merged_into_id IS NULL
                  AND (correct_answer IS DISTINCT FROM ?
                       OR options IS DISTINCT FROM ?::jsonb)
                  AND NOT EXISTS (
                      SELECT 1 FROM question_bank_duplicate_exclusions e
                      WHERE e.question_id_a = LEAST(toeic_question_bank.id, ?)
                        AND e.question_id_b = GREATEST(toeic_question_bank.id, ?))
                ORDER BY id ASC LIMIT 1
                """, (rs, rowNum) -> rs.getLong(1), excludedQuestionId, part, questionText,
                correctAnswer, writeJson(options), excludedQuestionId, excludedQuestionId);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private void recordStemConflict(long firstId, long secondId) {
        long a = Math.min(firstId, secondId);
        long b = Math.max(firstId, secondId);
        jdbc.queryForList("""
                SELECT id FROM toeic_question_bank
                WHERE id IN (?, ?) ORDER BY id FOR UPDATE
                """, a, b);
        Integer activeQuestions = jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE id IN (?, ?) AND is_current = TRUE AND deleted_at IS NULL
                  AND status <> 'ARCHIVED' AND approval_status <> 'REJECTED'
                  AND merged_into_id IS NULL
                """, Integer.class, a, b);
        if (activeQuestions == null || activeQuestions != 2) return;
        jdbc.update("""
                INSERT INTO question_bank_conflicts (
                    question_id_a, question_id_b, normalized_stem, question_hash_a, question_hash_b
                )
                SELECT ?, ?, lower(regexp_replace(trim(qa.question_text), '\\s+', ' ', 'g')),
                       qa.content_hash, qb.content_hash
                FROM toeic_question_bank qa
                JOIN toeic_question_bank qb ON qb.id = ?
                WHERE qa.id = ?
                ON CONFLICT (question_id_a, question_id_b) DO UPDATE SET
                    status = CASE
                        WHEN question_bank_conflicts.status IN (
                            'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED', 'SUPERSEDED'
                        ) AND (
                            question_bank_conflicts.question_hash_a IS DISTINCT FROM EXCLUDED.question_hash_a
                            OR question_bank_conflicts.question_hash_b IS DISTINCT FROM EXCLUDED.question_hash_b
                        ) THEN 'OPEN'
                        ELSE question_bank_conflicts.status
                    END,
                    detected_at = CASE
                        WHEN question_bank_conflicts.status IN (
                            'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED', 'SUPERSEDED'
                        ) AND (
                            question_bank_conflicts.question_hash_a IS DISTINCT FROM EXCLUDED.question_hash_a
                            OR question_bank_conflicts.question_hash_b IS DISTINCT FROM EXCLUDED.question_hash_b
                        ) THEN now()
                        ELSE question_bank_conflicts.detected_at
                    END,
                    resolved_at = CASE
                        WHEN question_bank_conflicts.status IN (
                            'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED', 'SUPERSEDED'
                        ) AND (
                            question_bank_conflicts.question_hash_a IS DISTINCT FROM EXCLUDED.question_hash_a
                            OR question_bank_conflicts.question_hash_b IS DISTINCT FROM EXCLUDED.question_hash_b
                        ) THEN NULL
                        ELSE question_bank_conflicts.resolved_at
                    END,
                    resolved_by = CASE
                        WHEN question_bank_conflicts.status IN (
                            'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED', 'SUPERSEDED'
                        ) AND (
                            question_bank_conflicts.question_hash_a IS DISTINCT FROM EXCLUDED.question_hash_a
                            OR question_bank_conflicts.question_hash_b IS DISTINCT FROM EXCLUDED.question_hash_b
                        ) THEN NULL
                        ELSE question_bank_conflicts.resolved_by
                    END,
                    resolution_note = CASE
                        WHEN question_bank_conflicts.status IN (
                            'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED', 'SUPERSEDED'
                        ) AND (
                            question_bank_conflicts.question_hash_a IS DISTINCT FROM EXCLUDED.question_hash_a
                            OR question_bank_conflicts.question_hash_b IS DISTINCT FROM EXCLUDED.question_hash_b
                        ) THEN 'Reopened: question content changed after the previous decision.'
                        ELSE question_bank_conflicts.resolution_note
                    END,
                    canonical_question_id = CASE
                        WHEN question_bank_conflicts.status IN (
                            'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED', 'SUPERSEDED'
                        ) AND (
                            question_bank_conflicts.question_hash_a IS DISTINCT FROM EXCLUDED.question_hash_a
                            OR question_bank_conflicts.question_hash_b IS DISTINCT FROM EXCLUDED.question_hash_b
                        ) THEN NULL
                        ELSE question_bank_conflicts.canonical_question_id
                    END,
                    question_hash_a = EXCLUDED.question_hash_a,
                    question_hash_b = EXCLUDED.question_hash_b
                """, a, b, b, a);
        Boolean isOpen = jdbc.queryForObject("""
                SELECT status = 'OPEN' FROM question_bank_conflicts
                WHERE question_id_a = ? AND question_id_b = ?
                """, Boolean.class, a, b);
        if (Boolean.TRUE.equals(isOpen)) {
            jdbc.update("""
                    UPDATE toeic_question_bank SET conflict_status = 'CONFLICT', updated_at = now()
                    WHERE id IN (?, ?)
                    """, a, b);
        }
    }

    private List<SourceQuestion> extractVocabularyGameQuestions(String sessionId, RejectedCollector rejected) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.question_index, q.word_id, q.option_word_ids,
                       target.word, target.meaning, target.example, target.level, sets.status AS set_status
                FROM vocabulary_game_session_questions q
                JOIN vocabulary_items target ON target.id = q.word_id
                JOIN vocabulary_game_sessions sessions ON sessions.id = q.session_id
                JOIN vocabulary_test_sets sets ON sets.id = sessions.set_id
                WHERE q.session_id = CAST(? AS UUID)
                ORDER BY q.question_index
                """, sessionId);
        List<SourceQuestion> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object rawOptions = row.get("option_word_ids");
            String[] optionIds = new String[0];
            if (rawOptions instanceof java.sql.Array array) {
                try {
                    Object[] values = (Object[]) array.getArray();
                    optionIds = java.util.Arrays.stream(values).map(String::valueOf).toArray(String[]::new);
                } catch (java.sql.SQLException ignored) {
                    optionIds = new String[0];
                }
            } else if (rawOptions instanceof String[] strings) {
                optionIds = strings;
            }
            Map<String, String> options = new LinkedHashMap<>();
            for (int i = 0; i < optionIds.length; i++) {
                String word = jdbc.queryForObject(
                        "SELECT word FROM vocabulary_items WHERE id = ?",
                        String.class, optionIds[i]);
                options.put(String.valueOf((char) ('A' + i)), word);
            }
            String targetWord = asStr(row.get("word"));
            String meaning = asStr(row.get("meaning"));
            String example = asStr(row.get("example"));
            if (example.isBlank()) example = "Hoàn thành câu bằng từ phù hợp.";
            String stem = example.replaceAll(
                    "(?i)\\b" + java.util.regex.Pattern.quote(targetWord) + "\\b",
                    "___");
            if (stem.equals(example)) {
                stem = "Chọn từ phù hợp cho câu.";
            }
            String answer = options.entrySet().stream()
                    .filter(entry -> targetWord.equalsIgnoreCase(entry.getValue()))
                    .map(entry -> Objects.requireNonNull(entry).getKey())
                    .findFirst()
                    .orElse("");
            String level = asStr(row.get("level"));
            String difficulty = difficultyFromVocabularyLevel(level);
            int index = ((Number) row.get("question_index")).intValue();
            if (answer.isBlank() || options.size() != 4) {
                rejected.add(SOURCE_VOCAB_GAME, sessionId,
                        "VOCAB-GAME-" + sessionId + "-" + index,
                        answer.isBlank() ? "ANSWER_NOT_IN_OPTIONS" : "INVALID_OPTIONS");
                continue;
            }

            out.add(new SourceQuestion(
                    "VOCAB-GAME-" + sessionId + "-" + index,
                    "PART_5", stem, null, null, null, null,
                    options, Map.of(), answer,
                    "Từ vựng: " + meaning, null, null, null,
                    List.of(Map.of("wordId", asStr(row.get("word_id")), "word", targetWord)),
                    difficulty, "Vocabulary (Từ vựng)", null, null,
                    "PUBLISHED".equalsIgnoreCase(asStr(row.get("set_status"))),
                    "DRAFT".equalsIgnoreCase(asStr(row.get("set_status"))
                            ) ? "Bộ từ đang ở trạng thái nháp." : null));
        }
        return out;
    }

    private List<SourceQuestion> extractVocabularyWordQuiz(String setId, RejectedCollector rejected) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT target.id, target.word, target.meaning, target.level, sets.status AS set_status
                FROM vocabulary_items target
                JOIN vocabulary_test_sets sets ON sets.id = target.set_id
                WHERE target.set_id = ? AND target.deleted_at IS NULL
                ORDER BY target.order_index, target.id
                """, setId);
        List<SourceQuestion> questions = new ArrayList<>();
        for (Map<String, Object> target : rows) {
            String targetId = asStr(target.get("id"));
            String targetMeaning = asStr(target.get("meaning"));
            String sourceKey = "VOCAB-WORD-QUIZ-" + targetId;
            if (targetMeaning.isBlank()) {
                rejected.add(SOURCE_VOCAB_WORD_QUIZ, setId, sourceKey, "MISSING_ANSWER_TEXT");
                continue;
            }
            List<Map<String, Object>> distractors = rows.stream()
                    .filter(candidate -> !targetId.equals(asStr(candidate.get("id"))))
                    .filter(candidate -> !targetMeaning.equalsIgnoreCase(asStr(candidate.get("meaning"))))
                    .limit(3)
                    .toList();
            if (distractors.size() < 3) {
                rejected.add(SOURCE_VOCAB_WORD_QUIZ, setId, sourceKey, "INSUFFICIENT_DISTRACTORS");
                continue;
            }
            List<Map<String, Object>> answerRows = new ArrayList<>();
            answerRows.add(target);
            answerRows.addAll(distractors);
            java.util.Collections.shuffle(answerRows, new java.util.Random(targetId.hashCode()));
            Map<String, String> options = new LinkedHashMap<>();
            String correctAnswer = "";
            for (int i = 0; i < answerRows.size(); i++) {
                String key = String.valueOf((char) ('A' + i));
                options.put(key, asStr(answerRows.get(i).get("meaning")));
                if (targetId.equals(asStr(answerRows.get(i).get("id")))) correctAnswer = key;
            }
            String word = asStr(target.get("word"));
            String level = asStr(target.get("level"));
            String difficulty = difficultyFromVocabularyLevel(level);
            questions.add(new SourceQuestion(
                    sourceKey, "VOCABULARY",
                    "What is the meaning of \"" + word + "\"?",
                    null, null, null, null, options, Map.of(), correctAnswer,
                    null, null, null, null,
                    List.of(Map.of("wordId", targetId, "word", word)),
                    difficulty, "Vocabulary (Từ vựng)", null, null,
                    "PUBLISHED".equalsIgnoreCase(asStr(target.get("set_status"))),
                    "DRAFT".equalsIgnoreCase(asStr(target.get("set_status")))
                            ? "Bộ từ đang ở trạng thái nháp." : null));
        }
        return questions;
    }

    private String difficultyFromVocabularyLevel(String level) {
        return switch (level == null ? "" : level.trim().toUpperCase(Locale.ROOT)) {
            case "A1" -> "450-550";
            case "A2" -> "550-650";
            case "B1", "B2" -> "650-750";
            case "C1" -> "750-850";
            case "C2" -> "850-900+";
            default -> "650-750";
        };
    }

    private Long findExistingContentDuplicateId(String contentHash) {
        if (contentHash == null || contentHash.isBlank()) return null;
        List<Long> ids = jdbc.query("""
                SELECT id FROM toeic_question_bank
                WHERE content_hash = ? AND is_current = TRUE AND deleted_at IS NULL
                ORDER BY id ASC LIMIT 1
                """, (rs, rowNum) -> rs.getLong(1), contentHash);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    public List<SourceQuestion> extractGrammarQuestionsFromTopic(String topicId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, title, grammar_group, status, difficulty, part, questions::text AS questions_json
                FROM grammar_topics
                WHERE id = ? AND (status IS NULL OR status <> 'ARCHIVED') AND deleted_at IS NULL
                """, topicId);
        if (rows.isEmpty()) return List.of();
        return extractGrammarQuestions(rows.getFirst(), new RejectedCollector());
    }

    private List<SourceQuestion> extractGrammarQuestions(Map<String, Object> topic, RejectedCollector rejected) {
        if (topic == null) return List.of();
        String topicId = asStr(topic.get("id"));
        String topicTitle = asStr(topic.get("title"));
        boolean published = "PUBLISHED".equalsIgnoreCase(asStr(topic.get("status")));
        String topicDifficulty = normalizeDifficulty(asStr(topic.get("difficulty")));
        String part = normalizeDbPart(asStr(topic.get("part")).replace("Part ", "PART_").replace(" ", "_"));
        if (part.isBlank()) part = "PART_5";
        JsonNode questions = parseJsonObject(asStr(topic.get("questions_json")));
        if (questions == null || !questions.isArray()) {
            rejected.add(SOURCE_GRAMMAR_TOPIC, topicId, "TOPIC", "INVALID_QUESTION_LIST");
            return List.of();
        }
        List<SourceQuestion> out = new ArrayList<>();
        int index = 0;
        for (JsonNode q : questions) {
            index++;
            String key = "GRAMMAR-" + topicId + "-" + index;
            if (q == null || q.isNull()) {
                rejected.add(SOURCE_GRAMMAR_TOPIC, topicId, key, "NULL_QUESTION");
                continue;
            }
            String stem = firstText(q, "questionText", "question", "stem");
            Map<String, String> options = parseOptionsMap(q.path("options"));
            String answer = firstText(q, "correctAnswer", "answer", "key").toUpperCase(Locale.ROOT);
            String reason = stem.isBlank() ? "MISSING_QUESTION_TEXT"
                    : options.size() < 2 ? "INVALID_OPTIONS"
                    : answer.isBlank() ? "MISSING_ANSWER" : null;
            if (reason != null) {
                rejected.add(SOURCE_GRAMMAR_TOPIC, topicId, key, reason);
                continue;
            }
            String qDifficulty = firstText(q, "difficulty");
            String effectiveDifficulty = qDifficulty.isBlank()
                    ? topicDifficulty
                    : QuestionBankCanonicalValidator.normalizeDifficulty(qDifficulty);
            Map<String, String> optTrans = parseOptionsMap(q.path("optionTranslations"));
            String qTranslation = firstText(q, "questionTranslation", "translation");
            String translation = firstText(q, "translation");
            List<String> tags = new ArrayList<>();
            if (topicTitle != null && !topicTitle.isBlank()) tags.add(topicTitle);
            String grammarGroup = asStr(topic.get("grammar_group"));
            if (grammarGroup != null && !grammarGroup.isBlank()) tags.add(grammarGroup);
            out.add(new SourceQuestion(
                    key, part, stem, null, null, null, null, options, optTrans, answer,
                    firstText(q, "explanation"), null, translation.isBlank() ? null : translation,
                    firstText(q, "trapNote"),
                    parseVocabList(q.path("vocabList")), effectiveDifficulty,
                    "Grammar (Ngữ pháp)", null, null, published, null, Map.of(),
                    qTranslation.isBlank() ? null : qTranslation, List.copyOf(tags)));
        }
        return out;
    }

    public List<SourceQuestion> extractReadingQuestionsFromCard(String cardId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, title, category, sub_category, tag, status, origin_test_id,
                       passage_text, passage_text_vi, passages::text AS passages_json,
                       sample_questions::text AS sq_json
                FROM reading_exercise_cards
                WHERE id = ?
                """, cardId);
        if (rows.isEmpty()) return List.of();
        return extractReadingQuestions(rows.getFirst(), new LinkedHashMap<>());
    }

    public List<SourceQuestion> extractListeningQuestions(String cardId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT q.id, q.stable_key, q.part, q.question_text, q.audio_url, q.image_url,
                       q.full_transcript, q.vietnamese_translation,
                       q.options::text AS options_json, q.option_translations::text AS opt_tr_json,
                       q.correct_answer, q.explanation, q.trap_note, q.vocab_list::text AS vocab_json,
                       q.bank_question_id, c.publication_status
                FROM listening_dictation_questions q
                JOIN listening_dictation_cards c ON c.id = q.card_id
                WHERE q.card_id = ?
                ORDER BY q.question_index ASC, q.id ASC
                """, cardId);
        List<SourceQuestion> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            long qId = ((Number) r.get("id")).longValue();
            String stableKey = asStr(r.get("stable_key"));
            String sourceItemKey = !stableKey.isBlank() ? stableKey : String.valueOf(qId);
            Map<String, String> opts = parseOptionsMap(r.get("options_json"));
            Map<String, String> optTr = parseOptionsMap(r.get("opt_tr_json"));
            List<Map<String, Object>> vocab = parseVocabList(r.get("vocab_json"));
            Long bankQId = r.get("bank_question_id") != null ? ((Number) r.get("bank_question_id")).longValue() : null;
            out.add(new SourceQuestion(
                    sourceItemKey,
                    asStr(r.get("part")),
                    asStr(r.get("question_text")),
                    null,
                    null,
                    asStr(r.get("audio_url")),
                    asStr(r.get("image_url")),
                    opts,
                    optTr,
                    asStr(r.get("correct_answer")),
                    asStr(r.get("explanation")),
                    asStr(r.get("full_transcript")),
                    asStr(r.get("vietnamese_translation")),
                    asStr(r.get("trap_note")),
                    vocab,
                    "650-750",
                    "Listening (Nghe hiểu)",
                    bankQId,
                    qId,
                    "PUBLISHED".equalsIgnoreCase(asStr(r.get("publication_status"))),
                    null));
        }
        return out;
    }

    private List<SourceQuestion> extractReadingQuestions(Map<String, Object> cardRow, Map<String, Integer> skippedByReason) {
        return extractReadingQuestions(cardRow, skippedByReason, new RejectedCollector());
    }

    private List<SourceQuestion> extractReadingQuestions(
            Map<String, Object> cardRow,
            Map<String, Integer> skippedByReason,
            RejectedCollector rejected) {
        String category = asStr(cardRow.get("category"));
        String part = inferReadingPart(category);
        if (part == null) {
            skippedByReason.merge("UNRECOGNIZED_READING_PART", 1, QuestionBankAggregationService::sumCounts);
            rejected.add(SOURCE_READING_CARD, asStr(cardRow.get("id")), "CARD", "UNRECOGNIZED_READING_PART");
            return List.of();
        }
        String fallbackPassage = asStr(cardRow.get("passage_text"));
        List<Map<String, Object>> cardPassages = parsePassagesJson(asStr(cardRow.get("passages_json")));
        if (fallbackPassage == null || fallbackPassage.isBlank()) {
            fallbackPassage = combinePassagesJson(asStr(cardRow.get("passages_json")));
        }
        if ("PART_7".equals(part) && cardPassages.isEmpty()) {
            cardPassages = splitPassageBlocks(fallbackPassage);
        }
        String fallbackPassageVi = asStr(cardRow.get("passage_text_vi"));
        String cardTag = asStr(cardRow.get("tag"));
        String cardSubCat = asStr(cardRow.get("sub_category"));
        List<String> cardTags = new ArrayList<>();
        if (cardRow.get("origin_test_id") == null) {
            if (category != null && !category.isBlank()) cardTags.add(category);
            if (cardSubCat != null && !cardSubCat.isBlank()) cardTags.add(cardSubCat);
            if (cardTag != null && !cardTag.isBlank()) cardTags.add(cardTag);
        }
        String sqJson = asStr(cardRow.get("sq_json"));
        if (sqJson == null || sqJson.isBlank()) {
            rejected.add(SOURCE_READING_CARD, asStr(cardRow.get("id")), "CARD", "MISSING_QUESTION_ROWS");
            return List.of();
        }

        List<SourceQuestion> out = new ArrayList<>();
        try {
            JsonNode arr = objectMapper.readTree(sqJson);
            if (!arr.isArray()) {
                rejected.add(SOURCE_READING_CARD, asStr(cardRow.get("id")), "CARD", "INVALID_QUESTION_LIST");
                return List.of();
            }
            for (int i = 0; i < arr.size(); i++) {
                JsonNode q = arr.get(i);
                String key = q.path("id").asText("").trim();
                if (key.isBlank()) key = "IDX-" + i;
                String qText = q.path("question").asText("").trim();
                Map<String, String> opts = new LinkedHashMap<>();
                JsonNode optsNode = q.path("options");
                List<String> letters = List.of("A", "B", "C", "D");
                if (optsNode.isArray() && optsNode.size() == 4) {
                    for (int k = 0; k < 4; k++) {
                        opts.put(letters.get(k), optsNode.get(k).asText("").trim());
                    }
                }
                int correctIdx = q.path("correctIndex").asInt(-1);
                String correctAns = (correctIdx >= 0 && correctIdx <= 3) ? letters.get(correctIdx) : "";
                String questionPassage = q.path("passageText").asText("").trim();
                String passage = questionPassage;
                if (passage.isBlank() && fallbackPassage != null) passage = fallbackPassage;
                List<Map<String, Object>> questionPassages = normalizePassages(q.path("passages"));
                if ("PART_7".equals(part) && questionPassages.isEmpty()) {
                    questionPassages = !cardPassages.isEmpty()
                            ? cardPassages
                            : splitPassageBlocks(questionPassage.isBlank() ? passage : questionPassage);
                }
                String passageVi = q.path("passageTextVi").asText("").trim();
                if (passageVi.isBlank() && fallbackPassageVi != null) passageVi = fallbackPassageVi;
                if (passage.isBlank() && !questionPassages.isEmpty()) {
                    passage = combinePassagesJson(writeJson(questionPassages));
                }
                if (passageVi.isBlank()) {
                    passageVi = questionPassages.stream()
                            .map(item -> String.valueOf(item.getOrDefault("textVi", "")))
                            .filter(text -> !text.isBlank())
                            .collect(java.util.stream.Collectors.joining("\n\n"));
                }
                List<Map<String, Object>> vocab = q.path("vocabList").isArray()
                        ? objectMapper.convertValue(q.path("vocabList"), new TypeReference<>() {})
                        : List.of();
                Map<String, String> optTrans = parseOptionsMap(q.path("optionTranslations"));
                String qTranslation = firstText(q, "questionTranslation", "translation", "bilingual");
                String translation = firstText(q, "translation", "bilingual");
                String qDiff = firstText(q, "difficulty");
                String difficulty = !qDiff.isBlank()
                        ? QuestionBankCanonicalValidator.normalizeDifficulty(qDiff)
                        : (cardTag != null && !cardTag.isBlank()
                                && QuestionBankCanonicalValidator.VALID_DIFFICULTIES.contains(cardTag.trim())
                                ? cardTag.trim() : "650-750");

                out.add(new SourceQuestion(
                        key,
                        part,
                        qText,
                        passage,
                        passageVi,
                        null,
                        null,
                        opts,
                        optTrans,
                        correctAns,
                        q.path("explanation").asText("").trim(),
                        null,
                        translation.isBlank() ? null : translation,
                        firstText(q, "trapNote"),
                        vocab,
                        difficulty,
                        "Reading (Đọc hiểu)",
                        null,
                        null,
                        "published".equalsIgnoreCase(asStr(cardRow.get("status"))),
                        null,
                        Map.of(),
                        qTranslation.isBlank() ? null : qTranslation,
                        List.copyOf(cardTags),
                        questionPassages));
            }
        } catch (Exception ex) {
            log.warn("Failed to parse Reading sample_questions for card {}: {}", cardRow.get("id"), ex.getMessage());
            rejected.add(SOURCE_READING_CARD, asStr(cardRow.get("id")), "CARD", "INVALID_QUESTION_JSON");
        }
        return out;
    }

    private String inferReadingPart(String category) {
        if (category == null) return null;
        return switch (category.trim().toLowerCase(Locale.ROOT)) {
            case "part5" -> "PART_5";
            case "part6" -> "PART_6";
            case "part7" -> "PART_7";
            default -> null;
        };
    }

    private String validateSourceQuestion(SourceQuestion sq) {
        return QuestionBankCanonicalValidator.validateForAggregation(sq);
    }

    private String combinePassagesJson(String passagesJson) {
        if (passagesJson == null || passagesJson.isBlank()) return "";
        try {
            JsonNode arr = objectMapper.readTree(passagesJson);
            if (!arr.isArray() || arr.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            for (JsonNode p : arr) {
                String label = firstText(p, "label", "title");
                String content = firstText(p, "content", "text", "passage", "passageText");
                if (content.isBlank()) continue;
                if (!sb.isEmpty()) sb.append("\n\n");
                if (!label.isBlank()) sb.append("=== ").append(label).append(" ===\n");
                sb.append(content);
            }
            return sb.toString();
        } catch (Exception ex) {
            return "";
        }
    }

    private List<Map<String, Object>> parsePassagesJson(String passagesJson) {
        if (passagesJson == null || passagesJson.isBlank()) return List.of();
        try {
            return normalizePassages(objectMapper.readTree(passagesJson));
        } catch (Exception ex) {
            log.warn("Failed to parse Reading passages JSON: {}", ex.getMessage());
            return List.of();
        }
    }

    private List<Map<String, Object>> normalizePassages(JsonNode passagesNode) {
        if (passagesNode == null || !passagesNode.isArray()) return List.of();
        List<Map<String, Object>> passages = new ArrayList<>();
        for (JsonNode passage : passagesNode) {
            String content = firstText(passage, "content", "text", "passage", "passageText", "body");
            if (content.isBlank()) continue;
            Map<String, Object> normalized = new LinkedHashMap<>();
            String label = firstText(passage, "label", "title", "name");
            if (!label.isBlank()) normalized.put("label", label);
            normalized.put("content", content);
            String translation = firstText(passage, "textVi", "translation", "contentVi", "passageTextVi");
            if (!translation.isBlank()) normalized.put("textVi", translation);
            passages.add(normalized);
        }
        return passages;
    }

    private List<Map<String, Object>> splitPassageBlocks(String passageText) {
        if (passageText == null || passageText.isBlank()) return List.of();
        Matcher matcher = PASSAGE_HEADING.matcher(passageText);
        List<Map<String, Object>> passages = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Integer> contentStarts = new ArrayList<>();
        List<Integer> headingStarts = new ArrayList<>();
        while (matcher.find()) {
            headingStarts.add(matcher.start());
            labels.add(matcher.group(1).trim());
            contentStarts.add(matcher.end());
        }
        if (labels.isEmpty()) {
            return List.of(Map.of("label", "Văn bản 1", "content", passageText.trim()));
        }
        String preamble = passageText.substring(0, headingStarts.getFirst()).trim();
        if (!preamble.isBlank()) {
            passages.add(Map.of("label", "Văn bản 1", "content", preamble));
        }
        for (int i = 0; i < labels.size(); i++) {
            int contentEnd = i + 1 < headingStarts.size() ? headingStarts.get(i + 1) : passageText.length();
            String content = passageText.substring(contentStarts.get(i), contentEnd).trim();
            if (content.isBlank()) continue;
            String label = labels.get(i);
            if (label.isBlank()) label = "Văn bản " + (passages.size() + 1);
            passages.add(Map.of("label", label, "content", content));
        }
        return passages;
    }

    private Long insertQuestionIdempotent(
            String externalCode,
            String dbPart,
            SourceQuestion sq,
            Map<String, String> cleanOpts,
            String ans,
            String difficulty,
            String skill,
            String origin,
            String sourceType,
            String sourceId,
            String sourceItemKey,
            Long stimulusId,
            int groupOrder,
            String contentHash) {
        List<Long> inserted = jdbc.query("""
                INSERT INTO toeic_question_bank (
                    external_code, part, question_text, passage, bilingual_passage,
                    audio_url, image_url, options, option_translations, correct_answer,
                    explanation, transcript, translation, question_translation, trap_note, vocab_list, tags, ai_metadata,
                    difficulty, status, skill,
                    origin, source_type, source_id, source_item_key, source_status,
                    auto_generated, edited_by_admin, approval_status,
                    stimulus_id, group_order, content_hash, version, is_current, updated_at
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?::jsonb, ?::jsonb, ?,
                    ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb,
                    ?, 'DRAFT', ?,
                    ?, ?, ?, ?, 'ACTIVE',
                    (? = 'VOCAB_AI_GENERATED'), FALSE, 'DRAFT',
                    ?, ?, ?, 1, TRUE, now()
                )
                ON CONFLICT DO NOTHING
                RETURNING id
                """, (rs, rowNum) -> rs.getLong(1),
                externalCode, dbPart, sq.questionText().trim(), blankToNull(sq.passage()), blankToNull(sq.bilingualPassage()),
                blankToNull(sq.audioUrl()), blankToNull(sq.imageUrl()),
                writeJson(cleanOpts), writeJson(sq.optionTranslations() == null ? Map.of() : sq.optionTranslations()),
                ans, blankToNull(sq.explanation()), blankToNull(sq.transcript()),
                blankToNull(sq.translation()), blankToNull(sq.questionTranslation()),
                blankToNull(sq.trapNote()), writeJson(sq.vocabList() == null ? List.of() : sq.vocabList()),
                writeJson(sq.tags() == null ? List.of() : sq.tags()),
                writeJson(sq.metadata() == null ? Map.of() : sq.metadata()),
                difficulty, skill, origin, sourceType, sourceId, sourceItemKey, sourceType,
                stimulusId, groupOrder, contentHash);
        if (!inserted.isEmpty()) {
            return inserted.getFirst();
        }
        List<Long> existing = jdbc.query("""
                SELECT id
                FROM toeic_question_bank
                WHERE source_type = ? AND source_id = ? AND source_item_key = ?
                  AND is_current = TRUE AND deleted_at IS NULL
                """, (rs, rowNum) -> rs.getLong("id"), sourceType, sourceId, sourceItemKey);
        if (existing.isEmpty()) {
            throw new IllegalStateException(
                    "Question external code conflicts with a different source item.");
        }
        return existing.getFirst();
    }

    private Long insertQuestion(
            String externalCode,
            String dbPart,
            SourceQuestion sq,
            Map<String, String> cleanOpts,
            String ans,
            String difficulty,
            String skill,
            String origin,
            String sourceType,
            String sourceId,
            String sourceItemKey,
            Long stimulusId,
            int groupOrder,
            String contentHash,
            int version,
            Long parentQuestionId) {
        return jdbc.queryForObject("""
                INSERT INTO toeic_question_bank (
                    external_code, part, question_text, passage, bilingual_passage,
                    audio_url, image_url, options, option_translations, correct_answer,
                    explanation, transcript, translation, question_translation, trap_note, vocab_list, tags, ai_metadata,
                    difficulty, status, skill,
                    origin, source_type, source_id, source_item_key, source_status,
                    auto_generated, edited_by_admin, approval_status,
                    stimulus_id, group_order, content_hash, version, parent_question_id, is_current, updated_at
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?::jsonb, ?::jsonb, ?,
                    ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb,
                    ?, 'DRAFT', ?,
                    ?, ?, ?, ?, 'ACTIVE',
                    (? = 'VOCAB_AI_GENERATED'), FALSE, 'DRAFT',
                    ?, ?, ?, ?, ?, TRUE, now()
                )
                RETURNING id
                """, Long.class,
                externalCode, dbPart, sq.questionText().trim(), blankToNull(sq.passage()), blankToNull(sq.bilingualPassage()),
                blankToNull(sq.audioUrl()), blankToNull(sq.imageUrl()),
                writeJson(cleanOpts), writeJson(sq.optionTranslations() == null ? Map.of() : sq.optionTranslations()),
                ans, blankToNull(sq.explanation()), blankToNull(sq.transcript()),
                blankToNull(sq.translation()), blankToNull(sq.questionTranslation()),
                blankToNull(sq.trapNote()), writeJson(sq.vocabList() == null ? List.of() : sq.vocabList()),
                writeJson(sq.tags() == null ? List.of() : sq.tags()),
                writeJson(sq.metadata() == null ? Map.of() : sq.metadata()),
                difficulty, skill, origin, sourceType, sourceId, sourceItemKey, sourceType,
                stimulusId, groupOrder, contentHash, version, parentQuestionId);
    }

    private void linkDictationQuestionIfNeeded(SourceQuestion sq, long bankQuestionId) {
        if (sq.listeningDictationQuestionId() != null) {
            jdbc.update("UPDATE listening_dictation_questions SET bank_question_id = ? WHERE id = ?",
                    bankQuestionId, sq.listeningDictationQuestionId());
        }
    }

    private void reconcileSourceAndStatus(
            String sourceType,
            String sourceId,
            String sourceItemKey,
            String origin,
            SourceQuestion sq,
            long questionId,
            String sourceStatus) {
        jdbc.update("""
                INSERT INTO question_bank_sources (
                    question_id, origin, source_type, source_id, source_question_key, source_status, synced_at, source_metadata
                ) VALUES (?, ?, ?, ?, ?, ?, now(), ?::jsonb)
                ON CONFLICT (source_type, source_id, source_question_key) DO UPDATE
                SET question_id = EXCLUDED.question_id,
                    origin = EXCLUDED.origin,
                    source_status = EXCLUDED.source_status,
                    synced_at = now(),
                    source_metadata = EXCLUDED.source_metadata,
                    deleted_at = NULL
                """,
                questionId, origin, sourceType, sourceId, sourceItemKey, sourceStatus,
                writeJson(sourceMetadata(sq)));

        Map<String, Object> state = jdbc.queryForMap("""
                SELECT status_set_by_admin, approval_status, auto_generated, difficulty_source
                FROM toeic_question_bank WHERE id = ?
                """, questionId);
        boolean statusSetByAdmin = Boolean.TRUE.equals(state.get("status_set_by_admin"));
        String approvalStatus = asStr(state.get("approval_status"));
        boolean autoGenerated = Boolean.TRUE.equals(state.get("auto_generated"));
        boolean aiOrImport = autoGenerated
                || "VOCAB_AI_GENERATED".equalsIgnoreCase(sourceType)
                || "IMPORT".equalsIgnoreCase(origin)
                || "IMPORT_FILE".equalsIgnoreCase(origin)
                || "MANUAL".equalsIgnoreCase(origin);
        boolean missingRequired = hasMissingRequiredQuestionData(sq);
        boolean locked = questionBankService.isQuestionLocked(questionId);
        Integer publishedSourceCount = jdbc.queryForObject("""
                SELECT count(*)
                FROM question_bank_sources
                WHERE question_id = ? AND source_status = 'ACTIVE' AND deleted_at IS NULL
                  AND origin NOT IN ('IMPORT','IMPORT_FILE','MANUAL')
                  AND source_metadata->>'published' = 'true'
                """, Integer.class, questionId);
        boolean sourcePublished = publishedSourceCount != null && publishedSourceCount > 0;
        if (!sourcePublished && !aiOrImport) {
            Integer activeDirectSourceCount = jdbc.queryForObject("""
                    SELECT count(*) FROM question_bank_sources
                    WHERE question_id = ? AND source_status = 'ACTIVE' AND deleted_at IS NULL
                      AND origin NOT IN ('IMPORT','IMPORT_FILE','MANUAL')
                    """, Integer.class, questionId);
            sourcePublished = activeDirectSourceCount != null && activeDirectSourceCount > 0
                    && Boolean.TRUE.equals(sq.sourcePublished());
        }

        QuestionBankStatusResolver.StatusResolution resolution =
                QuestionBankStatusResolver.resolveEffectiveStatus(
                        statusSetByAdmin, approvalStatus, "REJECTED".equalsIgnoreCase(approvalStatus),
                        sourcePublished, missingRequired, locked, aiOrImport);

        jdbc.update("""
                UPDATE toeic_question_bank
                SET approval_status = ?, status_reason = ?, source_status = ?,
                    difficulty_source = CASE WHEN difficulty_source = 'MANUAL' THEN 'MANUAL'
                                             WHEN ? THEN 'AI_ESTIMATED'
                                             WHEN ? THEN 'SOURCE' ELSE 'RULE_BASED' END,
                    updated_at = now()
                WHERE id = ?
                """, resolution.approvalStatus(), resolution.statusReason(),
                "ORPHANED".equalsIgnoreCase(sourceStatus) ? "ORPHANED" : "ACTIVE",
                "VOCAB_AI_GENERATED".equalsIgnoreCase(sourceType),
                sq.difficulty() != null && !sq.difficulty().isBlank(), questionId);
        syncNativeVocabularyLinks(sourceType, questionId, sq.vocabList());
    }

    private Map<String, Object> sourceMetadata(SourceQuestion question) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (question.metadata() != null) metadata.putAll(question.metadata());
        metadata.put("published", Boolean.TRUE.equals(question.sourcePublished()));
        return metadata;
    }

    private void syncNativeVocabularyLinks(
            String sourceType, long questionId, List<Map<String, Object>> vocabularyItems) {
        if (!Set.of("VOCAB_WORD_QUIZ", "VOCAB_GAME", "VOCAB_AI_GENERATED")
                .contains(sourceType.toUpperCase(Locale.ROOT))
                || vocabularyItems == null) {
            return;
        }
        for (Map<String, Object> item : vocabularyItems) {
            String vocabularyId = asStr(item.get("wordId")).trim();
            if (vocabularyId.isBlank()) continue;
            jdbc.update("""
                    INSERT INTO question_bank_vocabulary (
                        question_id, vocabulary_id, link_source, link_type, confirmed_by_admin
                    ) VALUES (?, ?, 'AUTO', 'SOURCE_NATIVE', FALSE)
                    ON CONFLICT (question_id, vocabulary_id) DO UPDATE
                    SET deleted_at = NULL,
                        link_type = CASE WHEN question_bank_vocabulary.link_type = 'MANUAL'
                                         THEN 'MANUAL' ELSE 'SOURCE_NATIVE' END
                    """, questionId, vocabularyId);
        }
    }

    private boolean hasMissingRequiredQuestionData(SourceQuestion sq) {
        if (sq == null) return true;
        if (sq.options() == null
                || sq.options().size() < 2
                || sq.correctAnswer() == null
                || sq.correctAnswer().isBlank()) {
            return true;
        }
        String part = normalizeDbPart(sq.part());
        if (part.startsWith("PART_1") || part.startsWith("PART_3") || part.startsWith("PART_4")) {
            if (sq.audioUrl() == null || sq.audioUrl().isBlank()) return true;
        }
        if (part.matches("PART_[1-4]") && (sq.transcript() == null || sq.transcript().isBlank())) return true;
        if ("PART_1".equals(part) && (sq.imageUrl() == null || sq.imageUrl().isBlank())) return true;
        if (!sq.options().containsKey(sq.correctAnswer().trim().toUpperCase(Locale.ROOT))) return true;
        return false;
    }

    private void recomputeQuestionStatusFromStoredRow(long questionId) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT approval_status, status_set_by_admin, origin, part, audio_url, image_url,
                       transcript, options::text AS options_json, correct_answer
                FROM toeic_question_bank WHERE id = ?
                """, questionId);
        Integer directPublishedCount = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE question_id = ? AND source_status = 'ACTIVE' AND deleted_at IS NULL
                  AND origin NOT IN ('IMPORT','IMPORT_FILE','MANUAL')
                  AND source_metadata->>'published' = 'true'
                """, Integer.class, questionId);
        Integer activeSourceCount = jdbc.queryForObject("""
                SELECT count(*) FROM question_bank_sources
                WHERE question_id = ? AND source_status = 'ACTIVE' AND deleted_at IS NULL
                """, Integer.class, questionId);
        String approvalStatus = asStr(row.get("approval_status"));
        String origin = asStr(row.get("origin"));
        boolean importOrManual = "IMPORT".equalsIgnoreCase(origin)
                || "IMPORT_FILE".equalsIgnoreCase(origin)
                || "MANUAL".equalsIgnoreCase(origin);
        boolean locked = questionBankService.isQuestionLocked(questionId);
        boolean missing = isStoredQuestionIncomplete(row);
        QuestionBankStatusResolver.StatusResolution resolution =
                QuestionBankStatusResolver.resolveEffectiveStatus(
                        Boolean.TRUE.equals(row.get("status_set_by_admin")),
                        approvalStatus,
                        "REJECTED".equalsIgnoreCase(approvalStatus),
                        directPublishedCount != null && directPublishedCount > 0,
                        missing,
                        locked,
                        importOrManual || activeSourceCount == null || activeSourceCount == 0);
        String statusReason = resolution.statusReason();
        if (locked && directPublishedCount != null && directPublishedCount == 0) {
            statusReason = "Nguồn đã bị gỡ hoặc gỡ phát hành; câu đang khóa nên không tự hạ trạng thái.";
        }
        jdbc.update("""
                UPDATE toeic_question_bank
                SET approval_status = ?, status_reason = ?,
                    source_status = CASE WHEN ? THEN 'ACTIVE' ELSE 'ORPHANED' END,
                    updated_at = now()
                WHERE id = ?
                """, resolution.approvalStatus(), statusReason,
                activeSourceCount != null && activeSourceCount > 0, questionId);
    }

    private boolean isStoredQuestionIncomplete(Map<String, Object> row) {
        String part = asStr(row.get("part"));
        Map<String, String> options = parseOptionsMap(row.get("options_json"));
        String answer = asStr(row.get("correct_answer"));
        if (options.size() < 2 || answer.isBlank() || !options.containsKey(answer.toUpperCase(Locale.ROOT))) return true;
        if (part.matches("PART_[1-4]") && asStr(row.get("audio_url")).isBlank()) return true;
        if (part.matches("PART_[1-4]") && asStr(row.get("transcript")).isBlank()) return true;
        return "PART_1".equals(part) && asStr(row.get("image_url")).isBlank();
    }

    private void enforceStimulusGroupStatus(String sourceType, String sourceId) {
        List<Long> stimulusIds = jdbc.query("""
                SELECT DISTINCT stimulus_id
                FROM toeic_question_bank
                WHERE source_type = ? AND source_id = ? AND stimulus_id IS NOT NULL
                  AND is_current = TRUE AND deleted_at IS NULL
                """, (rs, rowNum) -> rs.getLong(1), sourceType, sourceId);
        for (Long stimulusId : stimulusIds) {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id, approval_status, status_set_by_admin
                    FROM toeic_question_bank
                    WHERE stimulus_id = ? AND is_current = TRUE AND deleted_at IS NULL
                    """, stimulusId);
            boolean rejectedByAdmin = rows.stream().anyMatch(row ->
                    Boolean.TRUE.equals(row.get("status_set_by_admin"))
                            && "REJECTED".equalsIgnoreCase(asStr(row.get("approval_status"))));
            boolean hasDraft = rows.stream().anyMatch(row ->
                    !"APPROVED".equalsIgnoreCase(asStr(row.get("approval_status"))));
            for (Map<String, Object> row : rows) {
                long questionId = ((Number) row.get("id")).longValue();
                if (Boolean.TRUE.equals(row.get("status_set_by_admin")) || questionBankService.isQuestionLocked(questionId)) {
                    continue;
                }
                if (rejectedByAdmin) {
                    jdbc.update("""
                            UPDATE toeic_question_bank
                            SET approval_status = 'REJECTED', status_reason = 'Câu thuộc stimulus bị quản trị viên từ chối.'
                            WHERE id = ?
                            """, questionId);
                } else if (hasDraft && "APPROVED".equalsIgnoreCase(asStr(row.get("approval_status")))) {
                    jdbc.update("""
                            UPDATE toeic_question_bank
                            SET approval_status = 'DRAFT',
                                status_reason = 'Stimulus có câu chưa đủ điều kiện phát hành.'
                            WHERE id = ?
                            """, questionId);
                }
            }
        }
    }

    private String computeGroupKey(
            String sourceType,
            String dbPart,
            String audioUrl,
            String passage,
            String passagesJson) {
        if ((SOURCE_LISTENING_DICTATION_CARD.equals(sourceType) || SOURCE_MOCK_TEST.equals(sourceType))
                && ("PART_3".equals(dbPart) || "PART_4".equals(dbPart))) {
            String audioId = QuestionBankHashUtil.extractMediaIdentity(audioUrl);
            return audioId.isBlank() ? null : "AUDIO:" + audioId;
        }
        if ((SOURCE_READING_CARD.equals(sourceType) || SOURCE_MOCK_TEST.equals(sourceType))
                && ("PART_6".equals(dbPart) || "PART_7".equals(dbPart))) {
            String normPassage = QuestionBankHashUtil.normalizeText(passage);
            return normPassage.isBlank() ? null : "PASSAGE:" + QuestionBankHashUtil.computeStimulusHash(
                    dbPart, passage, passagesJson, null, null, null);
        }
        return null;
    }

    private String resolveOrigin(String sourceType) {
        return switch (sourceType) {
            case SOURCE_READING_CARD -> "READING";
            case SOURCE_LISTENING_DICTATION_CARD -> "LISTENING";
            case "GRAMMAR_TOPIC" -> "GRAMMAR";
            case "VOCAB_WORD_QUIZ", "VOCAB_GAME", "VOCAB_AI_GENERATED" -> "VOCABULARY";
            case "IMPORT_FILE" -> "IMPORT_FILE";
            default -> "MOCK_TEST";
        };
    }

    private String normalizeDbPart(String part) {
        if (part == null || part.isBlank()) return null;
        String cleaned = part.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        if (cleaned.matches("[1-7]")) return "PART_" + cleaned;
        return cleaned;
    }

    public static String normalizeDifficulty(String raw) {
        return QuestionBankCanonicalValidator.normalizeDifficulty(raw);
    }

    private Map<String, String> normalizeOptions(String dbPart, Map<String, String> rawOpts) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : List.of("A", "B", "C", "D")) {
            String v = rawOpts.getOrDefault(key, rawOpts.getOrDefault(key.toLowerCase(Locale.ROOT), ""));
            if (v != null && !v.isBlank() && (!"PART_2".equals(dbPart) || !"D".equals(key))) {
                out.put(key, v.trim());
            }
        }
        return out;
    }

    private JsonNode parseJsonObject(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return objectMapper.readTree(raw);
        } catch (Exception ex) {
            return null;
        }
    }

    private String firstText(JsonNode node, String... keys) {
        if (node == null) return "";
        for (String key : keys) {
            JsonNode value = node.get(key);
            if (value != null && !value.isNull()) {
                String text = value.asText("");
                if (!text.isBlank()) return text.trim();
            }
        }
        return "";
    }

    private String buildExternalCode(String sourceType, String sourceId, String itemKey) {
        String prefix = SOURCE_READING_CARD.equals(sourceType) ? "RD"
                : SOURCE_LISTENING_DICTATION_CARD.equals(sourceType) ? "LS"
                : SOURCE_GRAMMAR_TOPIC.equals(sourceType) ? "GR" : "QB";
        String code = (prefix + "-" + sourceId + "-" + itemKey).replaceAll("[^A-Za-z0-9_~-]", "-");
        return code.length() > 120 ? code.substring(code.length() - 120) : code;
    }

    private Map<String, String> parseOptionsMap(Object raw) {
        if (raw == null) return Map.of();
        try {
            JsonNode node = objectMapper.readTree(String.valueOf(raw));
            Map<String, String> out = new LinkedHashMap<>();
            if (node.isObject()) {
                node.properties().forEach(e -> out.put(e.getKey().toUpperCase(Locale.ROOT), e.getValue().asText("")));
            } else if (node.isArray()) {
                List<String> letters = List.of("A", "B", "C", "D");
                for (int i = 0; i < Math.min(4, node.size()); i++) {
                    JsonNode item = node.get(i);
                    if (item.isObject()) {
                        out.put(item.path("id").asText(letters.get(i)).toUpperCase(Locale.ROOT), item.path("text").asText(""));
                    } else {
                        out.put(letters.get(i), item.asText(""));
                    }
                }
            }
            return out;
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private List<Map<String, Object>> parseVocabList(Object raw) {
        if (raw == null) return List.of();
        try {
            return objectMapper.readValue(String.valueOf(raw), new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot serialize JSON", ex);
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String asStr(Object obj) {
        return obj == null ? null : String.valueOf(obj);
    }

    private record SourceDescriptor(String sourceType, String sourceId, String title, Map<String, Object> row) {}

    private void recordAuditRequired(UUID adminId, String action, String targetId, String summary) {
        if (auditLogService == null || adminId == null) {
            throw new IllegalStateException("Required audit service or administrator identity is unavailable");
        }
        UUID entityUuid = targetId == null || targetId.isBlank() ? null
                : UUID.nameUUIDFromBytes(targetId.getBytes(StandardCharsets.UTF_8));
        auditLogService.record(adminId, action, "QUESTION_BANK_AGGREGATION", entityUuid, summary, null);
    }

    private static Integer sumCounts(Integer left, Integer right) {
        return Math.addExact(Objects.requireNonNull(left), Objects.requireNonNull(right));
    }
}
