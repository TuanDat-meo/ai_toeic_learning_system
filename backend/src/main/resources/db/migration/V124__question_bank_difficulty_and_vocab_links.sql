UPDATE toeic_question_bank
SET difficulty = '650-750'
WHERE difficulty IS NULL
   OR difficulty NOT IN ('450-550', '550-650', '650-750', '750-850', '850-900+');

ALTER TABLE toeic_question_bank
    ALTER COLUMN difficulty SET DEFAULT '650-750',
    ALTER COLUMN difficulty SET NOT NULL;

ALTER TABLE question_bank_vocabulary
    ADD COLUMN IF NOT EXISTS link_type VARCHAR(24) NOT NULL DEFAULT 'AUTO_EXTRACTED';

UPDATE question_bank_vocabulary
SET link_type = CASE link_source
    WHEN 'MANUAL' THEN 'MANUAL'
    ELSE 'AUTO_EXTRACTED'
END
WHERE link_type IS NULL OR link_type = '';

ALTER TABLE question_bank_vocabulary
    ADD CONSTRAINT ck_qb_vocab_link_type
    CHECK (link_type IN ('SOURCE_NATIVE','AUTO_EXTRACTED','MANUAL'));
