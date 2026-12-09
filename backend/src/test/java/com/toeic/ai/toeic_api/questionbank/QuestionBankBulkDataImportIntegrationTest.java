package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.contentimport.ContentImportService;
import com.toeic.ai.toeic_api.contentimport.ContentType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
class QuestionBankBulkDataImportIntegrationTest {
    private static final Pattern EMAIL = Pattern.compile(
            "(?i)\\b[A-Z0-9._%+-]+@([A-Z0-9.-]+\\.[A-Z]{2,})\\b");
    private static final List<Pattern> SECRET_PATTERNS = List.of(
            Pattern.compile("(?i)\\b(?:sk-[A-Za-z0-9_-]{20,}|AKIA[0-9A-Z]{16}|gh[pousr]_[A-Za-z0-9]{20,})\\b"),
            Pattern.compile("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{8,}\\b"),
            Pattern.compile("(?i)\\b(?:postgres(?:ql)?|mysql|mongodb(?:\\+srv)?)://[^\\s\\\"']+"),
            Pattern.compile("-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"));
    private static final Set<String> PERSONAL_EMAIL_DOMAINS = Set.of(
            "gmail.com", "yahoo.com", "yahoo.co.uk", "outlook.com", "hotmail.com",
            "live.com", "icloud.com", "protonmail.com", "proton.me");
    private static final Set<String> SAFE_PASSAGE_PATHS = Set.of(
            "questions[].passageText", "questions[].passageTextEn",
            "reading.part6[].passageText", "reading.part6[].passageTextEn");
    private static final Map<String, String> SURVEY_EXCEPTIONS = Map.of(
            "DATA/ets_2022/ETS_2022_Test_01_Chi_Tiet.json", "healthonity.com",
            "DATA/ets_2022/ETS_2022_Test_04_Chi_Tiet.json", "goldstarbank.co.in",
            "DATA/ets_2022/ETS_2022_Test_09_Chi_Tiet.json", "indomail.co.nz");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private ContentImportService contentImportService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private MockMvc mockMvc;
    private UUID adminId;
    private String adminEmail;

