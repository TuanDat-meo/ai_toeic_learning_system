UPDATE learning_feature_catalog
SET control_type = CASE
        WHEN feature_key IN ('GRAMMAR', 'VOCABULARY', 'LISTENING', 'READING',
                             'MOCK_TEST_EXAM', 'MOCK_TEST_PRACTICE') THEN 'METERED'
        ELSE 'TOGGLE'
    END,
    allowed_units = CASE
        WHEN feature_key IN ('GRAMMAR', 'VOCABULARY', 'LISTENING', 'READING',
                             'MOCK_TEST_EXAM', 'MOCK_TEST_PRACTICE')
            THEN '["sessions"]'::jsonb
        ELSE '[]'::jsonb
    END,
    allowed_periods = CASE
        WHEN feature_key IN ('MOCK_TEST_EXAM', 'MOCK_TEST_PRACTICE')
            THEN '["WEEK"]'::jsonb
        WHEN feature_key IN ('GRAMMAR', 'VOCABULARY', 'LISTENING', 'READING')
            THEN '["DAY","WEEK","MONTH","PLAN_TERM"]'::jsonb
        ELSE '[]'::jsonb
    END,
    description = CASE feature_key
        WHEN 'GRAMMAR' THEN 'Quota chung cho các hoạt động ngữ pháp.'
        WHEN 'VOCABULARY' THEN 'Quota chung cho flashcard và mini-game từ vựng.'
        WHEN 'LISTENING' THEN 'Quota chung cho Dictation và luyện Listening Part 1–4.'
        WHEN 'READING' THEN 'Quota chung cho các hoạt động Reading.'
        WHEN 'READING_PRACTICE' THEN 'Bắt đầu một lượt luyện Reading; dùng chung quota Reading.'
        WHEN 'MOCK_TEST' THEN 'Nhóm quyền truy cập các chế độ thi thử.'
        WHEN 'MOCK_TEST_EXAM' THEN 'Bắt đầu một bài thi thử có tính giờ; quota riêng theo tuần.'
        WHEN 'MOCK_TEST_PRACTICE' THEN 'Bắt đầu một phiên luyện đề theo phần; quota riêng theo tuần.'
        ELSE description
    END,
    updated_at = now()
WHERE feature_key IN (
    'GRAMMAR', 'GRAMMAR_QUIZ',
    'VOCABULARY', 'VOCABULARY_FLASHCARDS', 'VOCABULARY_GAME',
    'LISTENING', 'LISTENING_DICTATION', 'LISTENING_PART_PRACTICE',
    'READING', 'READING_PRACTICE', 'READING_AI_ASK',
    'MOCK_TEST', 'MOCK_TEST_EXAM', 'MOCK_TEST_PRACTICE'
);

UPDATE subscription_plans
SET entitlements = jsonb_set(
        COALESCE(entitlements, '{}'::jsonb),
        ARRAY[quota.feature_key],
        COALESCE(
            entitlements -> quota.feature_key,
            jsonb_build_object(
                'enabled', COALESCE((entitlements -> quota.parent_key ->> 'enabled')::boolean, true),
                'config', '{}'::jsonb
            )
        ) || jsonb_build_object(
            'enabled', true,
            'limit', quota.quota_limit,
            'unit', 'sessions',
            'period', quota.quota_period
        ),
        true
    ),
    updated_at = now()
