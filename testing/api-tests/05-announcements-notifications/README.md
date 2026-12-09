# 05. Announcements & Notifications (Admin <-> User)

Kiem tra CRUD Thong bao Admin, hien thi ben User (an DRAFT), danh dau da doc, dem chuong thong bao va cac test tieu cuc (400/403/404).

## Danh sách Request & Test Case

1. **[SETUP] 01. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
2. **[POS] 02. Admin List Announcements (Existing Data) -> 200** (`GET {{baseUrl}}/api/admin/announcements`)
3. **[NEG] 03. Admin Create Announcement Invalid Enum -> 400** (`POST {{baseUrl}}/api/admin/announcements`)
4. **[POS] 04. Admin Create ACTIVE Test Announcement -> 200** (`POST {{baseUrl}}/api/admin/announcements`)
5. **[POS] 05. Admin Create DRAFT Test Announcement -> 200** (`POST {{baseUrl}}/api/admin/announcements`)
6. **[SETUP] 06. Switch to Student** (`POST {{baseUrl}}/api/auth/login`)
7. **[NEG] 07. Student tries creating announcement -> 403** (`POST {{baseUrl}}/api/admin/announcements`)
8. **[POS] 08. Student Sees ACTIVE & Hides DRAFT -> 200** (`GET {{baseUrl}}/api/announcements`)
9. **[POS] 09. Student Marks Announcement Read -> 200/204** (`PATCH {{baseUrl}}/api/announcements/{{tempActiveAnnId}}/read`)
10. **[NEG] 10. Student Marks Non-Existent Announcement Read -> 404** (`PATCH {{baseUrl}}/api/announcements/00000000-0000-0000-0000-000000000099/read`)
11. **[POS] 11. Student Lists Notifications & Unread Count -> 200** (`GET {{baseUrl}}/api/notifications/unread-count`)
12. **[POS] 12. Student Lists Personal Notifications -> 200** (`GET {{baseUrl}}/api/notifications?limit=20`)
13. **[POS] 13. Student Marks All Announcements Read -> 204** (`PATCH {{baseUrl}}/api/announcements/read-all`)
14. **[NEG] 14. Mark Non-Existent Notification Read -> 404** (`PATCH {{baseUrl}}/api/notifications/00000000-0000-0000-0000-000000000099/read`)
15. **[NEG] 15. Delete Non-Existent Notification -> 404** (`DELETE {{baseUrl}}/api/notifications/00000000-0000-0000-0000-000000000099`)
16. **[SETUP] 15b. Clear Session (Logout) for Anonymous Check** (`POST {{baseUrl}}/api/auth/logout`)
17. **[NEG] 16. Anonymous GET /api/notifications -> 401** (`GET {{baseUrl}}/api/notifications`)
18. **[SETUP] 17. Switch back to Admin** (`POST {{baseUrl}}/api/auth/login`)
19. **[POS] 18. Admin Updates Announcement -> 200** (`PUT {{baseUrl}}/api/admin/announcements/{{tempActiveAnnId}}`)
20. **[CLEANUP] 19. Admin Deletes ACTIVE Test Announcement -> 200/204** (`DELETE {{baseUrl}}/api/admin/announcements/{{tempActiveAnnId}}`)
21. **[CLEANUP] 20. Admin Deletes DRAFT Test Announcement -> 200/204** (`DELETE {{baseUrl}}/api/admin/announcements/{{tempDraftAnnId}}`)
22. **[NEG] 21. Delete Deleted Announcement Again -> 404** (`DELETE {{baseUrl}}/api/admin/announcements/{{tempDraftAnnId}}`)