    @DynamicPropertySource
    static void configureImportRoots(DynamicPropertyRegistry registry) {
        String roots = Boolean.getBoolean("qb.bulk.import")
                ? String.join(";", sourceRoots().stream()
                        .map(path -> java.util.Objects.requireNonNull(path).toString()).toList())
                : "";
        registry.add("app.question-bank.import.media-roots", () -> roots);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @EnabledIfSystemProperty(named = "qb.bulk.import", matches = "true")
    void importsReviewedEtsAndNativeSamplesInBatchesAndChecksGlobalQuality() throws Exception {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(SecurityMockMvcConfigurers.springSecurity()).build();
        adminId = UUID.randomUUID();
        adminEmail = "qb-bulk-admin-" + adminId + "@test.local";
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'test-only', 'Question Bank Bulk Test Admin', 'ADMIN', 'ACTIVE')
                """, adminId, adminEmail);

        List<SourceFile> etsFiles = discoverEtsFiles();
        assertThat(etsFiles).isNotEmpty();
        long questionsBefore = questionCount();
        long assetsBefore = assetCount();
        long bytesBefore = assetBytes();
        List<JsonNode> committedReports = new ArrayList<>();
        Map<String, Integer> rejectionReasons = new HashMap<>();
        long started = System.nanoTime();
        boolean stoppedEarly = false;

        for (int batchStart = 0; batchStart < etsFiles.size(); batchStart += 5) {
            List<SourceFile> batch = etsFiles.subList(batchStart, Math.min(batchStart + 5, etsFiles.size()));
            long batchStarted = System.nanoTime();
            long batchMemoryBefore = usedMemory();
            for (SourceFile source : batch) {
                long fileStarted = System.nanoTime();
                long fileAssetBytesBefore = assetBytes();
                byte[] content = Files.readAllBytes(source.path());
                MockMultipartFile file = new MockMultipartFile(
                        "file", source.path().getFileName().toString(), MediaType.APPLICATION_JSON_VALUE, content);
                long rowsBeforePreview = questionCount();
                long assetsBeforePreview = assetCount();
                JsonNode preview = importApi(file, source.path().getParent(), true);
                assertThat(questionCount()).isEqualTo(rowsBeforePreview);
                assertThat(assetCount()).isEqualTo(assetsBeforePreview);

                int rows = preview.path("totalRows").asInt();
                int rejected = preview.path("errorCount").asInt();
                Map<String, Integer> fileRejectionReasons = new HashMap<>();
                collectRejectionReasons(preview.path("errors"), fileRejectionReasons);
                collectRejectionReasons(preview.path("errors"), rejectionReasons);
                if (Boolean.getBoolean("qb.bulk.preview.only")) {
                    System.out.printf(
                            "ETS PREVIEW file=%s rows=%d new=%d duplicate=%d conflict=%d rejected=%d reasons=%s questionsUnchanged=%s assetsUnchanged=%s%n",
                            source.reportPath(), preview.path("totalRows").asInt(),
                            preview.path("newCount").asInt(), preview.path("duplicateCount").asInt(),
                            preview.path("conflictCount").asInt(), preview.path("errorCount").asInt(),
                            fileRejectionReasons, questionCount() == questionsBefore && questionCount() == rowsBeforePreview,
                            assetCount() == assetsBefore && assetCount() == assetsBeforePreview);
                    return;
                }
                boolean exceededRejectionLimit = rows > 0 && (double) rejected / rows > 0.20;
                boolean sawUnknownReason = hasUnknownReason(preview.path("errors"));
                if (exceededRejectionLimit || sawUnknownReason) {
                    System.out.printf(
                            "STOP ETS file=%s rows=%d new=%d duplicate=%d conflict=%d rejected=%d reason=%s%n",
                            source.reportPath(), rows, preview.path("newCount").asInt(),
                            preview.path("duplicateCount").asInt(), preview.path("conflictCount").asInt(),
                            rejected, exceededRejectionLimit ? "REJECTION_RATE_OVER_20_PERCENT" : "NEW_ERROR_REASON");
                    System.out.printf("STOP REJECTION REASONS file=%s counts=%s%n",
                            source.path().getFileName(), fileRejectionReasons);
                    System.out.printf("STOP REJECTED MEDIA SAMPLE file=%s rows=%s%n",
                            source.path().getFileName(), safeRejectedMediaSample(preview.path("errors")));
                    stoppedEarly = true;
                    break;
                }

                JsonNode committed = importApi(file, source.path().getParent(), false);
                assertThat(committed.path("importedCount").asInt()).isEqualTo(preview.path("newCount").asInt());
                committedReports.add(committed);
                System.out.printf(
                        "ETS file=%s rows=%d new=%d duplicate=%d conflict=%d rejected=%d seconds=%.2f assetsCreated=%d assetsReused=%d assetBytes=%d%n",
                        source.reportPath(), rows, committed.path("importedCount").asInt(),
                        committed.path("duplicateCount").asInt(), committed.path("conflictCount").asInt(),
                        rejected, secondsSince(fileStarted), committed.path("mediaAssetsCreated").asInt(),
                        committed.path("mediaAssetsReused").asInt(), assetBytes() - fileAssetBytesBefore);
            }
            if (stoppedEarly) {
                System.out.printf(
                        "BULK STOP SUMMARY etsFiles=%d etsQuestionsBefore=%d etsQuestionsAfter=%d assetsBefore=%d assetsAfter=%d assetBytesBefore=%d assetBytesAfter=%d seconds=%.2f rejectReasons=%s%n",
                        etsFiles.size(), questionsBefore, questionCount(), assetsBefore, assetCount(),
                        bytesBefore, assetBytes(), secondsSince(started), rejectionReasons);
                printGlobalQualitySummary();
                return;
            }

            SourceFile repeatedFile = batch.getFirst();
            MockMultipartFile repeatedUpload = new MockMultipartFile(
                    "file", repeatedFile.path().getFileName().toString(), MediaType.APPLICATION_JSON_VALUE,
                    Files.readAllBytes(repeatedFile.path()));
            JsonNode repeated = importApi(repeatedUpload, repeatedFile.path().getParent(), false);
            assertThat(repeated.path("importedCount").asInt()).isZero();
            System.out.printf("ETS batch files=%d seconds=%.2f memoryDeltaBytes=%d repeatCreated=%d%n",
                    batch.size(), secondsSince(batchStarted), usedMemory() - batchMemoryBefore,
                    repeated.path("importedCount").asInt());
        }

        NativeImportSummary vocabulary = importNativeFiles(
                sourceRoots().get(1).resolve("Words"), ContentType.VOCABULARY);
        NativeImportSummary grammar = importNativeFiles(
                sourceRoots().get(1).resolve("Gammar"), ContentType.GRAMMAR);
        assertThat(vocabulary.files()).isPositive();
        assertThat(grammar.files()).isPositive();
        JsonNode vocabularyDryRun = aggregate("VOCABULARY", true);
        JsonNode vocabularyCommit = aggregate("VOCABULARY", false);
        JsonNode vocabularyRepeat = aggregate("VOCABULARY", false);
        JsonNode grammarDryRun = aggregate("GRAMMAR", true);
        JsonNode grammarCommit = aggregate("GRAMMAR", false);
        JsonNode grammarRepeat = aggregate("GRAMMAR", false);
        assertThat(vocabularyDryRun.path("dryRun").asBoolean()).isTrue();
        assertThat(grammarDryRun.path("dryRun").asBoolean()).isTrue();
        assertThat(vocabularyRepeat.path("createdCount").asInt()).isZero();
        assertThat(vocabularyRepeat.path("updatedCount").asInt()).isZero();
        assertThat(grammarRepeat.path("createdCount").asInt()).isZero();
        assertThat(grammarRepeat.path("updatedCount").asInt()).isZero();

        JsonNode rollback = rollbackOneBatch(committedReports);
        assertThat(rollback.path("deletedCount").asInt()).isGreaterThan(0);

        System.out.printf(
                "BULK SUMMARY etsFiles=%d etsQuestionsBefore=%d etsQuestionsAfter=%d assetsBefore=%d assetsAfter=%d assetBytesBefore=%d assetBytesAfter=%d seconds=%.2f stoppedEarly=%s rejectReasons=%s%n",
                etsFiles.size(), questionsBefore, questionCount(), assetsBefore, assetCount(),
                bytesBefore, assetBytes(), secondsSince(started), stoppedEarly, rejectionReasons);
        System.out.printf(
                "NATIVE SUMMARY vocabularyFiles=%d vocabularyValid=%d vocabularyPublished=%d grammarFiles=%d grammarValid=%d grammarPublished=%d vocabBackfillCreated=%d vocabRepeatCreated=%d grammarBackfillCreated=%d grammarRepeatCreated=%d%n",
                vocabulary.files(), vocabulary.valid(), vocabulary.published(), grammar.files(),
                grammar.valid(), grammar.published(), vocabularyCommit.path("createdCount").asInt(),
                vocabularyRepeat.path("createdCount").asInt(), grammarCommit.path("createdCount").asInt(),
                grammarRepeat.path("createdCount").asInt());
        printGlobalQualitySummary();
    }

    private NativeImportSummary importNativeFiles(Path directory, ContentType type) throws Exception {
        if (!Files.isDirectory(directory)) return new NativeImportSummary(0, 0, 0);
        List<Path> files;
        try (Stream<Path> paths = Files.list(directory)) {
            files = paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".json"))
                    .filter(path -> !path.getFileName().toString().equalsIgnoreCase("INDEX.json"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }
        int valid = 0;
        int published = 0;
        for (Path path : files) {
            long fileStarted = System.nanoTime();
            long before = nativeRowCount(type);
            MockMultipartFile upload = new MockMultipartFile(
                    "file", path.getFileName().toString(), MediaType.APPLICATION_JSON_VALUE,
                    Files.readAllBytes(path));
            ContentImportService.BatchDetails preview = contentImportService.preview(
                    type, upload, adminId, null, null, null);
            assertThat(nativeRowCount(type)).isEqualTo(before);
            int previewValid = preview.batch().validCount();
            int previewInvalid = preview.batch().invalidCount();
            int rows = previewValid + previewInvalid;
            if (rows > 0 && (double) previewInvalid / rows > 0.20) {
                System.out.printf("STOP NATIVE type=%s file=%s rows=%d valid=%d rejected=%d reason=REJECTION_RATE_OVER_20_PERCENT%n",
                        type, path.getFileName(), rows, previewValid, previewInvalid);
                return new NativeImportSummary(files.size(), valid, published);
            }
            ContentImportService.BatchSummary result = contentImportService.publish(preview.batch().id(), adminId);
            valid += previewValid;
            published += result.publishedCount();
            System.out.printf("NATIVE file=%s type=%s valid=%d rejected=%d published=%d seconds=%.2f%n",
                    path.getFileName(), type, previewValid, previewInvalid, result.publishedCount(),
                    secondsSince(fileStarted));
        }
        return new NativeImportSummary(files.size(), valid, published);
    }

    private JsonNode importApi(MockMultipartFile file, Path mediaRoot, boolean dryRun) throws Exception {
        var result = mockMvc.perform(multipart("/api/admin/question-bank/v2/import")
                        .file(file)
                        .param("dryRun", Boolean.toString(dryRun))
                        .param("mediaRoot", mediaRoot.toString())
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private JsonNode aggregate(String origin, boolean dryRun) throws Exception {
        var result = mockMvc.perform(post("/api/admin/question-bank/aggregate/" + origin)
                        .param("dryRun", Boolean.toString(dryRun))
                        .param("limit", "500")
                        .param("offset", "0")
                        .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private JsonNode rollbackOneBatch(List<JsonNode> reports) throws Exception {
        for (JsonNode report : reports) {
            if (report.path("importedCount").asInt() == 0) continue;
            String batchId = report.path("batchId").asText();
            long assetsBeforeRollback = assetCount();
            var result = mockMvc.perform(post("/api/admin/question-bank/v2/import/batches/{id}/rollback", batchId)
                            .with(user(adminEmail).roles("ADMIN")).with(csrf()))
                    .andExpect(status().isOk()).andReturn();
            JsonNode rollback = objectMapper.readTree(result.getResponse().getContentAsByteArray());
            assertThat(assetCount()).isEqualTo(assetsBeforeRollback);
            return rollback;
        }
        throw new AssertionError("No committed ETS batch was available for rollback verification.");
    }

    private List<SourceFile> discoverEtsFiles() throws Exception {
        List<SourceFile> result = new ArrayList<>();
        for (Path root : sourceRoots()) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path path : paths.filter(Files::isRegularFile)
                        .filter(file -> file.getFileName().toString().toLowerCase().endsWith(".json"))
                        .filter(file -> file.getFileName().toString().toLowerCase().contains("ets_"))
                        .filter(file -> file.getFileName().toString().toLowerCase().contains("test_"))
                        .filter(file -> {
                            String onlyFile = System.getProperty("qb.bulk.only.file");
                            return onlyFile == null || onlyFile.isBlank()
                                    || file.getFileName().toString().equals(onlyFile);
                        })
                        .sorted(Comparator.comparing(path ->
                                java.util.Objects.requireNonNull(path).toString())).toList()) {
                    JsonNode json = objectMapper.readTree(path.toFile());
                    if (!json.path("questions").isArray() || json.path("questions").isEmpty()) continue;
                    if (needsSensitiveReview(root, path, json)) continue;
                    result.add(new SourceFile(root, path));
                }
            }
        }
        return result;
    }

    private boolean needsSensitiveReview(Path root, Path file, JsonNode json) throws Exception {
        String source = Files.readString(file, StandardCharsets.UTF_8);
        if (SECRET_PATTERNS.stream().anyMatch(pattern -> pattern.matcher(source).find())) return true;
        Map<String, Set<String>> domainsByPath = new HashMap<>();
        collectEmails(json, "", domainsByPath);
        if (domainsByPath.isEmpty()) return false;
        String relative = root.relativize(file).toString().replace('\\', '/');
        String exceptionDomain = root.getFileName().toString().equals("DATA-20261201T124925Z-1-001")
                ? SURVEY_EXCEPTIONS.get(relative) : null;
        if (exceptionDomain == null) return true;
        for (var entry : domainsByPath.entrySet()) {
            if (!SAFE_PASSAGE_PATHS.contains(entry.getKey())
                    || !entry.getValue().equals(Set.of(exceptionDomain))
                    || entry.getValue().stream().anyMatch(PERSONAL_EMAIL_DOMAINS::contains)) {
                return true;
            }
        }
        return false;
    }

    private void collectEmails(JsonNode node, String path, Map<String, Set<String>> domainsByPath) {
        if (node.isObject()) {
            node.properties().forEach(entry -> collectEmails(
                    entry.getValue(), path.isBlank() ? entry.getKey() : path + "." + entry.getKey(), domainsByPath));
        } else if (node.isArray()) {
            for (JsonNode child : node) collectEmails(child, path + "[]", domainsByPath);
        } else if (node.isTextual()) {
            Matcher matcher = EMAIL.matcher(node.asText());
            while (matcher.find()) {
                domainsByPath.computeIfAbsent(path, ignored -> new HashSet<>())
                        .add(matcher.group(1).toLowerCase());
            }
        }
    }

    private long nativeRowCount(ContentType type) {
        String table = type == ContentType.VOCABULARY ? "vocabulary_items" : "grammar_topics";
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private long questionCount() {
        return jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Long.class);
    }

    private long assetCount() {
        return jdbc.queryForObject("SELECT count(*) FROM media_assets", Long.class);
    }

    private long assetBytes() {
        return jdbc.queryForObject("SELECT COALESCE(sum(size_bytes), 0) FROM media_assets", Long.class);
    }

    private long usedMemory() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private double secondsSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000_000.0;
    }

    private void collectRejectionReasons(JsonNode errors, Map<String, Integer> counts) {
        for (JsonNode error : errors) {
            String reason = error.path("reason").asText().toLowerCase();
            String safeCategory = reason.contains("không tìm thấy") || reason.contains("not found")
                    ? "MEDIA_MISSING"
                    : reason.contains("kích thước") || reason.contains("size") ? "MEDIA_SIZE"
                    : reason.contains("kiểu tệp") || reason.contains("không khớp kiểu") ? "MEDIA_TYPE"
                    : reason.contains("đường dẫn") || reason.contains("traversal") ? "MEDIA_PATH"
                    : reason.contains("audio") ? "AUDIO"
                    : reason.contains("image") || reason.contains("ảnh") ? "IMAGE"
                    : reason.contains("option") ? "OPTIONS"
                    : reason.contains("đáp án") ? "ANSWER"
                    : reason.contains("part") ? "PART"
                    : reason.contains("media") ? "MEDIA_OTHER"
                    : "OTHER";
            counts.merge(safeCategory, 1, (left, right) ->
                    java.util.Objects.requireNonNull(left) + java.util.Objects.requireNonNull(right));
        }
    }

    private boolean hasUnknownReason(JsonNode errors) {
        Map<String, Integer> categories = new HashMap<>();
        collectRejectionReasons(errors, categories);
        return categories.containsKey("OTHER") || categories.containsKey("MEDIA_OTHER");
    }

    private List<String> safeRejectedMediaSample(JsonNode errors) {
        List<String> sample = new ArrayList<>();
        for (JsonNode error : errors) {
            String reason = error.path("reason").asText().replace('\\', '/');
            String sanitized = reason.replaceAll(
                    "(?i)[^\\s\"']+\\.(?:mp3|wav|m4a|jpg|jpeg|png|webp)", "<media-file>");
            sanitized = sanitized.replaceAll("(?i)(?:[A-Z]:)?/[^\\s\"']+", "<path>");
            if (!sanitized.isBlank() && !sample.contains(sanitized)) sample.add(sanitized);
            if (sample.size() == 5) break;
        }
        return List.copyOf(sample);
    }

    private void printGlobalQualitySummary() {
        List<Map<String, Object>> distribution = jdbc.queryForList("""
                SELECT origin, part, difficulty, approval_status, count(*) AS question_count
                FROM toeic_question_bank
                WHERE deleted_at IS NULL AND is_current = TRUE
                GROUP BY origin, part, difficulty, approval_status
                ORDER BY origin, part, difficulty, approval_status
                """);
        long duplicates = jdbc.queryForObject("""
                SELECT count(*) FROM (
                    SELECT content_hash FROM toeic_question_bank
                    WHERE deleted_at IS NULL AND is_current = TRUE AND content_hash IS NOT NULL
                    GROUP BY content_hash HAVING count(*) > 1
                ) duplicate_groups
                """, Long.class);
        long conflicts = jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_conflicts WHERE status = 'OPEN'", Long.class);
        long brokenEncoding = jdbc.queryForObject("""
                SELECT count(*) FROM toeic_question_bank
                WHERE question_text LIKE '%�%' OR COALESCE(passage, '') LIKE '%�%'
                """, Long.class);
        long orphanAssets = jdbc.queryForObject("""
                SELECT count(*) FROM media_assets asset
                WHERE NOT EXISTS (
                    SELECT 1 FROM toeic_question_bank q
                    WHERE q.audio_url = '/api/media-assets/' || asset.id::text
                       OR q.image_url = '/api/media-assets/' || asset.id::text
                )
                """, Long.class);
        System.out.printf("GLOBAL QUALITY distribution=%s duplicateGroups=%d openConflicts=%d brokenEncoding=%d orphanMediaAssets=%d%n",
                distribution, duplicates, conflicts, brokenEncoding, orphanAssets);
    }

    private static List<Path> sourceRoots() {
        String configured = System.getProperty("qb.bulk.source.roots");
        if (configured == null || configured.isBlank()) {
            return List.of(
                    Path.of("D:\\MonProject1\\DATA-20261201T124925Z-1-001"),
                    Path.of("D:\\MonProject1\\Data\\Data"));
        }
        return java.util.Arrays.stream(configured.split(";"))
                .map(value -> value.trim()).filter(value -> !value.isBlank())
                .map(Path::of).toList();
    }

    private record SourceFile(Path root, Path path) {
        String reportPath() {
            return root.getFileName() + "/" + root.relativize(path).toString().replace('\\', '/');
        }
    }

    private record NativeImportSummary(int files, int valid, int published) {}
}
