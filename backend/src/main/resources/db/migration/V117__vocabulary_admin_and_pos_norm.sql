-- =============================================================================
-- V117: Vocabulary admin support (pos_norm, merged_into_id)
-- =============================================================================
-- Idempotent migration. Preserves all existing data and student progress.
-- =============================================================================

ALTER TABLE vocabulary_items
    ADD COLUMN IF NOT EXISTS pos_norm VARCHAR(64) NOT NULL DEFAULT '',
    ADD COLUMN IF NOT EXISTS merged_into_id VARCHAR(64);

-- Backfill pos_norm from part_of_speech (trim, lower, strip dots, map common aliases)
UPDATE vocabulary_items
SET pos_norm = CASE
    WHEN part_of_speech IS NULL OR btrim(part_of_speech) = '' THEN ''
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('n', 'noun', 'danh tu', 'danh từ') THEN 'noun'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('v', 'vi', 'vt', 'verb', 'dong tu', 'động từ') THEN 'verb'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('adj', 'a', 'adjective', 'tinh tu', 'tính từ') THEN 'adjective'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('adv', 'adverb', 'trang tu', 'trạng từ', 'pho tu', 'phó từ') THEN 'adverb'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('prep', 'preposition', 'gioi tu', 'giới từ') THEN 'preposition'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('conj', 'conjunction', 'lien tu', 'liên từ') THEN 'conjunction'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('pron', 'pronoun', 'dai tu', 'đại từ') THEN 'pronoun'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('det', 'determiner', 'tu han dinh', 'từ hạn định') THEN 'determiner'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('interj', 'interjection', 'than tu', 'thán từ') THEN 'interjection'
    WHEN lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g')) IN ('phr', 'phrase', 'cum tu', 'cụm từ') THEN 'phrase'
    ELSE lower(regexp_replace(btrim(part_of_speech), '\.+', '', 'g'))
END
WHERE pos_norm = '' AND part_of_speech IS NOT NULL AND btrim(part_of_speech) <> '';

CREATE INDEX IF NOT EXISTS idx_vocab_items_lemma_pos_norm
    ON vocabulary_items (lemma, pos_norm)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_vocab_items_merged_into
    ON vocabulary_items (merged_into_id)
    WHERE merged_into_id IS NOT NULL;
