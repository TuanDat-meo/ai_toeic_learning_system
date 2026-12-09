package com.toeic.ai.toeic_api.chat;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BuiltInAssistantEngine {

    private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9\\s]");
    private static final Pattern MULTI_SPACES = Pattern.compile("\\s+");
    private static final Pattern ENGLISH_APOSTROPHE_CONTRACTIONS = Pattern.compile(
            "(?i)\\b(don't|doesn't|didn't|can't|won't|wouldn't|shouldn't|couldn't|isn't|aren't|wasn't|weren't|haven't|hasn't|hadn't|i'm|you're|we're|they're|it's|that's|there's)\\b");
    private static final Pattern MULTIPLE_CHOICE_MARKER = Pattern.compile(
            "(?i)(\\(a\\).*\\(b\\)|\\ba\\.\\s+.*\\bb\\.\\s+|_____|_{3,})");

    public static final String ADMIN_SECURITY_REFUSAL = """
            🔒 **Thông tin Bảo mật Hệ thống:**

            Các chức năng bên **Quản trị viên (Admin)**, quy trình vận hành nội bộ, cấu trúc cơ sở dữ liệu, API hệ thống, doanh thu và dữ liệu quản lý học viên khác đều thuộc phạm vi **bảo mật nội bộ** nên mình không thể cung cấp cho tài khoản người dùng/học viên.

            Nếu bạn cần hỗ trợ sự cố tài khoản hoặc tìm hiểu các **tính năng học tập dành cho học viên** (Luyện Đọc Part 5–7, Luyện Nghe chép chính tả, Từ vựng SRS & Game, Ngữ pháp, Thi thử 120 phút, Nâng cấp VIP...), bạn cứ nhắn câu hỏi ngay bên dưới hoặc chuyển sang tab **Hỗ trợ** để nhắn riêng cho Admin nhé!""";

    public static String normalize(String text) {
        if (text == null) return "";
        String s = text.replace('đ', 'd').replace('Đ', 'D');
        String normalized = Normalizer.normalize(s, Normalizer.Form.NFD);
        String clean = DIACRITICS_PATTERN.matcher(normalized).replaceAll("").toLowerCase(Locale.ROOT);
        String alphaNumOnly = NON_ALPHANUMERIC.matcher(clean).replaceAll(" ");
        return MULTI_SPACES.matcher(alphaNumOnly).replaceAll(" ").trim();
    }

    /**
     * Checks whether a non-admin user is probing Admin workspace features, internal ops, DB, or private system info.
     * Carefully allows innocent phrases such as "nhắn tin cho admin", "báo lỗi cho admin", "hỗ trợ admin".
     */
    public static boolean isAdminRestrictedQuery(String prompt) {
        if (prompt == null || prompt.isBlank()) return false;
        String norm = normalize(prompt);

        boolean innocentSupportRequest = containsAnyPhrase(norm,
                "nhan tin cho admin", "nhan tin voi admin", "gui tin cho admin",
                "bao loi cho admin", "gui bao loi", "lien he admin", "ho tro admin");
        if (innocentSupportRequest && !containsAnyPhrase(norm,
                "chuc nang", "tinh nang", "khung", "bang dieu khien", "quan tri", "du lieu", "he thong")) {
            return false;
        }

        if (containsAnyPhrase(norm,
                "chuc nang admin", "chuc nang ben admin", "tinh nang admin", "tinh nang ben admin",
                "ben admin co gi", "trang admin", "khung admin", "khung ben trong admin",
                "bang dieu khien admin", "quan tri vien lam gi", "quyen admin", "giao dien admin",
                "admin workspace", "kiem duyet ai", "quan ly goi hoc", "doanh thu he thong",
                "quan ly giao dich", "ngan hang cau hoi admin", "import du lieu", "du lieu he thong",
                "co so du lieu", "database", "sql", "schema", "api noi bo", "api admin",
                "ma nguon", "mat khau admin", "tai khoan admin", "danh sach hoc vien", "phan quyen")) {
            return true;
        }

        boolean mentionsAdmin = containsWholeTerm(norm, "admin", "quan tri", "quan ly he thong");
        boolean asksInternalCapability = containsAnyPhrase(norm,
                "co chuc nang", "cac chuc nang", "cac khung", "gom nhung gi", "co gi",
                "lam gi", "tac dung gi", "hoat dong sao", "cach dung", "huong dan",
                "xem duoc gi", "quan ly", "xuat du lieu", "nhap du lieu");

        return mentionsAdmin && asksInternalCapability && !innocentSupportRequest;
    }

    /**
     * Determines whether the current turn is an explicit guide / quick-starter / security refusal
     * that can be served immediately without calling an external LLM.
     * Any English grammar/vocabulary/question analysis or multi-turn follow-up goes to LLM first when available.
     */
    public static boolean canHandleImmediately(String prompt, boolean isAdmin, int turnCount) {
        if (prompt == null || prompt.isBlank()) return true;
        String norm = normalize(prompt);

        if (!isAdmin && isAdminRestrictedQuery(prompt)) {
            return true;
        }

        // Never hijack English grammar/vocab/translation/TOEIC questions to quick-starter templates
        if (isEnglishLanguageOrQuestionPrompt(prompt, norm)) {
            return false;
        }

        // Exact Quick Starters & explicit platform overview queries
        if (containsAnyPhrase(norm,
                "huong dan luyen nghe chep chinh ta",
                "cach luyen doc part 5",
                "huong dan thi thu full test 120 phut",
                "suc khoe luu y dung thuoc",
                "giai thich luat viet vi",
                "quy tac quan ly tai chinh 50 30 20",
                "huong dan tat ca chuc nang admin",
                "cac chuc nang ben trong admin",
                "cac chuc nang ben admin",
                "tong quan cac chuc nang ben hoc vien",
                "chuc nang ben nguoi dung")) {
            return true;
        }

        if (isAdmin && turnCount <= 1 && isAdminWorkspaceQuestion(norm)) {
            return true;
        }

        // Pure greeting on turn 1
        if (turnCount <= 1 && isPureGreeting(norm)) {
            return true;
        }

        // Do not hijack multi-turn follow-ups or specific questions
        if (turnCount > 1 || isSpecificFollowUp(norm)) {
            return false;
        }

        return containsAnyPhrase(norm,
                "huong dan su dung web", "huong dan dung web", "chuc nang cua web",
                "che do toi", "dark mode", "nang cap vip", "vietqr");
    }

    private static boolean isPureGreeting(String norm) {
        if (norm.split("\\s+").length > 8) return false;
        return containsWholeTerm(norm, "xin chao", "hello", "hey", "hi", "chao", "ban la ai", "ten gi");
    }

    private static boolean isAdminWorkspaceQuestion(String norm) {
        return containsWholeTerm(norm,
                "admin", "quan tri", "bang dieu khien", "lo nhap du lieu", "kiem duyet ai",
                "phan hoi bao loi", "hang doi ho tro", "goi hoc", "giao dich",
                "import hang loat", "ngan hang cau hoi", "du lieu", "quyen nguoi dung",
                "ben nguoi dung co", "chuc nang nguoi dung", "chuc nang hoc vien");
    }

    private static boolean isSpecificFollowUp(String norm) {
        return containsAnyPhrase(norm,
                "tai sao", "vi sao", "nghia la gi", "nghia gi", "dich", "giai thich cau",
                "cu the hon", "noi ro hon", "chi tiet hon", "tiep theo", "con phan",
                "phan do", "buoc nay", "buoc 1", "buoc 2", "buoc 3", "buoc 4", "vi du",
                "phan biet", "khac nhau", "khong dung", "ma lai dung", "chon dap an");
    }

    /**
     * Detects when the user is asking about an English sentence, grammar point, vocabulary meaning,
     * word/grammar comparison ("tại sao dùng don't mà không dùng not"), or TOEIC exercise item.
     */
    static boolean isEnglishLanguageOrQuestionPrompt(String rawPrompt, String norm) {
        if (rawPrompt == null || rawPrompt.isBlank()) return false;
        if (ENGLISH_APOSTROPHE_CONTRACTIONS.matcher(rawPrompt).find()) {
            return true;
        }
        if (MULTIPLE_CHOICE_MARKER.matcher(rawPrompt).find()) {
            return true;
        }
        boolean asksWhyUseCompare = containsAnyPhrase(norm,
                "tai sao dung", "tai sao lai dung", "sao dung", "vi sao dung",
                "khong dung", "ma dung", "thay vi", "khac gi", "khac nhau", "phan biet",
                "nghia la gi", "la gi trong tieng anh", "dich cau", "dich sang", "dich giup",
                "chia thi", "sua loi", "chon dap an", "dap an nao", "cau nay");
        boolean hasEnglishGrammarTerms = containsWholeTerm(norm,
                "don t", "dont", "doesn t", "doesnt", "didn t", "didnt",
                "do not", "does not", "did not", "not", "no", "never",
                "is", "are", "am", "was", "were", "be", "been", "being",
                "have", "has", "had", "will", "would", "can", "could", "should", "must", "may", "might",
                "a", "an", "the", "in", "on", "at", "for", "since", "during", "while",
                "although", "though", "even though", "despite", "in spite of",
                "because", "because of", "due to", "who", "whom", "whose", "which", "that",
                "to v", "v ing", "ving", "v3", "ved", "v ed", "vo", "v0",
                "tro dong tu", "dong tu thuong", "dong tu to be", "to be",
                "danh tu", "dong tu", "tinh tu", "trang tu", "lien tu", "gioi tu", "mao tu", "tu loai",
                "thi hien tai", "thi qua khu", "thi tuong lai", "cac thi", "thi dong tu",
                "hien tai don", "hien tai tiep dien", "hien tai hoan thanh",
                "qua khu don", "qua khu hoan thanh", "tuong lai don", "tuong lai hoan thanh",
                "cau bi dong", "passive", "cau dieu kien", "word form",
                "menh de quan he", "dao ngu", "so sanh", "gia dinh thuc");
        return asksWhyUseCompare || hasEnglishGrammarTerms;
    }

    /**
     * Short, context-dependent follow-up that genuinely lacks its own standalone topic.
     * Example: "nói rõ hơn đi", "tiếp theo làm gì?", "tại sao vậy?" — NOT "i don't know. tại sao dùng don't mà không dùng not".
     */
    private static boolean isShortDependentFollowUp(String rawPrompt, String norm) {
        if (isEnglishLanguageOrQuestionPrompt(rawPrompt, norm)) {
            return false;
        }
        int wordCount = norm.isEmpty() ? 0 : norm.split("\\s+").length;
        if (wordCount > 10) return false;
        return containsAnyPhrase(norm,
                "cu the hon", "noi ro hon", "chi tiet hon", "tiep theo", "con phan do",
                "tai sao vay", "vi sao vay", "the con", "vi du di", "lam sao nua", "buoc tiep theo");
    }

    public static String generateReply(String prompt) {
        return generateReply(List.of(new AiChatTurn("user", prompt != null ? prompt : "")), false);
    }

    public static String generateReply(List<AiChatTurn> messages, boolean isAdmin) {
        String lastPrompt = messages.stream()
                .filter(t -> "user".equals(t.role()))
                .reduce((a, b) -> b)
                .map(turn -> java.util.Objects.requireNonNull(turn).content())
                .orElse("");

        if (!isAdmin && isAdminRestrictedQuery(lastPrompt)) {
            return ADMIN_SECURITY_REFUSAL;
        }

        if (lastPrompt.isBlank()) {
            return isAdmin ? adminWelcomeReply() : studentWelcomeReply();
        }

        String norm = normalize(lastPrompt);

        // Only append PREVIOUS USER turns (never assistant templates) when user asks a genuinely context-dependent follow-up
        String effectiveNorm = norm;
        if (isShortDependentFollowUp(lastPrompt, norm) && messages.size() > 1) {
            StringBuilder prevUserTopic = new StringBuilder();
            for (int i = Math.max(0, messages.size() - 5); i < messages.size() - 1; i++) {
                AiChatTurn turn = messages.get(i);
                if ("user".equals(turn.role())) {
                    prevUserTopic.append(' ').append(normalize(turn.content()));
                }
            }
            if (!prevUserTopic.isEmpty()) {
                effectiveNorm = norm + " " + prevUserTopic;
            }
        }

        // 1. Conversation corrections / feedback / polite closings
        String conversational = matchConversationalIntent(lastPrompt, norm);
        if (conversational != null) {
            return conversational;
        }

        // 2. Specific English grammar, vocabulary, contrast ("why use X not Y"), translation, or TOEIC MCQ
        String languageReply = matchEnglishGrammarAndLanguage(lastPrompt, norm);
        if (languageReply != null) {
            return languageReply;
        }

        // 3. Admin-specific operational guides when authenticated as Admin
        if (isAdmin) {
            String adminSpecific = matchAdminReplies(norm, effectiveNorm);
            if (adminSpecific != null) {
                return adminSpecific;
            }
        }

        // 4. Platform features, study roadmap, general life knowledge, and structured custom fallback
        return generateStudentAndGeneralReply(lastPrompt, norm, effectiveNorm, isAdmin);
    }

    private static String matchConversationalIntent(String rawPrompt, String norm) {
        if (containsAnyPhrase(norm, "tra loi sai", "sai roi", "khong dung y", "lac de", "hoi dang lam mot neo", "nham roi", "khong hieu y")) {
            return """
                    🙏 **Mình xin lỗi vì câu trả lời vừa rồi chưa đúng trọng tâm của bạn!**

                    Bạn vui lòng gửi lại (hoặc dán nguyên văn) **câu tiếng Anh / đề bài / vấn đề cụ thể** bạn muốn hỏi ở lượt tiếp theo — mình sẽ tập trung trả lời **trực tiếp đúng câu hỏi đó** ngay nhé!""";
        }
        if (norm.split("\\s+").length <= 8 && containsWholeTerm(norm, "cam on", "thanks", "thank you", "tks", "ok cam on")) {
            return "😊 Không có gì đâu! Khi nào cần giải thích thêm câu tiếng Anh, ngữ pháp TOEIC hay hướng dẫn tính năng trên web, bạn cứ nhắn tiếp nhé.";
        }
        if (norm.split("\\s+").length <= 6 && containsWholeTerm(norm, "tam biet", "bye", "goodbye", "hen gap lai")) {
            return "👋 Tạm biệt bạn! Chúc bạn ôn luyện hiệu quả và sớm đạt mục tiêu điểm TOEIC mong muốn.";
        }
        if (containsAnyPhrase(norm, "ban lam duoc gi", "ban giup duoc gi", "hoi nhu the nao", "cach hoi")) {
            return """
                    💡 **Mình có thể hỗ trợ chính xác khi bạn hỏi theo các cách sau:**

                    1. **Ngữ pháp & So sánh cấu trúc:** Dán câu kèm câu hỏi, ví dụ: *"I don't know — tại sao dùng don't mà không dùng not?"*, *"Phân biệt although và despite"*.
                    2. **Dịch & Từ vựng:** *"Từ 'reschedule' nghĩa là gì?"* hoặc dán đoạn/câu cần dịch.
                    3. **Giải bài tập TOEIC:** Dán câu trắc nghiệm A/B/C/D để mình phân tích chọn đáp án đúng.
                    4. **Tính năng trên web:** Hỏi cách Luyện Nghe, Luyện Đọc Part 5–7, Flashcard SRS, Thi thử 120 phút, Báo lỗi hay hướng dẫn khung Admin.""";
        }
        return null;
    }

    private static String matchEnglishGrammarAndLanguage(String rawPrompt, String norm) {
        // Case 1: Auxiliary "don't / doesn't / didn't" vs "not" (e.g., "I don't know — tại sao dùng don't mà không dùng not")
        boolean mentionsDoNeg = containsWholeTerm(norm,
                "don t", "dont", "do not", "doesn t", "doesnt", "does not",
                "didn t", "didnt", "did not", "tro dong tu", "dong tu thuong")
                || ENGLISH_APOSTROPHE_CONTRACTIONS.matcher(rawPrompt).find()
                        && containsAnyPhrase(norm, "don't", "doesn't", "didn't");
        boolean mentionsNotOrWhy = containsWholeTerm(norm, "not")
                && containsAnyPhrase(norm, "tai sao", "vi sao", "khong dung", "phan biet", "ma dung", "sao dung", "giai thich");
        if (mentionsDoNeg && mentionsNotOrWhy) {
            return buildAuxiliaryDoVsNotReply(rawPrompt, norm);
        }

        // Case 2: "no" vs "not" / "none" / "any"
        if (containsWholeTerm(norm, "no") && containsWholeTerm(norm, "not")
                && containsAnyPhrase(norm, "phan biet", "khac nhau", "khac gi", "tai sao", "khi nao dung")) {
            return """
                    📘 **Phân biệt `no` và `not` trong tiếng Anh:**

                    1. **`no` (= not a / not any) đi trực tiếp trước Danh từ:**
                       - Cấu trúc: `no + Danh từ` (không cần `a/an/any`).
                       - Ví dụ: *I have **no time**.* / *There is **no problem**.*
                    2. **`not` dùng để phủ định Động từ, Tính từ hoặc đi cùng `a/any`:**
                       - Sau `to be` / `modal verb`: `S + is/can + not + ...` (*She is **not** busy.*)
                       - Trước động từ thường phải mượn trợ động từ: `S + do/does/did + not + V0` (*I **do not** know.*)
                       - Với danh từ có mạo từ/lượng từ: *I do **not** have **any** time.*""";
        }

        // Case 3: Articles a / an / the
        if (containsWholeTerm(norm, "a", "an", "the")
                && (containsWholeTerm(norm, "mao tu") || containsAnyPhrase(norm, "phan biet a", "a an the", "dung a khi nao", "dung an khi nao", "dung the khi nao", "khac nhau giua a"))) {
            return """
                    📘 **Cách dùng chuẩn Mạo từ `a`, `an` và `the` (TOEIC Part 5 hay gặp):**

                    1. **`a` / `an` (Mạo từ bất định — đứng trước Danh từ đếm được số ít, nhắc tới lần đầu):**
                       - **`an`:** Đứng trước từ bắt đầu bằng **âm nguyên âm** (`u, e, o, a, i` — theo **phát âm**): *an apple, **an hour** (âm /aʊ/), **an MBA**.*
                       - **`a`:** Đứng trước từ bắt đầu bằng **âm phụ âm**: *a book, **a university** (âm /j/), **a one-way ticket**.*
                    2. **`the` (Mạo từ xác định — đứng trước danh từ số ít, số nhiều hoặc không đếm được):**
                       - Dùng khi người nghe và người nói đều biết rõ đối tượng (đã nhắc trước đó, duy nhất như *the sun*, hoặc có cụm xác định theo sau như *the report on the desk*).""";
        }

        // Case 4: Prepositions in / on / at
        if ((containsWholeTerm(norm, "gioi tu") || (containsWholeTerm(norm, "in") && containsWholeTerm(norm, "on") && containsWholeTerm(norm, "at")))
                && containsAnyPhrase(norm, "phan biet", "khi nao", "khac nhau", "tai sao", "in on at", "gioi tu")) {
            return """
                    📘 **Cách phân biệt Giới từ `in` / `on` / `at` (TOEIC Part 5 & 6):**

                    1. **Về Thời gian:**
                       - **`at`** + mốc giờ/thời điểm cụ thể: *at 9:00 a.m., at noon, at night, at the moment*.
                       - **`on`** + ngày cụ thể, thứ trong tuần, ngày lễ có từ "Day": *on Monday, on May 15, on New Year's Day*.
                       - **`in`** + khoảng thời gian dài (tháng, mùa, năm, thế kỷ, buổi): *in July, in summer, in 2026, in the morning*.
                    2. **Về Địa điểm:**
                       - **`at`** + điểm cụ thể/địa chỉ rõ: *at the airport, at the entrance, at 120 Le Loi Street*.
                       - **`on`** + bề mặt, tầng lầu, tên đường: *on the table, on the 3rd floor, on Main Street*.
                       - **`in`** + không gian bao kín, thành phố, quốc gia: *in the meeting room, in Hanoi, in Vietnam*.""";
        }

        // Case 5: Conjunctions vs Prepositions (Although vs Despite, Because vs Because of / Due to)
        if (containsWholeTerm(norm, "although", "though", "even though", "despite", "in spite of", "because", "because of", "due to")) {
            return """
                    📘 **Mẹo phân biệt Liên từ vs. Giới từ trong TOEIC Part 5:**

                    1. **Theo sau là MỆNH ĐỀ (`S + V`) → dùng Liên từ:**
                       - *Nhượng bộ:* **`Although` / `Though` / `Even though`** + `S + V`.
                       - *Nguyên nhân:* **`Because` / `Since` / `As`** + `S + V`.
                       - *Ví dụ:* **Although** it rained heavily, we arrived on time.
                    2. **Theo sau là CỤM DANH TỪ / `V-ing` → dùng Giới từ:**
                       - *Nhượng bộ:* **`Despite` / `In spite of`** + `Noun / V-ing`.
                       - *Nguyên nhân:* **`Because of` / `Due to` / `Owing to`** + `Noun / V-ing`.
                       - *Ví dụ:* **Despite** the heavy rain, we arrived on time. *(Không dùng `Despite of`!)*""";
        }

        // Case 6: Present Perfect vs Past Simple, or specific verb tenses
        if (containsAnyPhrase(norm, "hien tai hoan thanh", "qua khu don", "hien tai don", "hien tai tiep dien", "tuong lai don", "qua khu hoan thanh", "thi dong tu", "cac thi")) {
            return """
                    📚 **Tóm tắt các Thì Động từ Trọng điểm TOEIC:**

                    1. **Hiện tại đơn (`S + V(s/es)` | phủ định `do/does + not + V0`):** Sự thật, thói quen, lịch trình cố định (*always, usually, every day*).
                    2. **Hiện tại tiếp diễn (`am/is/are + V-ing`):** Đang diễn ra lúc nói hoặc kế hoạch gần (*now, at the moment*).
                    3. **Quá khứ đơn (`S + V2/ed` | phủ định `did + not + V0`):** Chấm dứt hẳn ở mốc quá khứ xác định (*yesterday, ago, last week, in 2022*).
                    4. **Hiện tại hoàn thành (`have/has + V3/ed`):** Bắt đầu trong quá khứ kéo dài tới hiện tại hoặc còn kết quả (*since + mốc, for + khoảng, already, yet, recently*).
                    5. **Quá khứ hoàn thành (`had + V3/ed`):** Xảy ra **trước** một hành động quá khứ khác (*By the time + QKĐ, S + had + V3/ed*).""";
        }

        // Case 6b: Relative pronouns (who / whom / whose / which / that)
        if (containsWholeTerm(norm, "who", "whom", "whose", "which")
                && (containsAnyPhrase(norm, "menh de quan he", "phan biet", "khi nao dung", "khac nhau", "khac gi")
                        || containsWholeTerm(norm, "that"))) {
            return """
                    🔗 **Cách phân biệt Đại từ quan hệ (`who / whom / whose / which / that`):**

                    1. **`Who` (thay cho NGƯỜI, làm Chủ ngữ hoặc Tân ngữ):** đứng ngay trước `V` (*The manager **who** called you...*).
                    2. **`Whom` (thay cho NGƯỜI, làm Tân ngữ):** đứng trước `S + V` hoặc ngay sau giới từ (*to **whom** it may concern*).
                    3. **`Whose` (SỞ HỮU của Người hoặc Vật):** bắt buộc theo sau là **Danh từ** (*The company **whose** products...*).
                    4. **`Which` (thay cho VẬT / SỰ VIỆC):** làm Chủ ngữ hoặc Tân ngữ (*The report **which** was submitted...*).
                    5. **`That`:** thay được cho cả **`Who` / `Whom` / `Which`** trong mệnh đề xác định, nhưng **KHÔNG** dùng sau dấu phẩy (`,`) hoặc ngay sau giới từ (`in/on/to + which`, không dùng `in that`).""";
        }

        // Case 7: Passive voice, conditionals, relative clauses, comparison, word forms
        if (containsAnyPhrase(norm, "cau bi dong", "passive", "bi dong", "cau dieu kien", "if loai", "menh de quan he", "rut gon menh de", "tu loai", "danh dong tinh trang", "dao ngu", "so sanh")) {
            return """
                    📐 **Công thức Ngữ pháp TOEIC Trọng tâm hay thi:**

                    1. **Từ loại (Word Form — Part 5):**
                       - Sau mạo từ/tính từ sở hữu (`a/the/my/their`) → **Danh từ** (`-tion, -ment, -ness, -ity`).
                       - Bổ nghĩa cho Danh từ → **Tính từ** (`-ive, -able, -al, -ful, -ous`).
                       - Bổ nghĩa cho Động từ / Tính từ / cả câu → **Trạng từ** (`-ly`).
                    2. **Câu bị động:** `be + V3/ed` (nhìn sau chỗ trống nếu **thiếu tân ngữ** hoặc có **`by + O`** → ưu tiên bị động).
                    3. **Rút gọn Mệnh đề quan hệ:** Chủ động dùng **`V-ing`**, Bị động dùng **`V3/ed`**, sau *the first/last/only* dùng **`to V`**.
                    4. **Câu điều kiện:** Loại 1 (`Hiện tại đơn` / `will + V0`); Loại 2 (`Quá khứ đơn / were` / `would + V0`); Loại 3 (`had + V3` / `would have + V3`).""";
        }

        // Case 8: TOEIC multiple choice question pasted by user
        if (MULTIPLE_CHOICE_MARKER.matcher(rawPrompt).find()) {
            return buildToeicQuestionAnalysisGuide(rawPrompt);
        }

        // Case 9: Translate / ask meaning of English word or sentence
        if (containsAnyPhrase(norm, "nghia la gi", "la gi", "dich", "tieng anh", "cau nay nghia", "tu nay")) {
            return """
                    🔍 **Hướng dẫn Giải nghĩa & Phân tích Câu tiếng Anh bạn vừa gửi:**

                    - **Câu/Nội dung bạn hỏi:** *"%s"*
                    - **Cách đọc hiểu nhanh:**
                      1. Xác định **Chủ ngữ (`S`)** và **Động từ chính (`V`)** để nắm ý cốt lõi (ai làm gì).
                      2. Tách các cụm giới từ (`in/on/at/for/with...`) hoặc mệnh đề phụ bổ nghĩa phía sau.
                      3. Nếu bạn đang ở mục **Luyện Đọc** trên web, bạn có thể **nhấp đúp chuột** trực tiếp vào bất kỳ từ nào để xem nghĩa tiếng Việt, phiên âm IPA và nghe phát âm ngay.

                    💡 *Gợi ý: Nếu bạn muốn phân tích sâu từ loại hoặc tại sao dùng một cấu trúc cụ thể trong câu này, hãy nhắn rõ phần bạn đang thắc mắc (ví dụ: có 4 đáp án A/B/C/D kèm theo) để mình giải chi tiết từng lựa chọn nhé!*""".formatted(rawPrompt.trim());
        }

        return null;
    }

    private static String buildAuxiliaryDoVsNotReply(String rawPrompt, String norm) {
        StringBuilder sb = new StringBuilder();
        sb.append("📘 **Giải thích chi tiết: Tại sao dùng `don't` (`do not`) mà KHÔNG dùng `not` đứng một mình?**\n\n");

        if (norm.contains("i don t know") || norm.contains("i dont know")) {
            sb.append("Với câu **\"I don't know.\"** *(Tôi không biết)*:\n\n");
        } else {
            sb.append("Với câu bạn hỏi (*\"").append(rawPrompt.trim()).append("\"*):\n\n");
        }

        sb.append("1. **Vì động từ chính (như `know`, `like`, `want`, `go`...) là Động từ thường (Ordinary Verb):**\n");
        sb.append("   - Trong tiếng Anh, chữ **`not` KHÔNG bao giờ được đứng một mình** ngay trước động từ thường để tạo câu phủ định.\n");
        sb.append("   - Viết *\"I not know\"* là **sai ngữ pháp**.\n\n");
        sb.append("2. **Quy tắc bắt buộc — Mượn trợ động từ `do / does / did`:**\n");
        sb.append("   - **Hiện tại đơn với `I / You / We / They` / danh từ số nhiều:** mượn **`do`** → `do not` = **`don't`** + `V(nguyên mẫu)`.\n");
        sb.append("     • Ví dụ: *I **don't** know.* / *They **don't** understand.*\n");
        sb.append("   - **Hiện tại đơn với `He / She / It` / danh từ số ít:** mượn **`does`** → `does not` = **`doesn't`** + `V(nguyên mẫu)`.\n");
        sb.append("     • Ví dụ: *She **doesn't** know.* *(Không thêm `-s` vào `know` nữa)*\n");
        sb.append("   - **Quá khứ đơn (mọi chủ ngữ):** mượn **`did`** → `did not` = **`didn't`** + `V(nguyên mẫu)`.\n\n");
        sb.append("3. **Khi nào `not` mới được thêm trực tiếp mà KHÔNG cần `do/does/did`?**\n");
        sb.append("   - Chỉ khi câu có sẵn **động từ `to be`** (`am/is/are/was/were`), **trợ động từ hoàn thành** (`have/has/had`), hoặc **động từ khuyết thiếu** (`can/will/must/should...`).\n");
        sb.append("   - Ví dụ: *I **am not** sure.* / *He **cannot** go.* / *She **is not** ready.*");
        return sb.toString();
    }

    private static String buildToeicQuestionAnalysisGuide(String rawPrompt) {
        return """
                📝 **Hướng dẫn Phân tích Câu Trắc nghiệm TOEIC bạn vừa gửi:**

                Câu hỏi: *"%s"*

                Để chọn nhanh đáp án chính xác theo chuẩn Part 5/6:
                1. **Nhìn 4 đáp án A/B/C/D trước:**
                   - Nếu **cùng gốc từ** (ví dụ: *create / creation / creative / creatively*) → đây là câu **Từ loại** — xét ngay từ đứng **liền trước** và **liền sau** chỗ trống (`a/the + Adj + Noun`, `Verb + Adv`, `be + Adj/V3`).
                   - Nếu **cùng động từ chia nhiều dạng** (`V0 / V-ing / to V / V-ed`) → kiểm tra đây là **Động từ chính** (xét thì + chủ động/bị động) hay **Động từ phụ / rút gọn**.
                   - Nếu **4 từ khác nghĩa nhau** → xét ngữ cảnh, giới từ đi kèm hoặc liên từ logic quanh chỗ trống.
                2. *Mẹo:* Nếu bạn vừa dán câu hỏi kèm 4 đáp án mà AI ngoài tạm bận, bạn có thể hỏi thêm về cặp từ cụ thể (ví dụ *"phân biệt A và B"* hoặc *"chỗ trống cần từ loại gì"*) để mình phân tích sâu hơn nhé!""".formatted(rawPrompt.trim());
    }

    private static String matchAdminReplies(String norm, String effectiveNorm) {
        // Admin asking about Reading import / card management
        if (containsWholeTerm(norm, "reading", "import reading", "nhap reading", "tach part", "part 5 6 7")
                && containsWholeTerm(effectiveNorm, "admin", "import", "them tat ca", "xuat ban", "tu vung", "khung")) {
            return """
                    📖 **Hướng dẫn chi tiết Khung Quản lý Reading (Admin Workspace):**

                    1. **Mục đích & Tác dụng:**
                       - Quản lý toàn bộ bài luyện đọc **Part 5 (30 câu), Part 6 (16 câu), Part 7 (54 câu)** và đồng bộ từ vựng cho học viên.

                    2. **Quy trình thao tác tuần tự:**
                       - **Bước 1 — Nạp dữ liệu (`+ Import Bài Đọc`):** Chọn tab **Nạp từ File** (JSON / Excel / CSV) hoặc **Dán văn bản** chuẩn ETS. Hệ thống tự nhận diện đủ 100 câu (Part 5, 6, 7).
                       - **Bước 2 — Kiểm tra Từ vựng & Câu hỏi:** Khung trên liệt kê đầy đủ toàn bộ từ vựng; khi bấm tab **Part 5 / Part 6 / Part 7**, từ vựng tự lọc khớp riêng từng Part.
                       - **Bước 3 — Bóc tách thêm từ (`Trích xuất & Gợi ý từ vựng`):** Bấm **`Thêm tất cả`** để gán nhanh hoặc chọn thủ công từng từ gắn đúng câu.
                       - **Bước 4 — Lưu & Xuất bản:** Chọn **Lưu thành 3 bài riêng (Part 5, 6, 7)** hoặc lưu gộp, sau đó bật trạng thái **Phát hành (Published)** để hiển thị cho học viên.""";
        }

        // Admin asking about Question Bank V2
        if (containsWholeTerm(norm, "ngan hang cau hoi") && !containsWholeTerm(norm, "de thi thu")) {
            return """
                    🗃️ **Hướng dẫn Khung Ngân hàng Câu hỏi V2 (`/admin/content/questions`):**

                    1. **Kho câu hỏi & Bộ lọc V2:** Lọc theo `Part (1–7)`, nguồn gốc (`Origin`), trạng thái duyệt (`APPROVED / DRAFT`), xung đột, trùng lặp và stimulus nhóm câu Part 3/4/6/7.
                    2. **Nhập & Đồng bộ:** Hỗ trợ Import File có **Dry-run** kiểm tra trùng/lỗi trước khi **Commit** (có **Rollback** hoàn tác lô) và nút **Đồng bộ nguồn** kéo dữ liệu từ Reading / Listening / Đề thi thử vào Ngân hàng.
                    3. **Duyệt & Liên kết từ vựng:** Duyệt nhanh hàng loạt câu `DRAFT -> APPROVED` và mở ngăn chi tiết xem lịch sử version + từ vựng liên kết.""";
        }

        // Admin asking about Mock Test management & 7-Part import
        if (containsWholeTerm(norm, "de thi thu") && containsWholeTerm(effectiveNorm, "admin", "khung", "import", "7 part", "tao de", "kiem duyet")) {
            return """
                    🎯 **Hướng dẫn Khung Quản lý Đề thi thử TOEIC (`/admin/content/mock-tests`):**

                    1. **`+ Tạo / Import đề (7 Part)`:** Hỗ trợ 4 chế độ — Import Full bộ 7 Part (ZIP/JSON/XLSX/PDF), Tách từ Listening + Reading, **Tách Listening + Ngân hàng câu hỏi** (kế thừa đầy đủ lọc V2, Dry-run Import, tạo câu mới & chọn từng câu), hoặc Ghép File lẻ.
                    2. **AI Audio & Chấm tranh Listening:** Tự chép lại Transcript bằng Whisper, điền A/B/C/D và đối chiếu ảnh Part 1 bằng CLIP.
                    3. **Kiểm duyệt & Xuất bản:** Bấm **Chi tiết** hoặc **Kiểm duyệt** kiểm tra đủ 200 câu trước khi chuyển trạng thái **Đã xuất bản** (hệ thống tự chặn xuất bản nếu đề đang rỗng 0 câu).""";
        }

        // Admin asking about Users management / notification badges
        if (containsWholeTerm(norm, "nguoi dung", "quan ly nguoi dung", "tai khoan", "phan quyen")
                && !containsWholeTerm(norm, "ben nguoi dung", "chuc nang ben nguoi dung", "chuc nang nguoi dung")) {
            return """
                    👥 **Hướng dẫn Khung Quản lý Người dùng & Phân quyền (`/admin/users`):**

                    - Lọc nhanh tài khoản theo vai trò (**Học viên / Giáo viên / Quản trị viên**) và trạng thái (**Đang hoạt động / Đã khóa**).
                    - Học viên mới đăng ký sẽ gắn nhãn **`Mới`** và cộng vào badge đỏ trên Chuông & mục **Người dùng**; khi bạn bấm xem/sửa từng học viên, số thông báo sẽ tự động giảm dần từng 1.""";
        }

        // Admin asking specifically about Dashboard / Overview
        if (containsWholeTerm(norm, "bang dieu khien", "tong quan van hanh", "luot lam bai", "hang doi ho tro", "nhap du lieu gan day")
                && containsWholeTerm(effectiveNorm, "admin", "khung", "tac dung", "lam gi", "chuc nang", "xem")) {
            return """
                    📊 **Hướng dẫn chi tiết Khung Bảng Điều Khiển Admin (`/admin/overview`):**

                    1. **Thanh Trạng thái Hệ thống (Header):** Theo dõi tình trạng kết nối **API** & **Cơ sở dữ liệu** thời gian thực và nút **Làm mới**.
                    2. **4 Thẻ Chỉ số KPI:**
                       - **Học viên đang hoạt động:** Số học viên hoạt động + lượt đăng ký mới trong 7 ngày.
                       - **Báo cáo chưa đóng:** Số phản hồi/lỗi học viên chưa xử lý xong.
                       - **Ưu tiên cao / Khẩn cấp:** Các lỗi nghiêm trọng cần Admin xử lý ngay.
                       - **Nội dung chờ kiểm duyệt:** Câu hỏi/bài đọc đang ở trạng thái chờ duyệt.
                    3. **Biểu đồ Số lượt học viên làm bài (7 ngày / 30 ngày):** Theo dõi lượt làm đề & bài tập thực tế theo ngày của học viên để đánh giá mức độ tương tác.
                    4. **Hàng đợi hỗ trợ & Nhập dữ liệu gần đây:** Xem nhanh lỗi học viên gửi (click **Mở hàng đợi**) và trạng thái các lô nhập file (`Hoàn thành`, `Hoàn tất (có lỗi)`).""";
        }

        // Admin asking about ALL user/student functions
        if (containsAnyPhrase(norm, "ben nguoi dung", "chuc nang nguoi dung", "chuc nang hoc vien", "phai hoc vien", "hoc vien co gi", "chuc nang ben hoc vien")) {
            return """
                    👤 **Tổng quan Toàn bộ Chức năng Bên Học Viên (User Side):**

                    1. **Tổng quan (Dashboard học viên):** Theo dõi chuỗi ngày học (Streak), mục tiêu điểm số và biểu đồ thời gian học.
                    2. **Luyện Đọc (Reading Part 5, 6, 7):** Lọc theo bộ ETS 2022–2024 & mức điểm; nhấp đúp tra từ điển ngay trên bài, lưu Sổ từ vựng `(+)` và làm lại câu sai.
                    3. **Luyện Nghe & Chép chính tả (Dictation):** Đầy đủ Part 1–4; điều chỉnh tốc độ (0.75x–1.25x), phím Space dừng/phát, chấm từng từ theo màu và xem transcript song ngữ.
                    4. **Từ vựng (Vocabulary SRS & Game Center):** Ôn thẻ Flashcard theo thuật toán lặp lại ngắt quãng SRS + 5 chế độ game đua top XP.
                    5. **Ngữ pháp (Grammar):** 25+ chuyên đề trọng tâm kèm công thức, bẫy đề và bài tập thực hành.
                    6. **Thi thử (Mock Tests):** Phòng thi Full Test 200 câu / 120 phút chuẩn ETS, chấm điểm tự động, đo tốc độ WPM và phân tích Radar điểm mạnh/yếu.
                    7. **Nâng cấp VIP (VietQR) & Hỗ trợ:** Quét VietQR tự kích hoạt sau 30 giây, cộng đồng thảo luận, báo lỗi và chat với Trợ lý AI.""";
        }

        // Admin asking about ALL Admin Workspace modules sequentially
        if (containsAnyPhrase(norm, "cac chuc nang", "chuc nang admin", "cac khung", "khung ben trong admin", "toan bo admin", "huong dan admin", "admin co gi", "quan tri co gi")) {
            return """
                    🛠️ **Hướng dẫn Tuần tự Toàn bộ Các Khung Chức năng Trong Admin Workspace:**

                    **I. TỔNG QUAN**
                    1. **Bảng điều khiển (`/admin/overview`):** Giám sát sức khỏe API/DB, 4 chỉ số KPI, biểu đồ **Số lượt học viên làm bài (7/30 ngày)**, Hàng đợi hỗ trợ & Lịch sử nhập dữ liệu.

                    **II. QUẢN LÝ NỘI DUNG (Đồng bộ trực tiếp sang Học viên)**
                    2. **Từ vựng:** Quản lý kho 4.000+ từ vựng theo chủ đề & cấp độ (IPA, nghĩa, ví dụ) cho Flashcard SRS & Game.
                    3. **Ngữ pháp:** Tạo/sửa 25+ chuyên đề ngữ pháp, công thức, bẫy đề và gán câu hỏi thực hành.
                    4. **Listening:** Quản lý bài nghe Part 1–4, audio, ảnh, transcript song ngữ và bài chép chính tả Dictation.
                    5. **Reading:** Tạo bài đọc Part 5–7, **Import hàng loạt** (JSON/Excel/CSV), tự tách Part, bóc tách & gắn khớp từ vựng từng câu, xuất bản ngay cho học viên.
                    6. **Ngân hàng câu hỏi:** Kho 5.800+ câu hỏi TOEIC ETS 2022–2024; lọc theo Part/mức điểm/trạng thái, chỉnh đáp án & lời giải chi tiết.
                    7. **Đề thi thử:** Ghép & xuất bản bộ Full Test 200 câu để học viên thi 120 phút.

                    **III. CHĂM SÓC HỌC VIÊN**
                    8. **Phản hồi & Báo lỗi:** Xử lý báo lỗi kỹ thuật/câu hỏi từ học viên theo mức độ ưu tiên.
                    9. **Cộng đồng & Thông báo:** Kiểm duyệt bài viết cộng đồng và phát thông báo toàn hệ thống.

                    **IV. DOANH THU & HỆ THỐNG**
                    10. **Gói học & Giao dịch:** Cấu hình gói VIP và đối soát lịch sử thanh toán VietQR tự động.
                    11. **Kiểm duyệt AI, Dữ liệu, Người dùng & Cài đặt:** Theo dõi log tương tác AI, nhập/xuất dữ liệu, quản lý tài khoản và cấu hình hệ thống.

                    💡 *Bạn muốn hỏi sâu bước thao tác của khung nào (ví dụ: Reading, Ngân hàng câu hỏi, hay chức năng bên Học viên), cứ nhắn tiếp nhé!*""";
        }

        // Admin asking about general operations
        if (containsWholeTerm(norm, "phan hoi", "bao loi", "goi hoc", "giao dich", "du lieu", "kiem duyet ai")) {
            return """
                    ⚙️ **Hướng dẫn Các Khung Vận hành Chuyên sâu (Admin):**

                    - **Ngân hàng câu hỏi & Đề thi thử:** Lưu trữ 5.800 câu hỏi chuẩn ETS 2022–2024. Bạn có thể lọc theo Part (`PART_1`–`PART_7`), sửa đáp án, lời giải, bộ từ vựng từng câu và xuất bản thành bộ đề Full Test 200 câu cho học viên.
                    - **Phản hồi & Báo lỗi:** Mọi lỗi học viên gửi sẽ vào hàng đợi ưu tiên (`Thấp` -> `Khẩn cấp`). Khi bấm xem hoặc chuyển trạng thái xử lý, số thông báo chưa đọc trên Chuông và Sidebar sẽ tự giảm dần.
                    - **Gói học & Giao dịch:** Quản lý giá gói VIP và đối soát giao dịch VietQR đồng bộ tự động.
                    - **Kiểm duyệt AI & Dữ liệu:** Theo dõi log câu hỏi AI và quản lý các lô Import/Export dữ liệu quy mô lớn.""";
        }

        return null;
    }

    private static String generateStudentAndGeneralReply(String prompt, String norm, String effectiveNorm, boolean isAdmin) {
        // 1. Giao diện Sáng / Tối (Dark mode / Light mode)
        if (containsAnyPhrase(effectiveNorm, "che do toi", "dark mode", "giao dien toi", "mau den", "mau trang", "che do sang", "sang toi", "chinh sang", "bat che do toi")) {
            return """
                    🌓 **Hướng dẫn sử dụng Chế độ Sáng / Tối (Dark / Light Mode):**

                    1. **Cách chuyển đổi tức thì:**
                       - Nhấp vào biểu tượng **Mặt trăng / Mặt trời** trên thanh điều hướng góc trên màn hình (hoặc bấm vào menu ảnh đại diện cá nhân ở góc phải).
                       - Giao diện sẽ lập tức chuyển đổi mượt mà giữa tone Trắng (Light) và tone Tối bảo vệ mắt (Dark).

                    2. **Lợi ích nổi bật:**
                       - Giảm mỏi mắt khi ôn thi ban đêm; toàn bộ bài đọc, bài nghe, phòng thi và khung chat AI đều tự cân chỉnh độ tương phản rõ nét.""";
        }

        // 2. Chức năng Luyện Nghe (Listening & Dictation)
        if (containsWholeTerm(effectiveNorm, "chep chinh ta", "dictation", "luyen nghe", "listening", "part 1", "part 2", "part 3", "part 4", "toc do nghe", "shadowing", "nuot am", "noi am")) {
            return """
                    🎧 **Hướng dẫn Luyện Nghe & Chép Chính Tả (Dictation):**

                    Hệ thống hỗ trợ trọn bộ 4 phần Listening chuẩn ETS:
                    - **Part 1 (Mô tả tranh):** Quan sát hành động (`V-ing`), vị trí đồ vật và bẫy bị động (`being + V3`).
                    - **Part 2 (Hỏi & Đáp):** Phản xạ câu hỏi Wh-, Yes/No, câu hỏi đuôi và câu trả lời gián tiếp.
                    - **Part 3 & Part 4 (Hội thoại & Bài nói):** Đọc trước 3 câu hỏi và từ khóa trước khi băng phát.

                    ✍️ **Quy trình Chép Chính Tả (Dictation) 4 Bước:**
                    1. Nghe tổng quát lần 1 để nắm ngữ cảnh.
                    2. Nghe lại và gõ chính xác từng từ vào ô nhập liệu.
                    3. Bấm **Kiểm tra** để xem đối chiếu xanh/đỏ và phát hiện lỗi nuốt âm, nối âm.
                    4. Dùng nút tốc độ **0.75x / 1.0x / 1.25x**, phím **Space** (Play/Pause) và tua lại 5 giây để luyện nhuần nhuyễn.""";
        }

        // 3. Chức năng Luyện Đọc (Reading - Part 5, 6, 7)
        if (containsWholeTerm(effectiveNorm, "luyen doc", "lam bai luyen doc", "lam bai doc", "reading", "part 5", "part 6", "part 7", "tra tu", "so tu", "doc hieu", "nhap dup", "tra tu dien", "so tay cau sai", "huong dan doc", "cach lam bai doc")) {
            return """
                    📖 **Hướng dẫn Làm Bài Luyện Đọc TOEIC (Reading Part 5, 6, 7) Chuẩn Điểm Cao:**

                    ⏱️ **1. Phân bổ thời gian làm bài (Tổng 75 phút):**
                    - **Part 5 (30 câu):** Tối đa **10 – 12 phút** (20–25 giây/câu).
                    - **Part 6 (16 câu):** Tối đa **8 – 10 phút** (~30 giây/câu).
                    - **Part 7 (54 câu):** Dành trọn **50 – 55 phút** cho đoạn đơn, đôi, ba.

                    🎯 **2. Chiến thuật làm bài từng phần:**
                    - **Part 5:** Nhìn 4 đáp án trước — nếu cùng gốc từ thì xét từ loại trước/sau chỗ trống; nếu khác nghĩa hoàn toàn thì dịch cụm chính quanh chỗ trống.
                    - **Part 6:** Đọc câu liền trước & liền sau chỗ trống; chú ý liên từ logic (*However, Therefore, In addition*) với câu điền cả câu.
                    - **Part 7:** Áp dụng Skimming & Scanning tìm tên riêng, ngày giờ, số liệu và cảnh giác **Paraphrasing** (từ đồng nghĩa).

                    🛠️ **3. Công cụ hỗ trợ ngay trên web:**
                    1. Lọc bài theo bộ ETS 2022–2024 hoặc theo mức điểm mục tiêu.
                    2. **Nhấp đúp chuột** vào bất kỳ từ nào để tra nghĩa, phiên âm IPA và phát âm ngay.
                    3. Bấm dấu `(+)` để lưu vào Sổ từ vựng và dùng nút **Làm lại câu sai** sau khi nộp bài.""";
        }

        // 4. Từ Vựng & Game Center
        if (containsWholeTerm(effectiveNorm, "tu vung", "vocab", "flashcard", "game", "tro choi", "srs", "lap lai ngat quang", "ghep the", "dua top", "so tu ca nhan", "bang xep hang")) {
            return """
                    🗂️ **Hướng dẫn Kho Từ Vựng & Game Center:**

                    1. **Flashcard SRS (Lặp lại ngắt quãng):** Tự động nhắc ôn từ đúng thời điểm sắp quên (chu kỳ **1 -> 3 -> 7 -> 30 ngày**), kèm IPA, ví dụ song ngữ và phát âm chuẩn.
                    2. **Game Center 5 chế độ:** Ghép thẻ, Trắc nghiệm phản xạ, Gõ từ nhanh, Điền khuyết ngữ cảnh và Đua Top Bảng xếp hạng XP.
                    3. **Sổ từ cá nhân:** Lưu từ khó gặp khi luyện Đọc/Nghe vào bộ riêng để ôn tập hàng ngày.""";
        }

        // 5. Ngữ pháp tổng quát
        if (containsWholeTerm(effectiveNorm, "ngu phap", "grammar")) {
            return """
                    📚 **Kiến thức Ngữ Pháp Trọng Điểm TOEIC:**

                    1. **Hiện Tại Hoàn Thành vs. Quá Khứ Đơn:**
                       - **Quá khứ đơn (`S + V2/ed`):** Hành động đã chấm dứt tại thời điểm xác định (`yesterday`, `ago`, `last...`, `in 2023`).
                       - **Hiện tại hoàn thành (`S + have/has + V3/ed`):** Kéo dài đến hiện tại hoặc còn kết quả (`since`, `for`, `already`, `yet`, `recently`).
                    2. **Cấu trúc hay thi:**
                       - **Phủ định động từ thường:** Phải mượn `do/does/did + not + V0` (như `I don't know`).
                       - **Mệnh đề quan hệ rút gọn:** Chủ động dùng `V-ing`, bị động dùng `V3/ed`.
                       - **Liên từ vs. Giới từ:** `Although/Because` (+ Mệnh đề S + V) khác với `Despite/Because of/Due to` (+ Cụm danh từ / V-ing).

                    💡 Vào mục **Ngữ pháp** trên thanh điều hướng để luyện từng chuyên đề kèm bài tập có giải thích chi tiết nhé!""";
        }

        // 6. Thi thử Mock Test
        if (containsAnyPhrase(effectiveNorm, "thi thu", "mock test", "full test", "de thi", "cham diem", "wpm", "120 phut", "200 cau", "dong ho dem nguoc")) {
            return """
                    🎯 **Hướng dẫn Phòng Thi Thử (Mock Tests - 120 phút):**

                    1. **Cấu trúc chuẩn ETS 200 câu:** 100 câu Listening (45 phút) + 100 câu Reading (75 phút) với đồng hồ đếm ngược và bảng chuyển câu nhanh.
                    2. **Đánh giá chuyên sâu sau nộp bài:** Tự động quy đổi điểm TOEIC (10–990), đo tốc độ đọc **WPM**, và vẽ biểu đồ Radar chỉ rõ Part yếu để luyện bù ngay.""";
        }

        // 7. Gói học & VIP VietQR
        if (containsAnyPhrase(effectiveNorm, "goi hoc", "vip", "thanh toan", "nang cap", "chuyen khoan", "vietqr", "hoc phi", "mo khoa", "qr code")) {
            return """
                    💳 **Hướng dẫn Nâng cấp Gói VIP & Thanh toán tự động VietQR:**

                    1. **Quyền lợi VIP:** Mở khóa không giới hạn kho đề ETS 2022–2024, luyện nghe Dictation, tra từ điển và phân tích AI chuyên sâu.
                    2. **Kích hoạt tự động trong 30 giây:** Bấm nút **Nâng cấp** -> Chọn gói -> Quét mã **VietQR** đúng số tiền & nội dung chuyển khoản -> Hệ thống tự động kích hoạt ngay mà không cần gửi biên lai.""";
        }

        // 8. Báo lỗi / Hỗ trợ / Thông báo / Cộng đồng / Hồ sơ
        if (containsAnyPhrase(effectiveNorm, "bao loi", "phan hoi", "gui ho tro", "lien he admin", "nhan tin cho admin", "thong bao", "cong dong", "muc tieu ca nhan", "doi mat khau", "quen mat khau")) {
            return """
                    💬 **Hướng dẫn Hỗ trợ, Báo lỗi & Tài khoản Học viên:**

                    - **Gửi Phản hồi & Báo lỗi:** Nhấn nút **Báo lỗi / Góp ý** (hoặc vào trang **Thông báo** → nút *Gửi phản hồi*) để gửi lỗi câu hỏi/âm thanh/giao diện. Khi Admin trả lời, bạn sẽ nhận thông báo ngay trên thanh điều hướng.
                    - **Hỗ trợ trực tiếp & Cộng đồng:** Chuyển sang tab **Thảo luận** để hỏi bài cùng bạn học, hoặc tab **Hỗ trợ** ngay trong khung chat này để nhắn tin cho Admin.
                    - **Mục tiêu & Tài khoản:** Bấm vào ảnh đại diện góc trên phải → **Thông tin cá nhân & Mục tiêu** để điều chỉnh điểm mục tiêu hoặc ngày thi.""";
        }

        // 9. Dashboard & Streak (CHỈ kích hoạt khi người dùng thật sự hỏi về tổng quan / dashboard / streak / biểu đồ)
        if (containsWholeTerm(effectiveNorm, "tong quan", "dashboard", "streak", "chuoi ngay hoc", "bieu do", "trang chu", "lo trinh hoc")) {
            return """
                    📊 **Hướng dẫn Trang Tổng Quan Học Tập:**

                    - **Streak:** Duy trì mỗi ngày hoàn thành ít nhất 1 bài học để giữ ngọn lửa chuỗi ngày học.
                    - **Mục tiêu & Biểu đồ:** Đặt band điểm mục tiêu (ví dụ 650+) và theo dõi phân bổ thời gian Nghe/Đọc/Từ vựng hàng tuần.""";
        }

        // 10. Lộ trình tăng điểm TOEIC (require explicit TOEIC/exam/band context so generic numbers don't mismatch)
        boolean asksRoadmapOrScore = containsAnyPhrase(effectiveNorm,
                "meo thi", "bi quyet", "chien thuoc", "kinh nghiem thi", "lo trinh", "mat goc", "nang diem", "tang diem")
                || (containsWholeTerm(effectiveNorm, "toeic", "diem", "band", "muc tieu")
                        && containsWholeTerm(effectiveNorm, "450", "500", "550", "650", "750", "800", "900"));
        if (asksRoadmapOrScore) {
            return """
                    🚀 **Lộ trình Tăng Điểm & Mẹo Làm Bài TOEIC:**

                    1. **Tuần 1–3 (Listening Part 3 & 4):** Luyện Dictation 30 phút/ngày để bắt từ khóa & nhận diện Paraphrase.
                    2. **Tuần 4–6 (Reading Part 5 & 6):** Làm Part 5 dưới 12 phút; nắm chắc từ loại, thì và liên từ.
                    3. **Tuần 7–8 (Reading Part 7 & Full Test):** Đọc câu hỏi trước khi quét bài, luyện bộ đề 120 phút để tối ưu sức bền.""";
        }

        // 11. Sức khỏe & Thuốc
        if (containsWholeTerm(effectiveNorm, "suc khoe", "thuoc", "paracetamol", "panadol", "efferalgan", "ibuprofen", "oresol", "cam cum", "dau dau", "dau bung", "sot", "dinh duong", "vitamin", "ngu du", "met moi", "uong thuoc", "burnout")) {
            return """
                    🩺 **Kiến thức Sức khỏe & Lưu ý Dùng Thuốc An Toàn:**

                    1. **Thuốc thông dụng:**
                       - **Paracetamol (500–1000mg/lần):** Hạ sốt, giảm đau; cách nhau 4–6 giờ, không quá 3000mg/ngày.
                       - **Ibuprofen:** Giảm đau/kháng viêm; uống **sau ăn no** để tránh kích ứng dạ dày.
                       - **Oresol:** Bù điện giải khi sốt/mất nước; pha đúng tỷ lệ hướng dẫn trên gói.
                    2. **Giữ sức mùa thi:** Ngủ đủ 7–8 tiếng, uống 1.5–2 lít nước/ngày, giải lao 15 phút giữa các ca học.

                    ⚠️ *Thông tin chỉ mang tính tham khảo; nếu triệu chứng kéo dài, hãy hỏi ý kiến bác sĩ hoặc dược sĩ.*""";
        }

        // 12. Phương pháp học
        if (containsAnyPhrase(effectiveNorm, "hoc tap", "tren truong", "pomodoro", "feynman", "active recall", "quan ly thoi gian", "tap trung", "phuong phap hoc", "thi cu", "on thi")) {
            return """
                    🎓 **3 Phương pháp Học tập Hiệu quả:**

                    1. **Pomodoro (25/5):** Tập trung sâu 25 phút rồi nghỉ 5 phút.
                    2. **Feynman:** Tự giải thích lại kiến thức bằng ngôn ngữ đơn giản để phát hiện chỗ hổng.
                    3. **Active Recall:** Gấp tài liệu lại và tự kiểm tra, làm trắc nghiệm ngay sau khi học.""";
        }

        // 13. Bóng đá (word boundaries prevent "music" -> "mu" or "C100" -> "c1")
        if (containsWholeTerm(effectiveNorm, "bong da", "the thao", "ngoai hang anh", "premier league", "champions league", "world cup", "euro", "messi", "ronaldo", "real madrid", "arsenal", "viet vi", "offside", "var")) {
            return """
                    ⚽ **Kiến thức Bóng đá & Luật Việt vị (Offside):**

                    - **Luật việt vị:** Cầu thủ ở vị trí việt vị khi bất kỳ bộ phận nào có thể ghi bàn (trừ tay) đứng gần đường biên ngang đối phương hơn cả bóng và **cầu thủ phòng ngự áp chót** ở thời điểm đồng đội chuyền bóng, đồng thời tham gia vào tình huống bóng.
                    - **Chiến thuật Gegenpressing:** Pressing tầm cao ngay khi vừa mất bóng để đoạt lại bóng trong vài giây.""";
        }

        // 14. Ăn uống
        if (containsAnyPhrase(effectiveNorm, "doi bung", "doi qua", "an gi", "an uong", "mon an", "an sang", "an trua", "an toi", "an dem", "an vat", "am thuc", "thuc don")) {
            return """
                    🍲 **Gợi ý Món Ngon & Dinh Dưỡng Tỉnh Táo:**

                    - **Nhanh gọn:** Bánh mì ốp la/thịt, yến mạch sữa ấm, sữa chua chuối.
                    - **No lâu:** Phở bò/gà, bún chả, cơm tấm, hủ tiếu.
                    - **Học khuya sau 22h:** Ưu tiên chuối chín, sữa ấm hoặc hạt (óc chó, hạnh nhân), tránh đồ chiên nhiều dầu mỡ.""";
        }

        // 15. Chính trị & Pháp luật
        if (containsWholeTerm(effectiveNorm, "chinh tri", "phap luat", "hien phap", "quoc hoi", "chinh phu", "toa an", "nha nuoc", "quyen cong dan", "asean", "lien hop quoc")) {
            return """
                    ⚖️ **Kiến thức Chính trị & Pháp luật:**

                    - **Bộ máy Nhà nước Việt Nam:** Quốc hội (cơ quan quyền lực nhà nước cao nhất, lập pháp), Chủ tịch nước (đứng đầu Nhà nước), Chính phủ (hành pháp), Tòa án nhân dân & Viện kiểm sát (tư pháp).
                    - **Nguyên tắc:** Sống và làm việc theo Hiến pháp và pháp luật; mọi công dân bình đẳng trước pháp luật.""";
        }

        // 16. Định hướng ngành học & CV
        if (containsWholeTerm(effectiveNorm, "giao duc", "dai hoc", "chon nganh", "nganh hoc", "hoc bong", "du hoc", "tuyen sinh", "xin viec", "ky nang mem", "cv")) {
            return """
                    🎓 **Định hướng Ngành học & Chuẩn bị CV:**

                    - **Mô hình IKIGAI:** Kết hợp điều bạn thích + thế mạnh bản thân + nhu cầu xã hội + thu nhập bền vững.
                    - **Lợi thế hồ sơ:** Duy trì GPA tốt, chứng chỉ ngoại ngữ chuẩn quốc tế (**TOEIC 750+**) và dự án thực tế / kỹ năng làm việc nhóm.""";
        }

        // 17. Tài chính
        if (containsWholeTerm(effectiveNorm, "tai chinh", "kinh te", "tiet kiem", "lam phat", "lai suat", "50 30 20", "503020", "quy khan cap", "dau tu", "ngan sach", "gdp")) {
            return """
                    💰 **Quản lý Tài chính Cá nhân (Quy tắc 50 / 30 / 20):**

                    - **50% Thiết yếu:** Tiền nhà, ăn uống cơ bản, đi lại, học phí.
                    - **30% Mong muốn:** Giải trí, cafe, mua sắm cá nhân.
                    - **20% Tiết kiệm & Đầu tư:** Xây dựng quỹ khẩn cấp (3–6 tháng sinh hoạt) và tận dụng sức mạnh **lãi suất kép** dài hạn.""";
        }

        // 18. Lời chào
        if (isPureGreeting(norm) || containsWholeTerm(norm, "ban la ai", "ten gi", "tro ly", "ai toan nang")) {
            return isAdmin ? adminWelcomeReply() : studentWelcomeReply();
        }

        return synthesizeCustomResponse(prompt.trim(), norm, isAdmin);
    }

    private static String adminWelcomeReply() {
        return """
                👋 **Xin chào Quản trị viên!**

                Mình là **Trợ lý AI Toàn Năng (Chế độ Admin)**. Mình có thể hỗ trợ bạn:
                1. 🛠️ **Hướng dẫn từng khung trong Admin Workspace:** Bảng điều khiển, Từ vựng, Ngữ pháp, Listening, Reading (Import/tách Part/lọc từ), Ngân hàng câu hỏi, Đề thi thử, Báo lỗi, Người dùng, Doanh thu & Cài đặt.
                2. 👤 **Kiểm tra trải nghiệm phía Học viên:** Giải thích các tính năng Luyện Đọc, Nghe chép chính tả, SRS, Thi thử 120 phút, VietQR...
                3. 📚 **Giải đáp chuyên môn & đời sống:** Giải thích ngữ pháp, từ vựng tiếng Anh, câu hỏi TOEIC hoặc kiến thức tổng hợp — và lưu lại đầy đủ trong **Lịch sử chat**!

                Bạn muốn hỏi nội dung nào?""";
    }

    private static String studentWelcomeReply() {
        return """
                👋 **Xin chào bạn!**

                Mình là **Trợ lý Toàn Năng TOEIC AI**. Mình sẵn sàng hỗ trợ bạn 24/7:
                1. 🎯 **Hướng dẫn tính năng học tập:** Luyện đọc Part 5–7, tra từ nhấp đúp, Nghe chép chính tả, Flashcard SRS, Game đua top, Thi thử 120 phút, VIP VietQR...
                2. 📚 **Chinh phục TOEIC:** Giải thích ngữ pháp, phân biệt cấu trúc câu, dịch nghĩa, mẹo làm bài và lộ trình tăng điểm.
                3. 🌍 **Kiến thức tổng hợp:** Sức khỏe, học tập, tài chính, thể thao, đời sống...

                Bạn cứ đặt câu hỏi bất kỳ chủ đề nào nhé!""";
    }

    private static String synthesizeCustomResponse(String prompt, String norm, boolean isAdmin) {
        StringBuilder sb = new StringBuilder();
        sb.append("✨ **Phản hồi từ Trợ lý TOEIC AI:**\n\n");
        sb.append("Về câu hỏi: *\"").append(prompt).append("\"*\n\n");

        if (isEnglishLanguageOrQuestionPrompt(prompt, norm)
                || containsWholeTerm(norm, "tieng anh", "english", "dich", "nghia", "cau nay", "tu nay")) {
            sb.append("🔍 **Gợi ý Phân tích Ngôn ngữ & Ngữ pháp:**\n");
            sb.append("- Hệ thống AI ngoài hiện tạm thời chưa phản hồi kịp nên mình đang trả lời ở chế độ dự phòng.\n");
            sb.append("- Hãy kiểm tra từ loại (`Danh / Động / Tính / Trạng từ`), thì động từ, và xem động từ chính là `to be` hay **động từ thường** (phủ định phải mượn `do/does/did + not + V0`).\n");
            sb.append("- Bạn có thể hỏi cụ thể dạng: *\"Phân biệt X và Y\"*, *\"Tại sao dùng X mà không dùng Y\"*, hoặc bấm gửi lại sau vài giây để AI phân tích sâu toàn văn câu nhé!\n");
        } else if (isAdmin && containsWholeTerm(norm, "admin", "quan tri", "khung", "import", "du lieu", "reading", "listening", "grammar")) {
            sb.append("🛠️ **Gợi ý Thao tác Admin:**\n");
            sb.append("- Bạn có thể hỏi cụ thể tên khung (ví dụ: *\"Khung Reading import thế nào\"*, *\"Đề thi thử 7 Part\"*, *\"Quản lý người dùng\"*, hoặc *\"Chức năng bên học viên\"*) để mình liệt kê chi tiết từng bước thực hiện.\n");
        } else {
            sb.append("💡 **Mình chưa nhận diện đủ chi tiết chủ đề của câu hỏi này (hoặc AI mở rộng đang tạm gián đoạn):**\n");
            sb.append("- Bạn có thể viết rõ thêm câu tiếng Anh / ngữ cảnh cần giải đáp (ví dụ: *\"Tại sao câu '...' dùng ...\"*, *\"Hướng dẫn luyện nghe Part 3\"*, *\"Cách dùng Flashcard SRS\"*) để mình trả lời chính xác đúng ý bạn ngay nhé!\n");
        }
        return sb.toString();
    }

    /** Matches whole-word / whole-phrase boundaries on normalized lowercase space-separated text. */
    static boolean containsWholeTerm(String normalizedText, String... terms) {
        if (normalizedText == null || normalizedText.isEmpty()) return false;
        String padded = " " + normalizedText + " ";
        for (String term : terms) {
            String t = term == null ? "" : term.trim();
            if (!t.isEmpty() && padded.contains(" " + t + " ")) {
                return true;
            }
        }
        return false;
    }

    /** Matches substring phrases (suitable for multi-word Vietnamese phrases without false short-word collisions). */
    private static boolean containsAnyPhrase(String normalizedText, String... phrases) {
        if (normalizedText == null || normalizedText.isEmpty()) return false;
        for (String phrase : phrases) {
            if (phrase != null && !phrase.isEmpty() && normalizedText.contains(phrase)) {
                return true;
            }
        }
        return false;
    }
}