FROM (VALUES
    ('FREE', 'GRAMMAR', NULL, 5::bigint, 'DAY'),
    ('PRO', 'GRAMMAR', NULL, 50::bigint, 'DAY'),
    ('PREMIUM', 'GRAMMAR', NULL, NULL::bigint, 'DAY'),
    ('FREE', 'VOCABULARY', NULL, 10::bigint, 'DAY'),
    ('PRO', 'VOCABULARY', NULL, 100::bigint, 'DAY'),
    ('PREMIUM', 'VOCABULARY', NULL, NULL::bigint, 'DAY'),
    ('FREE', 'LISTENING', NULL, 10::bigint, 'DAY'),
    ('PRO', 'LISTENING', NULL, 50::bigint, 'DAY'),
    ('PREMIUM', 'LISTENING', NULL, NULL::bigint, 'DAY'),
    ('FREE', 'READING', NULL, 10::bigint, 'DAY'),
    ('PRO', 'READING', NULL, 50::bigint, 'DAY'),
    ('PREMIUM', 'READING', NULL, NULL::bigint, 'DAY'),
    ('FREE', 'MOCK_TEST_EXAM', 'MOCK_TEST', 1::bigint, 'WEEK'),
    ('PRO', 'MOCK_TEST_EXAM', 'MOCK_TEST', 10::bigint, 'WEEK'),
    ('PREMIUM', 'MOCK_TEST_EXAM', 'MOCK_TEST', NULL::bigint, 'WEEK'),
    ('FREE', 'MOCK_TEST_PRACTICE', 'MOCK_TEST', 3::bigint, 'WEEK'),
    ('PRO', 'MOCK_TEST_PRACTICE', 'MOCK_TEST', 30::bigint, 'WEEK'),
    ('PREMIUM', 'MOCK_TEST_PRACTICE', 'MOCK_TEST', NULL::bigint, 'WEEK')
) AS quota(plan_category, feature_key, parent_key, quota_limit, quota_period)
WHERE subscription_plans.plan_category = quota.plan_category;

UPDATE subscription_plans
SET entitlements = jsonb_set(
        COALESCE(entitlements, '{}'::jsonb),
        ARRAY['MOCK_TEST'],
        COALESCE(entitlements -> 'MOCK_TEST', '{"config":{}}'::jsonb)
            || '{"enabled":true}'::jsonb
            || '{"limit":null,"unit":null,"period":null}'::jsonb,
        true
    ),
    updated_at = now()
WHERE plan_category IN ('FREE', 'PRO', 'PREMIUM');

UPDATE subscription_plans
SET entitlements = entitlements
        || jsonb_build_object(
            'READING_PRACTICE',
            COALESCE(entitlements -> 'READING_PRACTICE', '{"enabled":true,"config":{}}'::jsonb)
                || '{"limit":null,"unit":null,"period":null}'::jsonb,
            'READING_AI_ASK',
            COALESCE(entitlements -> 'READING_AI_ASK', '{"enabled":false,"config":{}}'::jsonb)
                || '{"limit":null,"unit":null,"period":null}'::jsonb
        ),
    updated_at = now()
WHERE plan_category IN ('FREE', 'PRO', 'PREMIUM');

UPDATE user_subscriptions AS subscription
SET entitlements_snapshot = jsonb_set(
        COALESCE(subscription.entitlements_snapshot, '{}'::jsonb),
        ARRAY[quota.feature_key],
        COALESCE(
            subscription.entitlements_snapshot -> quota.feature_key,
            subscription_plans.entitlements -> quota.feature_key,
            jsonb_build_object(
                'enabled', COALESCE(
                    (subscription.entitlements_snapshot -> quota.parent_key ->> 'enabled')::boolean,
                    (subscription_plans.entitlements -> quota.parent_key ->> 'enabled')::boolean,
                    true
                ),
                'config', '{}'::jsonb
            )
        ) || jsonb_build_object(
            'enabled', true,
            'limit', quota.quota_limit,
            'unit', 'sessions',
            'period', quota.quota_period
        ),
        true
    ),
    updated_at = now()
