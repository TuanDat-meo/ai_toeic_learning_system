package com.toeic.ai.toeic_api.questionbank;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Central canonical normalizer and Part-based validator shared across Question Bank CRUD,
 * batch import, and module aggregation/sync.
 */
@Component
public class QuestionBankCanonicalValidator {

    public static final Set<String> VALID_PARTS = Set.of(
            "PART_1", "PART_2", "PART_3", "PART_4", "PART_5", "PART_6", "PART_7",
            "GRAMMAR", "VOCABULARY"
    );

    public static final Set<String> VALID_DIFFICULTIES = Set.of(
            "450-550", "550-650", "650-750", "750-850", "850-900+"
    );

    public static final Set<String> VALID_ANSWERS = Set.of("A", "B", "C", "D");

    private static final Pattern PART_NUMBER_PATTERN = Pattern.compile("^(?:PART[\\s_-]*)?([1-7])$");

    public static String normalizePart(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String upper = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        Matcher matcher = PART_NUMBER_PATTERN.matcher(upper);
        if (matcher.matches()) {
            return "PART_" + matcher.group(1);
        }
        if ("GRAMMAR".equals(upper) || "NGỮ_PHÁP".equals(upper)) return "GRAMMAR";
        if ("VOCABULARY".equals(upper) || "VOCAB".equals(upper) || "TỪ_VỰNG".equals(upper)) return "VOCABULARY";
        return upper;
    }

    public static String normalizeDifficulty(String raw) {
        if (raw == null || raw.isBlank()) return "650-750";
        String trimmed = raw.trim();
        if (VALID_DIFFICULTIES.contains(trimmed)) return trimmed;
        return switch (trimmed.toUpperCase(Locale.ROOT)) {
            case "EASY", "A1", "BEGINNER" -> "450-550";
            case "A2", "ELEMENTARY" -> "550-650";
            case "MEDIUM", "B1", "B2", "INTERMEDIATE" -> "650-750";
            case "C1", "UPPER_INTERMEDIATE" -> "750-850";
            case "HARD", "C2", "ADVANCED" -> "850-900+";
            default -> "650-750";
        };
    }

    public static String defaultSkillForPart(String dbPart) {
        if (dbPart == null) return "Reading (Đọc hiểu)";
        return switch (dbPart) {
            case "PART_1", "PART_2", "PART_3", "PART_4" -> "Listening (Nghe hiểu)";
            case "GRAMMAR" -> "Grammar (Ngữ pháp)";
            case "VOCABULARY" -> "Vocabulary (Từ vựng)";
            default -> "Reading (Đọc hiểu)";
        };
    }

    public static Map<String, String> normalizeOptions(String dbPart, Map<String, String> raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        List<String> keys = "PART_2".equals(dbPart) && raw.size() == 3
                ? List.of("A", "B", "C")
                : List.of("A", "B", "C", "D");
        for (String key : keys) {
            String value = raw.get(key);
            if (value == null) value = raw.get(key.toLowerCase(Locale.ROOT));
            if (value != null && !value.isBlank()) {
                out.put(key, value.trim());
            }
        }
        return out;
    }

    public static List<String> validateForCrud(
            String rawPart,
            String questionText,
            String passage,
            String audioUrl,
            String imageUrl,
            List<QuestionBankOption> options,
            String correctAnswer,
            String skill,
            String difficulty,
            String status,
            boolean hasStimulusWithPassage) {
        List<String> errors = new ArrayList<>();
        String dbPart = normalizePart(rawPart);
        if (!VALID_PARTS.contains(dbPart)) {
            errors.add("Phần thi (part) không hợp lệ.");
            return errors;
        }
        String trimmedDiff = difficulty == null ? "" : difficulty.trim();
        if (trimmedDiff.isBlank() || !VALID_DIFFICULTIES.contains(trimmedDiff)) {
            errors.add("Độ khó không hợp lệ.");
        }
        String normStatus = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("DRAFT", "PUBLISHED").contains(normStatus)) {
            errors.add("Trạng thái xuất bản không hợp lệ (chỉ hỗ trợ DRAFT hoặc PUBLISHED).");
        }
        if (skill == null || skill.isBlank() || skill.trim().length() > 128) {
            errors.add("Kỹ năng không được để trống và tối đa 128 ký tự.");
        }
        if (questionText == null || questionText.isBlank()) {
            errors.add("Nội dung câu hỏi không được để trống.");
        }
        if (options == null || options.stream().anyMatch(o -> o == null || o.id() == null || o.id().isBlank() || o.text() == null || o.text().isBlank())) {
            errors.add("Mã và nội dung các phương án không được để trống.");
            return errors;
        }
        Map<String, String> optMap = new LinkedHashMap<>();
        for (QuestionBankOption opt : options) {
            String id = opt.id().trim().toUpperCase(Locale.ROOT);
            if (!VALID_ANSWERS.contains(id)) {
                errors.add("Mã phương án chỉ hỗ trợ A, B, C, D.");
                return errors;
            }
            if (optMap.containsKey(id)) {
                errors.add("Mã phương án bị trùng: " + id + ".");
                return errors;
            }
            optMap.put(id, opt.text().trim());
        }

