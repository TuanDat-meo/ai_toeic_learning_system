-- =============================================================================
-- U117: Rollback V117 vocabulary admin support
-- =============================================================================

DROP INDEX IF EXISTS idx_vocab_items_merged_into;
DROP INDEX IF EXISTS idx_vocab_items_lemma_pos_norm;

ALTER TABLE vocabulary_items
    DROP COLUMN IF EXISTS merged_into_id,
    DROP COLUMN IF EXISTS pos_norm;
