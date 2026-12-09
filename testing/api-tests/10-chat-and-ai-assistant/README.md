# 10. AI Chatbot, Discussion & Support Chat

Kiem tra Tro ly AI (sinh phien chat, doc tin nhan, xoa sach phien test), presence online, thoi quen discussion & luong chat ho tro Admin <-> Student.

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[NEG] 01. Anonymous List AI Sessions -> 401** (`GET {{baseUrl}}/api/chat/ai/sessions`)
3. **[NEG] 02. Anonymous Create Support Thread -> 401** (`POST {{baseUrl}}/api/chat/support/thread`)
4. **[SETUP] 03. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
5. **[NEG] 04. AI Chat with Empty Messages -> 400** (`POST {{baseUrl}}/api/chat/ai`)
6. **[POS] 05. Admin Sends Prompt to AI Chatbot -> 200** (`POST {{baseUrl}}/api/chat/ai`)
7. **[POS] 06. Admin Lists AI Sessions -> 200** (`GET {{baseUrl}}/api/chat/ai/sessions`)
8. **[POS] 07. Admin Reads AI Session Messages -> 200** (`GET {{baseUrl}}/api/chat/ai/sessions/{{tempAdminAiSessionId}}/messages`)
9. **[CLEANUP] 08. Admin Deletes Temp AI Session -> 204** (`DELETE {{baseUrl}}/api/chat/ai/sessions/{{tempAdminAiSessionId}}`)
10. **[POS] 09. Admin Lists Support Threads -> 200** (`GET {{baseUrl}}/api/admin/chat/support`)
11. **[SETUP] 10. Switch to Demo Student** (`POST {{baseUrl}}/api/auth/login`)
12. **[NEG] 11. Student Tries Reading Admin Support Threads -> 403** (`GET {{baseUrl}}/api/admin/chat/support`)
13. **[NEG] 12. FREE-Plan Student Blocked From AI Chatbot -> 403** (`POST {{baseUrl}}/api/chat/ai`)
14. **[NEG] 13. Delete Non-Existent AI Session -> 404** (`DELETE {{baseUrl}}/api/chat/ai/sessions/00000000-0000-0000-0000-000000000099`)
15. **[POS] 14. Student Chat Presence Heartbeat -> 200** (`POST {{baseUrl}}/api/chat/presence`)
16. **[POS] 15. Student Lists Discussion Room Messages -> 200** (`GET {{baseUrl}}/api/chat/discussion`)
17. **[NEG] 16. Post Blank Discussion Message -> 400** (`POST {{baseUrl}}/api/chat/discussion`)
18. **[NEG] 17. Post Discussion Message With Invalid ReplyToId -> 400** (`POST {{baseUrl}}/api/chat/discussion`)
19. **[POS] 18. Student Get/Create Support Thread -> 200** (`POST {{baseUrl}}/api/chat/support/thread`)
20. **[POS] 19. Student Reads Own Support Thread Messages -> 200** (`GET {{baseUrl}}/api/chat/support/{{studentSupportThreadId}}/messages`)
21. **[NEG] 20. Read Non-Existent Support Thread -> 404** (`GET {{baseUrl}}/api/chat/support/00000000-0000-0000-0000-000000000099/messages`)
22. **[NEG] 21. Send Blank Support Message -> 400** (`POST {{baseUrl}}/api/chat/support/{{studentSupportThreadId}}/messages`)
