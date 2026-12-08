-- =============================================================================
-- U116: Rollback centralize vocabulary management (V116)
-- =============================================================================
-- Lưu ý: Chỉ rollback các thay đổi schema (index, constraint, cột bổ sung).
-- Nếu có từ "chưa gán bộ" (set_id IS NULL), cần kiểm tra/gán lại trước khi
-- khôi phục ràng buộc NOT NULL trên vocabulary_items.set_id.
-- =============================================================================

-- 1. Rollback vocabulary_set_words
DROP INDEX IF EXISTS idx_vocab_set_words_active_word;
DROP INDEX IF EXISTS idx_vocab_set_words_active_set;

ALTER TABLE vocabulary_set_words
    DROP COLUMN IF EXISTS deleted_at,
    DROP COLUMN IF EXISTS context_sentence;

-- 2. Rollback vocabulary_items
DROP INDEX IF EXISTS idx_vocab_items_approval_deleted;
DROP INDEX IF EXISTS idx_vocab_items_lemma_pos;

ALTER TABLE vocabulary_items
    DROP CONSTRAINT IF EXISTS ck_vocab_items_approval_status;

ALTER TABLE vocabulary_items
    DROP COLUMN IF EXISTS deleted_at,
    DROP COLUMN IF EXISTS edited_by_admin,
    DROP COLUMN IF EXISTS approval_status,
    DROP COLUMN IF EXISTS lemma;

-- Chỉ khôi phục NOT NULL nếu không có dòng nào set_id IS NULL
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM vocabulary_items WHERE set_id IS NULL) THEN
        ALTER TABLE vocabulary_items ALTER COLUMN set_id SET NOT NULL;
    END IF;
END $$;

-- 3. Rollback vocabulary_test_sets
DROP INDEX IF EXISTS idx_vocab_test_sets_origin_status;
DROP INDEX IF EXISTS uq_vocab_test_sets_source;

ALTER TABLE vocabulary_test_sets
    DROP CONSTRAINT IF EXISTS ck_vocab_test_sets_source_status,
    DROP CONSTRAINT IF EXISTS ck_vocab_test_sets_origin;

ALTER TABLE vocabulary_test_sets
    DROP COLUMN IF EXISTS deleted_at,
    DROP COLUMN IF EXISTS name_locked,
    DROP COLUMN IF EXISTS auto_generated,
    DROP COLUMN IF EXISTS source_status,
    DROP COLUMN IF EXISTS source_id,
    DROP COLUMN IF EXISTS source_type,
    DROP COLUMN IF EXISTS origin;
