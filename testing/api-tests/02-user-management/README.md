# 02. Admin User Management

Quan ly tai khoan Admin: xem danh sach user that, cap nhat + khoi phuc profile an toan va cac case tieu cuc (400/403/404).

## Danh sách Request & Test Case

1. **[SETUP] 01. Login Student for RBAC test** (`POST {{baseUrl}}/api/auth/login`)
2. **[NEG] 02. Student tries GET /api/admin/users -> 403** (`GET {{baseUrl}}/api/admin/users`)
3. **[SETUP] 03. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
4. **[POS] 04. List Managed Users -> 200** (`GET {{baseUrl}}/api/admin/users`)
5. **[POS] 05. Update Demo Student Name & Verify Response -> 200** (`PATCH {{baseUrl}}/api/admin/users/{{managedTargetUserId}}`)
6. **[CLEANUP] 06. Restore Demo Student Original Name -> 200** (`PATCH {{baseUrl}}/api/admin/users/{{managedTargetUserId}}`)
7. **[NEG] 07. Create User with Invalid Role -> 400** (`POST {{baseUrl}}/api/admin/users`)
8. **[NEG] 08. Create User with Duplicate Email -> 400** (`POST {{baseUrl}}/api/admin/users`)
9. **[NEG] 09. Admin tries disabling self -> 400** (`DELETE {{baseUrl}}/api/admin/users/{{adminUserId}}`)
10. **[NEG] 10. Update non-existent user UUID -> 404** (`PATCH {{baseUrl}}/api/admin/users/00000000-0000-0000-0000-000000000099`)
