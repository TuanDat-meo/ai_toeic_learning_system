-- =============================================================================
-- U118: Rollback V118 deleted_with_set
-- =============================================================================

DROP INDEX IF EXISTS idx_vocab_set_words_deleted_with_set;

ALTER TABLE vocabulary_set_words
    DROP COLUMN IF EXISTS deleted_with_set;
