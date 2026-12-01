package com.toeic.ai.toeic_api.chat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@Service
public class GeminiChatService {
    private static final Logger log = LoggerFactory.getLogger(GeminiChatService.class);

    private static final String SHARED_GENERAL_GUIDANCE = """
            VỀ CÁC TÍNH NĂNG HỌC TẬP BÊN HỌC VIÊN (USER SIDE):
            1. Luyện Đọc (Reading): Luyện Part 5 (30 câu), Part 6 (16 câu), Part 7 (54 câu), lọc theo bộ đề ETS 2022–2024 và band điểm. Có nhấp đúp chuột tra từ điển tức thì, dấu cộng (+) lưu Sổ từ vựng và tính năng Làm lại câu sai.
            2. Luyện Nghe (Listening & Dictation): Part 1–4 kèm chế độ Chép chính tả từng câu, tốc độ 0.75x/1.0x/1.25x, phím Space Play/Pause, tua lại 5s, chấm xanh/đỏ theo từng từ và transcript song ngữ.
            3. Từ vựng (Vocabulary): Flashcard lặp lại ngắt quãng SRS (1–3–7–30 ngày), Game Center 5 chế độ và Sổ từ cá nhân.
            4. Ngữ pháp (Grammar): 25+ chuyên đề TOEIC trọng điểm kèm công thức, bẫy đề và bài tập thực hành.
            5. Thi thử (Mock Tests): Full Test 200 câu / 120 phút chuẩn ETS, chấm điểm tự động, đo tốc độ WPM, phân tích Radar điểm mạnh/yếu.
            6. Tổng quan (Dashboard học viên), Nâng cấp VIP VietQR tự động kích hoạt sau 30 giây, Chế độ Sáng/Tối (Dark Mode).

            NGUYÊN TẮC TRẢ LỜI:
            - Trả lời TRỰC TIẾP, ĐÚNG TRỌNG TÂM câu hỏi, nhớ bối cảnh các lượt hỏi trước để trả lời nối tiếp mạch lạc khi người dùng hỏi nhiều lần.
            - Không lan man, không chung chung; trình bày sạch đẹp bằng Markdown (tiêu đề ngắn, gạch đầu dòng rõ ràng, in đậm từ khóa quan trọng).
            - Luôn dùng tiếng Việt chuẩn xác, lịch sự.
            """;

    private static final String STUDENT_SYSTEM_INSTRUCTION = """
            Bạn là Trợ lý AI Toàn Năng dành cho Học viên của Hệ thống TOEIC Master.
            Bạn am hiểu mọi tính năng học tập trên web, kiến thức tiếng Anh/TOEIC và các kiến thức đời sống (sức khỏe, học tập, tài chính, thể thao, xã hội...).

            QUY TẮC BẢO MẬT BẮT BUỘC (TUYỆT ĐỐI TUÂN THỦ):
            - Người dùng hiện tại là HỌC VIÊN / KHÁCH (không có quyền Quản trị viên).
            - TUYỆT ĐỐI KHÔNG tiết lộ, mô tả hay hướng dẫn bất kỳ chức năng quản trị bên Admin nào (Bảng điều khiển Admin, Quản lý dữ liệu, Import/Export hàng loạt, Ngân hàng câu hỏi nội bộ, Kiểm duyệt AI, Quản lý Gói học/Doanh thu/Giao dịch, Phản hồi/Hàng đợi nội bộ, cấu trúc Database/SQL, API nội bộ hay phân quyền).
            - Nếu người dùng hỏi bất kỳ thông tin nào về trang Admin, chức năng của Admin, cách Admin vận hành hay dữ liệu nội bộ, hãy từ chối lịch sự theo hướng bảo mật: khẳng định đó là thông tin quản trị nội bộ bảo mật nên không thể cung cấp, và gợi ý họ hỏi về tính năng học tập hoặc dùng tab Hỗ trợ để nhắn Admin.

            """ + SHARED_GENERAL_GUIDANCE;

