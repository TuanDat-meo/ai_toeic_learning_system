# 12. AI Review & Moderation Audit (Read & Validation)

Kiem tra RBAC, hang doi kiem duyet AI, audit log va validation (chi doc & test loi 400/403/404, khong sinh/xuat ban du lieu hoc tap gia).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[NEG] 01. Anonymous GET /api/admin/ai-review -> 401** (`GET {{baseUrl}}/api/admin/ai-review`)
3. **[SETUP] 02. Login Student** (`POST {{baseUrl}}/api/auth/login`)
4. **[NEG] 03. Student Reads AI Review Queue -> 403** (`GET {{baseUrl}}/api/admin/ai-review`)
5. **[NEG] 04. Student Reads AI Audit Overview -> 403** (`GET {{baseUrl}}/api/admin/ai-review/audit`)
6. **[SETUP] 05. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
7. **[POS] 06. Admin Lists Pending AI Review Queue -> 200** (`GET {{baseUrl}}/api/admin/ai-review?status=PENDING&limit=20`)
8. **[POS] 07. Admin Gets AI Review Audit Overview -> 200** (`GET {{baseUrl}}/api/admin/ai-review/audit?limit=20`)
9. **[NEG] 08. Admin Generate AI Content With Invalid Type -> 400** (`POST {{baseUrl}}/api/admin/ai-review/generate`)
10. **[NEG] 09. Admin Approve Non-Existent AI Content -> 404** (`POST {{baseUrl}}/api/admin/ai-review/00000000-0000-0000-0000-000000000099/approve`)
11. **[NEG] 10. Admin Update Non-Existent AI Content -> 404** (`PUT {{baseUrl}}/api/admin/ai-review/00000000-0000-0000-0000-000000000099`)
12. **[NEG] 11. Admin Reject Non-Existent AI Content -> 404** (`POST {{baseUrl}}/api/admin/ai-review/00000000-0000-0000-0000-000000000099/reject`)
