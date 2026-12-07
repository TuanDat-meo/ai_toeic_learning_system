package com.toeic.ai.toeic_api.questionbank;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuestionBankImportMediaService {
    private static final Pattern MEDIA_ASSET_URL = Pattern.compile("^/api/media-assets/([0-9a-fA-F-]{36})$");
    private static final long IMAGE_MAX_BYTES = 10L * 1024 * 1024;
    private static final long AUDIO_MAX_BYTES = 25L * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final QuestionBankService questionBankService;
    private final List<Path> allowedRoots;

    public QuestionBankImportMediaService(
            JdbcTemplate jdbc,
            QuestionBankService questionBankService,
            @Value("${app.question-bank.import.media-roots:}") String configuredRoots) {
        this.jdbc = jdbc;
        this.questionBankService = questionBankService;
        this.allowedRoots = parseAllowedRoots(configuredRoots);
    }

    public record MediaReference(String fileName, String sha256, String reusableUrl, Path path, String kind) {
        public boolean isExternalUrl() {
            return path == null && reusableUrl != null;
        }
    }

    public record RegisteredMedia(String url, boolean created) {}

    public Path validateMediaRoot(String requestedRoot) {
        if (requestedRoot == null || requestedRoot.isBlank()) return null;
        final Path requestedPath;
        try {
            requestedPath = Path.of(requestedRoot.trim());
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thư mục media được yêu cầu không hợp lệ.");
        }
        if (!requestedPath.isAbsolute()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thư mục media phải là đường dẫn tuyệt đối.");
        }
        final Path requested;
        try {
            requested = toRealDirectory(requestedPath);
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thư mục media không tồn tại hoặc không hợp lệ.");
        }
        boolean allowed = allowedRoots.stream().anyMatch(requested::startsWith);
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thư mục media không thuộc danh sách đường dẫn được cấu hình.");
        }
        return requested;
    }

    public MediaReference resolveReference(Path mediaRoot, String rawReference, String kind) {
        String reference = rawReference == null ? "" : rawReference.trim();
        if (reference.isBlank()) return null;
        if (reference.matches("(?i)^https?://.+")) {
            return new MediaReference(reference, null, reference, null, kind);
        }
        if (mediaRoot == null) {
            throw new IllegalArgumentException("Thiếu mediaRoot cho tệp media " + safeFileName(reference) + ".");
        }
        final Path relative;
        try {
            String portableReference = reference.replace('\\', '/');
            if (portableReference.startsWith("/")
                    || portableReference.matches("(?i)^[a-z]:.*")
                    || portableReference.contains(":")
                    || portableReference.indexOf('\0') >= 0) {
                throw new IllegalArgumentException();
            }
            for (String segment : portableReference.split("/", -1)) {
                if (segment.isBlank() || segment.equals(".") || segment.equals("..")
                        || segment.endsWith(".") || segment.endsWith(" ")
                        || segment.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?$")
                        || segment.matches(".*[<>\"|?*].*")) {
                    throw new IllegalArgumentException();
                }
            }
            relative = Path.of(portableReference);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Tên tệp media không hợp lệ: " + safeFileName(reference) + ".");
        }
        if (relative.isAbsolute()) {
            throw new IllegalArgumentException("Đường dẫn media phải tương đối: " + safeFileName(reference) + ".");
        }
        Path candidate = mediaRoot.resolve(relative).normalize();
        if (!candidate.startsWith(mediaRoot)) {
            throw new IllegalArgumentException("Đường dẫn media vượt khỏi thư mục cho phép: "
                    + safeFileName(reference) + ".");
        }
        final Path realFile;
        try {
            realFile = candidate.toRealPath();
        } catch (IOException exception) {
            throw new IllegalArgumentException("Không tìm thấy tệp media " + safeFileName(reference) + ".");
        }
        if (!realFile.startsWith(mediaRoot) || !Files.isRegularFile(realFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Tệp media không hợp lệ hoặc nằm ngoài thư mục cho phép: "
                    + safeFileName(reference) + ".");
        }

        String extension = extension(realFile);
        boolean image = "IMAGE".equals(kind);
        if (image && !List.of("jpg", "jpeg", "png", "webp").contains(extension)) {
            throw new IllegalArgumentException("Kiểu tệp ảnh không được hỗ trợ: " + safeFileName(reference) + ".");
        }
        if (!image && !List.of("mp3", "wav", "m4a").contains(extension)) {
            throw new IllegalArgumentException("Kiểu tệp audio không được hỗ trợ: " + safeFileName(reference) + ".");
        }
        try {
            long size = Files.size(realFile);
            long maximum = image ? IMAGE_MAX_BYTES : AUDIO_MAX_BYTES;
            if (size <= 0 || size > maximum) {
                throw new IllegalArgumentException("Kích thước media không hợp lệ: " + safeFileName(reference) + ".");
            }
            byte[] content = readBounded(realFile, maximum);
            if (content.length == 0 || content.length > maximum
                    || !contentType(realFile, content).equals(expectedContentType(image, extension))) {
                throw new IllegalArgumentException("Nội dung media không khớp kiểu tệp: " + safeFileName(reference) + ".");
            }
            String hash = sha256(content);
            String existingUrl = findUrlByHash(hash);
            return new MediaReference(safeFileName(reference), hash, existingUrl, realFile, kind);
        } catch (IOException exception) {
            throw new IllegalArgumentException("Không đọc được tệp media " + safeFileName(reference) + ".");
        }
    }

    @Transactional
    public RegisteredMedia register(MediaReference reference) {
        if (reference == null || reference.path() == null) {
            throw new IllegalArgumentException("Tham chiếu media cục bộ không hợp lệ.");
        }
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement(
                    "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                statement.setString(1, "question-bank-media:" + reference.sha256());
                statement.execute();
            }
            return null;
        });
        String existingUrl = findUrlByHash(reference.sha256());
        if (existingUrl != null) return new RegisteredMedia(existingUrl, false);

        try {
            if (!Files.isRegularFile(reference.path(), LinkOption.NOFOLLOW_LINKS)
                    || !reference.path().toRealPath().equals(reference.path())) {
                throw new IllegalArgumentException("Validated media file changed before import.");
            }
            byte[] content;
            long maximum = "IMAGE".equals(reference.kind()) ? IMAGE_MAX_BYTES : AUDIO_MAX_BYTES;
            content = readBounded(reference.path(), maximum);
            if (content.length == 0 || content.length > maximum
                    || !sha256(content).equals(reference.sha256())
                    || !contentType(reference.path(), content).equals(contentType(reference))) {
                throw new IllegalArgumentException("Validated media file changed before import.");
            }
            String legacyUrl = backfillMatchingLegacyAsset(reference, content);
            if (legacyUrl != null) return new RegisteredMedia(legacyUrl, false);
            QuestionBankService.UploadedMedia uploaded = questionBankService.uploadMedia(
                    reference.fileName(), content);
            Matcher matcher = MEDIA_ASSET_URL.matcher(uploaded.url());
            if (!matcher.matches()) {
                throw new IllegalStateException("Media service returned an unexpected asset URL.");
            }
            UUID assetId = UUID.fromString(matcher.group(1));
            jdbc.update("UPDATE media_assets SET content_sha256 = ? WHERE id = ?",
                    reference.sha256(), assetId);
            return new RegisteredMedia(uploaded.url(), true);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read the validated media file.", exception);
        }
    }

    private String backfillMatchingLegacyAsset(MediaReference reference, byte[] content) {
        String contentType = contentType(reference);
        List<UUID> candidates = jdbc.query("""
                SELECT id FROM media_assets
                WHERE content_sha256 IS NULL AND content IS NOT NULL
                  AND content_type = ? AND size_bytes = ?
                ORDER BY created_at, id
                """, (rs, rowNum) -> rs.getObject(1, UUID.class), contentType, content.length);
        for (UUID candidate : candidates) {
            byte[] existingContent = jdbc.queryForObject(
                    "SELECT content FROM media_assets WHERE id = ?", byte[].class, candidate);
            if (existingContent != null && reference.sha256().equals(sha256(existingContent))) {
                jdbc.update("UPDATE media_assets SET content_sha256 = ? WHERE id = ?",
                        reference.sha256(), candidate);
                return "/api/media-assets/" + candidate;
            }
        }
        return null;
    }

    private String findUrlByHash(String hash) {
        return jdbc.query("""
                SELECT id::text FROM media_assets WHERE content_sha256 = ?
                """, resultSet -> resultSet.next()
                ? "/api/media-assets/" + resultSet.getString(1)
                : null, hash);
    }

    private List<Path> parseAllowedRoots(String configuredRoots) {
        if (configuredRoots == null || configuredRoots.isBlank()) return List.of();
        return java.util.Arrays.stream(configuredRoots.split(";"))
                .map(String::trim)
                .filter(root -> !root.isBlank())
                .map(root -> {
                    try {
                    Path configuredRoot = Path.of(root);
                    if (!configuredRoot.isAbsolute()) {
                        throw new IllegalArgumentException("Configured root is not absolute.");
                    }
                    return toRealDirectory(configuredRoot);
                } catch (RuntimeException exception) {
                    throw new IllegalStateException("Configured question-bank media root is invalid.", exception);
                }
                })
                .toList();
    }

    private Path toRealDirectory(Path path) {
        try {
            Path realPath = path.toRealPath();
            if (!Files.isDirectory(realPath, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("Media root must be a directory.");
            }
            return realPath;
        } catch (IOException exception) {
            throw new IllegalArgumentException("Media root does not exist or cannot be accessed.");
        }
    }

    private String safeFileName(String value) {
        try {
            Path path = Path.of(value.replace('\\', '/'));
            Path name = path.getFileName();
            return name == null ? "unknown" : name.toString();
        } catch (RuntimeException exception) {
            return "unknown";
        }
    }

    private String extension(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String contentType(MediaReference reference) {
        String extension = extension(reference.path());
        return switch (extension) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "webp" -> "image/webp";
            case "mp3" -> "audio/mpeg";
            case "wav" -> "audio/wav";
            case "m4a" -> "audio/mp4";
            default -> throw new IllegalArgumentException("Unsupported media extension.");
        };
    }

    private String expectedContentType(boolean image, String extension) {
        return switch (extension) {
            case "jpg", "jpeg" -> image ? "image/jpeg" : "";
            case "png" -> image ? "image/png" : "";
            case "webp" -> image ? "image/webp" : "";
            case "mp3" -> image ? "" : "audio/mpeg";
            case "wav" -> image ? "" : "audio/wav";
            case "m4a" -> image ? "" : "audio/mp4";
            default -> "";
        };
    }

    private String contentType(Path path, byte[] content) {
        String extension = extension(path);
        if (content.length >= 3
                && (content[0] & 0xff) == 0xff
                && (content[1] & 0xff) == 0xd8
                && (content[2] & 0xff) == 0xff) return "image/jpeg";
        if (content.length >= 8
                && (content[0] & 0xff) == 0x89
                && content[1] == 'P' && content[2] == 'N' && content[3] == 'G'
                && content[4] == 0x0d && content[5] == 0x0a
                && content[6] == 0x1a && content[7] == 0x0a) return "image/png";
        if (content.length >= 12
                && ascii(content, 0, "RIFF") && ascii(content, 8, "WEBP")) return "image/webp";
        if (content.length >= 12 && ascii(content, 0, "RIFF") && ascii(content, 8, "WAVE")) {
            return "audio/wav";
        }
        if (content.length >= 3 && ascii(content, 0, "ID3")) return "audio/mpeg";
        if (content.length >= 2 && (content[0] & 0xff) == 0xff && (content[1] & 0xe0) == 0xe0) {
            return "audio/mpeg";
        }
        if (content.length >= 8 && ascii(content, 4, "ftyp")) return "audio/mp4";
        return "application/octet-stream";
    }

    private boolean ascii(byte[] bytes, int offset, String expected) {
        if (offset + expected.length() > bytes.length) return false;
        for (int i = 0; i < expected.length(); i++) {
            if (bytes[offset + i] != (byte) expected.charAt(i)) return false;
        }
        return true;
    }

    private byte[] readBounded(Path path, long maximum) throws IOException {
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            return input.readNBytes(Math.toIntExact(maximum + 1));
        }
    }

    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }
}
