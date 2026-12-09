# Test Plan, RTM & Test Case — TOEIC Learning System

**Phiên bản:** 1.0
**Ngày lập:** 30/11/2026
**Trạng thái:** Bản kế hoạch ban đầu; cần cập nhật kết quả sau khi chạy kiểm thử.
**Phạm vi repository:** nhánh `develop` sau khi tích hợp `develop`.

## 1. Mục tiêu

Định nghĩa phạm vi, cách tiếp cận, điều kiện kiểm thử và khả năng truy vết cho sản phẩm TOEIC Learning System. File Excel đi kèm là danh sách test case có thể dùng để ghi kết quả chạy, bug và bằng chứng.

## 2. Sản phẩm và phạm vi kiểm thử

Sản phẩm gồm frontend Next.js/React, backend Spring Boot REST API và PostgreSQL/Flyway. Các nhóm chức năng được ưu tiên trong kế hoạch này:

- Tài khoản: đăng ký, đăng nhập, phiên người dùng và quyền truy cập.
- Quản trị nội dung: import, kiểm tra/duyệt và publish nội dung; ngân hàng câu hỏi.
- Cộng đồng: xem bài, đăng bài và bình luận.
- Học TOEIC: grammar, listening/reading, tiến độ/lượt làm bài ở các API đã tích hợp.
- Billing: gói học, checkout, trạng thái giao dịch/webhook theo cấu hình môi trường; chỉnh sửa gói không làm thay đổi snapshot của đăng ký đã mua.
- Tương tác frontend ↔ API, xác thực, validation, lỗi và dữ liệu biên.

### Ngoài phạm vi hoặc cần xác nhận riêng

- Các màn hình được README mô tả là prototype/mock/localStorage không được coi là luồng backend đã hoàn chỉnh; kiểm thử ở mức UI smoke nếu cần, không xác nhận tính đúng đắn dữ liệu nghiệp vụ.
- Google OAuth, gửi email OTP, Gemini, Ollama, SePay/VietQR phụ thuộc credentials/dịch vụ bên ngoài; chỉ kiểm thử tích hợp khi có sandbox và cấu hình an toàn.
- Hiệu năng tải lớn, kiểm thử bảo mật chuyên sâu, kiểm thử tương thích thiết bị/browser diện rộng và migration dữ liệu production cần kế hoạch/môi trường riêng.
- Các mục này không thay thế các deliverable tự động Unit/IT, API, Selenium E2E, JMeter và báo cáo tổng kết ở các yêu cầu tiếp theo.

## 3. Tài liệu tham chiếu và giả định

- README.md, `docs/content-import.md`, `docs/question-bank-csv-import.md`, `backend/pom.xml`, các controller Spring và test hiện có.
- Quy trình tham chiếu IEEE 829 ở dạng rút gọn, phù hợp bài tập lớn; ID yêu cầu kiểm thử trong RTM là ID của kế hoạch này, không phải mã requirement chính thức của chủ sản phẩm.
- Môi trường test phải dùng dữ liệu giả lập, không dùng thông tin cá nhân/credential production. Các test ghi dữ liệu cần database riêng và khả năng reset.
- Chi tiết contract/HTTP status cụ thể được xác nhận lại từ controller/service và OpenAPI/collection khi lập API test; test case ghi kết quả nghiệp vụ mong muốn, tránh giả định status code không có căn cứ.

## 4. Chiến lược kiểm thử

| Cấp/loại | Cách thực hiện | Đầu ra dự kiến |
|---|---|---|
| Unit | JUnit 5/Spring test theo module; kiểm tra nhánh xử lý và validation | Kết quả Maven, JaCoCo HTML/XML |
| Integration | Spring context + H2/test DB; kiểm tra controller/service/repository và migration liên quan | Log test, JaCoCo report |
| API | Postman/Newman hoặc REST-assured; positive/negative, auth, dữ liệu biên | Collection/environment, Newman report |
| UI/E2E | Selenium WebDriver trên luồng trình duyệt đại diện | Log, screenshot, video nếu bật |
| Performance | JMeter trên môi trường test đã cấu hình, tải tăng dần | `.jmx`, CSV/JTL và summary |
| Hồi quy | Chạy lại luồng có ảnh hưởng sau sửa lỗi | Cập nhật trạng thái trong workbook |

