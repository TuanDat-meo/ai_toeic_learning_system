-- U121: Rollback V121 listening_dictation_questions.stable_key

DROP INDEX IF EXISTS uq_listening_dictation_questions_card_stable_key;

ALTER TABLE listening_dictation_questions
    DROP COLUMN IF EXISTS stable_key;
