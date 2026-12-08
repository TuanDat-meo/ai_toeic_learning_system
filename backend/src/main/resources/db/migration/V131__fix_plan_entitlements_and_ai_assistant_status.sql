-- Make AI_ASSISTANT available in the learning feature catalog so PRO/PREMIUM quotas track & enforce properly.
UPDATE learning_feature_catalog
SET lifecycle_status = 'AVAILABLE',
    description = 'Hỏi đáp cùng Trợ lý AI TOEIC theo hạn mức của gói học.',
    updated_at = now()
WHERE feature_key = 'AI_ASSISTANT';

-- Ensure FREE plan (if active) has base learning features enabled (with AI disabled) just like FREE_PLAN.
UPDATE subscription_plans
SET entitlements = entitlements || jsonb_build_object(
        'VOCABULARY', COALESCE(entitlements -> 'VOCABULARY', '{"enabled":true,"limit":null,"unit":"sessions","period":"DAY","config":{}}'::jsonb),
        'GRAMMAR', COALESCE(entitlements -> 'GRAMMAR', '{"enabled":true,"limit":null,"unit":"sessions","period":"DAY","config":{}}'::jsonb),
        'LISTENING', COALESCE(entitlements -> 'LISTENING', '{"enabled":true,"limit":null,"unit":"sessions","period":"DAY","config":{}}'::jsonb),
        'READING', COALESCE(entitlements -> 'READING', '{"enabled":true,"limit":null,"unit":null,"period":null,"config":{}}'::jsonb),
        'MOCK_TEST', COALESCE(entitlements -> 'MOCK_TEST', '{"enabled":true,"limit":null,"unit":"sessions","period":"DAY","config":{}}'::jsonb),
        'COMMUNITY', COALESCE(entitlements -> 'COMMUNITY', '{"enabled":true,"limit":null,"unit":null,"period":null,"config":{}}'::jsonb)
    ),
    updated_at = now()
WHERE status = 'ACTIVE'
  AND plan_category = 'FREE';

-- Ensure active PRO and PREMIUM plans also include COMMUNITY when missing.
UPDATE subscription_plans
SET entitlements = entitlements || jsonb_build_object(
        'COMMUNITY', COALESCE(entitlements -> 'COMMUNITY', '{"enabled":true,"limit":null,"unit":null,"period":null,"config":{}}'::jsonb)
    ),
    updated_at = now()
WHERE status = 'ACTIVE'
  AND plan_category IN ('PRO', 'PREMIUM');

-- Normalize metered parent features (ensure unit/period are non-null) and populate child features in plans & active snapshots.
DO $$
DECLARE
    parent_key TEXT;
    child_key TEXT;
BEGIN
    FOREACH parent_key IN ARRAY ARRAY['LISTENING', 'VOCABULARY', 'GRAMMAR', 'MOCK_TEST']
    LOOP
        UPDATE subscription_plans
        SET entitlements = jsonb_set(
                entitlements,
                ARRAY[parent_key],
                (entitlements -> parent_key) || jsonb_build_object(
                    'unit', COALESCE(entitlements -> parent_key ->> 'unit', 'sessions'),
                    'period', COALESCE(entitlements -> parent_key ->> 'period', 'DAY')
                ),
                true
            ),
            updated_at = now()
        WHERE entitlements ? parent_key
          AND ((entitlements -> parent_key ->> 'unit') IS NULL OR (entitlements -> parent_key ->> 'period') IS NULL);

        UPDATE user_subscriptions
        SET entitlements_snapshot = jsonb_set(
                entitlements_snapshot,
                ARRAY[parent_key],
                (entitlements_snapshot -> parent_key) || jsonb_build_object(
                    'unit', COALESCE(entitlements_snapshot -> parent_key ->> 'unit', 'sessions'),
                    'period', COALESCE(entitlements_snapshot -> parent_key ->> 'period', 'DAY')
                ),
                true
            ),
            updated_at = now()
        WHERE entitlements_snapshot ? parent_key
          AND ((entitlements_snapshot -> parent_key ->> 'unit') IS NULL OR (entitlements_snapshot -> parent_key ->> 'period') IS NULL);
    END LOOP;

    FOR child_key, parent_key IN
        SELECT pairs.child_key, pairs.parent_key
        FROM (VALUES
            ('LISTENING_DICTATION', 'LISTENING'),
            ('LISTENING_PART_PRACTICE', 'LISTENING'),
            ('VOCABULARY_FLASHCARDS', 'VOCABULARY'),
            ('VOCABULARY_GAME', 'VOCABULARY'),
            ('GRAMMAR_QUIZ', 'GRAMMAR'),
            ('READING_PRACTICE', 'READING'),
            ('MOCK_TEST_EXAM', 'MOCK_TEST'),
            ('MOCK_TEST_PRACTICE', 'MOCK_TEST')
        ) AS pairs(child_key, parent_key)
    LOOP
        UPDATE subscription_plans
        SET entitlements = jsonb_set(
                entitlements,
                ARRAY[child_key],
                jsonb_build_object(
                    'enabled', COALESCE((entitlements -> parent_key ->> 'enabled')::boolean, false),
                    'limit', NULL,
                    'unit', CASE WHEN child_key = 'READING_PRACTICE' THEN 'sessions' ELSE NULL END,
                    'period', CASE WHEN child_key = 'READING_PRACTICE' THEN 'DAY' ELSE NULL END,
                    'config', '{}'::jsonb
                ),
                true
            ),
            updated_at = now()
        WHERE entitlements ? parent_key
          AND NOT (entitlements ? child_key);

        UPDATE user_subscriptions
        SET entitlements_snapshot = jsonb_set(
                entitlements_snapshot,
                ARRAY[child_key],
                jsonb_build_object(
                    'enabled', COALESCE((entitlements_snapshot -> parent_key ->> 'enabled')::boolean, false),
                    'limit', NULL,
                    'unit', CASE WHEN child_key = 'READING_PRACTICE' THEN 'sessions' ELSE NULL END,
                    'period', CASE WHEN child_key = 'READING_PRACTICE' THEN 'DAY' ELSE NULL END,
                    'config', '{}'::jsonb
                ),
                true
            ),
            updated_at = now()
        WHERE entitlements_snapshot ? parent_key
          AND NOT (entitlements_snapshot ? child_key);
    END LOOP;
END;
$$;
