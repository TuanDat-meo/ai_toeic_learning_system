-- V120: Support marking non-duplicate pairs in question bank duplicate review

CREATE TABLE IF NOT EXISTS question_bank_duplicate_exclusions (
    id BIGSERIAL PRIMARY KEY,
    question_id_a BIGINT NOT NULL REFERENCES toeic_question_bank(id) ON DELETE CASCADE,
    question_id_b BIGINT NOT NULL REFERENCES toeic_question_bank(id) ON DELETE CASCADE,
    content_hash VARCHAR(64),
    created_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT ck_qb_dup_excl_order CHECK (question_id_a < question_id_b),
    CONSTRAINT uq_qb_dup_excl_pair UNIQUE (question_id_a, question_id_b)
);

CREATE INDEX IF NOT EXISTS idx_qb_dup_excl_hash
    ON question_bank_duplicate_exclusions (content_hash)
    WHERE content_hash IS NOT NULL;
