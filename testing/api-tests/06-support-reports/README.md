# 06. Support Reports & Bug Feedback (Admin <-> User)

Kiem tra luong Student gui phan hoi/bao loi -> Admin xu ly RESOLVED + dinh chinh cau hoi -> dong bo User -> Cleanup.

## Danh sách Request & Test Case

1. **[SETUP] 01. Login Student** (`POST {{baseUrl}}/api/auth/login`)
2. **[NEG] 02. Student Submits Too Short Description -> 400** (`POST {{baseUrl}}/api/support-reports`)
3. **[NEG] 03. Student Tries Reading All Admin Reports -> 403** (`GET {{baseUrl}}/api/admin/support/reports`)
4. **[POS] 04. Student Submits QUESTION_ERROR Report -> 200/201** (`POST {{baseUrl}}/api/support-reports`)
5. **[POS] 05. Student Sees Own Report -> 200** (`GET {{baseUrl}}/api/support-reports/mine`)
6. **[SETUP] 06. Switch to Admin** (`POST {{baseUrl}}/api/auth/login`)
7. **[POS] 07. Admin Lists Reports (Includes Existing + Temp) -> 200** (`GET {{baseUrl}}/api/admin/support/reports`)
8. **[NEG] 08. Admin Resolves with Incomplete Correction (Missing Options) -> 400** (`PATCH {{baseUrl}}/api/admin/support/reports/{{tempReportId}}`)
9. **[POS] 09. Admin Resolves Report + Valid Question Correction -> 200** (`PATCH {{baseUrl}}/api/admin/support/reports/{{tempReportId}}`)
10. **[SETUP] 10. Switch back to Student** (`POST {{baseUrl}}/api/auth/login`)
11. **[POS] 11. Student Verifies Question Correction Sync -> 200** (`GET {{baseUrl}}/api/question-corrections/{{tempQuestionRef}}`)
12. **[SETUP] 12. Switch to Admin for Cleanup** (`POST {{baseUrl}}/api/auth/login`)
13. **[CLEANUP] 13. Admin Deletes Temp Support Report -> 200/204** (`DELETE {{baseUrl}}/api/admin/support/reports/{{tempReportId}}`)
14. **[NEG] 14. Admin Deletes Non-Existent Report -> 404** (`DELETE {{baseUrl}}/api/admin/support/reports/00000000-0000-0000-0000-000000000099`)
15. **[SETUP] 15. Login Student 1 (Minh Anh) for Self-Delete Test** (`POST {{baseUrl}}/api/auth/login`)
16. **[POS] 16. Student 1 Creates Temp UI Feedback Report -> 201** (`POST {{baseUrl}}/api/support-reports`)
17. **[SETUP] 17. Login Student 2 (Hoang Nam) for Ownership Test** (`POST {{baseUrl}}/api/auth/login`)
18. **[NEG] 18. Student 2 Tries Deleting Student 1 Report -> 403** (`DELETE {{baseUrl}}/api/support-reports/{{selfReportId}}`)
19. **[SETUP] 19. Switch Back to Student 1 (Minh Anh)** (`POST {{baseUrl}}/api/auth/login`)
20. **[CLEANUP] 20. Student 1 Deletes Own Temp Report -> 204** (`DELETE {{baseUrl}}/api/support-reports/{{selfReportId}}`)
