package com.toeic.ai.toeic_api.questionbank;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Single normalization and SHA-256 hashing utility for question bank deduplication and stimulus grouping.
 */
public final class QuestionBankHashUtil {

    private QuestionBankHashUtil() {
    }

    public static String computeContentHash(
            String part,
            String passage,
            String transcript,
            String questionText,
            Map<String, String> options,
            String correctAnswer,
            String audioUrl,
            String imageUrl) {
        String normPart = normalizeText(part).toUpperCase(Locale.ROOT).replace(" ", "_");
        StringBuilder sb = new StringBuilder();
        sb.append("part=").append(normPart).append('|');
        sb.append("passage=").append(normalizeText(passage)).append('|');
        sb.append("transcript=").append(normalizeText(transcript)).append('|');
        sb.append("q=").append(normalizeText(questionText)).append('|');
        for (String key : List.of("A", "B", "C", "D")) {
            String optVal = options == null ? "" : options.getOrDefault(key, options.getOrDefault(key.toLowerCase(Locale.ROOT), ""));
            sb.append(key).append('=').append(normalizeText(optVal)).append('|');
        }
        sb.append("ans=").append(normalizeText(correctAnswer).toUpperCase(Locale.ROOT)).append('|');
        if (isListeningPart(normPart)) {
            sb.append("audio=").append(extractMediaIdentity(audioUrl)).append('|');
            sb.append("image=").append(extractMediaIdentity(imageUrl));
        }
        return sha256Hex(sb.toString());
    }

    public static String computeStimulusHash(
            String part,
            String passage,
            String passagesJson,
            String audioUrl,
            String imageUrl,
            String transcript) {
        String normPart = normalizeText(part).toUpperCase(Locale.ROOT).replace(" ", "_");
        StringBuilder sb = new StringBuilder();
        sb.append("part=").append(normPart).append('|');
        sb.append("passage=").append(normalizeText(passage)).append('|');
        sb.append("passages=").append(normalizeText(passagesJson)).append('|');
        sb.append("transcript=").append(normalizeText(transcript)).append('|');
        sb.append("audio=").append(extractMediaIdentity(audioUrl)).append('|');
        sb.append("image=").append(extractMediaIdentity(imageUrl));
        return sha256Hex(sb.toString());
    }

    public static String normalizeText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public static String extractMediaIdentity(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String cleaned = url.trim();
        int queryIdx = cleaned.indexOf('?');
        if (queryIdx >= 0) {
            cleaned = cleaned.substring(0, queryIdx);
        }
        int hashIdx = cleaned.indexOf('#');
        if (hashIdx >= 0) {
            cleaned = cleaned.substring(0, hashIdx);
        }
        int slashIdx = Math.max(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'));
        String tail = slashIdx >= 0 ? cleaned.substring(slashIdx + 1) : cleaned;
        return tail.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isListeningPart(String normPart) {
        return "PART_1".equals(normPart) || "PART_2".equals(normPart)
                || "PART_3".equals(normPart) || "PART_4".equals(normPart);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
