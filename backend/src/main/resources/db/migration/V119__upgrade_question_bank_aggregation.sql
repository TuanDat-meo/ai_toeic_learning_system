-- V119: Upgrade toeic_question_bank for centralized aggregation, shared stimuli,
-- vocabulary bidirectional linking, versioning, and loop-prevention markers.

-- 1. Shared stimuli table (Part 3/4/6/7, including multi-passage Part 7)
CREATE TABLE IF NOT EXISTS question_bank_stimuli (
    id BIGSERIAL PRIMARY KEY,
    part VARCHAR(16) NOT NULL,
    passage TEXT,
    bilingual_passage TEXT,
    passages JSONB NOT NULL DEFAULT '[]'::jsonb,
    audio_url TEXT,
    image_url TEXT,
    transcript TEXT,
    translation TEXT,
    stimulus_hash VARCHAR(64),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_qb_stimuli_hash
    ON question_bank_stimuli (stimulus_hash)
    WHERE stimulus_hash IS NOT NULL;

-- 2. Extend toeic_question_bank (keep existing columns and constraints intact)
ALTER TABLE toeic_question_bank
    ADD COLUMN IF NOT EXISTS origin VARCHAR(32),
    ADD COLUMN IF NOT EXISTS source_type VARCHAR(64),
    ADD COLUMN IF NOT EXISTS source_id VARCHAR(128),
    ADD COLUMN IF NOT EXISTS source_item_key VARCHAR(128),
    ADD COLUMN IF NOT EXISTS source_status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN IF NOT EXISTS auto_generated BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS edited_by_admin BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS approval_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS stimulus_id BIGINT REFERENCES question_bank_stimuli(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS group_order INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS content_hash VARCHAR(64),
    ADD COLUMN IF NOT EXISTS version INT NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS parent_question_id BIGINT REFERENCES toeic_question_bank(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS is_current BOOLEAN NOT NULL DEFAULT TRUE;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_qb_origin') THEN
        ALTER TABLE toeic_question_bank
            ADD CONSTRAINT ck_qb_origin
            CHECK (origin IS NULL OR origin IN ('MANUAL', 'IMPORT', 'READING', 'LISTENING', 'MOCK_TEST', 'GRAMMAR'));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_qb_source_status') THEN
        ALTER TABLE toeic_question_bank
            ADD CONSTRAINT ck_qb_source_status
            CHECK (source_status IN ('ACTIVE', 'ORPHANED'));
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_qb_approval_status') THEN
        ALTER TABLE toeic_question_bank
            ADD CONSTRAINT ck_qb_approval_status
            CHECK (approval_status IN ('DRAFT', 'APPROVED'));
    END IF;
END $$;

-- Backfill approval_status = 'APPROVED' for pre-existing rows BEFORE backfilling origin/source_type
-- so existing questions remain selectable without changing current behavior (idempotent on re-run).
UPDATE toeic_question_bank
SET approval_status = 'APPROVED'
WHERE origin IS NULL
  AND source_type IS NULL
  AND auto_generated = FALSE
  AND approval_status = 'DRAFT';

-- Backfill source metadata from external_code matching anchored pattern ^MOCK-(.+)-Q([0-9]+)$
UPDATE toeic_question_bank
SET origin = 'MOCK_TEST',
    source_type = 'MOCK_TEST',
    source_id = (regexp_match(external_code, '^MOCK-(.+)-Q([0-9]+)$'))[1],
    source_item_key = 'Q' || (regexp_match(external_code, '^MOCK-(.+)-Q([0-9]+)$'))[2],
    auto_generated = TRUE
WHERE origin IS NULL
  AND source_type IS NULL
  AND external_code ~ '^MOCK-.+-Q[0-9]+$';

CREATE UNIQUE INDEX IF NOT EXISTS uq_qb_current_source_item
    ON toeic_question_bank (source_type, source_id, source_item_key)
    WHERE source_type IS NOT NULL
      AND source_item_key IS NOT NULL
      AND is_current = TRUE
      AND deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_qb_content_hash
    ON toeic_question_bank (content_hash)
    WHERE content_hash IS NOT NULL AND deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_qb_filter_builder
    ON toeic_question_bank (part, approval_status, source_status, is_current, deleted_at);

CREATE INDEX IF NOT EXISTS idx_qb_stimulus
    ON toeic_question_bank (stimulus_id, group_order)
    WHERE stimulus_id IS NOT NULL;

-- 3. Bidirectional question <-> vocabulary link table
CREATE TABLE IF NOT EXISTS question_bank_vocabulary (
    id BIGSERIAL PRIMARY KEY,
    question_id BIGINT NOT NULL REFERENCES toeic_question_bank(id) ON DELETE CASCADE,
    vocabulary_id VARCHAR(64) NOT NULL REFERENCES vocabulary_items(id) ON DELETE CASCADE,
    link_source VARCHAR(16) NOT NULL DEFAULT 'AUTO',
    deleted_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_qb_vocab_pair UNIQUE (question_id, vocabulary_id),
    CONSTRAINT ck_qb_vocab_link_source CHECK (link_source IN ('AUTO', 'MANUAL'))
);

CREATE INDEX IF NOT EXISTS idx_qb_vocab_vocabulary
    ON question_bank_vocabulary (vocabulary_id)
    WHERE deleted_at IS NULL;

-- 4. Origin markers on synced Reading/Listening cards to prevent reverse-sync loops
ALTER TABLE reading_exercise_cards
    ADD COLUMN IF NOT EXISTS origin_test_id INT;

ALTER TABLE listening_dictation_cards
    ADD COLUMN IF NOT EXISTS origin_test_id INT;
