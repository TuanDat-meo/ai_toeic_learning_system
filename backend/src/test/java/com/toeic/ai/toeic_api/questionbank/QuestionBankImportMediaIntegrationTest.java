package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@SpringBootTest
@ActiveProfiles("test")
class QuestionBankImportMediaIntegrationTest {
    private static final boolean CLEANUP_MEDIA_ROOT = System.getProperty("qb.test.media.root") == null;
    private static final Path MEDIA_ROOT = configuredMediaRoot();

    @Autowired
    private QuestionBankImportService importService;

    @Autowired
    private QuestionBankImportMediaService mediaService;

    @Autowired
    private QuestionBankService questionBankService;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void registerMediaRoot(DynamicPropertyRegistry registry) {
        registry.add("app.question-bank.import.media-roots", () -> MEDIA_ROOT.toString());
    }

    @Test
    void dryRunChecksMediaWithoutWritingAndCommitDeduplicatesSharedAssets() throws IOException {
        String suffix = suffix();
        Path audio = MEDIA_ROOT.resolve("audio-" + suffix + ".mp3");
        Path image = MEDIA_ROOT.resolve("image-" + suffix + ".jpg");
        byte[] audioContent = audioContent(suffix);
        Files.write(audio, audioContent);
        byte[] imagePayload = suffix.getBytes(StandardCharsets.UTF_8);
        byte[] imageContent = new byte[imagePayload.length + 3];
        imageContent[0] = (byte) 0xff;
        imageContent[1] = (byte) 0xd8;
        imageContent[2] = (byte) 0xff;
        System.arraycopy(imagePayload, 0, imageContent, 3, imagePayload.length);
        Files.write(image, imageContent);
        String json = json(suffix, audio.getFileName().toString(), image.getFileName().toString());
        int questionsBefore = questionCount(suffix);
        int assetsBefore = assetCount(audio.getFileName().toString(), image.getFileName().toString());
        int batchesBefore = jdbc.queryForObject("SELECT count(*) FROM question_bank_import_batches", Integer.class);

        var dryRun = importService.importFile(file(json, suffix), true, null, MEDIA_ROOT.toString());

        assertThat(dryRun.newCount()).isEqualTo(3);
        assertThat(dryRun.errorCount()).isZero();
        assertThat(dryRun.mediaAssetsCreated()).isZero();
        assertThat(questionCount(suffix)).isEqualTo(questionsBefore);
        assertThat(assetCount(audio.getFileName().toString(), image.getFileName().toString())).isEqualTo(assetsBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM question_bank_import_batches", Integer.class))
                .isEqualTo(batchesBefore);

        var committed = importService.importFile(file(json, suffix), false, null, MEDIA_ROOT.toString());

        assertThat(committed.importedCount()).isEqualTo(3);
        assertThat(committed.mediaAssetsCreated()).isEqualTo(2);
        assertThat(committed.mediaAssetsReused()).isZero();
        assertThat(questionCount(suffix)).isEqualTo(3);
        assertThat(assetCount(audio.getFileName().toString(), image.getFileName().toString())).isEqualTo(2);
        String sharedAudioUrl = jdbc.queryForObject("""
                SELECT audio_url FROM toeic_question_bank
                WHERE question_text LIKE ? AND part = 'PART_3' ORDER BY id LIMIT 1
                """, String.class, "Media import " + suffix + "%");
        assertThat(sharedAudioUrl).matches("/api/media-assets/[0-9a-fA-F-]{36}");
        assertThat(jdbc.queryForObject("""
                SELECT count(DISTINCT audio_url) FROM toeic_question_bank
                WHERE question_text LIKE ? AND part = 'PART_3'
                """, Integer.class, "Media import " + suffix + "%")).isEqualTo(1);

        var repeated = importService.importFile(file(json, suffix), false, null, MEDIA_ROOT.toString());

        assertThat(repeated.importedCount()).isZero();
        assertThat(repeated.duplicateCount()).isEqualTo(3);
        assertThat(repeated.mediaAssetsCreated()).isZero();
        assertThat(repeated.mediaAssetsReused()).isEqualTo(2);
        assertThat(assetCount(audio.getFileName().toString(), image.getFileName().toString())).isEqualTo(2);

        var rollback = importService.rollbackBatch(committed.batchId(), null);
        assertThat(rollback.deletedCount()).isEqualTo(3);
        assertThat(rollback.retainedMediaAssetCount()).isEqualTo(2);
        assertThat(assetCount(audio.getFileName().toString(), image.getFileName().toString())).isEqualTo(2);
    }

    @Test
    void missingMediaIsReportedPerQuestionAndTraversalIsRejected() {
        String missingFile = "missing-" + suffix() + ".mp3";
        String json = """
                {"questions":[
                  {"part":"3","questionText":"Media missing row","options":{"A":"One","B":"Two"},
                   "correctAnswer":"A","audioFile":"%s"}
                ]}
                """.formatted(missingFile);

        var report = importService.importFile(file(json, suffix()), true, null, MEDIA_ROOT.toString());

        assertThat(report.errorCount()).isEqualTo(1);
        assertThat(report.errors()).singleElement().satisfies(error -> {
            assertThat(error.sourceType()).isEqualTo("IMPORT_FILE");
            assertThat(error.sourceQuestionKey()).startsWith("IMPORT-");
            assertThat(error.reason()).contains(missingFile);
        });
        assertThatThrownBy(() -> mediaService.resolveReference(
                MEDIA_ROOT.toRealPath(), "../outside.mp3", "AUDIO"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("không hợp lệ");
        assertThat(questionCount("Media missing row")).isZero();
    }

    @Test
    void jsonNullMediaFieldsAreTreatedAsAbsent() {
        String questionText = "Null media fields " + suffix();
        String json = """
                {"questions":[
                  {"part":"5","questionText":"%s","options":{"A":"One","B":"Two"},
                   "correctAnswer":"A","audioFile":null,"imageFile":null}
                ]}
                """.formatted(questionText);

        var report = importService.importFile(file(json, suffix()), true, null, MEDIA_ROOT.toString());

        assertThat(report.totalRows()).isEqualTo(1);
        assertThat(report.newCount()).isEqualTo(1);
        assertThat(report.errorCount()).isZero();
        assertThat(questionCount(questionText)).isZero();
    }

    @Test
    void mediaRootIsDisabledWithoutAllowlistAndLocalFileTypeIsVerified() throws IOException {
        var disabledService = new QuestionBankImportMediaService(jdbc, questionBankService, "");
        assertThatThrownBy(() -> disabledService.validateMediaRoot(MEDIA_ROOT.toString()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageNotContaining(MEDIA_ROOT.toString());
        assertThatThrownBy(() -> new QuestionBankImportMediaService(jdbc, questionBankService, "relative/media"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(MEDIA_ROOT.toString());

        Path textDisguisedAsAudio = MEDIA_ROOT.resolve("not-audio-" + suffix() + ".mp3");
        Files.writeString(textDisguisedAsAudio, "not audio bytes", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> mediaService.resolveReference(
                MEDIA_ROOT.toRealPath(), textDisguisedAsAudio.getFileName().toString(), "AUDIO"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("không khớp kiểu tệp")
                .hasMessageNotContaining(MEDIA_ROOT.toString());

        for (String invalidName : new String[] {"C:\\outside.mp3", "CON.mp3", "nested\\..\\outside.mp3"}) {
            assertThatThrownBy(() -> mediaService.resolveReference(
                    MEDIA_ROOT.toRealPath(), invalidName, "AUDIO"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageNotContaining(MEDIA_ROOT.toString());
        }

        Path oversized = MEDIA_ROOT.resolve("oversized-" + suffix() + ".mp3");
        try (var file = new java.io.RandomAccessFile(oversized.toFile(), "rw")) {
            file.setLength(25L * 1024 * 1024 + 1);
        }
        assertThatThrownBy(() -> mediaService.resolveReference(
                MEDIA_ROOT.toRealPath(), oversized.getFileName().toString(), "AUDIO"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Kích thước media")
                .hasMessageNotContaining(MEDIA_ROOT.toString());

        Path outside = Files.createTempFile("qb-outside-", ".mp3");
        try {
            Path link = MEDIA_ROOT.resolve("outside-link-" + suffix() + ".mp3");
            try {
                Files.createSymbolicLink(link, outside);
            } catch (UnsupportedOperationException | IOException | SecurityException exception) {
                Assumptions.assumeTrue(false, "Symbolic links are unavailable for this test environment.");
            }
            assertThatThrownBy(() -> mediaService.resolveReference(
                    MEDIA_ROOT.toRealPath(), link.getFileName().toString(), "AUDIO"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageNotContaining(MEDIA_ROOT.toString());
            Files.deleteIfExists(link);
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void preservesExistingRelativeMediaUrlsWithoutAConfiguredLocalRoot() {
        String suffix = suffix();
        String json = """
                {"questions":[
                  {"part":"3","questionText":"Legacy URL import %s",
                   "options":{"A":"One","B":"Two"},"correctAnswer":"A",
                   "audioUrl":"/api/media-assets/00000000-0000-0000-0000-000000000001"}
                ]}
                """.formatted(suffix);

        var report = importService.importFile(file(json, suffix), true, null);

        assertThat(report.newCount()).isEqualTo(1);
        assertThat(report.errorCount()).isZero();
        assertThat(report.mediaAssetsCreated()).isZero();
    }

    @Test
    void reusesMatchingMediaAssetsCreatedBeforeHashTrackingWasAdded() throws IOException {
        String suffix = suffix();
        byte[] content = audioContent(suffix);
        var existing = questionBankService.uploadMedia("legacy-" + suffix + ".mp3", content);
        String fileName = "legacy-import-" + suffix + ".mp3";
        Files.write(MEDIA_ROOT.resolve(fileName), content);
        String json = """
                {"questions":[
                  {"part":"3","questionText":"Legacy asset import %s",
                   "options":{"A":"One","B":"Two"},"correctAnswer":"A","audioFile":"%s"}
                ]}
                """.formatted(suffix, fileName);

        var report = importService.importFile(file(json, suffix), false, null, MEDIA_ROOT.toString());

        assertThat(report.importedCount()).isEqualTo(1);
        assertThat(report.mediaAssetsCreated()).isZero();
        assertThat(report.mediaAssetsReused()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT audio_url FROM toeic_question_bank WHERE question_text = ?
                """, String.class, "Legacy asset import " + suffix)).isEqualTo(existing.url());
        assertThat(jdbc.queryForObject("""
                SELECT content_sha256 FROM media_assets WHERE id = ?::uuid
                """, String.class, existing.url().substring(existing.url().lastIndexOf('/') + 1)))
                .hasSize(64);
        assertThat(importService.rollbackBatch(report.batchId(), null).deletedCount()).isEqualTo(1);
    }

    @Test
    @EnabledIfSystemProperty(named = "qb.ets.sample.path", matches = ".+")
    void importsConfiguredEtsSampleWithLocalMedia() throws IOException {
        Path sample = Path.of(System.getProperty("qb.ets.sample.path")).toRealPath();
        byte[] source = Files.readAllBytes(sample);
        MockMultipartFile file = new MockMultipartFile(
                "file", sample.getFileName().toString(), "application/json", source);
        int questionsBefore = jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Integer.class);
        int assetsBefore = jdbc.queryForObject("SELECT count(*) FROM media_assets", Integer.class);
        int batchesBefore = jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_import_batches", Integer.class);

        var dryRun = importService.importFile(file, true, null, MEDIA_ROOT.toString());

        assertThat(dryRun.totalRows()).isEqualTo(200);
        assertThat(dryRun.newCount()).isGreaterThanOrEqualTo(190);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM toeic_question_bank", Integer.class))
                .isEqualTo(questionsBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM media_assets", Integer.class)).isEqualTo(assetsBefore);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM question_bank_import_batches", Integer.class)).isEqualTo(batchesBefore);

        var committed = importService.importFile(file, false, null, MEDIA_ROOT.toString());
        var repeated = importService.importFile(file, false, null, MEDIA_ROOT.toString());
        var rollback = importService.rollbackBatch(committed.batchId(), null);

        assertThat(committed.importedCount()).isGreaterThanOrEqualTo(190);
        assertThat(repeated.importedCount()).isZero();
        assertThat(repeated.duplicateCount()).isEqualTo(committed.importedCount());
        assertThat(rollback.deletedCount()).isEqualTo(committed.importedCount());
        assertThat(rollback.retainedMediaAssetCount()).isGreaterThan(0);
        System.out.printf(
                "ETS sample stats: rows=%d, dryRunNew=%d, dryRunRejected=%d, committed=%d, repeatedCreated=%d, repeatedDuplicates=%d, mediaCreated=%d, mediaReused=%d, rollbackDeleted=%d, retainedAssets=%d%n",
                dryRun.totalRows(), dryRun.newCount(), dryRun.errorCount(), committed.importedCount(),
                repeated.importedCount(), repeated.duplicateCount(), committed.mediaAssetsCreated(),
                committed.mediaAssetsReused(), rollback.deletedCount(), rollback.retainedMediaAssetCount());
    }

    @AfterAll
    static void removeTemporaryMediaFiles() throws IOException {
        if (!CLEANUP_MEDIA_ROOT) return;
        try (Stream<Path> paths = Files.walk(MEDIA_ROOT)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException exception) {
                    throw new IllegalStateException("Could not clean test media directory.", exception);
                }
            });
        }
    }

    private int questionCount(String suffix) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM toeic_question_bank WHERE question_text LIKE ?",
                Integer.class, "%" + suffix + "%");
    }

    private int assetCount(String audioName, String imageName) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM media_assets WHERE original_name IN (?, ?)
                """, Integer.class, audioName, imageName);
    }

    private MockMultipartFile file(String json, String suffix) {
        return new MockMultipartFile("file", "media-" + suffix + ".json", "application/json",
                json.getBytes(StandardCharsets.UTF_8));
    }

    private String json(String suffix, String audioName, String imageName) {
        return """
                {"testCode":"MEDIA-%s","questions":[
                  {"part":"3","questionNumber":1,"questionText":"Media import %s one",
                   "options":{"A":"One","B":"Two"},"correctAnswer":"A","audioFile":"%s"},
                  {"part":"3","questionNumber":2,"questionText":"Media import %s two",
                   "options":{"A":"One","B":"Two"},"correctAnswer":"B","audioFile":"%s"},
                  {"part":"1","questionNumber":3,"questionText":"Media import %s three",
                   "options":{"A":"One","B":"Two"},"correctAnswer":"A","audioFile":"%s","imageFile":"%s"}
                ]}
                """.formatted(suffix, suffix, audioName, suffix, audioName, suffix, audioName, imageName);
    }

    private static Path createMediaRoot() {
        try {
            return Files.createTempDirectory("toeic-qb-media-test-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static Path configuredMediaRoot() {
        String configured = System.getProperty("qb.test.media.root");
        if (configured == null || configured.isBlank()) return createMediaRoot();
        try {
            return Path.of(configured).toRealPath();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private byte[] audioContent(String suffix) {
        byte[] payload = ("legacy-media-" + suffix).getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[payload.length + 3];
        content[0] = 'I';
        content[1] = 'D';
        content[2] = '3';
        System.arraycopy(payload, 0, content, 3, payload.length);
        return content;
    }
}