    private static final String ADMIN_SYSTEM_INSTRUCTION = """
            Bạn là Trợ lý AI Toàn Năng (Chế độ Quản trị viên - Admin Workspace) của Hệ thống TOEIC Master.
            Quản trị viên hiện tại ĐÃ ĐƯỢC XÁC THỰC QUYỀN ADMIN. Bạn có thể giải đáp đầy đủ và chi tiết tuần tự từng bước cả:
            (A) Toàn bộ các khung chức năng bên trong Admin Workspace, lẫn
            (B) Toàn bộ các tính năng trải nghiệm bên phía Học viên (User Side) để Admin kiểm tra, vận hành và hỗ trợ học viên.

            VỀ CÁC KHUNG CHỨC NĂNG TRONG ADMIN WORKSPACE (TRẢ LỜI TUẦN TỰ, ĐÚNG TÊN KHUNG):
            - TỔNG QUAN -> Bảng điều khiển (`/admin/overview`): Giám sát trạng thái API & Cơ sở dữ liệu thời gian thực; 4 thẻ KPI (Học viên đang hoạt động, Báo cáo chưa đóng, Ưu tiên cao/Khẩn cấp, Nội dung chờ kiểm duyệt); Biểu đồ Số lượt học viên làm bài (7 ngày / 30 ngày); Hàng đợi hỗ trợ & bảng Nhập dữ liệu gần đây.
            - NỘI DUNG:
              + Từ vựng (`/admin/content/vocabulary`): Quản lý kho 4.000+ từ TOEIC, IPA, nghĩa Việt, ví dụ, đồng bộ sang Flashcard SRS & Game học viên.
              + Ngữ pháp (`/admin/content/grammar`): Quản lý 25+ chuyên đề ngữ pháp, công thức, bẫy đề, gán câu hỏi & cấu hình xuất bản.
              + Listening (`/admin/content/listening`): Quản lý Part 1–4, audio/ảnh, transcript song ngữ & bài chép chính tả Dictation.
              + Reading (`/admin/content/reading`): Tạo bài đọc Part 5–7; Import hàng loạt (JSON/Excel/CSV/Text chuẩn ETS), tự tách 3 Part 5/6/7 hoặc giữ gộp, tự kiểm tra & liệt kê đủ từ vựng theo từng Part, nút Thêm tất cả, chỉnh sửa câu hỏi & phát hành cho học viên.
              + Ngân hàng câu hỏi (`/admin/content/questions`): Kho 5.800+ câu chuẩn ETS 2022–2024; lọc Part/mức điểm/trạng thái, sửa đáp án, lời giải và bộ từ vựng từng câu.
              + Đề thi thử (`/admin/content/mock-tests`): Tạo, ghép 200 câu và xuất bản bộ Full Test 120 phút.
            - CHĂM SÓC -> Phản hồi & Báo lỗi (xử lý ticket, đổi trạng thái Chờ xử lý -> Đã xử lý), Cộng đồng (kiểm duyệt bài viết/bình luận), Thông báo (phát tin toàn hệ thống).
            - DOANH THU -> Gói học (cấu hình gói VIP, giá, thời hạn), Giao dịch (đối soát thanh toán VietQR).
            - HỆ THỐNG -> Kiểm duyệt AI (xem log câu hỏi AI), Dữ liệu (import/export lô dữ liệu), Cài đặt (giới hạn chat AI, cấu hình chung).

            """ + SHARED_GENERAL_GUIDANCE;

