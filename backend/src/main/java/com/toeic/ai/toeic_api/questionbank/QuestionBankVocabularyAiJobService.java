package com.toeic.ai.toeic_api.questionbank;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.aireview.AiContentGenerationService;
import com.toeic.ai.toeic_api.audit.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuestionBankVocabularyAiJobService {
    private static final Logger log = LoggerFactory.getLogger(QuestionBankVocabularyAiJobService.class);
    private static final int MAX_WORDS = 20;

    private final JdbcTemplate jdbc;
    private final AiContentGenerationService aiContentGenerationService;
    private final QuestionSourceChangeGateway sourceChangeGateway;
    private final AuditLogService auditLogService;
    private final TaskExecutor executor;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public QuestionBankVocabularyAiJobService(
            JdbcTemplate jdbc,
            AiContentGenerationService aiContentGenerationService,
            QuestionSourceChangeGateway sourceChangeGateway,
            AuditLogService auditLogService,
            TaskExecutor questionBankVocabularyAiExecutor) {
        this.jdbc = jdbc;
        this.aiContentGenerationService = aiContentGenerationService;
        this.sourceChangeGateway = sourceChangeGateway;
        this.auditLogService = auditLogService;
        this.executor = questionBankVocabularyAiExecutor;
    }

    public record StartRequest(String setId, List<String> wordIds, Integer maxQuestions) {}

    public record JobItem(String wordId, String status, Long questionId, String reason) {}

    public record JobDto(
            UUID id, String setId, String status, int totalWords, int generatedCount,
            int acceptedCount, int rejectedCount, List<JobItem> report,
            java.time.LocalDateTime createdAt, java.time.LocalDateTime startedAt,
            java.time.LocalDateTime completedAt, String errorMessage) {}

    private record VocabularyWord(
            String id, String setId, String setStatus, String word, String meaning,
            String example, String level) {}

    private record ParsedQuestion(
            String stem, Map<String, String> options, String answer, String explanation) {}

    @Transactional
    public JobDto start(StartRequest request, UUID adminId) {
        if (adminId == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chỉ quản trị viên mới được tạo job.");
        }
        List<VocabularyWord> words = resolveWords(request);
        String scope = request.setId() == null || request.setId().isBlank()
                ? "WORDS:" + sha256(words.stream().map(word -> Objects.requireNonNull(word).id()).sorted().toList().toString())
                : "SET:" + request.setId().trim();
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                statement.setString(1, scope);
                statement.execute();
            }
            return null;
        });
        Boolean active = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM question_bank_vocabulary_ai_jobs
                    WHERE request_key = ? AND status IN ('QUEUED', 'RUNNING'))
                """, Boolean.class, scope);
        if (Boolean.TRUE.equals(active)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Đã có job đang chạy cho bộ từ/danh sách này.");
        }

        UUID jobId = UUID.randomUUID();
        String wordJson = writeJson(words.stream().map(word -> Objects.requireNonNull(word).id()).toList());
        jdbc.update("""
                INSERT INTO question_bank_vocabulary_ai_jobs (
                    id, set_id, request_key, requested_word_ids, status, total_words, requested_by
                ) VALUES (?, ?, ?, ?::jsonb, 'QUEUED', ?, ?)
                """, jobId, blankToNull(request.setId()), scope, wordJson, words.size(), adminId);
        auditLogService.record(adminId, "QB_VOCAB_AI_JOB_STARTED",
                "QUESTION_BANK_VOCABULARY_AI_JOB", jobId,
                "Queued vocabulary question generation for " + words.size() + " word(s).", null);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                executor.execute(() -> processJob(jobId));
            }
        });
        return get(jobId);
    }

    public void processJob(UUID jobId) {
        try {
            jdbc.update("""
                    UPDATE question_bank_vocabulary_ai_jobs
                    SET status = 'RUNNING', started_at = now()
                    WHERE id = ? AND status = 'QUEUED'
                    """, jobId);
            List<String> wordIds = readStringList(jdbc.queryForObject(
                    "SELECT requested_word_ids::text FROM question_bank_vocabulary_ai_jobs WHERE id = ?",
                    String.class, jobId));
            UUID requestedBy = jdbc.queryForObject(
                    "SELECT requested_by FROM question_bank_vocabulary_ai_jobs WHERE id = ?",
                    UUID.class, jobId);
            List<JobItem> report = new ArrayList<>();
            int generated = 0;
            int accepted = 0;
            int rejected = 0;
            for (String wordId : wordIds) {
                if (alreadyGenerated(wordId)) {
                    report.add(new JobItem(wordId, "SKIPPED", null,
                            "Câu AI cho từ này đã được đồng bộ trước đó."));
                    continue;
                }
                VocabularyWord word = findWord(wordId);
                try {
                    List<VocabularyWord> distractors = findDistractors(word);
                    if (distractors.size() < 3) {
                        rejected++;
                        report.add(new JobItem(wordId, "REJECTED", null,
                                "Không đủ ba từ gây nhiễu trong cùng bộ từ."));
                        continue;
                    }
                    var raw = aiContentGenerationService.generateRawVocabularyQuestion(
                            word.word(), word.meaning(), word.example(),
                            distractors.stream().map(distractor -> Objects.requireNonNull(distractor).word()).toList());
                    generated++;
                    ParsedQuestion question = parseAndValidate(raw.payload(), word);
                    Map<String, Object> metadata = Map.of(
                            "model", raw.model(),
                            "promptVersion", raw.promptVersion());
                    var sourceQuestion = new QuestionBankAggregationService.SourceQuestion(
                            "AI-MCQ-v1", "VOCABULARY", question.stem(), null, null, null, null,
                            question.options(), Map.of(), question.answer(), question.explanation(),
                            null, null, null,
                            List.of(Map.of("wordId", word.id(), "word", word.word())),
                            difficultyFromLevel(word.level()), "Vocabulary AI (Từ vựng)",
                            null, null, false,
                            "Câu do AI tạo luôn ở DRAFT, cần quản trị viên duyệt.",
                            metadata);
                    var outcome = sourceChangeGateway.publishAndSync(
                            "VOCAB_AI_GENERATED", "VOCAB-WORD:" + word.id(),
                            "AI vocabulary question for " + word.id(), List.of(sourceQuestion));
                    Long questionId = outcome.syncedQuestionIds().isEmpty()
                            ? null : outcome.syncedQuestionIds().getFirst();
                    if (questionId == null) {
                        rejected++;
                        report.add(new JobItem(wordId, "REJECTED", null,
                                "Cổng tổng hợp không lưu được câu hỏi."));
                        continue;
                    }
                    jdbc.update("""
                            UPDATE toeic_question_bank
                            SET approval_status = 'DRAFT', status = 'DRAFT',
                                difficulty_source = 'AI_ESTIMATED',
                                ai_metadata = ?::jsonb,
                                status_reason = 'Câu do AI tạo luôn ở DRAFT, cần quản trị viên duyệt.',
                                updated_at = now()
                            WHERE id = ? AND status_set_by_admin = FALSE
                            """, writeJson(metadata), questionId);
                    accepted++;
                    report.add(new JobItem(wordId, "ACCEPTED", questionId, null));
                } catch (IllegalArgumentException | ResponseStatusException exception) {
                    rejected++;
                    report.add(new JobItem(wordId, "REJECTED", null, safeReason(exception.getMessage())));
                } catch (Exception exception) {
                    rejected++;
                    report.add(new JobItem(wordId, "REJECTED", null,
                            "Không thể tạo/lưu câu hỏi cho từ này."));
                    log.warn("Vocabulary AI job failed for jobId={} wordId={} exceptionType={}",
                            jobId, wordId, exception.getClass().getSimpleName());
                }
                saveProgress(jobId, generated, accepted, rejected, report);
            }
            jdbc.update("""
                    UPDATE question_bank_vocabulary_ai_jobs
                    SET status = 'COMPLETED', generated_count = ?, accepted_count = ?,
                        rejected_count = ?, report = ?::jsonb, completed_at = now()
                    WHERE id = ?
                    """, generated, accepted, rejected, writeJson(report), jobId);
            if (requestedBy != null) {
                auditLogService.record(requestedBy, "QB_VOCAB_AI_JOB_COMPLETED",
                        "QUESTION_BANK_VOCABULARY_AI_JOB", jobId,
                        "Vocabulary AI job completed: generated=" + generated
                                + ", accepted=" + accepted + ", rejected=" + rejected, null);
            }
        } catch (Exception exception) {
            jdbc.update("""
                    UPDATE question_bank_vocabulary_ai_jobs
                    SET status = 'FAILED', error_message = 'Job processing failed', completed_at = now()
                    WHERE id = ?
                    """, jobId);
            log.error("Vocabulary AI job failed for jobId={} exceptionType={}",
                    jobId, exception.getClass().getSimpleName());
        }
    }

    public JobDto get(UUID jobId) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT id, set_id, status, total_words, generated_count, accepted_count,
                       rejected_count, report::text AS report, created_at::text AS created_at,
                       started_at::text AS started_at, completed_at::text AS completed_at, error_message
                FROM question_bank_vocabulary_ai_jobs WHERE id = ?
                """, jobId);
        return new JobDto(
                (UUID) row.get("id"), asString(row.get("set_id")), asString(row.get("status")),
                ((Number) row.get("total_words")).intValue(),
                ((Number) row.get("generated_count")).intValue(),
                ((Number) row.get("accepted_count")).intValue(),
                ((Number) row.get("rejected_count")).intValue(),
                parseReport(asString(row.get("report"))),
                parseTimestamp(row.get("created_at")), parseTimestamp(row.get("started_at")),
                parseTimestamp(row.get("completed_at")), asString(row.get("error_message")));
    }

    private List<VocabularyWord> resolveWords(StartRequest request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu yêu cầu sinh câu.");
        int maxQuestions = request.maxQuestions() == null ? MAX_WORDS : request.maxQuestions();
        if (maxQuestions < 1 || maxQuestions > MAX_WORDS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số câu mỗi job phải từ 1 đến 20.");
        }
        boolean hasSet = request.setId() != null && !request.setId().isBlank();
        LinkedHashSet<String> requestedIds = new LinkedHashSet<>();
        if (request.wordIds() != null) {
            request.wordIds().stream().filter(id -> id != null && !id.isBlank())
                    .map(id -> Objects.requireNonNull(id).trim()).forEach(requestedIds::add);
        }
        if (!hasSet && requestedIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần chỉ định bộ từ hoặc danh sách từ.");
        }
        if (requestedIds.size() > MAX_WORDS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tối đa 20 từ trong mỗi job.");
        }
        List<Map<String, Object>> rows;
        if (requestedIds.isEmpty()) {
            rows = jdbc.queryForList("""
                    SELECT w.id, w.set_id, s.status AS set_status, w.word, w.meaning, w.example, w.level
                    FROM vocabulary_items w JOIN vocabulary_test_sets s ON s.id = w.set_id
                    WHERE w.set_id = ? AND w.deleted_at IS NULL
                    ORDER BY w.order_index, w.id LIMIT ?
                    """, request.setId().trim(), maxQuestions);
        } else {
            String marks = String.join(",", requestedIds.stream().map(ignored -> "?").toList());
            List<Object> params = new ArrayList<>(requestedIds);
            String setFilter = hasSet ? " AND w.set_id = ?" : "";
            if (hasSet) params.add(request.setId().trim());
            params.add(maxQuestions);
            rows = jdbc.queryForList("""
                    SELECT w.id, w.set_id, s.status AS set_status, w.word, w.meaning, w.example, w.level
                    FROM vocabulary_items w JOIN vocabulary_test_sets s ON s.id = w.set_id
                    WHERE w.deleted_at IS NULL AND w.id IN (""" + marks + ")" + setFilter
                    + " ORDER BY w.order_index, w.id LIMIT ?", params.toArray());
            if (rows.size() != requestedIds.size()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Một hoặc nhiều từ không tồn tại hoặc không thuộc bộ từ đã chọn.");
            }
        }
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bộ từ không có từ đủ điều kiện.");
        }
        return rows.stream().map(this::mapWord).toList();
    }

    private VocabularyWord findWord(String id) {
        return jdbc.queryForObject("""
                SELECT w.id, w.set_id, s.status AS set_status, w.word, w.meaning, w.example, w.level
                FROM vocabulary_items w JOIN vocabulary_test_sets s ON s.id = w.set_id
                WHERE w.id = ? AND w.deleted_at IS NULL
                """, (rs, rowNum) -> new VocabularyWord(
                rs.getString("id"), rs.getString("set_id"), rs.getString("set_status"),
                rs.getString("word"), rs.getString("meaning"), rs.getString("example"), rs.getString("level")), id);
    }

    private List<VocabularyWord> findDistractors(VocabularyWord target) {
        return jdbc.query("""
                SELECT w.id, w.set_id, s.status AS set_status, w.word, w.meaning, w.example, w.level
                FROM vocabulary_items w JOIN vocabulary_test_sets s ON s.id = w.set_id
                WHERE w.set_id = ? AND w.id <> ? AND w.deleted_at IS NULL
                  AND lower(w.word) <> lower(?)
                ORDER BY w.order_index, w.id LIMIT 3
                """, (rs, rowNum) -> new VocabularyWord(
                rs.getString("id"), rs.getString("set_id"), rs.getString("set_status"),
                rs.getString("word"), rs.getString("meaning"), rs.getString("example"), rs.getString("level")),
                target.setId(), target.id(), target.word());
    }

    private boolean alreadyGenerated(String wordId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM question_bank_sources
                    WHERE source_type = 'VOCAB_AI_GENERATED'
                      AND source_id = ? AND source_question_key = 'AI-MCQ-v1'
                      AND deleted_at IS NULL)
                """, Boolean.class, "VOCAB-WORD:" + wordId));
    }

    private ParsedQuestion parseAndValidate(JsonNode payload, VocabularyWord target) {
        String stem = payload.path("question").asText(payload.path("stem").asText("")).trim();
        JsonNode optionsNode = payload.path("options");
        Map<String, String> options = new LinkedHashMap<>();
        if (optionsNode.isObject()) {
            optionsNode.properties().forEach(entry -> options.put(
                    entry.getKey().trim().toUpperCase(Locale.ROOT), entry.getValue().asText("").trim()));
        } else if (optionsNode.isArray()) {
            for (int i = 0; i < optionsNode.size() && i < 4; i++) {
                JsonNode option = optionsNode.get(i);
                String key = option.isObject() ? option.path("id").asText("") : "";
                if (key.isBlank()) key = String.valueOf((char) ('A' + i));
                String value = option.isObject() ? option.path("text").asText("") : option.asText("");
                options.put(key.toUpperCase(Locale.ROOT), value.trim());
            }
        }
        String answer = payload.path("correctAnswer").asText(payload.path("answer").asText(""))
                .trim().toUpperCase(Locale.ROOT);
        if (options.size() != 4 || !options.keySet().equals(Set.of("A", "B", "C", "D"))) {
            throw new IllegalArgumentException("Phải có đúng bốn lựa chọn A/B/C/D.");
        }
        if (options.values().stream().anyMatch(value -> Objects.requireNonNull(value).isBlank())) {
            throw new IllegalArgumentException("Có lựa chọn bị trống.");
        }
        if (options.values().stream().map(value -> value.toLowerCase(Locale.ROOT)).distinct().count() != 4) {
            throw new IllegalArgumentException("Các lựa chọn phải khác nhau.");
        }
        if (!options.containsKey(answer)) {
            throw new IllegalArgumentException("Đáp án đúng không nằm trong danh sách lựa chọn.");
        }
        if (stem.isBlank()) throw new IllegalArgumentException("Thiếu nội dung câu hỏi.");
        String normalizedAnswer = options.get(answer).toLowerCase(Locale.ROOT);
        if (stem.toLowerCase(Locale.ROOT).contains(normalizedAnswer)) {
            throw new IllegalArgumentException("Nội dung câu hỏi làm lộ đáp án.");
        }
        long explicitlyCorrect = optionsNode.isObject()
                ? optionsNode.properties().stream()
                        .filter(entry -> entry.getValue().path("isCorrect").asBoolean(false)).count()
                : optionsNode.isArray()
                        ? java.util.stream.StreamSupport.stream(optionsNode.spliterator(), false)
                                .filter(option -> option.path("isCorrect").asBoolean(false)).count()
                        : 0;
        if (explicitlyCorrect > 0 && explicitlyCorrect != 1) {
            throw new IllegalArgumentException("Phải có đúng một lựa chọn được đánh dấu là đúng.");
        }
        return new ParsedQuestion(stem, options, answer,
                payload.path("explanation").asText("").trim());
    }

    private void saveProgress(UUID jobId, int generated, int accepted, int rejected, List<JobItem> report) {
        jdbc.update("""
                UPDATE question_bank_vocabulary_ai_jobs
                SET generated_count = ?, accepted_count = ?, rejected_count = ?, report = ?::jsonb
                WHERE id = ?
                """, generated, accepted, rejected, writeJson(report), jobId);
    }

    private List<String> readStringList(String json) {
        try {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not read the vocabulary AI job word list.", exception);
        }
    }

    private List<JobItem> parseReport(String json) {
        try {
            return objectMapper.readValue(json,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, JobItem.class));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not read the vocabulary AI job report.", exception);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize the vocabulary AI job data.", exception);
        }
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    private VocabularyWord mapWord(Map<String, Object> row) {
        return new VocabularyWord(
                asString(row.get("id")), asString(row.get("set_id")), asString(row.get("set_status")),
                asString(row.get("word")), asString(row.get("meaning")),
                asString(row.get("example")), asString(row.get("level")));
    }

    private String difficultyFromLevel(String level) {
        return switch (level == null ? "" : level.trim().toUpperCase(Locale.ROOT)) {
            case "A1" -> "450-550";
            case "A2" -> "550-650";
            case "B1", "B2" -> "650-750";
            case "C1" -> "750-850";
            case "C2" -> "850-900+";
            default -> "650-750";
        };
    }

    private String safeReason(String value) {
        if (value == null || value.isBlank()) return "AI trả về nội dung không hợp lệ.";
        String clean = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return clean.length() <= 300 ? clean : clean.substring(0, 300);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private java.time.LocalDateTime parseTimestamp(Object value) {
        return value == null ? null : java.time.LocalDateTime.parse(String.valueOf(value).replace(' ', 'T'));
    }
}