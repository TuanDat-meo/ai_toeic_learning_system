# Admin Mock Test Compose API (Bước 5)

Tài liệu đặc tả các endpoint soạn đề thi thử từ Ngân hàng câu hỏi (`/api/admin/mock-tests/compose/**`).

> **LƯU Ý QUAN TRỌNG (Bước 5 → Bước 6)**:
> Đề tạo từ ngân hàng **chưa nên mở cho học viên thật** trước khi hoàn tất cơ chế chấm điểm phía server ở **Bước 6** (hiện tại `submitAttempt` vẫn nhận điểm từ client).

Tất cả endpoint yêu cầu `ROLE_ADMIN`:
- Chưa đăng nhập: `401 Unauthorized`
- Không phải `ROLE_ADMIN`: `403 Forbidden`
- Các endpoint ghi (`POST`, `PUT`) yêu cầu header `X-CSRF-TOKEN` khi dùng cookie session.

---

## 1. Tìm câu hỏi ứng viên
`GET /api/admin/mock-tests/compose/candidates`

Chỉ trả về câu hỏi thỏa: `approval_status = 'APPROVED'`, `is_current = TRUE`, `deleted_at IS NULL`, `status <> 'ARCHIVED'`.

**Query params**: `part`, `difficulty`, `skill`, `origin`, `linkedVocabularyId`, `usage` (`used` | `unused`), `keyword`, `groupByStimulus` (`true`/`false`), `page`, `size`.

---

## 2. Lấy chi tiết đề đang soạn
`GET /api/admin/mock-tests/compose/{testId}`

Trả về:
- `test`: metadata (`id`, `volId`, `title`, `difficulty`, `status`, `version`, `creationSource`, `customStructure`, `lockedForEditing`, `attemptCount`, `targetStructure`)
- `items`: danh sách câu hỏi theo `questionNum` tăng dần, kèm `hasNewerVersion`, `latestQuestionId`, `latestVersion`, `sourceStatus`, `locked`
- `validation`: `ValidationReport` (`canPublish`, `customStructure`, `countsByPart`, `targetByPart`, `blockingErrors`, `warnings`)

---

## 3. Tạo bản nháp mới từ Ngân hàng câu hỏi
`POST /api/admin/mock-tests/compose/draft` (`201 Created`)

Body:
```json
{
  "title": "ETS 2024 - Đề soạn #1",
  "volId": "vol1",
  "difficulty": "Trung bình",
  "durationMinutes": 120,
  "targetStructure": {
    "PART_1": 6, "PART_2": 25, "PART_3": 39, "PART_4": 30,
    "PART_5": 30, "PART_6": 16, "PART_7": 54
  },
  "items": [
    { "questionId": 101 },
    { "stimulusId": 12 }
  ]
}
```
- Khi truyền `stimulusId`, backend tự mở rộng **nguyên nhóm** theo `group_order`.
- Không cho phép cùng một `questionId` xuất hiện 2 lần trong cùng đề (`400`).
- Tự động kích hoạt hook trích từ vựng `VocabularyExtractionRequestedEvent` với khóa `(MOCK_TEST, testId)` tạo/cập nhật bộ `"[Mock] <tên đề>"` ở trạng thái `DRAFT` (tái sử dụng từ có sẵn, không nhân bản).

---

## 4. Cập nhật bản nháp đề (khóa lạc quan)
`PUT /api/admin/mock-tests/compose/{testId}`

- Yêu cầu `expectedVersion` khớp `mock_test_items.version`; nếu lệch trả `409 Conflict`.
- Nếu đề đã `PUBLISHED` hoặc đã có bài làm học viên (`user_mock_test_attempts` > 0): trả `409 Conflict`.
- Cập nhật nguyên tử `mock_test_question_links` trong cùng transaction, tăng `version = version + 1`.

---

## 5. Kiểm tra hợp lệ (Validate)
`POST /api/admin/mock-tests/compose/{testId}/validate`

- **Lỗi chặn xuất bản (`blockingErrors`)**:
  - `PART_COUNT_MISMATCH`: lệch số câu so với `targetStructure`
  - `INCOMPLETE_STIMULUS_GROUP` / `SPLIT_STIMULUS_GROUP`: thiếu câu trong nhóm stimulus hoặc các câu cùng nhóm không đứng liền nhau
  - `DUPLICATE_QUESTION`: trùng câu trong đề
  - `NOT_APPROVED`: câu chưa `APPROVED` hoặc đã xóa mềm
  - `MISSING_OPTIONS_OR_ANSWER`, `MISSING_AUDIO` (Part 1–4), `MISSING_IMAGE` (Part 1)
- **Cảnh báo (`warnings`)**:
  - `ORPHANED_SOURCE`: nguồn gốc đã bị xóa
  - `NEWER_VERSION_AVAILABLE`: câu đang trỏ phiên bản cũ
  - `DUPLICATE_CONTENT_HASH`: nội dung trùng `content_hash` trong cùng đề
  - `CUSTOM_STRUCTURE_SCORING`: cấu trúc tùy biến khác 200 câu chuẩn (thang điểm hiện hành vẫn giả định 100 Listening + 100 Reading)

---

## 6. Xuất bản đề
`POST /api/admin/mock-tests/compose/{testId}/publish`

Body: `{ "expectedVersion": 2, "confirmCustomStructure": false }`
- Re-validate toàn bộ phía server; trả `400` nếu còn `blockingErrors` hoặc là `customStructure` nhưng chưa xác nhận `confirmCustomStructure: true`.

---

## 7. Nhân bản đề thành bản nháp mới
`POST /api/admin/mock-tests/compose/{testId}/clone` (`201 Created`)

- Tạo bản `DRAFT` mới (`version = 1`, `creation_source` giữ nguyên, tên mới không trùng), trỏ **cùng** `question_id` (cùng phiên bản câu), không sao chép bài làm/điểm.

---

## 8. Cập nhật câu lên phiên bản mới (chỉ đề DRAFT)
`POST /api/admin/mock-tests/compose/{testId}/questions/{questionId}/upgrade-version?expectedVersion=...`

---

## 9. Gợi ý tự động (Xem trước — không ghi DB)
`POST /api/admin/mock-tests/compose/auto-suggest`

Body: `{ "targetStructure": {...}, "existingQuestionIds": [...], "difficulty": "...", "preferUnused": true, "seed": 42 }`
- Dùng quy hoạch động (subset-sum) theo nguyên nhóm cho Part 3/4/6/7; nếu không cộng đúng chỉ tiêu thì trả kết quả gần nhất kèm `note` giải thích.
