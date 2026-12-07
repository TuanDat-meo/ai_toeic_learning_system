CREATE TABLE IF NOT EXISTS question_bank_conflicts (
    id BIGSERIAL PRIMARY KEY,
    question_id_a BIGINT NOT NULL REFERENCES toeic_question_bank(id) ON DELETE RESTRICT,
    question_id_b BIGINT NOT NULL REFERENCES toeic_question_bank(id) ON DELETE RESTRICT,
    normalized_stem TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'MERGED', 'KEEP_BOTH', 'IGNORED')),
    canonical_question_id BIGINT REFERENCES toeic_question_bank(id) ON DELETE RESTRICT,
    detected_at TIMESTAMP NOT NULL DEFAULT now(),
    resolved_at TIMESTAMP,
    resolved_by UUID REFERENCES users(id) ON DELETE SET NULL,
    resolution_note TEXT,
    CONSTRAINT ck_qb_conflict_pair CHECK (question_id_a < question_id_b),
    CONSTRAINT uq_qb_conflict_pair UNIQUE (question_id_a, question_id_b)
);

CREATE INDEX IF NOT EXISTS idx_qb_conflicts_status_detected
    ON question_bank_conflicts (status, detected_at DESC);
