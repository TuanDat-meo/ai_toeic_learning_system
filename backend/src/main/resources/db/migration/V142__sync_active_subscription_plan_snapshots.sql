UPDATE user_subscriptions s
SET plan_code = p.code,
    plan_name = p.name,
    plan_features = p.features,
    max_ai_queries_per_day = p.max_ai_queries_per_day,
    capability_keys_snapshot = p.capability_keys,
    ai_access_mode = p.ai_access_mode,
    entitlements_snapshot = p.entitlements,
    updated_at = now()
FROM subscription_plans p
WHERE s.plan_id = p.id
  AND s.status IN ('ACTIVE', 'SCHEDULED')
  AND (s.end_at IS NULL OR s.end_at > now());