        validatePartMediaAndStructure(dbPart, passage, audioUrl, imageUrl, optMap, correctAnswer, hasStimulusWithPassage, errors);
        return errors;
    }

    public static void validatePartMediaAndStructure(
            String dbPart,
            String passage,
            String audioUrl,
            String imageUrl,
            Map<String, String> options,
            String correctAnswer,
            boolean hasStimulusWithPassage,
            List<String> errors) {
        if (options == null || options.size() < 2) {
            errors.add("Cần ít nhất hai phương án trả lời.");
        } else if ("PART_2".equals(dbPart) && options.size() > 4) {
            errors.add("Part 2 tối đa 4 phương án (A-D).");
        } else if (!"PART_2".equals(dbPart) && options.size() > 4) {
            errors.add(dbPart.replace("_", " ") + " tối đa 4 phương án A, B, C, D.");
        }

        String ans = correctAnswer == null ? "" : correctAnswer.trim().toUpperCase(Locale.ROOT);
        if (ans.isBlank() || !VALID_ANSWERS.contains(ans) || (options != null && !options.containsKey(ans))) {
            errors.add("Đáp án đúng phải là một trong các mã phương án hiện có.");
        }

        if ("PART_1".equals(dbPart)) {
            if (imageUrl == null || imageUrl.isBlank()) {
                errors.add("Part 1 bắt buộc phải có hình ảnh (imageUrl).");
            }
            if (audioUrl == null || audioUrl.isBlank()) {
                errors.add("Part 1 bắt buộc phải có âm thanh (audioUrl).");
            }
        } else if ("PART_2".equals(dbPart) || "PART_3".equals(dbPart) || "PART_4".equals(dbPart)) {
            if (audioUrl == null || audioUrl.isBlank()) {
                errors.add(dbPart.replace("_", " ") + " bắt buộc phải có âm thanh (audioUrl).");
            }
        } else if ("PART_6".equals(dbPart) || "PART_7".equals(dbPart)) {
            if ((passage == null || passage.isBlank()) && !hasStimulusWithPassage) {
                errors.add(dbPart.replace("_", " ") + " bắt buộc phải có đoạn văn (passage) hoặc stimulus dùng chung.");
            }
        }
    }

    public static String validateForAggregation(QuestionBankAggregationService.SourceQuestion sq) {
        if (sq == null) return "NULL_QUESTION";
        if (sq.sourceItemKey() == null || sq.sourceItemKey().isBlank()) return "MISSING_SOURCE_ITEM_KEY";
        String dbPart = normalizePart(sq.part());
        if (!VALID_PARTS.contains(dbPart)) return "INVALID_PART";
        if (sq.questionText() == null || sq.questionText().isBlank()) return "MISSING_QUESTION_TEXT";
        if (sq.options() == null || sq.options().size() < 2) return "INVALID_OPTIONS";
        if ("PART_5".equals(dbPart) || "PART_6".equals(dbPart) || "PART_7".equals(dbPart)
                || "GRAMMAR".equals(dbPart) || "VOCABULARY".equals(dbPart)) {
            if (sq.options().size() != 4) return "READING_REQUIRES_4_OPTIONS";
        }
        if (sq.options().values().stream().anyMatch(v -> v == null || v.isBlank())) return "BLANK_OPTION_TEXT";
        if (sq.correctAnswer() == null || !VALID_ANSWERS.contains(sq.correctAnswer().trim().toUpperCase(Locale.ROOT))) {
            return "INVALID_CORRECT_ANSWER";
        }
        return null;
    }
}
