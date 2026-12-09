# 16. Reading (Cards, Detail, Admin CRUD & Cleanup)

Kiem tra API Reading phia Student (list, filter category, detail) & phia Admin (CRUD bai doc draft -> update -> Hard Delete sach + validation 400/401/403/404).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[POS] 01. List Published Reading Cards -> 200** (`GET {{baseUrl}}/api/reading/cards`)
3. **[POS] 02. Get Reading Card Detail -> 200** (`GET {{baseUrl}}/api/reading/cards/{{pubReadingCardId}}`)
4. **[NEG] 03. Get Non-Existent Reading Card -> 404** (`GET {{baseUrl}}/api/reading/cards/nonexistent-reading-999`)
5. **[NEG] 04. Anonymous GET /api/admin/reading/cards -> 401** (`GET {{baseUrl}}/api/admin/reading/cards`)
6. **[SETUP] 05. Login Demo Student** (`POST {{baseUrl}}/api/auth/login`)
7. **[POS] 06. Student Filters Reading Cards (part5) -> 200** (`GET {{baseUrl}}/api/reading/cards?category=part5`)
8. **[NEG] 07. Student Accesses Admin Reading Cards -> 403** (`GET {{baseUrl}}/api/admin/reading/cards`)
9. **[SETUP] 08. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
10. **[POS] 09. Admin Lists Reading Cards (18+ cards) -> 200** (`GET {{baseUrl}}/api/admin/reading/cards`)
11. **[NEG] 10. Admin Creates Reading Card Missing Title -> 400** (`POST {{baseUrl}}/api/admin/reading/cards`)
12. **[POS] 11. Admin Creates Temp Draft Reading Card -> 201** (`POST {{baseUrl}}/api/admin/reading/cards`)
13. **[POS] 12. Admin Updates Temp Reading Card -> 200** (`PUT {{baseUrl}}/api/admin/reading/cards/{{tempReadingCardId}}`)
14. **[CLEANUP] 13. Admin Hard-Deletes Temp Reading Card -> 204** (`DELETE {{baseUrl}}/api/admin/reading/cards/{{tempReadingCardId}}`)
15. **[NEG] 14. Admin Deletes Missing Reading Card -> 404** (`DELETE {{baseUrl}}/api/admin/reading/cards/{{tempReadingCardId}}`)
16. **[POS] 15. Admin Gets Reading Card Detail -> 200** (`GET {{baseUrl}}/api/admin/reading/cards/{{pubReadingCardId}}`)
17. **[NEG] 16. Admin Gets Non-Existent Reading Card -> 404** (`GET {{baseUrl}}/api/admin/reading/cards/nonexistent-reading-999`)
