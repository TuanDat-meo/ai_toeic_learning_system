# 03. Admin Dashboard KPI

Kiem tra API tong quan chi so he thong Admin va quyen truy cap (401/403).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[NEG] 01. Anonymous GET /api/admin/dashboard -> 401** (`GET {{baseUrl}}/api/admin/dashboard`)
3. **[SETUP] 02. Login Student** (`POST {{baseUrl}}/api/auth/login`)
4. **[NEG] 03. Student GET /api/admin/dashboard -> 403** (`GET {{baseUrl}}/api/admin/dashboard`)
5. **[SETUP] 04. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
6. **[POS] 05. Admin GET /api/admin/dashboard -> 200** (`GET {{baseUrl}}/api/admin/dashboard`)
