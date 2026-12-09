-- =============================================================================
-- V116: Centralize vocabulary management (sets, shared words, auto-extraction)
-- =============================================================================
-- Safe, idempotent migration on top of vocabulary_test_sets, vocabulary_items,
-- and vocabulary_set_words. Preserves all existing student progress
-- (user_vocabulary_progress, vocabulary_learning_events) and existing FKs.
-- =============================================================================

-- ---------------------------------------------------------------------------
-- 1. NÂNG CẤP BẢNG vocabulary_test_sets (vocab_set)
-- ---------------------------------------------------------------------------
ALTER TABLE vocabulary_test_sets
    ADD COLUMN IF NOT EXISTS origin VARCHAR(24) NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN IF NOT EXISTS source_type VARCHAR(32),
    ADD COLUMN IF NOT EXISTS source_id VARCHAR(128),
    ADD COLUMN IF NOT EXISTS source_status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN IF NOT EXISTS auto_generated BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS name_locked BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_vocab_test_sets_origin'
    ) THEN
        ALTER TABLE vocabulary_test_sets
            ADD CONSTRAINT ck_vocab_test_sets_origin
            CHECK (origin IN ('MANUAL', 'IMPORT', 'READING', 'LISTENING', 'MOCK_TEST', 'GRAMMAR', 'QUESTION_BANK'));
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_vocab_test_sets_source_status'
    ) THEN
        ALTER TABLE vocabulary_test_sets
            ADD CONSTRAINT ck_vocab_test_sets_source_status
            CHECK (source_status IN ('ACTIVE', 'ORPHANED'));
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_vocab_test_sets_source
    ON vocabulary_test_sets (source_type, source_id)
    WHERE source_type IS NOT NULL AND source_id IS NOT NULL AND deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_vocab_test_sets_origin_status
    ON vocabulary_test_sets (origin, status, source_status)
    WHERE deleted_at IS NULL;

-- Backfill origin = 'IMPORT' cho các bộ được tạo từ luồng import hàng loạt trước đây
UPDATE vocabulary_test_sets s
SET origin = 'IMPORT',
    updated_at = now()
WHERE s.origin = 'MANUAL'
  AND EXISTS (
      SELECT 1
      FROM import_items ii
      JOIN import_batches ib ON ib.id = ii.import_batch_id
      WHERE ib.content_type = 'VOCABULARY'
        AND COALESCE(ii.normalized_data ->> 'setId', ii.raw_data ->> 'setId') = s.id
  );

-- ---------------------------------------------------------------------------
-- 2. NÂNG CẤP BẢNG vocabulary_items (vocab_word chuẩn dùng chung)
-- ---------------------------------------------------------------------------
-- Cho phép set_id NULL để giữ từ ở trạng thái "chưa gán bộ" khi bộ gốc bị xóa mềm
ALTER TABLE vocabulary_items
    ALTER COLUMN set_id DROP NOT NULL;

ALTER TABLE vocabulary_items
    ADD COLUMN IF NOT EXISTS lemma VARCHAR(255),
    ADD COLUMN IF NOT EXISTS approval_status VARCHAR(16) NOT NULL DEFAULT 'APPROVED',
    ADD COLUMN IF NOT EXISTS edited_by_admin BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_vocab_items_approval_status'
    ) THEN
        ALTER TABLE vocabulary_items
            ADD CONSTRAINT ck_vocab_items_approval_status
            CHECK (approval_status IN ('DRAFT', 'APPROVED'));
    END IF;
END $$;

-- Backfill lemma chuẩn hóa (trim, lower, gộp khoảng trắng)
UPDATE vocabulary_items
SET lemma = lower(regexp_replace(trim(word), '\s+', ' ', 'g'))
WHERE (lemma IS NULL OR lemma = '')
  AND word IS NOT NULL;

-- Backfill edited_by_admin từ meaning_edited hiện có
UPDATE vocabulary_items
SET edited_by_admin = TRUE
WHERE meaning_edited = TRUE
  AND edited_by_admin = FALSE;

-- Index non-unique để tra cứu / phát hiện trùng theo (lemma, pos) mà không vỡ dữ liệu cũ
CREATE INDEX IF NOT EXISTS idx_vocab_items_lemma_pos
    ON vocabulary_items (lemma, lower(trim(COALESCE(part_of_speech, ''))))
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_vocab_items_approval_deleted
    ON vocabulary_items (approval_status)
    WHERE deleted_at IS NULL;

-- ---------------------------------------------------------------------------
-- 3. NÂNG CẤP BẢNG vocabulary_set_words (vocab_set_word - liên kết N-N)
-- ---------------------------------------------------------------------------
ALTER TABLE vocabulary_set_words
    ADD COLUMN IF NOT EXISTS context_sentence TEXT,
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

-- Backfill các từ đã tạo sau V50 nhưng chưa có dòng liên kết trong vocabulary_set_words
INSERT INTO vocabulary_set_words (set_id, word_id, order_index, created_at)
SELECT vi.set_id, vi.id, COALESCE(vi.order_index, 0), COALESCE(vi.created_at, now())
FROM vocabulary_items vi
WHERE vi.set_id IS NOT NULL
  AND EXISTS (SELECT 1 FROM vocabulary_test_sets s WHERE s.id = vi.set_id)
ON CONFLICT (set_id, word_id) DO NOTHING;

CREATE INDEX IF NOT EXISTS idx_vocab_set_words_active_set
    ON vocabulary_set_words (set_id, order_index)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_vocab_set_words_active_word
    ON vocabulary_set_words (word_id)
    WHERE deleted_at IS NULL;
