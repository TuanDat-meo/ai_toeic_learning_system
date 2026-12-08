-- U122: Rollback V122 mock_test_items compose columns

ALTER TABLE mock_test_items
    DROP CONSTRAINT IF EXISTS ck_mock_test_items_creation_source;

ALTER TABLE mock_test_items
    DROP COLUMN IF EXISTS target_structure,
    DROP COLUMN IF EXISTS creation_source,
    DROP COLUMN IF EXISTS version;
