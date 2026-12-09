INSERT INTO learning_feature_catalog (
    feature_key,
    name,
    category,
    description,
    lifecycle_status,
    control_type,
    allowed_units,
    allowed_periods,
    config_fields,
    parent_feature_key,
    created_at,
    updated_at
)
SELECT feature.feature_key,
       feature.name,
       parent.category,
       feature.description,
       'AVAILABLE',
       'TOGGLE',
       '[]'::jsonb,
       '[]'::jsonb,
       '[]'::jsonb,
       feature.parent_feature_key,
       now(),
       now()
FROM (VALUES
    ('GRAMMAR_QUIZ', 'Luyện trắc nghiệm', 'Bắt đầu phiên làm quiz ngữ pháp; lượt dùng chung quota Ngữ pháp.', 'GRAMMAR'),
    ('VOCABULARY_FLASHCARDS', 'Flashcard', 'Bắt đầu phiên ôn từ bằng flashcard; lượt dùng chung quota Từ vựng.', 'VOCABULARY'),
    ('VOCABULARY_GAME', 'Mini-game', 'Bắt đầu phiên mini-game từ vựng; lượt dùng chung quota Từ vựng.', 'VOCABULARY')
) AS feature(feature_key, name, description, parent_feature_key)
JOIN learning_feature_catalog parent ON parent.feature_key = feature.parent_feature_key
ON CONFLICT (feature_key) DO UPDATE SET
    name = EXCLUDED.name,
    category = EXCLUDED.category,
    description = EXCLUDED.description,
    lifecycle_status = EXCLUDED.lifecycle_status,
    control_type = EXCLUDED.control_type,
    allowed_units = EXCLUDED.allowed_units,
    allowed_periods = EXCLUDED.allowed_periods,
    config_fields = EXCLUDED.config_fields,
    parent_feature_key = EXCLUDED.parent_feature_key,
    updated_at = now();

WITH child_features(child_key, parent_key) AS (
    VALUES
        ('GRAMMAR_QUIZ', 'GRAMMAR'),
        ('VOCABULARY_FLASHCARDS', 'VOCABULARY'),
        ('VOCABULARY_GAME', 'VOCABULARY')
)
UPDATE subscription_plans AS plan
SET entitlements = COALESCE(plan.entitlements, '{}'::jsonb) || (
        SELECT jsonb_object_agg(
            child.child_key,
            COALESCE(
                plan.entitlements -> child.child_key,
                jsonb_build_object(
                    'enabled', COALESCE((plan.entitlements -> child.parent_key ->> 'enabled')::boolean, false),
                    'config', '{}'::jsonb
                )
            ) || jsonb_build_object(
                'limit', NULL,
                'unit', NULL,
                'period', NULL,
                'config', COALESCE(plan.entitlements -> child.child_key -> 'config', '{}'::jsonb)
            )
        )
        FROM child_features AS child
        WHERE plan.entitlements ? child.parent_key
    ),
    updated_at = now()
WHERE EXISTS (
    SELECT 1 FROM child_features AS child
    WHERE plan.entitlements ? child.parent_key
);

WITH child_features(child_key, parent_key) AS (
    VALUES
        ('GRAMMAR_QUIZ', 'GRAMMAR'),
        ('VOCABULARY_FLASHCARDS', 'VOCABULARY'),
        ('VOCABULARY_GAME', 'VOCABULARY')
)
UPDATE user_subscriptions AS subscription
SET entitlements_snapshot = COALESCE(subscription.entitlements_snapshot, '{}'::jsonb) || (
        SELECT jsonb_object_agg(
            child.child_key,
            COALESCE(
                subscription.entitlements_snapshot -> child.child_key,
                jsonb_build_object(
                    'enabled', COALESCE(
                        (subscription.entitlements_snapshot -> child.parent_key ->> 'enabled')::boolean,
                        (plan.entitlements -> child.parent_key ->> 'enabled')::boolean,
                        false
                    ),
                    'config', '{}'::jsonb
                )
            ) || jsonb_build_object(
                'limit', NULL,
                'unit', NULL,
                'period', NULL,
                'config', COALESCE(subscription.entitlements_snapshot -> child.child_key -> 'config', '{}'::jsonb)
            )
        )
        FROM child_features AS child
        WHERE subscription.entitlements_snapshot ? child.parent_key
    ),
    updated_at = now()
FROM subscription_plans AS plan
WHERE subscription.plan_id = plan.id
  AND EXISTS (
      SELECT 1 FROM child_features AS child
      WHERE subscription.entitlements_snapshot ? child.parent_key
  )
  AND subscription.status IN ('ACTIVE', 'SCHEDULED')
  AND (subscription.end_at IS NULL OR subscription.end_at > now());
