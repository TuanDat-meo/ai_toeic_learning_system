-- Add missing feature catalog keys used by frontend learning flows without altering plan entitlements.
INSERT INTO learning_feature_catalog (feature_key, name, category, description, control_type, lifecycle_status, parent_feature_key)
VALUES
    ('MOCK_TEST_PRACTICE', 'Luyện đề thi thử', COALESCE((SELECT category FROM learning_feature_catalog WHERE feature_key = 'MOCK_TEST'), 'LEARNING'), 'Luyện tập từng phần trên đề thi thử TOEIC.', 'METERED', 'AVAILABLE', 'MOCK_TEST'),
    ('MOCK_TEST_EXAM', 'Thi thử tính giờ', COALESCE((SELECT category FROM learning_feature_catalog WHERE feature_key = 'MOCK_TEST'), 'LEARNING'), 'Làm bài thi thử TOEIC chế độ tính giờ.', 'METERED', 'AVAILABLE', 'MOCK_TEST')
ON CONFLICT (feature_key) DO NOTHING;
