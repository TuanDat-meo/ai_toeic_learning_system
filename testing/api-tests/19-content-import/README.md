# 19. Content Data Import Batches & Validation

Kiem tra lich su Import lo du lieu, chi tiet batch, tai CSV review-report, danh sach da xuat ban va validation loi (400/401/403/404/409).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[NEG] 01. Anonymous GET /api/admin/data/import/batches -> 401** (`GET {{baseUrl}}/api/admin/data/import/batches`)
3. **[SETUP] 02. Login Demo Student** (`POST {{baseUrl}}/api/auth/login`)
4. **[NEG] 03. Student Lists Import Batches -> 403** (`GET {{baseUrl}}/api/admin/data/import/batches`)
5. **[SETUP] 04. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
6. **[POS] 05. Admin Lists Import Batches -> 200** (`GET {{baseUrl}}/api/admin/data/import/batches?limit=20`)
7. **[POS] 06. Admin Gets Import Batch Details -> 200** (`GET {{baseUrl}}/api/admin/data/import/batches/{{sampleImportBatchId}}`)
8. **[POS] 07. Admin Downloads Import Review CSV Report -> 200** (`GET {{baseUrl}}/api/admin/data/import/batches/{{sampleImportBatchId}}/review-report`)
9. **[POS] 08. Admin Lists Published Imported Content -> 200** (`GET {{baseUrl}}/api/admin/data/import/published?limit=20`)
10. **[NEG] 09. Parse-Text-Preview With Empty Text -> 400** (`POST {{baseUrl}}/api/admin/data/import/parse-text-preview?type=GRAMMAR`)
11. **[NEG] 10. Delete Already-Published Import Batch -> 400** (`DELETE {{baseUrl}}/api/admin/data/import/batches/{{sampleImportBatchId}}`)
12. **[NEG] 11. Get Non-Existent Import Batch -> 404** (`GET {{baseUrl}}/api/admin/data/import/batches/00000000-0000-0000-0000-000000000099`)
13. **[NEG] 12. Revalidate Non-Existent Import Batch -> 404** (`POST {{baseUrl}}/api/admin/data/import/batches/00000000-0000-0000-0000-000000000099/revalidate`)
14. **[NEG] 13. Get Non-Existent Media Asset -> 404** (`GET {{baseUrl}}/api/media-assets/00000000-0000-0000-0000-000000000099`)
