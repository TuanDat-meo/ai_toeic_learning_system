ALTER TABLE toeic_question_bank
    ADD COLUMN IF NOT EXISTS merged_into_id BIGINT
        REFERENCES toeic_question_bank(id) ON DELETE RESTRICT;

WITH historical_merges AS (
    SELECT DISTINCT ON (duplicate.id)
           duplicate.id AS duplicate_id,
           c.canonical_question_id
    FROM question_bank_conflicts c
    JOIN toeic_question_bank duplicate
      ON duplicate.id = CASE
            WHEN c.canonical_question_id = c.question_id_a THEN c.question_id_b
            ELSE c.question_id_a
         END
    WHERE c.status = 'MERGED'
      AND c.canonical_question_id IS NOT NULL
      AND duplicate.conflict_status = 'DUPLICATE'
    ORDER BY duplicate.id, c.resolved_at DESC NULLS LAST, c.id DESC
)
UPDATE toeic_question_bank q
SET merged_into_id = historical_merges.canonical_question_id
FROM historical_merges
WHERE q.id = historical_merges.duplicate_id
  AND q.merged_into_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_toeic_question_bank_merged_into
    ON toeic_question_bank (merged_into_id)
    WHERE merged_into_id IS NOT NULL;

ALTER TABLE question_bank_conflicts
    ADD COLUMN IF NOT EXISTS question_hash_a TEXT,
    ADD COLUMN IF NOT EXISTS question_hash_b TEXT;

UPDATE question_bank_conflicts c
SET question_hash_a = a.content_hash,
    question_hash_b = b.content_hash
FROM toeic_question_bank a, toeic_question_bank b
WHERE a.id = c.question_id_a
  AND b.id = c.question_id_b
  AND (c.question_hash_a IS NULL OR c.question_hash_b IS NULL);

ALTER TABLE question_bank_conflicts
    ALTER COLUMN status TYPE VARCHAR(24);

DO $$
DECLARE
    c_name text;
BEGIN
    SELECT conname INTO c_name
    FROM pg_constraint
    WHERE conrelid = 'question_bank_conflicts'::regclass
      AND contype = 'c'
      AND pg_get_constraintdef(oid) LIKE '%status%';
    IF c_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE question_bank_conflicts DROP CONSTRAINT %I', c_name);
    END IF;
END $$;

ALTER TABLE question_bank_conflicts
    ADD CONSTRAINT ck_qb_conflict_status
        CHECK (status IN (
            'OPEN', 'MERGED', 'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED',
            'SUPERSEDED', 'ARCHIVED', 'REJECTED'
        ));

UPDATE question_bank_conflicts c
SET status = 'SUPERSEDED',
    canonical_question_id = q.merged_into_id,
    resolved_at = COALESCE(c.resolved_at, now()),
    resolution_note = COALESCE(
        c.resolution_note,
        'Superseded during migration because a referenced question was already merged.'
    )
FROM toeic_question_bank q
WHERE c.status = 'OPEN'
  AND q.merged_into_id IS NOT NULL
  AND (c.question_id_a = q.id OR c.question_id_b = q.id);

CREATE INDEX IF NOT EXISTS idx_qb_conflicts_open_question_a
    ON question_bank_conflicts (question_id_a, id)
    WHERE status = 'OPEN';

CREATE INDEX IF NOT EXISTS idx_qb_conflicts_open_question_b
    ON question_bank_conflicts (question_id_b, id)
    WHERE status = 'OPEN';
