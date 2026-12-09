UPDATE learning_feature_catalog
SET name = 'Hỏi AI về Reading',
    description = 'Đặt câu hỏi cho gia sư AI dựa trên bài đọc và câu hỏi đang luyện; mỗi lần gửi tính một request.',
    lifecycle_status = 'AVAILABLE',
    control_type = 'METERED',
    allowed_units = '["requests"]'::jsonb,
    allowed_periods = '["DAY"]'::jsonb,
    updated_at = now()
WHERE feature_key = 'READING_AI_ASK';

WITH reading_ai_quotas(plan_category, quota_limit) AS (
    VALUES
        ('FREE', 7::bigint),
        ('PRO', 20::bigint),
        ('PREMIUM', NULL::bigint)
)
UPDATE subscription_plans AS plan
SET entitlements = jsonb_set(
        COALESCE(plan.entitlements, '{}'::jsonb),
        ARRAY['READING_AI_ASK'],
        COALESCE(plan.entitlements -> 'READING_AI_ASK', '{"config":{}}'::jsonb)
            || jsonb_build_object(
                'enabled', true,
                'limit', quota.quota_limit,
                'unit', 'requests',
                'period', 'DAY'
            ),
        true
    ),
    updated_at = now()
FROM reading_ai_quotas AS quota
WHERE plan.plan_category = quota.plan_category;

WITH reading_ai_quotas(plan_category, quota_limit) AS (
    VALUES
        ('FREE', 7::bigint),
        ('PRO', 20::bigint),
        ('PREMIUM', NULL::bigint)
)
UPDATE user_subscriptions AS subscription
SET entitlements_snapshot = jsonb_set(
        COALESCE(subscription.entitlements_snapshot, '{}'::jsonb),
        ARRAY['READING_AI_ASK'],
        COALESCE(
            subscription.entitlements_snapshot -> 'READING_AI_ASK',
            plan.entitlements -> 'READING_AI_ASK',
            '{"config":{}}'::jsonb
        ) || jsonb_build_object(
            'enabled', true,
            'limit', quota.quota_limit,
            'unit', 'requests',
            'period', 'DAY'
        ),
        true
    ),
    updated_at = now()
FROM subscription_plans AS plan,
     reading_ai_quotas AS quota
WHERE subscription.plan_id = plan.id
  AND plan.plan_category = quota.plan_category
  AND subscription.status IN ('ACTIVE', 'SCHEDULED')
  AND (subscription.end_at IS NULL OR subscription.end_at > now());
