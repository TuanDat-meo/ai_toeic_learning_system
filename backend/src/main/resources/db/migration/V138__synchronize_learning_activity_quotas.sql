WITH quota_features(plan_category, feature_key, parent_key, quota_limit, quota_period) AS (
    VALUES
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
),
plan_quota_entitlements AS (
    SELECT plan.id,
           jsonb_object_agg(
               quota.feature_key,
               COALESCE(
                   plan.entitlements -> quota.feature_key,
                   jsonb_build_object(
                       'enabled', COALESCE(
                           (plan.entitlements -> quota.parent_key ->> 'enabled')::boolean,
                           true
                       ),
                       'config', '{}'::jsonb
                   )
               ) || jsonb_build_object(
                   'enabled', true,
                   'limit', quota.quota_limit,
                   'unit', 'sessions',
                   'period', quota.quota_period
               )
           ) AS quota_entitlements
    FROM subscription_plans AS plan
    JOIN quota_features AS quota ON quota.plan_category = plan.plan_category
    GROUP BY plan.id
)
UPDATE subscription_plans AS plan
SET entitlements = COALESCE(plan.entitlements, '{}'::jsonb) || quota.quota_entitlements,
    updated_at = now()
FROM plan_quota_entitlements AS quota
WHERE plan.id = quota.id;

UPDATE subscription_plans
SET entitlements = jsonb_set(
        COALESCE(entitlements, '{}'::jsonb),
        ARRAY['MOCK_TEST'],
        COALESCE(entitlements -> 'MOCK_TEST', '{"config":{}}'::jsonb)
            || '{"enabled":true,"limit":null,"unit":null,"period":null}'::jsonb,
        true
    ),
    updated_at = now()
WHERE plan_category IN ('FREE', 'PRO', 'PREMIUM');

WITH quota_features(plan_category, feature_key, parent_key, quota_limit, quota_period) AS (
    VALUES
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
),
subscription_quota_entitlements AS (
    SELECT subscription.id,
           jsonb_object_agg(
               quota.feature_key,
               COALESCE(
                   subscription.entitlements_snapshot -> quota.feature_key,
                   plan.entitlements -> quota.feature_key,
                   jsonb_build_object(
                       'enabled', COALESCE(
                           (subscription.entitlements_snapshot -> quota.parent_key ->> 'enabled')::boolean,
                           (plan.entitlements -> quota.parent_key ->> 'enabled')::boolean,
                           true
                       ),
                       'config', '{}'::jsonb
                   )
               ) || jsonb_build_object(
                   'enabled', true,
                   'limit', quota.quota_limit,
                   'unit', 'sessions',
                   'period', quota.quota_period
               )
           ) AS quota_entitlements
    FROM user_subscriptions AS subscription
    JOIN subscription_plans AS plan ON plan.id = subscription.plan_id
    JOIN quota_features AS quota ON quota.plan_category = plan.plan_category
    WHERE subscription.status IN ('ACTIVE', 'SCHEDULED')
      AND (subscription.end_at IS NULL OR subscription.end_at > now())
    GROUP BY subscription.id
)
UPDATE user_subscriptions AS subscription
SET entitlements_snapshot = COALESCE(subscription.entitlements_snapshot, '{}'::jsonb)
        || quota.quota_entitlements,
    updated_at = now()
FROM subscription_quota_entitlements AS quota
WHERE subscription.id = quota.id;

UPDATE user_subscriptions
SET entitlements_snapshot = jsonb_set(
        COALESCE(entitlements_snapshot, '{}'::jsonb),
        ARRAY['MOCK_TEST'],
        COALESCE(entitlements_snapshot -> 'MOCK_TEST', '{"config":{}}'::jsonb)
            || '{"enabled":true,"limit":null,"unit":null,"period":null}'::jsonb,
        true
    ),
    updated_at = now()
WHERE status IN ('ACTIVE', 'SCHEDULED')
  AND (end_at IS NULL OR end_at > now())
  AND plan_id IN (
      SELECT id FROM subscription_plans WHERE plan_category IN ('FREE', 'PRO', 'PREMIUM')
  );
