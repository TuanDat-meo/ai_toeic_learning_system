-- V121: Add stable_key UUID column to listening_dictation_questions
-- so updates/re-imports/reorders preserve question identity for Question Bank sync.

ALTER TABLE listening_dictation_questions
    ADD COLUMN IF NOT EXISTS stable_key VARCHAR(64) DEFAULT gen_random_uuid()::text;

UPDATE listening_dictation_questions
SET stable_key = gen_random_uuid()::text
WHERE stable_key IS NULL OR btrim(stable_key) = '';

ALTER TABLE listening_dictation_questions
    ALTER COLUMN stable_key SET DEFAULT gen_random_uuid()::text,
    ALTER COLUMN stable_key SET NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_listening_dictation_questions_card_stable_key
    ON listening_dictation_questions (card_id, stable_key);
