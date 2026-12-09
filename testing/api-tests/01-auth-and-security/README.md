# 01. Auth, Session, CSRF & RBAC Security

Kiem thu dang nhap, phien nguoi dung, bao ve CSRF, phan quyen Guest/Student/Admin (bao gom cac case tieu cuc 400/401/403).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[POS] 01. Get CSRF Token** (`GET {{baseUrl}}/api/auth/csrf`)
3. **[NEG] 02. Unauthenticated GET /api/auth/me -> 401** (`GET {{baseUrl}}/api/auth/me`)
4. **[NEG] 03. Register invalid email format -> 400** (`POST {{baseUrl}}/api/auth/register`)
5. **[NEG] 04. Register duplicate email -> 400** (`POST {{baseUrl}}/api/auth/register`)
6. **[NEG] 05. Login wrong password -> 401** (`POST {{baseUrl}}/api/auth/login`)
7. **[NEG] 06. POST without X-CSRF-TOKEN -> 403** (`POST {{baseUrl}}/api/auth/login`)
8. **[POS] 07. Login Student Success -> 200** (`POST {{baseUrl}}/api/auth/login`)
9. **[POS] 08. Get Current User (/api/auth/me) -> 200** (`GET {{baseUrl}}/api/auth/me`)
10. **[POS] 09. Get User Activity Log -> 200** (`GET {{baseUrl}}/api/auth/activity?limit=10`)
11. **[NEG] 10. Student accesses Admin Users endpoint -> 403** (`GET {{baseUrl}}/api/admin/users`)
12. **[POS] 11. Update Own Profile (/api/auth/me) -> 200** (`PATCH {{baseUrl}}/api/auth/me`)
13. **[NEG] 12. Update Own Profile Invalid Email -> 400** (`PATCH {{baseUrl}}/api/auth/me`)
14. **[CLEANUP] 13. Restore Own Profile Name -> 200** (`PATCH {{baseUrl}}/api/auth/me`)
15. **[NEG] 14. Change Password Wrong Current Password -> 400** (`POST {{baseUrl}}/api/auth/password/change`)
16. **[POS] 15. Forgot Password Valid Email -> 200** (`POST {{baseUrl}}/api/auth/password/forgot`)
17. **[NEG] 16. Forgot Password Invalid Email Format -> 400** (`POST {{baseUrl}}/api/auth/password/forgot`)
18. **[NEG] 17. Reset Password Invalid 6-digit Token -> 400** (`POST {{baseUrl}}/api/auth/password/reset`)
19. **[POS] 18. Student Logout All Devices (/api/auth/logout-all) -> 204** (`POST {{baseUrl}}/api/auth/logout-all`)
20. **[POS] 19. Confirm Session Invalidated After Logout-All -> 401** (`GET {{baseUrl}}/api/auth/me`)
21. **[POS] 20. Login Admin Success -> 200** (`POST {{baseUrl}}/api/auth/login`)
22. **[POS] 21. Logout Admin & verify /api/auth/me -> 401** (`POST {{baseUrl}}/api/auth/logout`)
23. **[POS] 22. Confirm Admin session invalidated after logout -> 401** (`GET {{baseUrl}}/api/auth/me`)
