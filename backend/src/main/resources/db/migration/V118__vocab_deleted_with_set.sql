-- =============================================================================
-- V118: Track vocabulary_set_words deleted together with a soft-deleted set
-- =============================================================================

ALTER TABLE vocabulary_set_words
    ADD COLUMN IF NOT EXISTS deleted_with_set BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_vocab_set_words_deleted_with_set
    ON vocabulary_set_words (set_id)
    WHERE deleted_at IS NOT NULL AND deleted_with_set = TRUE;
