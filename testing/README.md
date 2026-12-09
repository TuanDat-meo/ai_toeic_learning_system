# Trung Tâm Kiểm Thử Tự Động — TOEIC AI Learning System (`testing/`)

Toàn bộ kịch bản kiểm thử tự động của hệ thống được tổ chức gọn trong thư mục `testing/`, tách rõ 2 tầng kiểm thử:

```text
testing/
├── api-tests/          # API Automation Test (Postman / Newman) — 19 module chức năng + HTML reports
└── e2e-selenium/       # UI / E2E Automation Test (Selenium + Pytest) — 111 test cases + Dashboard HTML
```

---

## 1. Kiểm thử API (`testing/api-tests/`)
- Collection tổng hợp: `testing/api-tests/TOEIC-AI-Master.postman_collection.json` (19 nhóm chức năng `01` → `19`).
- Chạy tự động qua Newman:
```powershell
.\testing\api-tests\run-api-tests.ps1 -Target deploy -AdminEmail "<email>" -AdminPassword "<pass>"
```
- Báo cáo HTML kết quả chạy (đã lọc bỏ mật khẩu/token bảo mật, mở trực tiếp bằng trình duyệt sau khi pull):
  - `testing/api-tests/reports/newman-report-deploy-all.html`
  - `testing/api-tests/reports/newman-report-deploy-new-13-19.html`

---

## 2. Kiểm thử Giao diện / E2E (`testing/e2e-selenium/`)
- Chạy toàn bộ **111 kịch bản** lên Deploy:
```powershell
cd E:\ai_toeic_learning_system\testing\e2e-selenium
$env:FRONTEND_URL="https://toeic-learning-vn-2026.duckdns.org"
$env:API_URL="https://toeic-learning-vn-2026.duckdns.org"
$env:E2E_ADMIN_EMAIL="<email-admin-that>"
$env:E2E_ADMIN_PASSWORD="<mat-khau-admin-that>"
$env:HEADLESS="1"
pytest tests -v --tb=short
```
- Báo cáo HTML kết quả chạy (**111/111 Passed**, mở bằng trình duyệt sau khi pull):
  - `testing/e2e-selenium/reports/selenium-dashboard.html`
  - `testing/e2e-selenium/reports/selenium-report.html`
