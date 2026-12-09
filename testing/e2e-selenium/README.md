# Automation Test UI / E2E với Selenium + Pytest

## 1. Cấu trúc thư mục ngăn nắp theo từng nhóm chức năng

Bộ kiểm thử tự động Selenium gồm **111 test case** (tối ưu dùng chung phiên Chrome theo session để chạy nhanh ~7–8 phút cho toàn bộ 111 case), tách làm 2 thư mục theo đúng 20 phân hệ chức năng:

### A. Nhóm cốt lõi (`tests/functional_modules/` — 62 test case)
```text
testing/e2e-selenium/tests/functional_modules/
├── helpers.py                                  # Các hàm đợi, đăng nhập UI, tạo/dọn user tạm qua API
├── conftest.py                                 # Fixture admin_driver, temp_student, student_driver
├── 01_auth_security/                           # Đăng nhập, Đăng ký, Quên mật khẩu, Phân quyền RBAC
├── 02_landing_page/                            # Trang giới thiệu công khai, Gói học, Modal đăng nhập
├── 03_student_onboarding_study_plan/           # Khảo sát Onboarding 5 bước, Dashboard, Lộ trình học
├── 04_student_billing/                         # Gói học, Tạo đơn VietQR & Lịch sử thanh toán học viên
├── 05_ai_chat_and_support/                     # Widget Chat AI (RBAC + Lịch sử) & Hộp thư Hỗ trợ 1-1
├── 06_admin_overview_and_header/               # Bảng điều khiển Admin, Chuông thông báo, Tìm nhanh, Hồ sơ
├── 07_admin_users/                             # CRUD Quản lý người dùng, lọc, tìm kiếm, khóa/mở tài khoản
├── 08_admin_billing/                           # Quản lý Gói học, Lượt mua & Lịch sử giao dịch Admin
├── 09_admin_data_import/                       # Giao diện Dữ liệu hệ thống & kiểm tra file tải lên không hợp lệ
└── 10_admin_settings/                          # Cấu hình hệ thống (Validate, Lưu DB, Khôi phục)
```

### B. Nhóm mở rộng mới bổ sung (`tests/extended_modules/` — 48 test case)
```text
testing/e2e-selenium/tests/extended_modules/
├── conftest.py                                 # Fixture riêng (dùng lại helpers từ functional_modules)
├── 11_vocabulary/                              # Kho Từ vựng Student (mục tiêu, due review, bộ từ) & Admin
├── 12_grammar/                                 # Chuyên đề Ngữ pháp, lý thuyết, sổ tay & Admin tabs
├── 13_reading/                                 # Reading Practice & Test Mode (ẩn bảng câu, nộp bài, xem lại)
├── 14_listening/                               # Listening Dictation, Part 1–4 & Admin quản lý bài nghe
├── 15_question_bank/                           # Ngân hàng câu hỏi 4 quy trình (Kho, Import, Chất lượng, Thùng rác)
├── 16_mock_tests/                              # Phòng thi thử TOEIC & Admin quản lý đề/quy đổi điểm
├── 17_notifications_announcements/             # Admin tạo thông báo -> Học viên nhận & đánh dấu đã đọc
├── 18_feedback_and_reports/                    # Modal Gửi phản hồi -> Admin xử lý -> Học viên xem kết quả
├── 19_community_posts/                         # Học viên đăng bài/lọc feed -> Admin kiểm duyệt & xóa
└── 20_admin_ai_and_analytics/                  # Kiểm duyệt AI, BKT & Đề xuất và Phân tích Listening
```

## 2. Điều kiện chạy
- Python `3.14` cùng `selenium`, `pytest`, `pytest-html`, `requests` (`requirements.txt`).
- Chrome/Edge trên máy (Selenium 4.50+ tự tải driver phù hợp).
- Môi trường deploy đang chạy:
  - Backend Spring Boot (`API_URL`, mặc định `http://localhost:8080`)
  - Frontend Next.js (`FRONTEND_URL`, mặc định `http://localhost:3000`)
  - PostgreSQL (`toeic-postgres`)

## 3. Lệnh chạy test
Từ thư mục `testing/e2e-selenium/`:

```powershell
# Chạy toàn bộ 111 test case (functional + extended + smoke)
$env:HEADLESS="1"; pytest tests

# Chạy riêng nhóm mở rộng mới (48 cases)
$env:HEADLESS="1"; pytest tests/extended_modules

# Chạy riêng nhóm cốt lõi (62 cases)
$env:HEADLESS="1"; pytest tests/functional_modules

# Chạy riêng từng thư mục chức năng, ví dụ:
pytest tests/extended_modules/13_reading
pytest tests/extended_modules/17_notifications_announcements

# Trỏ sang URL deploy từ xa (THAY <...> BẰNG TÀI KHOẢN ADMIN THẬT TRÊN DEPLOY, KHÔNG COPY NGUYÊN CHỮ MẪU):
$env:FRONTEND_URL="https://toeic-learning-vn-2026.duckdns.org"
$env:API_URL="https://toeic-learning-vn-2026.duckdns.org"
$env:E2E_ADMIN_EMAIL="admin@toeic.vn"      # <-- sửa thành email admin thật của bạn
$env:E2E_ADMIN_PASSWORD="MatKhauAdminThat" # <-- sửa thành mật khẩu admin thật của bạn
pytest tests/extended_modules

# Nếu trước đó bạn lỡ gán sai E2E_ADMIN_EMAIL/PASSWORD trong PowerShell và muốn xóa để dùng lại .env:
Remove-Item Env:E2E_ADMIN_EMAIL, Env:E2E_ADMIN_PASSWORD -ErrorAction SilentlyContinue
```

Báo cáo HTML sau khi chạy gồm 2 file:
- `testing/e2e-selenium/reports/selenium-dashboard.html`: Giao diện Dashboard tiếng Việt tổng hợp theo 20 thư mục chức năng, biểu đồ tỷ lệ Pass/Fail, phân loại Positive/Negative/RBAC và bộ lọc tìm kiếm.
- `testing/e2e-selenium/reports/selenium-report.html`: Báo cáo kỹ thuật nguyên bản của `pytest-html`.
- Ảnh chụp lỗi (nếu fail) nằm ở `testing/e2e-selenium/reports/screenshots/`.
