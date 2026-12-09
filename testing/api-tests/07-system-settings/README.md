# 07. System Settings & Optimistic Locking

Kiem tra doc/ghi System Settings, dong bo /api/settings/public, chong ghi de phien ban cu (409 Conflict) va tu dong khoi phuc cau hinh goc.

## Danh sách Request & Test Case

1. **[POS] 01. Public Settings Readable Without Login -> 200** (`GET {{baseUrl}}/api/settings/public`)
2. **[SETUP] 02. Login Student** (`POST {{baseUrl}}/api/auth/login`)
3. **[NEG] 03. Student Reads Admin Settings -> 403** (`GET {{baseUrl}}/api/admin/settings`)
4. **[SETUP] 04. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
5. **[POS] 05. Admin Reads & Snapshots Current Settings -> 200** (`GET {{baseUrl}}/api/admin/settings`)
6. **[NEG] 06. Admin Updates Settings with Stale expectedVersion -> 409** (`PUT {{baseUrl}}/api/admin/settings`)
7. **[NEG] 07. Admin Updates Settings with Invalid dailyStudyMinutes (25) -> 400** (`PUT {{baseUrl}}/api/admin/settings`)
8. **[POS] 08. Admin Updates Settings -> 200** (`PUT {{baseUrl}}/api/admin/settings`)
9. **[POS] 09. Verify /api/settings/public Reflects Update -> 200** (`GET {{baseUrl}}/api/settings/public`)
10. **[CLEANUP] 10. Restore Original System Settings Snapshot -> 200** (`PUT {{baseUrl}}/api/admin/settings`)
