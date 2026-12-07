ALTER TABLE toeic_question_bank
    ADD COLUMN IF NOT EXISTS ai_metadata JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE TABLE question_bank_vocabulary_ai_jobs (
    id UUID PRIMARY KEY,
    set_id VARCHAR(64) REFERENCES vocabulary_test_sets(id) ON DELETE SET NULL,
    request_key VARCHAR(128) NOT NULL,
    requested_word_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    status VARCHAR(16) NOT NULL DEFAULT 'QUEUED'
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    total_words INT NOT NULL DEFAULT 0,
    generated_count INT NOT NULL DEFAULT 0,
    accepted_count INT NOT NULL DEFAULT 0,
    rejected_count INT NOT NULL DEFAULT 0,
    report JSONB NOT NULL DEFAULT '[]'::jsonb,
    requested_by UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    error_message TEXT
);

CREATE UNIQUE INDEX uq_qb_vocab_ai_active_request
    ON question_bank_vocabulary_ai_jobs (request_key)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE INDEX idx_qb_vocab_ai_jobs_created
    ON question_bank_vocabulary_ai_jobs (created_at DESC);