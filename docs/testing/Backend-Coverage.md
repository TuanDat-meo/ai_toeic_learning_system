# Backend Unit/Integration Tests & JaCoCo

## Cấu hình

Backend dùng JaCoCo Maven Plugin `0.8.16` (hỗ trợ class file Java 25) để gắn agent khi Surefire chạy test và tạo HTML/XML khi chạy Maven phase `verify`.

## Chạy test và tạo báo cáo

Yêu cầu JDK 25 và PostgreSQL test DB đang chạy ở URL cấu hình (`DB_URL`, mặc định trong `application.properties` là `localhost:5433`). Dùng database test riêng; các Integration Test chạy Flyway và ghi dữ liệu.

PowerShell, tại thư mục `backend`:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5433/toeic_ai_learning_test"
$env:DB_USERNAME = "<test-db-user>"
$env:DB_PASSWORD = "<test-db-password>"
./mvnw.cmd clean verify
```

Báo cáo được tạo ở:

- HTML: `backend/target/site/jacoco/index.html`
- XML: `backend/target/site/jacoco/jacoco.xml`
- Dữ liệu JaCoCo thô: `backend/target/jacoco.exec`

Test hiện chạy qua Maven Surefire; bộ hiện tại chứa cả Unit Test và Spring Integration Test. Báo cáo hiện là coverage tổng hợp, chưa tách riêng hai loại test.

## Kết quả chạy trong môi trường thực hiện

Chạy lệnh:

```powershell
./mvnw.cmd clean verify -DDB_URL=jdbc:postgresql://localhost:5434/toeic_test -DDB_USERNAME=toeic_test -DDB_PASSWORD=toeic_test
```

Kết quả mới nhất: **243 tests, 0 failures, 0 errors** trên PostgreSQL test container cô lập. Sau khi thêm unit tests cho community, chat, notification, support, announcements và onboarding, tổng quan JaCoCo:

| Metric | Covered | Missed | Coverage |
|---|---:|---:|---:|
| Instruction | 43,500 | 40,706 | 51.7% |
| Line | 6,575 | 5,884 | 52.8% |
| Branch | 3,417 | 5,243 | 39.5% |
| Method | 957 | 921 | 51.0% |
| Class | 199 | 146 | 57.7% |

Để đối chiếu, trước đợt bổ sung có 214 test và coverage instruction 47.9%, line 51.0%, branch 38.2%, method 47.1%, class 54.5%.

**Ngưỡng bài tập >90% chưa đạt.** Report tính trên toàn bộ 345 class production backend. Chat hiện 72.7% instruction, notification 54.5%, community 47.2%, announcement 30.0%, learning 13.1%, support 13.5%; các package grammar, auth, user, billing và nhiều module khác cũng còn thiếu. Không loại package chưa test khỏi mẫu số để làm tăng tỷ lệ. Cần thêm nhiều test cho service/repository/controller còn thiếu và đo lại.

## Test được bổ sung/cập nhật trong đợt này

- Thêm kiểm tra yêu cầu ảnh/audio theo TOEIC Part trong `ContentPayloadValidatorTest`.
- Cập nhật fixture/import assertion để hợp với validation yêu cầu media mới.
- Sửa hai khai báo helper trùng nhau trong `ContentPayloadValidator` sau khi giữ nguyên các rule media mới.
- Bật JaCoCo HTML/XML và cho phép agent chạy cùng cấu hình Surefire hiện tại.
- Bổ sung các unit test cho Community/Chat/Notification/Announcement controller và service, SupportReport controller, LearningOnboarding controller, cùng built-in assistant intent routing.


## Latest measurement after Question Bank, Reading and Grammar coverage

The latest isolated PostgreSQL `clean verify` completed with **314 tests, 0 failures, 0 errors, 0 skipped**. JaCoCo analyzed all 345 production classes:

| Metric | Covered | Missed | Coverage |
|---|---:|---:|---:|
| Instruction | 58,490 | 25,716 | 69.5% |
| Line | 8,588 | 3,871 | 68.9% |
| Branch | 4,390 | 4,270 | 50.7% |
| Method | 1,278 | 600 | 68.1% |
| Class | 263 | 82 | 76.2% |

The >90% target remains unmet. This tranche added 13 Question Bank, 6 Reading, and 4 GrammarService cases to `Test-Cases.xlsx`. Tests now cover media upload boundaries, listening import normalization, reading progress upsert and preview, grammar hierarchy creation, partial updates, structured import upsert, and missing/archived topics. The suite found and fixed a bug in reading progress upsert: passing a null bookmark had cleared the existing value.

The largest remaining instruction gaps are GrammarService (2,520 missed), VocabularyService (2,318), ImportFileParser (2,139), ListeningService (1,843), GrammarOperationsService (1,279), DocumentContentRecognizer (1,259), ContentImportService (1,217), ContentPayloadValidator (1,096), SubscriptionService (930), and GrammarController (763). Continue prioritizing these areas. The remaining distance to 90% is substantial; coverage is calculated over the complete 345-class production backend, without excluding untested packages.


## Latest full clean verify ? 2026-12-01

The isolated PostgreSQL backend suite completed with **398 tests, 0 failures, 0 errors, and 0 skipped**. JaCoCo analyzed all 350 production classes.

| Metric | Covered | Total | Coverage |
|---|---:|---:|---:|
| Instructions | 66,188 | 84,954 | 77.91% |
| Lines | 10,005 | 12,630 | 79.22% |
| Branches | 4,960 | 8,824 | 56.21% |
| Methods | 1,611 | 1,910 | 84.35% |
| Classes | 299 | 350 | 85.43% |

This run includes question CSV parsing, legacy HTML-as-XLS parsing, community post lookup/create, AI review queue filters, and invalid payload tests. The requested line coverage threshold of >90% is not reached; current line coverage is 79.22%, 10.78 percentage points below 90%. Continue with the largest remaining line gaps: VocabularyService (313 missed), ListeningService (249), GrammarService (235), ImportFileParser (204), DocumentContentRecognizer (190), ContentPayloadValidator (185), ContentImportService (179), and GrammarOperationsService (160).


## Latest full clean verify ? 2026-12-01 (follow-up)

The isolated PostgreSQL backend suite completed with **401 tests, 0 failures, 0 errors, and 0 skipped**. JaCoCo analyzed all 350 production classes.

| Metric | Covered | Total | Coverage |
|---|---:|---:|---:|
| Instructions | 66,824 | 84,954 | 78.66% |
| Lines | 10,090 | 12,630 | 79.89% |
| Branches | 4,979 | 8,824 | 56.43% |
| Methods | 1,632 | 1,910 | 85.45% |
| Classes | 306 | 350 | 87.43% |

This run includes grammar exam, content revision restore, and grammar import batch state-transition tests. Line coverage is 10.11 percentage points below the requested >90% threshold.


## Latest full clean verify ? 2026-12-01 (listening tranche)

The isolated PostgreSQL backend suite completed with **403 tests, 0 failures, 0 errors, and 0 skipped**. JaCoCo analyzed all 350 production classes.

| Metric | Covered | Total | Coverage |
|---|---:|---:|---:|
| Instructions | 67,843 | 84,954 | 79.86% |
| Lines | 10,228 | 12,630 | 80.98% |
| Branches | 5,060 | 8,824 | 57.34% |
| Methods | 1,640 | 1,910 | 85.86% |
| Classes | 307 | 350 | 87.71% |

This run adds integration checks for imported listening cards, question merging, and admin analytics with empty/weak-performance data. Line coverage is 9.02 percentage points below the >90% target.


## Latest full clean verify ? 2026-12-01 (import parser tranche)

The isolated PostgreSQL backend suite completed with **405 tests, 0 failures, 0 errors, and 0 skipped**. JaCoCo analyzed all 350 production classes.

| Metric | Covered | Total | Coverage |
|---|---:|---:|---:|
| Instructions | 68,873 | 84,954 | 81.07% |
| Lines | 10,329 | 12,630 | 81.78% |
| Branches | 5,112 | 8,824 | 57.93% |
| Methods | 1,642 | 1,910 | 85.97% |
| Classes | 307 | 350 | 87.71% |

This run includes the new Listening CSV normalization and nested Reading passage mapping tests. Overall line coverage increased from 80.98% to 81.78%; 8.22 percentage points remain to exceed the target.
