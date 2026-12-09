# 08. Learning Plans, Features & Subscriptions

Kiem tra Goi hoc cong khai, Goi hoc & Quyen loi Student, CRUD Goi hoc DRAFT cua Admin va cac test tieu cuc (khong test Transactions do chua co giao dich).

## Danh sách Request & Test Case

1. **[POS] 01. Public List Learning Plans -> 200** (`GET {{baseUrl}}/api/learning-plans`)
2. **[POS] 02. Public List Learning Features -> 200** (`GET {{baseUrl}}/api/learning-features`)
3. **[SETUP] 03. Login Student** (`POST {{baseUrl}}/api/auth/login`)
4. **[POS] 04. Student Billing Overview (/api/billing/me) -> 200** (`GET {{baseUrl}}/api/billing/me`)
5. **[POS] 05. Student Entitlements Quota Usage -> 200** (`GET {{baseUrl}}/api/billing/entitlements/usage`)
6. **[NEG] 06. Student Accesses Admin Subscriptions -> 403** (`GET {{baseUrl}}/api/admin/billing/subscriptions`)
7. **[SETUP] 07. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
8. **[NEG] 08. Admin Accesses Student-only /api/billing/me -> 403** (`GET {{baseUrl}}/api/billing/me`)
9. **[POS] 09. Admin List Subscriptions -> 200** (`GET {{baseUrl}}/api/admin/billing/subscriptions`)
10. **[NEG] 10. Admin Creates Plan with Invalid Code Characters -> 400** (`POST {{baseUrl}}/api/admin/billing/plans`)
11. **[POS] 11. Admin Creates DRAFT Test Plan -> 201** (`POST {{baseUrl}}/api/admin/billing/plans`)
12. **[POS] 12. Admin Updates DRAFT Test Plan -> 200** (`PATCH {{baseUrl}}/api/admin/billing/plans/{{tempPlanId}}`)
13. **[CLEANUP] 13. Admin Deletes DRAFT Test Plan -> 204** (`DELETE {{baseUrl}}/api/admin/billing/plans/{{tempPlanId}}`)
14. **[NEG] 14. Admin Deletes Non-Existent Plan -> 404** (`DELETE {{baseUrl}}/api/admin/billing/plans/00000000-0000-0000-0000-000000000099`)
15. **[POS] 15. Admin Lists Feature Catalog (/api/admin/billing/features) -> 200** (`GET {{baseUrl}}/api/admin/billing/features`)
16. **[NEG] 16. Admin Replace-Active Plan Invalid Code -> 400** (`POST {{baseUrl}}/api/admin/billing/plans/replace-active`)
17. **[NEG] 17. Admin Cancels Non-Existent Subscription -> 409** (`PATCH {{baseUrl}}/api/admin/billing/subscriptions/00000000-0000-0000-0000-000000000099/cancel`)
18. **[NEG] 18. Admin Extends Non-Existent Subscription -> 409** (`POST {{baseUrl}}/api/admin/billing/subscriptions/00000000-0000-0000-0000-000000000099/extend`)
19. **[SETUP] 19. Switch to Student for Entitlements & RBAC** (`POST {{baseUrl}}/api/auth/login`)
20. **[NEG] 20. Student Tries Canceling Subscription -> 403** (`PATCH {{baseUrl}}/api/admin/billing/subscriptions/00000000-0000-0000-0000-000000000099/cancel`)
21. **[NEG] 21. Student Consumes Unsubscribed Feature Key -> 403** (`POST {{baseUrl}}/api/billing/entitlements/use`)
22. **[SETUP] 22. Switch to Admin for Extra Plan Checks** (`POST {{baseUrl}}/api/auth/login`)
23. **[POS] 23. Admin Lists All Plans (/api/admin/billing/plans) -> 200** (`GET {{baseUrl}}/api/admin/billing/plans`)
24. **[NEG] 24. Admin Replace-Active Unknown Plan -> 400/404** (`PATCH {{baseUrl}}/api/admin/billing/plans/00000000-0000-0000-0000-000000000099/replace-active`)
