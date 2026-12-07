package com.toeic.ai.toeic_api.chat;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class BuiltInAssistantEngine {

    private static final Pattern DIACRITICS_PATTERN = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9\\s]");
    private static final Pattern MULTI_SPACES = Pattern.compile("\\s+");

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

        boolean innocentSupportRequest = containsAny(norm,
                "nhan tin cho admin", "nhan tin voi admin", "gui tin cho admin",
                "bao loi cho admin", "gui bao loi", "lien he admin", "ho tro admin");
        if (innocentSupportRequest && !containsAny(norm, "chuc nang", "tinh nang", "khung", "bang dieu khien", "quan tri", "du lieu", "he thong")) {
            return false;
        }

        if (containsAny(norm,
                "chuc nang admin", "chuc nang ben admin", "tinh nang admin", "tinh nang ben admin",
                "ben admin co gi", "trang admin", "khung admin", "khung ben trong admin",
                "bang dieu khien admin", "quan tri vien lam gi", "quyen admin", "giao dien admin",
                "admin workspace", "kiem duyet ai", "quan ly goi hoc", "doanh thu he thong",
                "quan ly giao dich", "ngan hang cau hoi admin", "import du lieu", "du lieu he thong",
                "co so du lieu", "database", "sql", "schema", "api noi bo", "api admin",
                "ma nguon", "mat khau admin", "tai khoan admin", "danh sach hoc vien", "phan quyen")) {
            return true;
        }

        boolean mentionsAdmin = containsAny(norm, "admin", "quan tri", "quan ly he thong");
        boolean asksInternalCapability = containsAny(norm,
                "co chuc nang", "cac chuc nang", "cac khung", "gom nhung gi", "co gi",
                "lam gi", "tac dung gi", "hoat dong sao", "cach dung", "huong dan",
                "xem duoc gi", "quan ly", "xuat du lieu", "nhap du lieu");

        return mentionsAdmin && asksInternalCapability && !innocentSupportRequest;
    }

    /**
     * Determines whether the current turn is an explicit guide / quick-starter that can be served immediately.
     * Specific TOEIC questions and multi-turn follow-ups are routed to the LLM when available, falling back here.
     */
    public static boolean canHandleImmediately(String prompt, boolean isAdmin, int turnCount) {
        if (prompt == null || prompt.isBlank()) return true;
        String norm = normalize(prompt);

        if (!isAdmin && isAdminRestrictedQuery(prompt)) {
            return true;
        }

        // Exact Quick Starters & explicit platform overview queries
        if (containsAny(norm,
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
        if (turnCount <= 1 && containsAny(norm, "xin chao", "hello", "hey", "ban la ai", "ten gi")) {
            return true;
        }

        // Do not hijack multi-turn follow-ups or specific English/TOEIC questions
        if (turnCount > 1 || isSpecificFollowUp(norm)) {
            return false;
        }

        return containsAny(norm,
                "huong dan su dung web", "huong dan dung web", "chuc nang cua web",
                "che do toi", "dark mode", "nang cap vip", "vietqr");
    }

    private static boolean isAdminWorkspaceQuestion(String norm) {
        return containsAny(norm,
                "admin", "quan tri", "bang dieu khien", "lo nhap du lieu", "kiem duyet ai",
                "phan hoi bao loi", "hang doi ho tro", "goi hoc", "giao dich",
                "import hang loat", "ngan hang cau hoi", "du lieu", "quyen nguoi dung",
                "ben nguoi dung co", "chuc nang nguoi dung", "chuc nang hoc vien");
    }

    private static boolean isSpecificFollowUp(String norm) {
        return containsAny(norm,
                "tai sao", "vi sao", "nghia la gi", "nghia gi", "dich", "giai thich cau",
                "cu the hon", "noi ro hon", "chi tiet hon", "tiep theo", "con phan",
                "phan do", "buoc nay", "buoc 1", "buoc 2", "buoc 3", "buoc 4", "ví du", "vi du",
                "phan biet", "khac nhau");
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

        // If user asks a short follow-up, combine topic context from previous turns
        String effectiveNorm = norm;
        if (isSpecificFollowUp(norm) && messages.size() > 1) {
            StringBuilder historyTopic = new StringBuilder();
            for (int i = Math.max(0, messages.size() - 4); i < messages.size() - 1; i++) {
                historyTopic.append(' ').append(normalize(messages.get(i).content()));
            }
            effectiveNorm = norm + " " + historyTopic;
        }

        if (isAdmin) {
            String adminSpecific = matchAdminReplies(norm, effectiveNorm);
            if (adminSpecific != null) {
                return adminSpecific;
            }
        }

        return generateStudentAndGeneralReply(lastPrompt, norm, effectiveNorm, isAdmin);
    }

    private static String matchAdminReplies(String norm, String effectiveNorm) {
        // Admin asking about Reading import / card management
        if (containsAny(norm, "reading", "import reading", "nhap reading", "tach part", "part 5 6 7")
                && containsAny(effectiveNorm, "admin", "import", "them tat ca", "xuat ban", "tu vung", "khung")) {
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

        // Admin asking specifically about Dashboard / Overview
        if (containsAny(norm, "bang dieu khien", "tong quan van hanh", "luot lam bai", "hang doi ho tro", "nhap du lieu gan day")
                && containsAny(effectiveNorm, "admin", "khung", "tac dung", "lam gi", "chuc nang", "xem")) {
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
        if (containsAny(norm, "ben nguoi dung", "chuc nang nguoi dung", "chuc nang hoc vien", "phai hoc vien", "hoc vien co gi")) {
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
        if (containsAny(norm, "cac chuc nang", "chuc nang admin", "cac khung", "khung ben trong admin", "toan bo admin", "huong dan admin", "admin co gi", "quan tri co gi")) {
            return """
                    🛠️ **Hướng dẫn Tuần tự Toàn bộ Các Khung Chức năng Trong Admin Workspace:**

                    **I. TỔNG QUAN**
                    1. **Bảng điều khiển (`/admin/overview`):** Giám sát sức khỏe API/DB, 4 chỉ số KPI, biểu đồ **Số lượt học viên làm bài (7/30 ngày)**, Hàng đợi hỗ trợ & Lịch sử nhập dữ liệu.

                    **II. QUẢN LÝ NỘI DUNG (Đồng bộ trực tiếp sang Học viên)**
                    2. **Từ vựng:** Quản lý kho 4.000+ từ vựng theo chủ đề & cấp độ (IPA, nghĩa, ví dụ) cho Flashcard SRS & Game.
                    3. **Ngữ pháp:** Tạo/sửa 25+ chuyên đề ngữ pháp, quy tắc công thức, bẫy đề và gán câu hỏi thực hành.
                    4. **Listening:** Quản lý bài nghe Part 1–4, audio, ảnh, transcript song ngữ và bài chép chính tả Dictation.
                    5. **Reading:** Tạo bài đọc Part 5–7, **Import hàng loạt** (JSON/Excel/CSV), tự tách Part, bóc tách & gắn khớp từ vựng từng câu, xuất bản ngay cho học viên.
                    6. **Ngân hàng câu hỏi:** Kho 5.800+ câu hỏi TOEIC ETS 2022–2024; lọc theo Part/mức điểm/trạng thái, chỉnh đáp án & lời giải chi tiết.
                    7. **Đề thi thử:** Ghép & xuất bản bộ Full Test 200 câu để học viên thi 120 phút.

                    **III. CHĂM SÓC HỌC VIÊN**
                    8. **Phản hồi & Báo lỗi:** Xử lý báo lỗi kỹ thuật/câu hỏi từ học viên theo mức độ ưu tiên.
                    9. **Cộng đồng & Thông báo:** Kiểm duyệt bài viết cộng đồng và phát thông báo toàn hệ thống.

                    **IV. DOANH THU & HỆ THỐNG**
                    10. **Gói học & Giao dịch:** Cấu hình gói VIP và đối soát lịch sử thanh toán VietQR tự động.
                    11. **Kiểm duyệt AI, Dữ liệu & Cài đặt:** Theo dõi log tương tác AI, nhập/xuất dữ liệu và cấu hình giới hạn hệ thống.

                    💡 *Bạn muốn hỏi sâu bước thao tác của khung nào (ví dụ: Reading, Ngân hàng câu hỏi, hay chức năng bên Học viên), cứ nhắn tiếp nhé!*""";
        }

        // Admin asking about Question Bank / Mock Tests / Reports / Revenue / Grammar / Vocab
        if (containsAny(norm, "ngan hang cau hoi", "de thi thu", "phan hoi", "bao loi", "goi hoc", "giao dich", "du lieu", "kiem duyet ai")) {
            return """
                    ⚙️ **Hướng dẫn Các Khung Vận hành Chuyên sâu (Admin):**

                    - **Ngân hàng câu hỏi & Đề thi thử:** Lưu trữ 5.800 câu hỏi chuẩn ETS 2022–2024. Bạn có thể lọc theo Part (`PART_1`–`PART_7`), sửa đáp án, lời giải, bộ từ vựng từng câu và xuất bản thành bộ đề Full Test 200 câu cho học viên.
                    - **Phản hồi & Báo lỗi:** Mọi lỗi học viên gửi sẽ vào hàng đợi ưu tiên (`Thấp` -> `Khẩn cấp`). Khi chuyển trạng thái sang **Đã xử lý**, số báo cáo mở trên Bảng điều khiển sẽ tự giảm tương ứng.
                    - **Gói học & Giao dịch:** Quản lý giá gói VIP và đối soát giao dịch VietQR đồng bộ tự động.
                    - **Kiểm duyệt AI & Dữ liệu:** Theo dõi log câu hỏi AI và quản lý các lô Import/Export dữ liệu quy mô lớn.""";
        }

        return null;
    }

    private static String generateStudentAndGeneralReply(String prompt, String norm, String effectiveNorm, boolean isAdmin) {
        // 1. Giao diện Sáng / Tối (Dark mode / Light mode)
        if (containsAny(effectiveNorm, "che do toi", "dark mode", "giao dien toi", "mau den", "mau trang", "che do sang", "sang toi", "chinh sang", "bat che do toi")) {
            return """
                    🌓 **Hướng dẫn sử dụng Chế độ Sáng / Tối (Dark / Light Mode):**

                    1. **Cách chuyển đổi tức thì:**
                       - Nhấp vào biểu tượng **Mặt trăng / Mặt trời** trên thanh điều hướng góc trên màn hình (hoặc bấm vào menu ảnh đại diện cá nhân ở góc phải).
                       - Giao diện sẽ lập tức chuyển đổi mượt mà giữa tone Trắng (Light) và tone Tối bảo vệ mắt (Dark).

                    2. **Lợi ích nổi bật:**
                       - Giảm mỏi mắt khi ôn thi ban đêm; toàn bộ bài đọc, bài nghe, phòng thi và khung chat AI đều tự cân chỉnh độ tương phản rõ nét.""";
        }

        // 2. Chức năng Luyện Nghe (Listening & Dictation)
        if (containsAny(effectiveNorm, "chep chinh ta", "dictation", "luyen nghe", "listening", "part 1", "part 2", "part 3", "part 4", "toc do nghe", "shadowing", "nuot am", "noi am", "audio")) {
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
        if (containsAny(effectiveNorm, "luyen doc", "lam bai luyen doc", "lam bai doc", "reading", "part 5", "part 6", "part 7", "tra tu", "so tu", "dien tu", "doc hieu", "nhap dup", "tra tu dien", "so tay cau sai", "huong dan doc", "cach lam bai doc")) {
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
        if (containsAny(effectiveNorm, "tu vung", "vocab", "flashcard", "game", "tro choi", "srs", "lap lai ngat quang", "ghep the", "dua top", "so tu ca nhan", "bang xep hang")) {
            return """
                    🗂️ **Hướng dẫn Kho Từ Vựng & Game Center:**

                    1. **Flashcard SRS (Lặp lại ngắt quãng):** Tự động nhắc ôn từ đúng thời điểm sắp quên (chu kỳ **1 -> 3 -> 7 -> 30 ngày**), kèm IPA, ví dụ song ngữ và phát âm chuẩn.
                    2. **Game Center 5 chế độ:** Ghép thẻ, Trắc nghiệm phản xạ, Gõ từ nhanh, Điền khuyết ngữ cảnh và Đua Top Bảng xếp hạng XP.
                    3. **Sổ từ cá nhân:** Lưu từ khó gặp khi luyện Đọc/Nghe vào bộ riêng để ôn tập hàng ngày.""";
        }

        // 5. Ngữ pháp
        if (containsAny(effectiveNorm, "hien tai hoan thanh", "qua khu don", "hien tai don", "tuong lai don", "ngu phap", "grammar", "thi dong tu", "menh de quan he", "cau bi dong", "cau dieu kien", "lien tu", "gioi tu", "dao ngu", "although", "despite", "because")) {
            return """
                    📚 **Kiến thức Ngữ Pháp Trọng Điểm TOEIC:**

                    1. **Hiện Tại Hoàn Thành vs. Quá Khứ Đơn:**
                       - **Quá khứ đơn (`S + V2/ed`):** Hành động đã chấm dứt tại thời điểm xác định (`yesterday`, `ago`, `last...`, `in 2023`).
                       - **Hiện tại hoàn thành (`S + have/has + V3/ed`):** Kéo dài đến hiện tại hoặc còn kết quả (`since`, `for`, `already`, `yet`, `recently`).
                    2. **Cấu trúc hay thi:**
                       - **Mệnh đề quan hệ rút gọn:** Chủ động dùng `V-ing`, bị động dùng `V3/ed`.
                       - **Liên từ vs. Giới từ:** `Although/Because` (+ Mệnh đề S + V) khác với `Despite/Because of/Due to` (+ Cụm danh từ / V-ing).

                    💡 Vào mục **Ngữ pháp** trên thanh điều hướng để luyện từng chuyên đề kèm bài tập có giải thích chi tiết nhé!""";
        }

        // 6. Thi thử Mock Test
        if (containsAny(effectiveNorm, "thi thu", "mock test", "full test", "de thi", "cham diem", "wpm", "120 phut", "200 cau", "dong ho dem nguoc")) {
            return """
                    🎯 **Hướng dẫn Phòng Thi Thử (Mock Tests - 120 phút):**

                    1. **Cấu trúc chuẩn ETS 200 câu:** 100 câu Listening (45 phút) + 100 câu Reading (75 phút) với đồng hồ đếm ngược và bảng chuyển câu nhanh.
                    2. **Đánh giá chuyên sâu sau nộp bài:** Tự động quy đổi điểm TOEIC (10–990), đo tốc độ đọc **WPM**, và vẽ biểu đồ Radar chỉ rõ Part yếu để luyện bù ngay.""";
        }

        // 7. Gói học & VIP VietQR
        if (containsAny(effectiveNorm, "goi hoc", "vip", "thanh toan", "nang cap", "chuyen khoan", "vietqr", "hoc phi", "mo khoa", "qr code")) {
            return """
                    💳 **Hướng dẫn Nâng cấp Gói VIP & Thanh toán tự động VietQR:**

                    1. **Quyền lợi VIP:** Mở khóa không giới hạn kho đề ETS 2022–2024, luyện nghe Dictation, tra từ điển và phân tích AI chuyên sâu.
                    2. **Kích hoạt tự động trong 30 giây:** Bấm nút **Nâng cấp** -> Chọn gói -> Quét mã **VietQR** đúng số tiền & nội dung chuyển khoản -> Hệ thống tự động kích hoạt ngay mà không cần gửi biên lai.""";
        }

        // 8. Dashboard & Streak
        if (containsAny(effectiveNorm, "tong quan", "dashboard", "streak", "muc tieu", "tien do", "chuoi ngay hoc", "bieu do", "trang chu")) {
            return """
                    📊 **Hướng dẫn Trang Tổng Quan Học Tập:**

                    - **Streak:** Duy trì mỗi ngày hoàn thành ít nhất 1 bài học để giữ ngọn lửa chuỗi ngày học.
                    - **Mục tiêu & Biểu đồ:** Đặt band điểm mục tiêu (ví dụ 650+) và theo dõi phân bổ thời gian Nghe/Đọc/Từ vựng hàng tuần.""";
        }

        // 9. Lộ trình tăng điểm
        if (containsAny(effectiveNorm, "meo thi", "bi quyet", "chien thuoc", "tips", "kinh nghiem thi", "lo trinh", "mat goc", "nang diem", "tang diem", "500 len 750", "450", "500", "650", "750", "800", "900")) {
            return """
                    🚀 **Lộ trình Tăng Điểm & Mẹo Làm Bài TOEIC:**

                    1. **Tuần 1–3 (Listening Part 3 & 4):** Luyện Dictation 30 phút/ngày để bắt từ khóa & nhận diện Paraphrase.
                    2. **Tuần 4–6 (Reading Part 5 & 6):** Làm Part 5 dưới 12 phút; nắm chắc từ loại, thì và liên từ.
                    3. **Tuần 7–8 (Reading Part 7 & Full Test):** Đọc câu hỏi trước khi quét bài, luyện bộ đề 120 phút để tối ưu sức bền.""";
        }

        // 10. Sức khỏe & Thuốc
        if (containsAny(effectiveNorm, "suc khoe", "thuoc", "paracetamol", "panadol", "efferalgan", "ibuprofen", "oresol", "cam cum", "dau dau", "dau bung", "sot", "dinh duong", "vitamin", "ngu du", "met moi", "uong thuoc")) {
            return """
                    🩺 **Kiến thức Sức khỏe & Lưu ý Dùng Thuốc An Toàn:**

                    1. **Thuốc thông dụng:**
                       - **Paracetamol (500–1000mg/lần):** Hạ sốt, giảm đau; cách nhau 4–6 giờ, không quá 3000mg/ngày.
                       - **Ibuprofen:** Giảm đau/kháng viêm; uống **sau ăn no** để tránh kích ứng dạ dày.
                       - **Oresol:** Bù điện giải khi sốt/mất nước; pha đúng tỷ lệ hướng dẫn trên gói.
                    2. **Giữ sức mùa thi:** Ngủ đủ 7–8 tiếng, uống 1.5–2 lít nước/ngày, giải lao 15 phút giữa các ca học.

                    ⚠️ *Thông tin chỉ mang tính tham khảo; nếu triệu chứng kéo dài, hãy hỏi ý kiến bác sĩ hoặc dược sĩ.*""";
        }

        // 11. Phương pháp học
        if (containsAny(effectiveNorm, "hoc tap", "tren truong", "pomodoro", "feynman", "active recall", "quan ly thoi gian", "tap trung", "phuong phap hoc", "thi cu", "on thi")) {
            return """
                    🎓 **3 Phương pháp Học tập Hiệu quả:**

                    1. **Pomodoro (25/5):** Tập trung sâu 25 phút rồi nghỉ 5 phút.
                    2. **Feynman:** Tự giải thích lại kiến thức bằng ngôn ngữ đơn giản để phát hiện chỗ hổng.
                    3. **Active Recall:** Gấp tài liệu lại và tự kiểm tra, làm trắc nghiệm ngay sau khi học.""";
        }

        // 12. Bóng đá
        if (containsAny(effectiveNorm, "bong da", "the thao", "ngoai hang anh", "premier league", "champions league", "c1", "world cup", "euro", "messi", "ronaldo", "real madrid", "mu", "arsenal", "viet vi", "offside", "var")) {
            return """
                    ⚽ **Kiến thức Bóng đá & Luật Việt vị (Offside):**

                    - **Luật việt vị:** Cầu thủ ở vị trí việt vị khi bất kỳ bộ phận nào có thể ghi bàn (trừ tay) đứng gần đường biên ngang đối phương hơn cả bóng và **cầu thủ phòng ngự áp chót** ở thời điểm đồng đội chuyền bóng, đồng thời tham gia vào tình huống bóng.
                    - **Chiến thuật Gegenpressing:** Pressing tầm cao ngay khi vừa mất bóng để đoạt lại bóng trong vài giây.""";
        }

        // 13. Ăn uống
        if (containsAny(effectiveNorm, "doi bung", "doi qua", "an gi", "an uong", "mon an", "an sang", "an trua", "an toi", "an dem", "an vat", "am thuc", "thuc don")) {
            return """
                    🍲 **Gợi ý Món Ngon & Dinh Dưỡng Tỉnh Táo:**

                    - **Nhanh gọn:** Bánh mì ốp la/thịt, yến mạch sữa ấm, sữa chua chuối.
                    - **No lâu:** Phở bò/gà, bún chả, cơm tấm, hủ tiếu.
                    - **Học khuya sau 22h:** Ưu tiên chuối chín, sữa ấm hoặc hạt (óc chó, hạnh nhân), tránh đồ chiên nhiều dầu mỡ.""";
        }

        // 14. Chính trị & Pháp luật
        if (containsAny(effectiveNorm, "chinh tri", "phap luat", "hien phap", "quoc hoi", "chinh phu", "toa an", "nha nuoc", "quyen cong dan", "asean", "lien hop quoc")) {
            return """
                    ⚖️ **Kiến thức Chính trị & Pháp luật:**

                    - **Bộ máy Nhà nước Việt Nam:** Quốc hội (cơ quan quyền lực nhà nước cao nhất, lập pháp), Chủ tịch nước (đứng đầu Nhà nước), Chính phủ (hành pháp), Tòa án nhân dân & Viện kiểm sát (tư pháp).
                    - **Nguyên tắc:** Sống và làm việc theo Hiến pháp và pháp luật; mọi công dân bình đẳng trước pháp luật.""";
        }

        // 15. Định hướng ngành học & CV
        if (containsAny(effectiveNorm, "giao duc", "dai hoc", "chon nganh", "nganh hoc", "hoc bong", "du hoc", "tuyen sinh", "xin viec", "ky nang mem", "cv")) {
            return """
                    🎓 **Định hướng Ngành học & Chuẩn bị CV:**

                    - **Mô hình IKIGAI:** Kết hợp điều bạn thích + thế mạnh bản thân + nhu cầu xã hội + thu nhập bền vững.
                    - **Lợi thế hồ sơ:** Duy trì GPA tốt, chứng chỉ ngoại ngữ chuẩn quốc tế (**TOEIC 750+**) và dự án thực tế / kỹ năng làm việc nhóm.""";
        }

        // 16. Tài chính
        if (containsAny(effectiveNorm, "tai chinh", "kinh te", "tiet kiem", "lam phat", "lai suat", "50 30 20", "503020", "quy khan cap", "dau tu", "ngan sach", "gdp")) {
            return """
                    💰 **Quản lý Tài chính Cá nhân (Quy tắc 50 / 30 / 20):**

                    - **50% Thiết yếu:** Tiền nhà, ăn uống cơ bản, đi lại, học phí.
                    - **30% Mong muốn:** Giải trí, cafe, mua sắm cá nhân.
                    - **20% Tiết kiệm & Đầu tư:** Xây dựng quỹ khẩn cấp (3–6 tháng sinh hoạt) và tận dụng sức mạnh **lãi suất kép** dài hạn.""";
        }

        // 17. Lời chào
        if (containsAny(norm, "chao", "hello", "hi", "xin chao", "hey", "ban la ai", "ten gi", "tro ly", "ai toan nang", "giup gi")) {
            return isAdmin ? adminWelcomeReply() : studentWelcomeReply();
        }

        return synthesizeCustomResponse(prompt.trim(), effectiveNorm, isAdmin);
    }

    private static String adminWelcomeReply() {
        return """
                👋 **Xin chào Quản trị viên!**

                Mình là **Trợ lý AI Toàn Năng (Chế độ Admin)**. Mình có thể hỗ trợ bạn:
                1. 🛠️ **Hướng dẫn từng khung trong Admin Workspace:** Bảng điều khiển, Từ vựng, Ngữ pháp, Listening, Reading (Import/tách Part/lọc từ), Ngân hàng câu hỏi, Đề thi thử, Báo lỗi, Doanh thu & Kiểm duyệt AI.
                2. 👤 **Kiểm tra trải nghiệm phía Học viên:** Giải thích các tính năng Luyện Đọc, Nghe chép chính tả, SRS, Thi thử 120 phút, VietQR...
                3. 📚 **Giải đáp chuyên môn & đời sống:** Bất kỳ câu hỏi tiếng Anh, TOEIC hay kiến thức tổng hợp nào — và lưu lại đầy đủ trong **Lịch sử chat**!

                Bạn muốn mình hướng dẫn khung nào trước?""";
    }

    private static String studentWelcomeReply() {
        return """
                👋 **Xin chào bạn!**

                Mình là **Trợ lý Toàn Năng TOEIC AI**. Mình sẵn sàng hỗ trợ bạn 24/7:
                1. 🎯 **Hướng dẫn tính năng học tập:** Luyện đọc Part 5–7, tra từ nhấp đúp, Nghe chép chính tả, Flashcard SRS, Game đua top, Thi thử 120 phút, VIP VietQR...
                2. 📚 **Chinh phục TOEIC:** Giải thích ngữ pháp, từ vựng, mẹo làm bài và lộ trình tăng điểm.
                3. 🌍 **Kiến thức tổng hợp:** Sức khỏe, học tập, tài chính, thể thao, đời sống...

                Bạn cứ đặt câu hỏi liên tiếp bao nhiêu lượt tùy thích nhé!""";
    }

    private static String synthesizeCustomResponse(String prompt, String norm, boolean isAdmin) {
        StringBuilder sb = new StringBuilder();
        sb.append("✨ **Giải đáp từ Trợ lý Toàn Năng AI:**\n\n");
        sb.append("Về câu hỏi của bạn: *\"").append(prompt).append("\"*\n\n");

        if (containsAny(norm, "tieng anh", "english", "dich", "nghia la gi", "nghia gi", "cau nay", "tu nay")) {
            sb.append("🔍 **Gợi ý Ngôn ngữ & Từ vựng:**\n");
            sb.append("- Hãy kiểm tra từ loại (Danh / Động / Tính / Trạng từ) đứng trước và sau chỗ trống hoặc ngữ cảnh cả câu.\n");
            sb.append("- Trên web TOEIC AI, bạn có thể **nhấp đúp vào bất kỳ từ nào** trong bài đọc để xem nghĩa tiếng Việt, IPA và phát âm ngay.\n");
        } else if (isAdmin && containsAny(norm, "admin", "quan tri", "khung", "import", "du lieu", "reading", "listening", "grammar")) {
            sb.append("🛠️ **Gợi ý Thao tác Admin:**\n");
            sb.append("- Bạn có thể hỏi cụ thể tên khung (ví dụ: *\"Khung Reading import thế nào\"*, *\"Bảng điều khiển có gì\"*, hoặc *\"Chức năng bên học viên\"*) để mình liệt kê chi tiết từng bước thực hiện.\n");
        } else {
            sb.append("💡 **Hướng dẫn tiếp tục:**\n");
            sb.append("- Bạn có thể nêu rõ hơn ngữ cảnh hoặc câu cụ thể bạn đang quan tâm (ví dụ: dán câu hỏi tiếng Anh, tên màn hình đang xem, hoặc chủ đề cần giải thích) để mình trả lời sát trọng tâm nhất ngay trong cuộc trò chuyện này!\n");
        }
        return sb.toString();
    }

    private static boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
