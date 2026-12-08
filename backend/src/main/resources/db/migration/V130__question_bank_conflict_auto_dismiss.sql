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
        CHECK (status IN ('OPEN', 'MERGED', 'KEEP_BOTH', 'IGNORED', 'AUTO_DISMISSED'));

ALTER TABLE question_bank_conflicts
    ADD COLUMN IF NOT EXISTS reevaluation_batch_id VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_qb_conflicts_reeval_batch
    ON question_bank_conflicts (reevaluation_batch_id)
    WHERE reevaluation_batch_id IS NOT NULL;
