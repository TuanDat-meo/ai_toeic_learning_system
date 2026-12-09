-- V122: Add version (optimistic locking), creation_source, and target_structure to mock_test_items
-- for Step 5 Question Bank -> Mock Test composition.

ALTER TABLE mock_test_items
    ADD COLUMN IF NOT EXISTS version INT NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS creation_source VARCHAR(32) NOT NULL DEFAULT 'IMPORT',
    ADD COLUMN IF NOT EXISTS target_structure JSONB;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_mock_test_items_creation_source'
    ) THEN
        ALTER TABLE mock_test_items
            ADD CONSTRAINT ck_mock_test_items_creation_source
                CHECK (creation_source IN ('IMPORT', 'QUESTION_BANK', 'MANUAL'));
    END IF;
END $$;
