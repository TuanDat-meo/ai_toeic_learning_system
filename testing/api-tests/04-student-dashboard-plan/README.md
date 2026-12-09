# 04. Student Dashboard, Onboarding & Study Plan

Kiem tra Onboarding muc tieu, Study Plan Summary, Cap nhat muc tieu (PATCH goal) va cac test tieu cuc (400/401/403).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[NEG] 01. Anonymous GET /api/study-plan/summary -> 401** (`GET {{baseUrl}}/api/study-plan/summary`)
3. **[SETUP] 02. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
4. **[NEG] 03. Admin tries completing Student Onboarding -> 403** (`POST {{baseUrl}}/api/learning-profile/onboarding`)
5. **[SETUP] 04. Login Demo Student** (`POST {{baseUrl}}/api/auth/login`)
6. **[POS] 05. Get Onboarding Status -> 200** (`GET {{baseUrl}}/api/learning-profile/onboarding/status`)
7. **[NEG] 06. Onboarding targetScore not multiple of 5 -> 400** (`POST {{baseUrl}}/api/learning-profile/onboarding`)
8. **[NEG] 07. Onboarding unsupported dailyStudyMinutes -> 400** (`POST {{baseUrl}}/api/learning-profile/onboarding`)
9. **[POS] 08. Complete Onboarding for Demo Student -> 204** (`POST {{baseUrl}}/api/learning-profile/onboarding`)
10. **[POS] 09. Get Study Plan Summary -> 200** (`GET {{baseUrl}}/api/study-plan/summary`)
11. **[POS] 10. Update Goal via PATCH /api/study-plan/goal -> 200** (`PATCH {{baseUrl}}/api/study-plan/goal`)
12. **[POS] 11. Verify Updated Study Plan Summary -> 200** (`GET {{baseUrl}}/api/study-plan/summary`)
13. **[POS] 12. Get Full Study Plan Details (/api/study-plan) -> 200** (`GET {{baseUrl}}/api/study-plan`)
14. **[POS] 13. Generate / Refresh Study Plan -> 200** (`POST {{baseUrl}}/api/study-plan/generate`)
15. **[POS] 14. Customize Study Plan Targets (PUT /api/study-plan) -> 200** (`PUT {{baseUrl}}/api/study-plan`)
