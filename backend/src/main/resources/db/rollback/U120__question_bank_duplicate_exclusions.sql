-- Rollback for V120__question_bank_duplicate_exclusions.sql

DROP INDEX IF EXISTS idx_qb_dup_excl_hash;
DROP TABLE IF EXISTS question_bank_duplicate_exclusions;
