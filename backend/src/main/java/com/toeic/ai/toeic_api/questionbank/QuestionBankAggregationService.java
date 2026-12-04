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

    public static final String SOURCE_READING_CARD = "READING_CARD";
    public static final String SOURCE_LISTENING_DICTATION_CARD = "LISTENING_DICTATION_CARD";
    public static final String SOURCE_MOCK_TEST = "MOCK_TEST";

    private static final Set<String> VALID_DIFFICULTIES = Set.of("450-550", "550-650", "650-750", "750-850", "850-900+");
    private static final Set<String> VALID_ANSWERS = Set.of("A", "B", "C", "D");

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
            Long listeningDictationQuestionId
    ) {}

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
            List<Long> syncedQuestionIds
    ) {}

    public record BackfillSourceError(String sourceType, String sourceId, String message) {}

    public record DuplicateDetail(String sourceType, String sourceId, String sourceItemKey, String part, String contentHash, Long matchedMockQuestionId, String questionPreview) {}

    public record BackfillReport(
            boolean dryRun,
            int totalSourcesScanned,
            int validQuestionsCount,
            int createdCount,
            int updatedCount,
            int stimulusGroupsCount,
            int duplicateContentCount,
            Map<String, Integer> skippedByReason,
            List<BackfillSourceError> errors,
            String note,
            List<DuplicateDetail> duplicateDetails
    ) {
        public BackfillReport(
                boolean dryRun, int totalSourcesScanned, int validQuestionsCount,
                int createdCount, int updatedCount, int stimulusGroupsCount,
                int duplicateContentCount, Map<String, Integer> skippedByReason,
                List<BackfillSourceError> errors, String note) {
            this(dryRun, totalSourcesScanned, validQuestionsCount, createdCount, updatedCount,
                    stimulusGroupsCount, duplicateContentCount, skippedByReason, errors, note, List.of());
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
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sourceType và sourceId là bắt buộc.");
        }
        String normSourceType = sourceType.trim().toUpperCase(Locale.ROOT);
        String expectedOrigin = resolveOrigin(normSourceType);
        Map<String, Integer> skippedByReason = new LinkedHashMap<>();

        if (isSyncedFromMockTestCard(normSourceType, sourceId)) {
            log.info("QB_AGGREGATION_SKIP_ORIGIN_TEST sourceType={} sourceId={}", normSourceType, sourceId);
            return new SyncOutcome(normSourceType, sourceId, true, 0, 0, 0, 0, 0, 0, 0, skippedByReason, List.of());
        }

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
                skippedByReason.merge(invalidReason, 1, Integer::sum);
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
                        skippedByReason.merge("SKIPPED_FOREIGN_ORIGIN", 1, Integer::sum);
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
            String groupKey = computeGroupKey(normSourceType, dbPart, sq.audioUrl(), sq.passage());
            if (groupKey != null) {
                if (dbPart.equals(prevGroupPart) && groupKey.equals(prevGroupKey) && prevStimulusId != null) {
                    stimulusId = prevStimulusId;
                    groupOrder++;
                    itemGroupOrder = groupOrder;
                } else {
                    stimulusId = questionBankService.findOrCreateStimulus(
                            dbPart, sq.passage(), sq.bilingualPassage(), "[]",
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
            String skill = (sq.skill() != null && !sq.skill().isBlank())
                    ? sq.skill().trim()
                    : (dbPart.matches("PART_[1-4]") ? "Listening (Nghe hiểu)" : "Reading (Đọc hiểu)");
            String contentHash = QuestionBankHashUtil.computeContentHash(
                    dbPart, sq.passage(), sq.transcript(), sq.questionText(), cleanOpts, ans, sq.audioUrl(), sq.imageUrl());

            List<Map<String, Object>> existingRows = jdbc.queryForList("""
                    SELECT id, external_code, version, edited_by_admin, content_hash, deleted_at, approval_status
                    FROM toeic_question_bank
                    WHERE source_type = ? AND source_id = ? AND source_item_key = ? AND is_current = TRUE
                    ORDER BY deleted_at NULLS FIRST, id DESC
                    LIMIT 1
                    """, normSourceType, sourceId, itemKey);

            if (!existingRows.isEmpty()) {
                Map<String, Object> row = existingRows.getFirst();
                long existingId = ((Number) row.get("id")).longValue();
                if (row.get("deleted_at") != null) {
                    skippedSoftDeleted++;
                    continue;
                }
                if (Boolean.TRUE.equals(row.get("edited_by_admin"))) {
                    jdbc.update("UPDATE toeic_question_bank SET source_status = 'ACTIVE', updated_at = now() WHERE id = ?", existingId);
                    skippedEdited++;
                    syncedQuestionIds.add(existingId);
                    linkDictationQuestionIfNeeded(sq, existingId);
                    continue;
                }
                if (questionBankService.isQuestionLocked(existingId)) {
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
                    }
                    continue;
                }

                String existingHash = row.get("content_hash") != null ? String.valueOf(row.get("content_hash")) : null;
                boolean hashChanged = !Objects.equals(existingHash, contentHash);
                jdbc.update("""
                        UPDATE toeic_question_bank
                        SET part = ?, question_text = ?, passage = ?, bilingual_passage = ?,
                            audio_url = ?, image_url = ?, options = ?::jsonb, option_translations = ?::jsonb,
                            correct_answer = ?, explanation = ?, transcript = ?, translation = ?, trap_note = ?,
                            vocab_list = ?::jsonb, difficulty = ?, skill = ?,
                            source_status = 'ACTIVE',
                            approval_status = CASE WHEN ? THEN 'DRAFT' ELSE approval_status END,
                            stimulus_id = ?, group_order = ?, content_hash = ?, updated_at = now()
                        WHERE id = ?
                        """,
                        dbPart, sq.questionText().trim(), blankToNull(sq.passage()), blankToNull(sq.bilingualPassage()),
                        blankToNull(sq.audioUrl()), blankToNull(sq.imageUrl()),
                        writeJson(cleanOpts), writeJson(sq.optionTranslations() == null ? Map.of() : sq.optionTranslations()),
                        ans, blankToNull(sq.explanation()), blankToNull(sq.transcript()), blankToNull(sq.translation()),
                        blankToNull(sq.trapNote()), writeJson(sq.vocabList() == null ? List.of() : sq.vocabList()),
                        difficulty, skill, hashChanged, stimulusId, itemGroupOrder, contentHash, existingId);
                updated++;
                syncedQuestionIds.add(existingId);
                linkDictationQuestionIfNeeded(sq, existingId);
                continue;
            }

            String externalCode = buildExternalCode(normSourceType, sourceId, itemKey);
            Long duplicateMockId = findExistingMockDuplicateId(contentHash);
            if (duplicateMockId != null && !SOURCE_MOCK_TEST.equals(normSourceType)) {
                invalidSkipped++;
                skippedByReason.merge("SKIPPED_DUPLICATE_OF_MOCK_TEST", 1, Integer::sum);
                log.info("QB_AGGREGATION_SKIP_MOCK_DUPLICATE sourceType={} sourceId={} key={} mockQuestionId={}",
                        normSourceType, sourceId, itemKey, duplicateMockId);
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
            }
        }

        // Mark missing keys from this source as ORPHANED
        int orphaned = 0;
        List<Map<String, Object>> currentActive = jdbc.queryForList("""
                SELECT id, source_item_key
                FROM toeic_question_bank
                WHERE source_type = ? AND source_id = ? AND is_current = TRUE AND deleted_at IS NULL AND source_status = 'ACTIVE'
                """, normSourceType, sourceId);
        for (Map<String, Object> row : currentActive) {
            String key = row.get("source_item_key") != null ? String.valueOf(row.get("source_item_key")) : "";
            if (!activeKeys.contains(key)) {
                jdbc.update("UPDATE toeic_question_bank SET source_status = 'ORPHANED', updated_at = now() WHERE id = ?",
                        ((Number) row.get("id")).longValue());
                orphaned++;
            }
        }

        return new SyncOutcome(
                normSourceType, sourceId, false,
                created, updated, versioned, skippedEdited, skippedSoftDeleted,
                orphaned, invalidSkipped, skippedByReason, syncedQuestionIds);
    }

    @Transactional
    public int markSourceOrphaned(String sourceType, String sourceId) {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank()) {
            return 0;
        }
        return jdbc.update("""
                UPDATE toeic_question_bank
                SET source_status = 'ORPHANED', updated_at = now()
                WHERE source_type = ? AND source_id = ? AND deleted_at IS NULL AND source_status <> 'ORPHANED'
                """, sourceType.trim().toUpperCase(Locale.ROOT), sourceId.trim());
    }

    @Transactional
    public BackfillReport backfillAllSources(boolean dryRun, int limit, int offset, UUID adminId) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        int safeOffset = Math.max(0, offset);
        List<SourceDescriptor> sources = new ArrayList<>();

        List<Map<String, Object>> readingCards = jdbc.queryForList("""
                SELECT id, title, category, passage_text, passage_text_vi, sample_questions::text AS sq_json
                FROM reading_exercise_cards
                WHERE origin_test_id IS NULL
                ORDER BY id ASC
                """);
        for (Map<String, Object> r : readingCards) {
            sources.add(new SourceDescriptor(SOURCE_READING_CARD, String.valueOf(r.get("id")), String.valueOf(r.get("title")), r));
        }

        List<Map<String, Object>> listeningCards = jdbc.queryForList("""
                SELECT id, title, part
                FROM listening_dictation_cards
                WHERE origin_test_id IS NULL
                ORDER BY id ASC
                """);
        for (Map<String, Object> l : listeningCards) {
            sources.add(new SourceDescriptor(SOURCE_LISTENING_DICTATION_CARD, String.valueOf(l.get("id")), String.valueOf(l.get("title")), l));
        }

        int end = Math.min(sources.size(), safeOffset + safeLimit);
        List<SourceDescriptor> slice = safeOffset >= sources.size() ? List.of() : sources.subList(safeOffset, end);

        int validCount = 0;
        int createdCount = 0;
        int updatedCount = 0;
        Set<String> groupKeys = new HashSet<>();
        Set<String> hashesSeen = new HashSet<>();
        int duplicateContentCount = 0;
        List<DuplicateDetail> duplicateDetails = new ArrayList<>();
        Map<String, Integer> skippedByReason = new LinkedHashMap<>();
        List<BackfillSourceError> errors = new ArrayList<>();

        for (SourceDescriptor src : slice) {
            try {
                List<SourceQuestion> parsed = SOURCE_READING_CARD.equals(src.sourceType())
                        ? extractReadingQuestions(src.row(), skippedByReason)
                        : extractListeningQuestions(src.sourceId());

                if (dryRun) {
                    for (SourceQuestion sq : parsed) {
                        String reason = validateSourceQuestion(sq);
                        if (reason != null) {
                            skippedByReason.merge(reason, 1, Integer::sum);
                            continue;
                        }
                        String dbPart = normalizeDbPart(sq.part());
                        String ch = QuestionBankHashUtil.computeContentHash(
                                dbPart, sq.passage(), sq.transcript(), sq.questionText(),
                                normalizeOptions(dbPart, sq.options()), sq.correctAnswer().trim().toUpperCase(Locale.ROOT),
                                sq.audioUrl(), sq.imageUrl());
                        Long mockDupId = findExistingMockDuplicateId(ch);
                        if (mockDupId != null) {
                            skippedByReason.merge("SKIPPED_DUPLICATE_OF_MOCK_TEST", 1, Integer::sum);
                            duplicateContentCount++;
                            if (duplicateDetails.size() < 25) {
                                duplicateDetails.add(new DuplicateDetail(
                                        src.sourceType(), src.sourceId(), sq.sourceItemKey(), dbPart, ch, mockDupId,
                                        sq.questionText().length() > 80 ? sq.questionText().substring(0, 80) : sq.questionText()));
                            }
                            continue;
                        }
                        validCount++;
                        String gk = computeGroupKey(src.sourceType(), dbPart, sq.audioUrl(), sq.passage());
                        if (gk != null) groupKeys.add(src.sourceId() + "|" + dbPart + "|" + gk);
                        if (!hashesSeen.add(ch) || Boolean.TRUE.equals(jdbc.queryForObject(
                                """
                                SELECT EXISTS (
                                    SELECT 1 FROM toeic_question_bank
                                    WHERE content_hash = ? AND deleted_at IS NULL
                                      AND (source_type IS DISTINCT FROM ? OR source_id IS DISTINCT FROM ? OR source_item_key IS DISTINCT FROM ?)
                                )
                                """,
                                Boolean.class, ch, src.sourceType(), src.sourceId(), sq.sourceItemKey()))) {
                            duplicateContentCount++;
                            if (duplicateDetails.size() < 25) {
                                duplicateDetails.add(new DuplicateDetail(
                                        src.sourceType(), src.sourceId(), sq.sourceItemKey(), dbPart, ch, null,
                                        sq.questionText().length() > 80 ? sq.questionText().substring(0, 80) : sq.questionText()));
                            }
                        }
                    }
                } else {
                    SyncOutcome outcome = requiresNewTx.execute(status ->
                            sync(src.sourceType(), src.sourceId(), src.title(), parsed));
                    if (outcome != null) {
                        createdCount += outcome.createdCount();
                        updatedCount += outcome.updatedCount();
                        validCount += outcome.syncedQuestionIds().size();
                        outcome.skippedByReason().forEach((k, v) -> skippedByReason.merge(k, v, Integer::sum));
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
                groupKeys.size(),
                duplicateContentCount,
                skippedByReason,
                errors,
                "Part 7 đa đoạn chưa tự tách stimulus nhiều đoạn vì cột reading_exercise_cards.passages hiện đang rỗng.",
                duplicateDetails);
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

    public List<SourceQuestion> extractReadingQuestionsFromCard(String cardId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, title, category, passage_text, passage_text_vi, sample_questions::text AS sq_json
                FROM reading_exercise_cards
                WHERE id = ? AND origin_test_id IS NULL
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
                       q.bank_question_id
                FROM listening_dictation_questions q
                JOIN listening_dictation_cards c ON c.id = q.card_id
                WHERE q.card_id = ? AND c.origin_test_id IS NULL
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
                    qId));
        }
        return out;
    }

    private List<SourceQuestion> extractReadingQuestions(Map<String, Object> cardRow, Map<String, Integer> skippedByReason) {
        String category = asStr(cardRow.get("category"));
        String part = inferReadingPart(category);
        if (part == null) {
            skippedByReason.merge("UNRECOGNIZED_READING_PART", 1, Integer::sum);
            return List.of();
        }
        String fallbackPassage = asStr(cardRow.get("passage_text"));
        String fallbackPassageVi = asStr(cardRow.get("passage_text_vi"));
        String sqJson = asStr(cardRow.get("sq_json"));
        if (sqJson == null || sqJson.isBlank()) return List.of();

        List<SourceQuestion> out = new ArrayList<>();
        try {
            JsonNode arr = objectMapper.readTree(sqJson);
            if (!arr.isArray()) return List.of();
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
                String passage = q.path("passageText").asText("").trim();
                if (passage.isBlank() && fallbackPassage != null) passage = fallbackPassage;
                String passageVi = q.path("passageTextVi").asText("").trim();
                if (passageVi.isBlank() && fallbackPassageVi != null) passageVi = fallbackPassageVi;
                List<Map<String, Object>> vocab = q.path("vocabList").isArray()
                        ? objectMapper.convertValue(q.path("vocabList"), new TypeReference<>() {})
                        : List.of();

                out.add(new SourceQuestion(
                        key,
                        part,
                        qText,
                        passage,
                        passageVi,
                        null,
                        null,
                        opts,
                        Map.of(),
                        correctAns,
                        q.path("explanation").asText("").trim(),
                        null,
                        q.path("bilingual").asText("").trim(),
                        null,
                        vocab,
                        "650-750",
                        "Reading (Đọc hiểu)",
                        null,
                        null));
            }
        } catch (Exception ex) {
            log.warn("Failed to parse Reading sample_questions for card {}: {}", cardRow.get("id"), ex.getMessage());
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

    private boolean isSyncedFromMockTestCard(String sourceType, String sourceId) {
        if (SOURCE_READING_CARD.equals(sourceType)) {
            List<Integer> originIds = jdbc.query(
                    "SELECT origin_test_id FROM reading_exercise_cards WHERE id = ?",
                    (rs, rowNum) -> (Integer) rs.getObject(1), sourceId);
            return !originIds.isEmpty() && originIds.getFirst() != null;
        }
        if (SOURCE_LISTENING_DICTATION_CARD.equals(sourceType)) {
            List<Integer> originIds = jdbc.query(
                    "SELECT origin_test_id FROM listening_dictation_cards WHERE id = ?",
                    (rs, rowNum) -> (Integer) rs.getObject(1), sourceId);
            return !originIds.isEmpty() && originIds.getFirst() != null;
        }
        return false;
    }

    private String validateSourceQuestion(SourceQuestion sq) {
        if (sq == null) return "NULL_QUESTION";
        if (sq.sourceItemKey() == null || sq.sourceItemKey().isBlank()) return "MISSING_SOURCE_ITEM_KEY";
        String dbPart = normalizeDbPart(sq.part());
        if (dbPart == null || !dbPart.matches("PART_[1-7]")) return "INVALID_PART";
        if (sq.questionText() == null || sq.questionText().isBlank()) return "MISSING_QUESTION_TEXT";
        if (sq.options() == null || sq.options().size() < 2) return "INVALID_OPTIONS";
        if ("PART_5".equals(dbPart) || "PART_6".equals(dbPart) || "PART_7".equals(dbPart)) {
            if (sq.options().size() != 4) return "READING_REQUIRES_4_OPTIONS";
        }
        if (sq.options().values().stream().anyMatch(v -> v == null || v.isBlank())) return "BLANK_OPTION_TEXT";
        if (sq.correctAnswer() == null || !VALID_ANSWERS.contains(sq.correctAnswer().trim().toUpperCase(Locale.ROOT))) {
            return "INVALID_CORRECT_ANSWER";
        }
        return null;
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
                    explanation, transcript, translation, trap_note, vocab_list,
                    difficulty, status, skill,
                    origin, source_type, source_id, source_item_key, source_status,
                    auto_generated, edited_by_admin, approval_status,
                    stimulus_id, group_order, content_hash, version, is_current, updated_at
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?::jsonb, ?::jsonb, ?,
                    ?, ?, ?, ?, ?::jsonb,
                    ?, 'DRAFT', ?,
                    ?, ?, ?, ?, 'ACTIVE',
                    TRUE, FALSE, 'DRAFT',
                    ?, ?, ?, 1, TRUE, now()
                )
                ON CONFLICT DO NOTHING
                RETURNING id
                """, (rs, rowNum) -> rs.getLong(1),
                externalCode, dbPart, sq.questionText().trim(), blankToNull(sq.passage()), blankToNull(sq.bilingualPassage()),
                blankToNull(sq.audioUrl()), blankToNull(sq.imageUrl()),
                writeJson(cleanOpts), writeJson(sq.optionTranslations() == null ? Map.of() : sq.optionTranslations()),
                ans, blankToNull(sq.explanation()), blankToNull(sq.transcript()), blankToNull(sq.translation()),
                blankToNull(sq.trapNote()), writeJson(sq.vocabList() == null ? List.of() : sq.vocabList()),
                difficulty, skill, origin, sourceType, sourceId, sourceItemKey,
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
                    explanation, transcript, translation, trap_note, vocab_list,
                    difficulty, status, skill,
                    origin, source_type, source_id, source_item_key, source_status,
                    auto_generated, edited_by_admin, approval_status,
                    stimulus_id, group_order, content_hash, version, parent_question_id, is_current, updated_at
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?::jsonb, ?::jsonb, ?,
                    ?, ?, ?, ?, ?::jsonb,
                    ?, 'DRAFT', ?,
                    ?, ?, ?, ?, 'ACTIVE',
                    TRUE, FALSE, 'DRAFT',
                    ?, ?, ?, ?, ?, TRUE, now()
                )
                RETURNING id
                """, Long.class,
                externalCode, dbPart, sq.questionText().trim(), blankToNull(sq.passage()), blankToNull(sq.bilingualPassage()),
                blankToNull(sq.audioUrl()), blankToNull(sq.imageUrl()),
                writeJson(cleanOpts), writeJson(sq.optionTranslations() == null ? Map.of() : sq.optionTranslations()),
                ans, blankToNull(sq.explanation()), blankToNull(sq.transcript()), blankToNull(sq.translation()),
                blankToNull(sq.trapNote()), writeJson(sq.vocabList() == null ? List.of() : sq.vocabList()),
                difficulty, skill, origin, sourceType, sourceId, sourceItemKey,
                stimulusId, groupOrder, contentHash, version, parentQuestionId);
    }

    private void linkDictationQuestionIfNeeded(SourceQuestion sq, long bankQuestionId) {
        if (sq.listeningDictationQuestionId() != null) {
            jdbc.update("UPDATE listening_dictation_questions SET bank_question_id = ? WHERE id = ?",
                    bankQuestionId, sq.listeningDictationQuestionId());
        }
    }

    private String computeGroupKey(String sourceType, String dbPart, String audioUrl, String passage) {
        if (SOURCE_LISTENING_DICTATION_CARD.equals(sourceType)
                && ("PART_3".equals(dbPart) || "PART_4".equals(dbPart))) {
            String audioId = QuestionBankHashUtil.extractMediaIdentity(audioUrl);
            return audioId.isBlank() ? null : "AUDIO:" + audioId;
        }
        if (SOURCE_READING_CARD.equals(sourceType)
                && ("PART_6".equals(dbPart) || "PART_7".equals(dbPart))) {
            String normPassage = QuestionBankHashUtil.normalizeText(passage);
            return normPassage.isBlank() ? null : "PASSAGE:" + QuestionBankHashUtil.computeStimulusHash(
                    dbPart, passage, "[]", null, null, null);
        }
        return null;
    }

    private String resolveOrigin(String sourceType) {
        return switch (sourceType) {
            case SOURCE_READING_CARD -> "READING";
            case SOURCE_LISTENING_DICTATION_CARD -> "LISTENING";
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
        if (raw == null || raw.isBlank()) return "650-750";
        String up = raw.trim().toUpperCase(Locale.ROOT);
        if (VALID_DIFFICULTIES.contains(up)) return up;
        return switch (up) {
            case "EASY", "BEGINNER" -> "550-650";
            case "MEDIUM", "INTERMEDIATE" -> "650-750";
            case "HARD", "ADVANCED" -> "750-850";
            default -> "650-750";
        };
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

    private String buildExternalCode(String sourceType, String sourceId, String itemKey) {
        String prefix = SOURCE_READING_CARD.equals(sourceType) ? "RD"
                : SOURCE_LISTENING_DICTATION_CARD.equals(sourceType) ? "LS" : "QB";
        String code = (prefix + "-" + sourceId + "-" + itemKey).replaceAll("[^A-Za-z0-9_~-]", "-");
        return code.length() > 120 ? code.substring(code.length() - 120) : code;
    }

    private Map<String, String> parseOptionsMap(Object raw) {
        if (raw == null) return Map.of();
        try {
            JsonNode node = objectMapper.readTree(String.valueOf(raw));
            Map<String, String> out = new LinkedHashMap<>();
            if (node.isObject()) {
                node.fields().forEachRemaining(e -> out.put(e.getKey().toUpperCase(Locale.ROOT), e.getValue().asText("")));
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

    private void recordAudit(UUID adminId, String action, String targetId, String summary) {
        log.info("QB_AGG_AUDIT adminId={} action={} targetId={} summary={}", adminId, action, targetId, summary);
        if (auditLogService != null && adminId != null) {
            try {
                UUID entityUuid = targetId == null || targetId.isBlank()
                        ? null
                        : UUID.nameUUIDFromBytes(targetId.getBytes(StandardCharsets.UTF_8));
                auditLogService.record(adminId, action, "QUESTION_BANK_AGGREGATION", entityUuid, summary, null);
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
                : UUID.nameUUIDFromBytes(targetId.getBytes(StandardCharsets.UTF_8));
        auditLogService.record(adminId, action, "QUESTION_BANK_AGGREGATION", entityUuid, summary, null);
    }
}