Kỹ thuật thiết kế dự kiến cho test case: phân vùng tương đương (EP), giá trị biên (BVA), bảng quyết định cho quyền/trạng thái, và hộp trắng branch coverage ở các module có source/test. Test case Excel đánh dấu kỹ thuật áp dụng.

## 5. Môi trường và dữ liệu

- Cấu hình tham chiếu theo Docker Compose: frontend `3000`, backend `8080`, PostgreSQL host `5433`; phiên bản runtime theo README và `backend/pom.xml`.
- Dùng `.env.example` làm danh sách cấu hình; tạo `.env` test riêng, không đưa secret thật vào workbook hoặc repository.
- Vai trò tối thiểu: guest, student, admin. Tài khoản test riêng cho từng vai trò.
- Dữ liệu: email mới/đã tồn tại, mật khẩu hợp lệ/không hợp lệ, nội dung import đúng/sai/trùng, bài viết và bình luận, gói học/giao dịch test.
- Có snapshot hoặc cơ chế reset dữ liệu trước các test có tác động; test payment chỉ dùng sandbox/mock.

## 6. Tiêu chí bắt đầu và kết thúc

**Bắt đầu khi:** mã nguồn được checkout; dependency/build thành công; backend, database và frontend test khởi động; có dữ liệu/role test; endpoint tích hợp và credentials giả lập sẵn sàng.

**Kết thúc khi:** các case trong phạm vi đã có trạng thái Pass/Fail/Blocked/Not Run; mọi lỗi nghiêm trọng/cao được ghi bug và có quyết định xử lý; báo cáo test tổng kết ghi rõ coverage, giới hạn môi trường, lỗi còn mở và bằng chứng. Ngưỡng coverage mục tiêu của bài tập (>90%) được đo bằng JaCoCo và xác nhận ở deliverable unit/integration riêng; đây không phải kết quả đã đạt trong tài liệu kế hoạch này.

## 7. Rủi ro và biện pháp

| Rủi ro | Tác động | Biện pháp |
|---|---|---|
| Prototype/mock được nhầm là API nghiệp vụ thật | Kết quả sai lệch | Gắn nhãn phạm vi theo README; kiểm tra API trước khi kết luận |
| Dịch vụ ngoài/secret thiếu | OAuth, OTP, AI, payment bị Blocked | Sandbox/mock; ghi cấu hình và lý do Blocked |
| Dữ liệu test dùng chung hoặc không reset | Test không lặp lại, false failure | DB riêng, data seed có tiền tố test, cleanup |
| Cập nhật contract khi phát triển tiếp | Case cũ không còn đúng | Gắn phiên bản/commit, review RTM sau thay đổi API |
| Coverage cao nhưng assertion yếu | Chất lượng test thấp | Review assertion và nhánh nghiệp vụ, không chỉ dựa vào % |

## 8. Quản lý lỗi và truy vết

Mỗi lỗi cần Bug ID, tiêu đề, môi trường/commit, bước tái hiện, kết quả mong đợi/thực tế, mức độ, độ ưu tiên, bằng chứng, trạng thái và liên kết Test Case ID. Workbook có cột Bug ID và Evidence. RTM nối yêu cầu kiểm thử → Test Case ID → kết quả; trạng thái ban đầu là `Not Run`.

## 9. RTM — Ma trận truy vết yêu cầu kiểm thử