FROM subscription_plans,
     (VALUES
         ('FREE', 'GRAMMAR', NULL, 5::bigint, 'DAY'),
         ('PRO', 'GRAMMAR', NULL, 50::bigint, 'DAY'),
         ('PREMIUM', 'GRAMMAR', NULL, NULL::bigint, 'DAY'),
         ('FREE', 'VOCABULARY', NULL, 10::bigint, 'DAY'),
         ('PRO', 'VOCABULARY', NULL, 100::bigint, 'DAY'),
         ('PREMIUM', 'VOCABULARY', NULL, NULL::bigint, 'DAY'),
         ('FREE', 'LISTENING', NULL, 10::bigint, 'DAY'),
         ('PRO', 'LISTENING', NULL, 50::bigint, 'DAY'),
         ('PREMIUM', 'LISTENING', NULL, NULL::bigint, 'DAY'),
         ('FREE', 'READING', NULL, 10::bigint, 'DAY'),
         ('PRO', 'READING', NULL, 50::bigint, 'DAY'),
         ('PREMIUM', 'READING', NULL, NULL::bigint, 'DAY'),
         ('FREE', 'MOCK_TEST_EXAM', 'MOCK_TEST', 1::bigint, 'WEEK'),
         ('PRO', 'MOCK_TEST_EXAM', 'MOCK_TEST', 10::bigint, 'WEEK'),
         ('PREMIUM', 'MOCK_TEST_EXAM', 'MOCK_TEST', NULL::bigint, 'WEEK'),
         ('FREE', 'MOCK_TEST_PRACTICE', 'MOCK_TEST', 3::bigint, 'WEEK'),
         ('PRO', 'MOCK_TEST_PRACTICE', 'MOCK_TEST', 30::bigint, 'WEEK'),
         ('PREMIUM', 'MOCK_TEST_PRACTICE', 'MOCK_TEST', NULL::bigint, 'WEEK')
     ) AS quota(plan_category, feature_key, parent_key, quota_limit, quota_period)
WHERE subscription.plan_id = subscription_plans.id
  AND subscription_plans.plan_category = quota.plan_category
  AND subscription.status IN ('ACTIVE', 'SCHEDULED')
  AND (subscription.end_at IS NULL OR subscription.end_at > now());

UPDATE user_subscriptions
SET entitlements_snapshot = entitlements_snapshot
        || jsonb_build_object(
            'READING_PRACTICE',
            COALESCE(
                entitlements_snapshot -> 'READING_PRACTICE',
                '{"enabled":true,"config":{}}'::jsonb
            ) || '{"limit":null,"unit":null,"period":null}'::jsonb,
            'READING_AI_ASK',
            COALESCE(
                entitlements_snapshot -> 'READING_AI_ASK',
                '{"enabled":false,"config":{}}'::jsonb
            ) || '{"limit":null,"unit":null,"period":null}'::jsonb
        ),
    updated_at = now()
WHERE status IN ('ACTIVE', 'SCHEDULED')
  AND (end_at IS NULL OR end_at > now())
  AND plan_id IN (
      SELECT id FROM subscription_plans WHERE plan_category IN ('FREE', 'PRO', 'PREMIUM')
  );

UPDATE user_subscriptions
SET entitlements_snapshot = jsonb_set(
        COALESCE(entitlements_snapshot, '{}'::jsonb),
        ARRAY['MOCK_TEST'],
        COALESCE(entitlements_snapshot -> 'MOCK_TEST', '{"config":{}}'::jsonb)
            || '{"enabled":true}'::jsonb
            || '{"limit":null,"unit":null,"period":null}'::jsonb,
        true
    ),
    updated_at = now()
WHERE status IN ('ACTIVE', 'SCHEDULED')
  AND (end_at IS NULL OR end_at > now())
  AND plan_id IN (
      SELECT id FROM subscription_plans WHERE plan_category IN ('FREE', 'PRO', 'PREMIUM')
  );

INSERT INTO feature_usage (
    user_subscription_id, feature_key, period_start, period_end, usage_count
)
SELECT user_subscription_id, 'READING', period_start, period_end, usage_count
FROM feature_usage
WHERE feature_key = 'READING_PRACTICE'
ON CONFLICT (user_subscription_id, feature_key, period_start)
DO UPDATE SET
    usage_count = feature_usage.usage_count + EXCLUDED.usage_count,
    period_end = GREATEST(feature_usage.period_end, EXCLUDED.period_end),
    updated_at = now();

DELETE FROM feature_usage_operations old_operation
USING feature_usage_operations reading_operation
WHERE old_operation.feature_key = 'READING_PRACTICE'
  AND reading_operation.feature_key = 'READING'
  AND old_operation.user_subscription_id = reading_operation.user_subscription_id
  AND old_operation.operation_id = reading_operation.operation_id;

UPDATE feature_usage_operations
SET feature_key = 'READING'
WHERE feature_key = 'READING_PRACTICE';

DELETE FROM feature_usage
WHERE feature_key = 'READING_PRACTICE';
