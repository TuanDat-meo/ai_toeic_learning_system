-- Central source registry and status/difficulty metadata for Question Bank.

ALTER TABLE toeic_question_bank
    DROP CONSTRAINT IF EXISTS ck_qb_origin;

ALTER TABLE toeic_question_bank
    ADD CONSTRAINT ck_qb_origin
    CHECK (origin IS NULL OR origin IN (
        'MANUAL','IMPORT','IMPORT_FILE','READING','LISTENING','MOCK_TEST','GRAMMAR','VOCABULARY'
    ));

ALTER TABLE toeic_question_bank
    ADD COLUMN IF NOT EXISTS status_reason TEXT,
    ADD COLUMN IF NOT EXISTS status_set_by_admin BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS difficulty_source VARCHAR(24),
    ADD COLUMN IF NOT EXISTS ai_model VARCHAR(128),
    ADD COLUMN IF NOT EXISTS ai_prompt_version VARCHAR(64),
    ADD COLUMN IF NOT EXISTS import_batch_id UUID,
    ADD COLUMN IF NOT EXISTS conflict_status VARCHAR(16),
    ADD COLUMN IF NOT EXISTS conflict_detail TEXT;

ALTER TABLE toeic_question_bank
    DROP CONSTRAINT IF EXISTS ck_qb_approval_status;

ALTER TABLE toeic_question_bank
    ADD CONSTRAINT ck_qb_approval_status
    CHECK (approval_status IN ('DRAFT','APPROVED','REJECTED'));

UPDATE toeic_question_bank
SET difficulty_source = CASE
    WHEN difficulty_source IN ('SOURCE','RULE_BASED','AI_ESTIMATED','MANUAL') THEN difficulty_source
    ELSE 'RULE_BASED'
END
WHERE difficulty_source IS NULL;

ALTER TABLE toeic_question_bank
    ADD CONSTRAINT ck_qb_difficulty_source
    CHECK (difficulty_source IS NULL OR difficulty_source IN ('SOURCE','RULE_BASED','AI_ESTIMATED','MANUAL'));

ALTER TABLE toeic_question_bank
    ADD CONSTRAINT ck_qb_conflict_status
    CHECK (conflict_status IS NULL OR conflict_status IN ('NONE','CONFLICT','DUPLICATE'));

CREATE TABLE IF NOT EXISTS question_bank_sources (
    id BIGSERIAL PRIMARY KEY,
    question_id BIGINT NOT NULL REFERENCES toeic_question_bank(id) ON DELETE CASCADE,
    origin VARCHAR(32) NOT NULL,
    source_type VARCHAR(64) NOT NULL,
    source_id VARCHAR(128) NOT NULL,
    source_question_key VARCHAR(128) NOT NULL,
    source_status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    synced_at TIMESTAMP NOT NULL DEFAULT now(),
    source_metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    deleted_at TIMESTAMP,
    CONSTRAINT uq_qb_source_item UNIQUE (source_type, source_id, source_question_key),
    CONSTRAINT ck_qb_multi_source_status CHECK (source_status IN ('ACTIVE','ORPHANED')),
    CONSTRAINT ck_qb_multi_source_origin CHECK (
        origin IN ('VOCABULARY','GRAMMAR','READING','LISTENING','MOCK_TEST','MANUAL','IMPORT','IMPORT_FILE')
    )
);

CREATE INDEX IF NOT EXISTS idx_qb_sources_question ON question_bank_sources(question_id);
CREATE INDEX IF NOT EXISTS idx_qb_sources_source ON question_bank_sources(source_type, source_id);

INSERT INTO question_bank_sources (
    question_id, origin, source_type, source_id, source_question_key, source_status, synced_at
)
SELECT id,
       CASE
           WHEN origin IS NULL THEN 'MANUAL'
           ELSE origin
       END,
       COALESCE(source_type, 'MANUAL'),
       COALESCE(source_id, 'LEGACY-' || id::text),
       COALESCE(source_item_key, 'LEGACY-' || id::text),
       source_status,
       COALESCE(updated_at, created_at, now())
FROM toeic_question_bank
WHERE is_current = TRUE
  AND deleted_at IS NULL
ON CONFLICT (source_type, source_id, source_question_key) DO UPDATE
SET question_id = EXCLUDED.question_id,
    origin = EXCLUDED.origin,
    source_status = EXCLUDED.source_status,
    synced_at = EXCLUDED.synced_at,
    deleted_at = NULL;

ALTER TABLE question_bank_vocabulary
    ADD COLUMN IF NOT EXISTS confidence DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS confirmed_by_admin BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_qb_vocab_confirmed
    ON question_bank_vocabulary (confirmed_by_admin)
    WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS question_bank_import_batches (
    id UUID PRIMARY KEY,
    file_name VARCHAR(255) NOT NULL,
    origin VARCHAR(32) NOT NULL DEFAULT 'IMPORT_FILE',
    dry_run BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    total_rows INT NOT NULL DEFAULT 0,
    created_count INT NOT NULL DEFAULT 0,
    duplicate_count INT NOT NULL DEFAULT 0,
    conflict_count INT NOT NULL DEFAULT 0,
    error_count INT NOT NULL DEFAULT 0,
    report JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    committed_at TIMESTAMP,
    CONSTRAINT ck_qb_import_status CHECK (status IN ('PENDING','COMMITTED','ROLLED_BACK','FAILED'))
);