| Req ID | Yêu cầu kiểm thử | Ưu tiên | Test Case ID |
|---|---|---:|---|
| RQ-01 | Đăng ký hợp lệ; từ chối dữ liệu thiếu/sai/trùng | High | TC-AUTH-01–03 |
| RQ-02 | Đăng nhập, phiên đăng nhập và đăng xuất | High | TC-AUTH-04–06 |
| RQ-03 | Phân quyền và bảo vệ endpoint admin | Critical | TC-SEC-01–03 |
| RQ-04 | Import nội dung: file hợp lệ/không hợp lệ, validate và publish | High | TC-IMP-01–06 |
| RQ-05 | Quản lý ngân hàng câu hỏi và validation dữ liệu | High | TC-QB-01–03 |
| RQ-06 | Cộng đồng: đọc công khai, yêu cầu đăng nhập khi ghi, tạo/bình luận | Medium | TC-COM-01–04 |
| RQ-07 | Tài khoản học viên và tiến độ học | Medium | TC-LEARN-01–03 |
| RQ-08 | Gói học/checkout và xử lý giao dịch; giữ nguyên quyền lợi snapshot của đăng ký khi admin sửa gói | High | TC-BILL-01–04 |
| RQ-09 | Validation đầu vào, lỗi không làm lộ dữ liệu nhạy cảm | High | TC-SEC-04–05 |
| RQ-10 | UI smoke và luồng liên kết frontend/API | Medium | TC-UI-01–03 |
| RQ-11 | Các luồng học và rèn luyện Vocabulary, Listening, Reading, Grammar, Mock Test và tiến độ | High | TC-LEARN-04–15 |
| RQ-12 | Upload/nhập tài liệu bài học, parse/OCR, media, quyền, validation và publish | High | TC-IMP-07–18 |
| RQ-13 | Thiết kế test hộp đen EP/BVA/Decision Table và hộp trắng Branch Coverage | High | TC-EP-01–04, TC-BVA-01–07, TC-DT-01–03, TC-BC-01–03 |
| RQ-14 | Bổ sung luồng backend thiếu coverage: community/chat/notification/support/learning/grammar/billing/auth | High | TC-COV-COM-01–04, TC-COV-CHAT-01–06, TC-COV-NOT-01–04, TC-COV-SUP-01–04, TC-COV-ANN-01–03, TC-COV-LEARN-01–03, TC-COV-GRAM-01–04, TC-COV-BILL-01–04, TC-COV-AUTH-01–04, TC-COV-ADMIN-01 |
| RQ-15 | Phân quyền, ownership, session và negative path trong module coverage thấp | High | TC-COV-COM-03, TC-COV-CHAT-04–05, TC-COV-NOT-02, TC-COV-SUP-02, TC-COV-ANN-02–03, TC-COV-LEARN-02, TC-COV-GRAM-03, TC-COV-BILL-02/04, TC-COV-AUTH-02–04 |
| RQ-16 | Audit trail cho thao tác quản trị | Medium | TC-COV-AUDIT-01 |
| RQ-17 | Expanded core learning and content publishing coverage backlog | High | TC-COV-LIST-01-05, TC-COV-GRAM-05-07, TC-COV-VOC-01-04, TC-COV-PLAN-01-03, TC-COV-PARSE-01-03, TC-COV-PUBLISH-01-03, TC-COV-SUB-01-03 |
| RQ-18 | Close highest uncovered JaCoCo gaps in grammar operations, subscription, support, content import API, vocabulary API and question bank | Critical/High | TC-COV-GOPS-01-11, TC-COV-SUB-01-06, TC-COV-SUP-01-04, TC-COV-IMPCTRL-01-05, TC-COV-VOCCTRL-01-02, TC-COV-GSUG-01, TC-QBANK-01-13, TC-GRAMSVC-01-03 |

| RQ-19 | Reading cards, learning progress, import normalization and preview validation | High | TC-READ-01-06 |

| RQ-20 | Close low-coverage Grammar and Vocabulary controller branches, including authorization, student flows and admin delegation | Critical/High | TC-GRAMCTRL-01-08, TC-VOCC-01-05 |

| RQ-21 | Consistent API error mapping for validation, database conflict, upload size, and status exceptions | High | TC-EXC-01-05 |

| RQ-22 | Cover AI content generation input boundaries, model response validation, moderation routing and provider errors | High | TC-AIGEN-01-04 |

| RQ-23 | Persist AI chat sessions, message history, ownership and workspace role access | Critical/High | TC-AICHAT-01-04 |

| RQ-24 | Test Gemini/Ollama chat routing, input validation, security blocks, caching and fallbacks | Critical/High | TC-GEMINI-01-05 |

## 10. Phê duyệt

| Vai trò | Người phụ trách | Trạng thái |
|---|---|---|
| QA/Test Lead | Nhóm thực hiện | Chờ review |
| Developer/Technical Lead | Nhóm phát triển | Chờ review |
| Product/Instructor | Đại diện sản phẩm/giảng viên | Chờ review |

## Tệp đi kèm

- [`Test-Cases.xlsx`](Test-Cases.xlsx): workbook ki?m th? duy nh?t, g?m test case, RTM, test data, EP/BVA, decision table, branch coverage, backlog coverage v? mapping test code.
- [`Backend-Coverage.md`](Backend-Coverage.md): cách chạy Unit/Integration Test bằng Maven, vị trí report HTML JaCoCo và kết quả baseline đã đo.
