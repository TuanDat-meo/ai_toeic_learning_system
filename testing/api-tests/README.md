# Bộ kiểm thử API tự động (Postman / Newman) — TOEIC AI

Thư mục này được tách riêng, chia ngăn nắp theo từng nhóm chức năng đang có dữ liệu hoạt động trên hệ thống (đầy đủ test tích cực `[POS]`, test tiêu cực `[NEG]`, bảo mật CSRF/RBAC, và dọn dữ liệu `[CLEANUP]`).

## Phạm vi đã bao gồm & Phạm vi tạm bỏ qua (chưa có data thật)

- **19 nhóm chức năng được kiểm thử đầy đủ trên toàn hệ thống:**
  1–12. *(Các nhóm hệ thống, người dùng, gói học, thông báo, báo lỗi, cộng đồng, chat/AI, giao dịch, kiểm duyệt AI đã có sẵn từ đợt 1).*
  13. `13-vocabulary/` — Từ vựng (Student sets, dashboard, goals, toggle star, lịch sử; Admin v2 sets, words, word-questions, backfill dryRun, CRUD & cleanup).
  14. `14-grammar/` — Ngữ pháp (topics, chi tiết, path summary; Admin categories, bảo vệ category hệ thống `409`, CRUD `DRAFT` & Hard Delete sạch).
  15. `15-listening/` — Listening (cards, chi tiết, analytics; Admin CRUD card & unit `DRAFT` -> cập nhật -> Hard Delete sạch, `400`/`401`/`403`/`404`).
  16. `16-reading/` — Reading (cards, lọc theo category, chi tiết; Admin CRUD `draft` -> cập nhật -> Hard Delete sạch, `400`/`401`/`403`/`404`).
  17. `17-question-bank/` — Ngân hàng câu hỏi V1/V2 (`sync-status`, danh sách câu hỏi, chi tiết, `hash-backfill dryRun`, CRUD + approve/unapprove/soft-delete, `400`/`401`/`403`/`404`).
  18. `18-mock-tests/` — Đề thi thử (scoring-config, đề published, câu hỏi; Admin Compose Draft, Validate, chặn Publish nháp rỗng `400`, Auto-Suggest, bảo vệ collection có đề `409/400`, Hard Delete sạch).
  19. `19-content-import/` — Import dữ liệu học liệu (danh sách batch, chi tiết batch, tải CSV review-report, danh sách đã xuất bản, `400`/`401`/`403`/`404`).

- **File Collection tổng hợp duy nhất (đủ cả 19 module `01` → `19`):**
  - `testing/api-tests/TOEIC-AI-Master.postman_collection.json` (chạy toàn bộ qua Postman Desktop hoặc lệnh `-Module all`).

## Cách sử dụng trên Postman Desktop App
1. Mở **Postman** → bấm **Import** → chọn file tổng `testing/api-tests/TOEIC-AI-Master.postman_collection.json` (hoặc import lẻ từng file `*.postman_collection.json` trong các thư mục `01` → `19`).
2. Import file môi trường trong `testing/api-tests/environments/`:
   - `TOEIC-AI.deploy.postman_environment.json` (khi test bản đã deploy)
   - `TOEIC-AI.local.postman_environment.json` (khi test máy local `localhost:8080`)
3. Chọn Environment ở góc trên bên phải Postman và điền `adminEmail`, `adminPassword` (các request `POST`/`PUT`/`PATCH`/`DELETE` đã tự lấy `X-CSRF-TOKEN`).

## Cách chạy tự động hóa toàn bộ bằng Newman & xuất báo cáo HTML
```powershell
.\testing\api-tests\run-api-tests.ps1 -Target deploy -AdminEmail "<email>" -AdminPassword "<pass>"
```
Báo cáo HTML trực quan được xuất tại `testing/api-tests/reports/`.