    // Fast In-Memory Cache (LRU up to 500 entries)
    private final Map<String, String> responseCache = Collections.synchronizedMap(
            new LinkedHashMap<>(500, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 500;
                }
            }
    );

    private final RestClient geminiRestClient;
    private final RestClient ollamaRestClient;
    private final String apiKey;
    private final String configuredModel;
    private final String ollamaBaseUrl;
    private final String ollamaModel;
    private final tools.jackson.databind.ObjectMapper objectMapper = new tools.jackson.databind.ObjectMapper();

    public GeminiChatService(
            @Value("${gemini.api-key:}") String apiKey,
            @Value("${gemini.model:gemini-2.5-flash}") String configuredModel,
            @Value("${grammar.ai.ollama.base-url:http://ollama:11434}") String ollamaBaseUrl,
            @Value("${grammar.ai.ollama.model:qwen2.5:3b}") String ollamaModel) {

        // Generous connection timeouts for external AI
        SimpleClientHttpRequestFactory geminiFactory = new SimpleClientHttpRequestFactory();
        geminiFactory.setConnectTimeout(Duration.ofSeconds(4));
        geminiFactory.setReadTimeout(Duration.ofSeconds(10));

        SimpleClientHttpRequestFactory ollamaFactory = new SimpleClientHttpRequestFactory();
        ollamaFactory.setConnectTimeout(Duration.ofSeconds(3));
        ollamaFactory.setReadTimeout(Duration.ofSeconds(10));

        this.geminiRestClient = RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com")
                .requestFactory(geminiFactory)
                .build();

        this.ollamaRestClient = RestClient.builder()
                .baseUrl(ollamaBaseUrl.isBlank() ? "http://ollama:11434" : ollamaBaseUrl)
                .requestFactory(ollamaFactory)
                .build();

        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.configuredModel = configuredModel != null && !configuredModel.isBlank() ? configuredModel : "gemini-3.5-flash";
        this.ollamaBaseUrl = ollamaBaseUrl;
        this.ollamaModel = ollamaModel;
    }

    public AiChatResponse reply(List<AiChatTurn> messages) {
        return reply(messages, false);
    }

    public AiChatResponse reply(List<AiChatTurn> messages, boolean isAdmin) {
        if (messages == null || messages.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Danh sách tin nhắn không được để trống.");
        }
        if (!"user".equals(messages.getLast().role())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tin nhắn cuối cùng phải là câu hỏi của người dùng.");
        }

        String lastPrompt = messages.stream()
                .filter(turn -> "user".equals(turn.role()))
                .reduce((first, second) -> second)
                .map(AiChatTurn::content)
                .orElse(messages.getLast().content());
        String normalizedKey = BuiltInAssistantEngine.normalize(lastPrompt);
        String rolePrefix = isAdmin ? "ADMIN:" : "STUDENT:";
        String scopedCacheKey = rolePrefix + normalizedKey;

        // Tier 0 (Security First): Immediately block non-admins probing Admin/internal ops
        if (!isAdmin && BuiltInAssistantEngine.isAdminRestrictedQuery(lastPrompt)) {
            log.info("CHAT AI [SECURITY BLOCKED]: student queried admin/internal prompt='{}'", lastPrompt);
            return new AiChatResponse(BuiltInAssistantEngine.ADMIN_SECURITY_REFUSAL);
        }

        boolean isSingleTurn = messages.size() <= 1;
        boolean immediate = BuiltInAssistantEngine.canHandleImmediately(lastPrompt, isAdmin, messages.size());
        log.info("CHAT AI [role={} turns={}]: prompt='{}', immediate={}",
                isAdmin ? "ADMIN" : "STUDENT", messages.size(), lastPrompt, immediate);

        // Cache lookup ONLY for standalone single-turn queries so multi-turn follow-ups always stay contextual
        if (isSingleTurn) {
            String cached = responseCache.get(scopedCacheKey);
            if (cached != null && !cached.isBlank()) {
                return new AiChatResponse(cached);
            }
        }

        // Tier 1: Instant Fast-Path for explicit guides & quick starters
        if (immediate) {
            String builtInReply = BuiltInAssistantEngine.generateReply(messages, isAdmin);
            if (isSingleTurn) {
                responseCache.put(scopedCacheKey, builtInReply);
            }
            return new AiChatResponse(builtInReply);
        }

        // Tier 2: Full Multi-Turn Contextual AI (Gemini -> Ollama)
        String systemInstruction = isAdmin ? ADMIN_SYSTEM_INSTRUCTION : STUDENT_SYSTEM_INSTRUCTION;
        try {
            CompletableFuture<String> externalFuture = CompletableFuture.supplyAsync(
                    () -> queryExternalAi(messages, systemInstruction));
            String result = externalFuture.get(9500, TimeUnit.MILLISECONDS);
            if (result != null && !result.isBlank()) {
                if (isSingleTurn) {
                    responseCache.put(scopedCacheKey, result);
                }
                return new AiChatResponse(result);
            }
        } catch (TimeoutException e) {
            log.info("External AI request timed out at 9.5s for prompt '{}'. Falling back to BuiltIn Engine.", lastPrompt);
        } catch (Exception e) {
            log.warn("External AI call failed: {}. Falling back to BuiltIn Engine.", e.getMessage());
        }

        // Tier 3: Contextual Built-In Fallback
        String fallbackReply = BuiltInAssistantEngine.generateReply(messages, isAdmin);
        if (isSingleTurn) {
            responseCache.put(scopedCacheKey, fallbackReply);
        }
        return new AiChatResponse(fallbackReply);
    }

    private String queryExternalAi(List<AiChatTurn> messages, String systemInstruction) {
        if (isValidGeminiApiKey(apiKey)) {
            List<String> modelsToTry = getCandidateModels();
            for (String model : modelsToTry) {
                try {
                    String reply = callGemini(messages, model, systemInstruction);
                    if (reply != null && !reply.isBlank()) {
                        return reply.trim();
                    }
                } catch (Exception e) {
                    log.warn("Gemini model {} failed: {}", model, e.getMessage());
                }
            }
        }

        try {
            String ollamaReply = callOllama(messages, systemInstruction);
            if (ollamaReply != null && !ollamaReply.isBlank()) {
                return ollamaReply.trim();
            }
        } catch (Exception e) {
            log.warn("Ollama call failed: {}", e.getMessage());
        }

        return null;
    }

    private boolean isValidGeminiApiKey(String key) {
        return key != null && !key.isBlank() && (key.startsWith("AIzaSy") || key.startsWith("AQ.") || key.length() >= 25);
    }

    private List<String> getCandidateModels() {
        if (configuredModel != null && !configuredModel.isBlank()) {
            return List.of(configuredModel, "gemini-2.5-flash", "gemini-2.0-flash");
        }
        return List.of("gemini-2.5-flash", "gemini-2.0-flash");
    }

    private String callGemini(List<AiChatTurn> messages, String model, String systemInstruction) {
        List<Map<String, Object>> sanitizedContents = new java.util.ArrayList<>();
        String expectedRole = "user";
        for (AiChatTurn turn : messages) {
            String role = turn.role();
            String text = turn.content() != null ? turn.content().trim() : "";
            if (text.isEmpty()) continue;

            if (role.equals(expectedRole)) {
                sanitizedContents.add(Map.of("role", role, "parts", List.of(Map.of("text", text))));
                expectedRole = "user".equals(role) ? "model" : "user";
            } else if ("user".equals(role) && !sanitizedContents.isEmpty()) {
                int lastIdx = sanitizedContents.size() - 1;
                Map<String, Object> lastTurn = sanitizedContents.get(lastIdx);
                if ("user".equals(lastTurn.get("role"))) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, String>> parts = (List<Map<String, String>>) lastTurn.get("parts");
                    String mergedText = parts.get(0).get("text") + "\n\n" + text;
                    sanitizedContents.set(lastIdx, Map.of("role", "user", "parts", List.of(Map.of("text", mergedText))));
                }
            }
        }
        if (sanitizedContents.isEmpty() || !"user".equals(sanitizedContents.get(sanitizedContents.size() - 1).get("role"))) {
            return null;
        }

        Map<String, Object> generationConfig = new HashMap<>();
        generationConfig.put("temperature", 0.6);
        generationConfig.put("maxOutputTokens", 2500);
        generationConfig.put("thinkingConfig", Map.of("thinkingBudget", 256));

        var request = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", systemInstruction))),
                "contents", sanitizedContents,
                "generationConfig", generationConfig);

        byte[] rawBytes = geminiRestClient.post()
                .uri("/v1beta/models/{model}:generateContent", model)
                .header("x-goog-api-key", apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(byte[].class);

        if (rawBytes != null && rawBytes.length > 0) {
            try {
                String rawJson = new String(rawBytes, StandardCharsets.UTF_8);
                JsonNode response = objectMapper.readTree(rawJson);
                StringBuilder textBuilder = new StringBuilder();
                for (JsonNode part : response.path("candidates").path(0).path("content").path("parts")) {
                    if (!part.path("thought").asBoolean(false)) {
                        String partText = Objects.requireNonNullElse(part.path("text").asString(), "");
                        if (!partText.isBlank()) {
                            textBuilder.append(partText);
                        }
                    }
                }
                String result = textBuilder.toString().trim();
                if (!result.isBlank()) {
                    return result;
                }
            } catch (Exception e) {
                log.warn("Error parsing Gemini JSON response: {}", e.getMessage());
            }
        }
        return null;
    }

    private String callOllama(List<AiChatTurn> messages, String systemInstruction) {
        StringBuilder promptBuilder = new StringBuilder();
        promptBuilder.append(systemInstruction).append("\n\n");
        for (AiChatTurn turn : messages) {
            if ("user".equals(turn.role())) {
                promptBuilder.append("User: ").append(turn.content()).append("\n");
            } else {
                promptBuilder.append("Assistant: ").append(turn.content()).append("\n");
            }
        }
        promptBuilder.append("Assistant:");

        var request = Map.of(
                "model", ollamaModel != null && !ollamaModel.isBlank() ? ollamaModel : "qwen2.5:3b",
                "prompt", promptBuilder.toString(),
                "stream", false,
                "options", Map.of("num_predict", 900));

        byte[] rawBytes = ollamaRestClient.post()
                .uri("/api/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(byte[].class);

        if (rawBytes != null && rawBytes.length > 0) {
            try {
                String rawOllama = new String(rawBytes, StandardCharsets.UTF_8);
                JsonNode response = objectMapper.readTree(rawOllama);
                if (response.has("response")) {
                    return response.path("response").asString();
                }
            } catch (Exception ignored) {}
        }
        return null;
    }
}
