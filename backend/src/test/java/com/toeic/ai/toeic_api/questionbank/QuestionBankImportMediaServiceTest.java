package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

class QuestionBankImportMediaServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void validatesMediaRootAndResolvesAllSupportedMediaFormats() throws Exception {
        Path allowedRoot = tempDir.resolve("allowed");
        Path outsideRoot = tempDir.resolve("outside");
        Files.createDirectories(allowedRoot);
        Files.createDirectories(outsideRoot);

        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        QuestionBankService qbService = mock(QuestionBankService.class);
        QuestionBankImportMediaService service = new QuestionBankImportMediaService(
                jdbc, qbService, allowedRoot.toString());

        assertThat(service.validateMediaRoot(" ")).isNull();
        assertThatThrownBy(() -> service.validateMediaRoot("relative/path"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThatThrownBy(() -> service.validateMediaRoot(tempDir.resolve("missing").toString()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.validateMediaRoot(outsideRoot.toString()))
                .isInstanceOf(ResponseStatusException.class);

        Path validated = service.validateMediaRoot(allowedRoot.toString());
        assertThat(validated).isEqualTo(allowedRoot.toRealPath());

        // External URL & invalid relative references
        var ext = service.resolveReference(null, "https://cdn.example.com/a.png", "IMAGE");
        assertThat(ext.isExternalUrl()).isTrue();

        assertThatThrownBy(() -> service.resolveReference(null, "a.png", "IMAGE"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.resolveReference(validated, "../secret.png", "IMAGE"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.resolveReference(validated, "/abs.png", "IMAGE"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.resolveReference(validated, "CON.png", "IMAGE"))
                .isInstanceOf(IllegalArgumentException.class);

        // Create real PNG, WEBP, MP3 (sync frame), WAV, M4A files
        byte[] png = new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 1 };
        byte[] webp = new byte[] { 'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P' };
        byte[] wav = new byte[] { 'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E' };
        byte[] mp3Sync = new byte[] { (byte) 0xff, (byte) 0xfb, 0x00, 0x00 };
        byte[] m4a = new byte[] { 0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'M', '4', 'A', ' ' };

        Files.write(validated.resolve("pic.png"), png);
        Files.write(validated.resolve("pic.webp"), webp);
        Files.write(validated.resolve("clip.wav"), wav);
        Files.write(validated.resolve("clip.mp3"), mp3Sync);
        Files.write(validated.resolve("clip.m4a"), m4a);
        Files.write(validated.resolve("bad.gif"), new byte[] { 1, 2, 3 });
        Files.write(validated.resolve("bad.ogg"), new byte[] { 1, 2, 3 });
        Files.write(validated.resolve("mismatch.png"), wav);

        assertThat(service.resolveReference(validated, "pic.png", "IMAGE").kind()).isEqualTo("IMAGE");
        assertThat(service.resolveReference(validated, "pic.webp", "IMAGE").kind()).isEqualTo("IMAGE");
        assertThat(service.resolveReference(validated, "clip.wav", "AUDIO").kind()).isEqualTo("AUDIO");
        assertThat(service.resolveReference(validated, "clip.mp3", "AUDIO").kind()).isEqualTo("AUDIO");
        assertThat(service.resolveReference(validated, "clip.m4a", "AUDIO").kind()).isEqualTo("AUDIO");

        assertThatThrownBy(() -> service.resolveReference(validated, "bad.gif", "IMAGE"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.resolveReference(validated, "bad.ogg", "AUDIO"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.resolveReference(validated, "mismatch.png", "IMAGE"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void registersMediaReusesLegacyAssetsAndRejectsInvalidStates() throws Exception {
        Path root = tempDir.toRealPath();
        byte[] jpg = new byte[] { (byte) 0xff, (byte) 0xd8, (byte) 0xff, 0x00 };
        Path jpgFile = root.resolve("photo.jpg");
        Files.write(jpgFile, jpg);

        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        QuestionBankService qbService = mock(QuestionBankService.class);
        QuestionBankImportMediaService service = new QuestionBankImportMediaService(jdbc, qbService, root.toString());

        assertThatThrownBy(() -> service.register(null))
                .isInstanceOf(IllegalArgumentException.class);

        var ref = service.resolveReference(root, "photo.jpg", "IMAGE");
        UUID legacyId = UUID.randomUUID();
        when(jdbc.query(contains("WHERE content_sha256 = ?"), org.mockito.ArgumentMatchers.<ResultSetExtractor<String>>any(), eq(ref.sha256())))
                .thenReturn(null);
        when(jdbc.query(contains("WHERE content_sha256 IS NULL"), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(), eq("image/jpeg"), eq(jpg.length)))
                .thenReturn(List.of(legacyId));
        when(jdbc.queryForObject(contains("SELECT content FROM media_assets"), eq(byte[].class), eq(legacyId)))
                .thenReturn(jpg);

        var reused = service.register(ref);
        assertThat(reused.created()).isFalse();
        assertThat(reused.url()).isEqualTo("/api/media-assets/" + legacyId);

        // Fresh upload path when no legacy match exists, plus unexpected URL error
        when(jdbc.query(contains("WHERE content_sha256 IS NULL"), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(), eq("image/jpeg"), eq(jpg.length)))
                .thenReturn(List.of());
        UUID newAssetId = UUID.randomUUID();
        when(qbService.uploadMedia(eq("photo.jpg"), any())).thenReturn(
                new QuestionBankService.UploadedMedia("/api/media-assets/" + newAssetId, "image/jpeg", jpg.length, "photo.jpg"));

        var created = service.register(ref);
        assertThat(created.created()).isTrue();
        assertThat(created.url()).isEqualTo("/api/media-assets/" + newAssetId);
        verify(jdbc).update(contains("UPDATE media_assets SET content_sha256 = ?"), eq(ref.sha256()), eq(newAssetId));

        when(qbService.uploadMedia(eq("photo.jpg"), any())).thenReturn(
                new QuestionBankService.UploadedMedia("/bad/url", "image/jpeg", jpg.length, "photo.jpg"));
        assertThatThrownBy(() -> service.register(ref))
                .isInstanceOf(IllegalStateException.class);
    }
}
