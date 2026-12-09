# 09. Community Forum (Posts & Comments)

Kiem tra CRUD Cong dong (bai viet, binh luan), phan quyen xoa bai giua 2 hoc vien va tu dong don dep sach du lieu test.

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[POS] 01. List Community Posts -> 200** (`GET {{baseUrl}}/api/community/posts`)
3. **[NEG] 02. Anonymous Create Community Post -> 401** (`POST {{baseUrl}}/api/community/posts`)
4. **[SETUP] 03. Login Student 1 (Minh Anh)** (`POST {{baseUrl}}/api/auth/login`)
5. **[NEG] 04. Create Post Invalid Content (< 5 chars) -> 400** (`POST {{baseUrl}}/api/community/posts`)
6. **[POS] 05. Student 1 Creates Temp Community Post -> 201** (`POST {{baseUrl}}/api/community/posts`)
7. **[POS] 06. Get Community Post Detail -> 200** (`GET {{baseUrl}}/api/community/posts/{{tempPostId}}`)
8. **[SETUP] 07. Login Student 2 (Hoang Nam) to Comment & Test RBAC** (`POST {{baseUrl}}/api/auth/login`)
9. **[POS] 08. Student 2 Adds Comment on Post -> 201** (`POST {{baseUrl}}/api/community/posts/{{tempPostId}}/comments`)
10. **[NEG] 09. Add Blank Comment -> 400** (`POST {{baseUrl}}/api/community/posts/{{tempPostId}}/comments`)
11. **[POS] 10. List Post Comments -> 200** (`GET {{baseUrl}}/api/community/posts/{{tempPostId}}/comments`)
12. **[NEG] 11. Non-Author Student 2 Tries Deleting Post -> 403** (`DELETE {{baseUrl}}/api/community/posts/{{tempPostId}}`)
13. **[SETUP] 12. Switch Back to Author (Minh Anh)** (`POST {{baseUrl}}/api/auth/login`)
14. **[CLEANUP] 13. Author Deletes Temp Community Post -> 204** (`DELETE {{baseUrl}}/api/community/posts/{{tempPostId}}`)
15. **[NEG] 14. Get Deleted Community Post -> 404** (`GET {{baseUrl}}/api/community/posts/{{tempPostId}}`)
