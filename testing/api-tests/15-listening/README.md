# 15. Listening (Cards, Units, Analytics & Admin CRUD)

Kiem tra API Listening phia Student (cards, detail, attempts, analytics) & phia Admin (CRUD card + unit DRAFT -> doi trang thai -> Hard Delete sach).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[POS] 01. List Published Listening Cards -> 200** (`GET {{baseUrl}}/api/listening/cards`)
3. **[POS] 02. Get Listening Card Detail -> 200** (`GET {{baseUrl}}/api/listening/cards/{{pubListeningCardId}}`)
4. **[NEG] 03. Get Non-Existent Listening Card -> 404** (`GET {{baseUrl}}/api/listening/cards/00000000-0000-0000-0000-000000000099`)
5. **[NEG] 04. Anonymous GET /api/admin/listening/cards -> 401** (`GET {{baseUrl}}/api/admin/listening/cards`)
6. **[SETUP] 05. Login Demo Student** (`POST {{baseUrl}}/api/auth/login`)
7. **[POS] 06. Student Lists Listening Units & Analytics -> 200** (`GET {{baseUrl}}/api/listening/analytics`)
8. **[NEG] 07. Student Accesses Admin Listening Analytics -> 403** (`GET {{baseUrl}}/api/admin/listening/analytics`)
9. **[SETUP] 08. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
10. **[POS] 09. Admin Lists Listening Cards (25+ cards) -> 200** (`GET {{baseUrl}}/api/admin/listening/cards`)
11. **[NEG] 10. Admin Creates Listening Card Invalid Part/Empty Title -> 400** (`POST {{baseUrl}}/api/admin/listening/cards`)
12. **[POS] 11. Admin Creates Temp DRAFT Listening Card -> 201** (`POST {{baseUrl}}/api/admin/listening/cards`)
13. **[POS] 12. Admin Updates Temp Listening Card -> 200** (`PUT {{baseUrl}}/api/admin/listening/cards/{{tempListeningCardId}}`)
14. **[CLEANUP] 13. Admin Hard-Deletes Temp Listening Card -> 204** (`DELETE {{baseUrl}}/api/admin/listening/cards/{{tempListeningCardId}}`)
15. **[NEG] 14. Admin Deletes Missing Listening Card -> 404** (`DELETE {{baseUrl}}/api/admin/listening/cards/{{tempListeningCardId}}`)
16. **[POS] 15. Admin Creates Temp Listening Unit -> 201** (`POST {{baseUrl}}/api/admin/listening/units`)
17. **[POS] 16. Admin Updates Temp Listening Unit -> 200** (`PUT {{baseUrl}}/api/admin/listening/units/{{tempListeningUnitId}}`)
18. **[POS] 17. Admin Toggles Listening Unit Status -> 200** (`PATCH {{baseUrl}}/api/admin/listening/units/{{tempListeningUnitId}}/status`)
19. **[CLEANUP] 18. Admin Hard-Deletes Temp Listening Unit -> 204** (`DELETE {{baseUrl}}/api/admin/listening/units/{{tempListeningUnitId}}`)
20. **[POS] 19. Admin Lists Listening Units & Analytics -> 200** (`GET {{baseUrl}}/api/admin/listening/units`)
21. **[SETUP] 20. Switch to Student for Units & Attempts** (`POST {{baseUrl}}/api/auth/login`)
22. **[POS] 21. Student Lists Listening Units & Attempts -> 200** (`GET {{baseUrl}}/api/listening/units`)
23. **[POS] 22. Student Lists Listening Attempts -> 200** (`GET {{baseUrl}}/api/listening/attempts`)
