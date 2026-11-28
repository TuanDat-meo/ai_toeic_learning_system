DELETE FROM vocabulary_items
WHERE (set_id = 'ets2024-t1' AND id IN (
        'w-1', 'w-2', 'w-3', 'w-4', 'w-5', 'w-6', 'w-7', 'w-8'
    ))
   OR (set_id = 'ets2024-t2' AND id IN (
        'w-t2-1', 'w-t2-2', 'w-t2-3', 'w-t2-4', 'w-t2-5', 'w-t2-6', 'w-t2-7', 'w-t2-8'
    ))
   OR (set_id = '600-essential' AND id IN (
        'w-600-1', 'w-600-2', 'w-600-3', 'w-600-4', 'w-600-5',
        'w-600-6', 'w-600-7', 'w-600-8', 'w-600-9', 'w-600-10'
    ));

DELETE FROM vocabulary_test_sets s
WHERE s.id IN ('ets2024-t1', 'ets2024-t2', '600-essential')
  AND NOT EXISTS (SELECT 1 FROM vocabulary_items w WHERE w.set_id = s.id);

UPDATE vocabulary_test_sets
SET title = 'Từ vựng đã nhập',
    category = 'General',
    word_count = (SELECT count(*) FROM vocabulary_items w WHERE w.set_id = vocabulary_test_sets.id)
WHERE id IN ('ets2024-t1', 'ets2024-t2', '600-essential')
  AND title IN (
      'ETS 2024 - Test 1 Vocabulary',
      'ETS 2024 - Test 2 Vocabulary',
      '600 Từ Vựng Thiết Yếu Cho TOEIC'
  );

DELETE FROM grammar_attempt
WHERE topic_id IN ('g-pronouns-2024', 'g-tenses-2024');

DELETE FROM user_grammar_progress
WHERE topic_id IN ('g-pronouns-2024', 'g-tenses-2024');

DELETE FROM grammar_topic_questions
WHERE topic_id IN ('g-pronouns-2024', 'g-tenses-2024');

DELETE FROM grammar_topic_vocabulary_words
WHERE topic_id IN ('g-pronouns-2024', 'g-tenses-2024');

UPDATE grammar_topics
SET parent_topic_id = NULL
WHERE parent_topic_id IN ('g-pronouns-2024', 'g-tenses-2024');

DELETE FROM grammar_bookmark
WHERE (target_type = 'TOPIC' AND target_id IN ('g-pronouns-2024', 'g-tenses-2024'))
   OR (target_type = 'QUESTION' AND target_id IN ('pro24-q1', 'pro24-q2', 'tenses-q1'));

DELETE FROM grammar_review_schedule
WHERE question_id IN ('pro24-q1', 'pro24-q2', 'tenses-q1');

DELETE FROM grammar_question_report
WHERE question_id IN ('pro24-q1', 'pro24-q2', 'tenses-q1');

DELETE FROM grammar_question_passage
WHERE question_id IN ('pro24-q1', 'pro24-q2', 'tenses-q1');

DELETE FROM grammar_question_origin
WHERE question_id IN ('pro24-q1', 'pro24-q2', 'tenses-q1');

DELETE FROM grammar_ai_explanation
WHERE question_id IN ('pro24-q1', 'pro24-q2', 'tenses-q1');

DELETE FROM grammar_content_revision
WHERE entity_id IN (
    'g-pronouns-2024', 'g-tenses-2024',
    'pro24-q1', 'pro24-q2', 'tenses-q1'
);

DELETE FROM grammar_topics
WHERE id IN ('g-pronouns-2024', 'g-tenses-2024');

DROP TABLE IF EXISTS vocabulary_seed_state;
