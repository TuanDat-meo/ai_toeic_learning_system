-- Rollback for V119__upgrade_question_bank_aggregation.sql

ALTER TABLE listening_dictation_cards
    DROP COLUMN IF EXISTS origin_test_id;

ALTER TABLE reading_exercise_cards
    DROP COLUMN IF EXISTS origin_test_id;

DROP TABLE IF EXISTS question_bank_vocabulary;

DROP INDEX IF EXISTS idx_qb_stimulus;
DROP INDEX IF EXISTS idx_qb_filter_builder;
DROP INDEX IF EXISTS idx_qb_content_hash;
DROP INDEX IF EXISTS uq_qb_current_source_item;

ALTER TABLE toeic_question_bank
    DROP CONSTRAINT IF EXISTS ck_qb_approval_status,
    DROP CONSTRAINT IF EXISTS ck_qb_source_status,
    DROP CONSTRAINT IF EXISTS ck_qb_origin;

ALTER TABLE toeic_question_bank
    DROP COLUMN IF EXISTS is_current,
    DROP COLUMN IF EXISTS parent_question_id,
    DROP COLUMN IF EXISTS version,
    DROP COLUMN IF EXISTS content_hash,
    DROP COLUMN IF EXISTS group_order,
    DROP COLUMN IF EXISTS stimulus_id,
    DROP COLUMN IF EXISTS deleted_at,
    DROP COLUMN IF EXISTS approval_status,
    DROP COLUMN IF EXISTS edited_by_admin,
    DROP COLUMN IF EXISTS auto_generated,
    DROP COLUMN IF EXISTS source_status,
    DROP COLUMN IF EXISTS source_item_key,
    DROP COLUMN IF EXISTS source_id,
    DROP COLUMN IF EXISTS source_type,
    DROP COLUMN IF EXISTS origin;

DROP TABLE IF EXISTS question_bank_stimuli;
