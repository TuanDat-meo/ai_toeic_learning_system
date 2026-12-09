# 11. Payment Transactions, Checkout & SePay

Kiem tra API Giao dich thanh toan, dong bo SePay, validation tao don checkout & bao mat Webhook (khong lam ban bang giao dich deploy).

## Danh sách Request & Test Case

1. **[SETUP] 00. Clear Session (Logout) for Anonymous Tests** (`POST {{baseUrl}}/api/auth/logout`)
2. **[NEG] 01. Anonymous GET /api/admin/billing/transactions -> 401** (`GET {{baseUrl}}/api/admin/billing/transactions`)
3. **[SETUP] 02. Login Demo Student** (`POST {{baseUrl}}/api/auth/login`)
4. **[NEG] 03. Student Reads Admin Transactions -> 403** (`GET {{baseUrl}}/api/admin/billing/transactions`)
5. **[NEG] 04. Student Triggers SePay Sync -> 403** (`POST {{baseUrl}}/api/admin/billing/transactions/sync-sepay`)
6. **[POS] 05. Student Picks Plan ID for Checkout Test -> 200** (`GET {{baseUrl}}/api/learning-plans`)
7. **[NEG] 06. Student Checkout Missing planId -> 400** (`POST {{baseUrl}}/api/billing/orders`)
8. **[POS/ENV] 07. Student Checkout When VietQR Unconfigured on Deploy -> 503** (`POST {{baseUrl}}/api/billing/orders`)
9. **[SETUP] 08. Login Admin** (`POST {{baseUrl}}/api/auth/login`)
10. **[NEG] 09. Admin Calls Student-Only Checkout Route -> 403** (`POST {{baseUrl}}/api/billing/orders`)
11. **[POS] 10. Admin Lists Payment Transactions -> 200** (`GET {{baseUrl}}/api/admin/billing/transactions`)
12. **[POS] 11. Admin Checks SePay Integration Status -> 200** (`GET {{baseUrl}}/api/admin/billing/transactions/sepay-status`)
13. **[POS] 12. Admin Triggers SePay Sync -> 200** (`POST {{baseUrl}}/api/admin/billing/transactions/sync-sepay`)
14. **[NEG] 13. Admin Records Transaction Incomplete Body -> 400** (`POST {{baseUrl}}/api/admin/billing/transactions`)
15. **[NEG] 14. Admin Confirms Non-Existent Transaction -> 409** (`PATCH {{baseUrl}}/api/admin/billing/transactions/00000000-0000-0000-0000-000000000099/confirm`)
16. **[NEG] 15. Admin Fails Non-Existent Transaction -> 409** (`PATCH {{baseUrl}}/api/admin/billing/transactions/00000000-0000-0000-0000-000000000099/fail`)
17. **[NEG] 16. Admin Refunds Non-Existent Transaction -> 409** (`PATCH {{baseUrl}}/api/admin/billing/transactions/00000000-0000-0000-0000-000000000099/refund`)
18. **[NEG] 17. SePay Webhook Unauthenticated / Unconfigured -> 401/503** (`POST {{baseUrl}}/api/webhooks/sepay`)
19. **[SETUP] 18. Switch to Student for Order QR/Check Checks** (`POST {{baseUrl}}/api/auth/login`)
20. **[NEG] 19. Student Refresh QR on Missing Order -> 409/503** (`POST {{baseUrl}}/api/billing/orders/00000000-0000-0000-0000-000000000099/qr`)
21. **[NEG] 20. Student Checks Missing Order Status -> 404** (`POST {{baseUrl}}/api/billing/orders/00000000-0000-0000-0000-000000000099/check`)
