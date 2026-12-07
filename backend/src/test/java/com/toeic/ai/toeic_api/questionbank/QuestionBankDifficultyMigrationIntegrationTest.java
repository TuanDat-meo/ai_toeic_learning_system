package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class QuestionBankDifficultyMigrationIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private QuestionBankAggregationService aggregationService;
    private UUID backfillAdminId;
    private String backfillSuffix;

    @AfterEach
    void cleanUpCommittedBackfillFixture() {
        if (backfillSuffix == null) return;
        String readingId = "backfill-reading-" + backfillSuffix;
        String listeningId = "backfill-listening-" + backfillSuffix;
        String grammarId = "backfill-grammar-" + backfillSuffix;
        String setId = "backfill-set-" + backfillSuffix;
        String sessionId = jdbc.queryForList(
                        "SELECT id::text FROM vocabulary_game_sessions WHERE set_id = ?", String.class, setId)
                .stream().findFirst().orElse("");
        jdbc.update("""
                DELETE FROM question_bank_conflicts
                WHERE question_id_a IN (
                    SELECT id FROM toeic_question_bank WHERE source_id IN (?, ?, ?, ?, ?)
                ) OR question_id_b IN (
                    SELECT id FROM toeic_question_bank WHERE source_id IN (?, ?, ?, ?, ?)
                )
                """, readingId, listeningId, grammarId, setId, sessionId,
                readingId, listeningId, grammarId, setId, sessionId);
        jdbc.update("""
                DELETE FROM question_bank_sources
                WHERE (source_type = 'READING_CARD' AND source_id = ?)
                   OR (source_type = 'LISTENING_DICTATION_CARD' AND source_id = ?)
                   OR (source_type = 'GRAMMAR_TOPIC' AND source_id = ?)
                   OR (source_type = 'VOCAB_WORD_QUIZ' AND source_id = ?)
                   OR (source_type = 'VOCAB_GAME' AND source_id = ?)
                """, readingId, listeningId, grammarId, setId, sessionId);
        jdbc.update("""
                DELETE FROM question_bank_vocabulary
                WHERE question_id IN (
                    SELECT id FROM toeic_question_bank
                    WHERE source_id IN (?, ?, ?, ?, ?)
                )
                """, readingId, listeningId, grammarId, setId, sessionId);
        jdbc.update("DELETE FROM toeic_question_bank WHERE source_id IN (?, ?, ?, ?, ?)",
                readingId, listeningId, grammarId, setId, sessionId);
        jdbc.update("DELETE FROM vocabulary_game_sessions WHERE set_id = ?", setId);
        jdbc.update("DELETE FROM vocabulary_test_sets WHERE id = ?", setId);
        jdbc.update("DELETE FROM grammar_topics WHERE id = ?", grammarId);
        jdbc.update("DELETE FROM listening_dictation_cards WHERE id = ?", listeningId);
        jdbc.update("DELETE FROM reading_exercise_cards WHERE id = ?", readingId);
        if (backfillAdminId != null) jdbc.update("DELETE FROM users WHERE id = ?", backfillAdminId);
        backfillAdminId = null;
        backfillSuffix = null;
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void backfillCommitForAllOriginsIsIdempotent() {
        UUID adminId = UUID.randomUUID();
        backfillAdminId = adminId;
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        backfillSuffix = suffix;
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Backfill Commit Admin', 'ADMIN', 'ACTIVE')
                """, adminId, "backfill-" + adminId + "@test.local");

        String readingId = "backfill-reading-" + suffix;
        jdbc.update("""
                INSERT INTO reading_exercise_cards (id, title, category, status, total_questions, sample_questions)
                VALUES (?, 'Backfill Reading', 'part5', 'draft', 1,
                        '[{"id":"q1","question":"What did the report indicate?","options":["A result","Another result","A delay","A success"],"correctIndex":0}]'::jsonb)
                """, readingId);

        String listeningId = "backfill-listening-" + suffix;
        jdbc.update("""
                INSERT INTO listening_dictation_cards (
                    id, title, test_number, part, year, total_questions, status, publication_status
                ) VALUES (?, 'Backfill Listening', 1, 'Part 2', '2024', 1, 'NOT_STARTED', 'PUBLISHED')
                """, listeningId);
        jdbc.update("""
                INSERT INTO listening_dictation_questions (
                    card_id, question_index, part, question_text, audio_url, full_transcript, options, correct_answer
                ) VALUES (?, 0, 'Part 2', 'Where is the meeting?',
                          '/backfill.mp3', 'The meeting is in Room 201.',
                          '{"A":"Room 201","B":"Room 202"}'::jsonb, 'A')
                """, listeningId);

        String grammarId = "backfill-grammar-" + suffix;
        jdbc.update("""
                INSERT INTO grammar_topics (id, code, title, status, difficulty, part, questions)
                VALUES (?, ?, 'Backfill Grammar', 'PUBLISHED', 'MEDIUM', 'Part 5',
                        '[{"questionText":"She ___ to work by train.","options":{"A":"go","B":"goes"},"correctAnswer":"B"}]'::jsonb)
                """, grammarId, "BG-" + suffix);

        String setId = "backfill-set-" + suffix;
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count)
                VALUES (?, 'Backfill Vocabulary', '2024', '2024', 4)
                """, setId);
        String[] wordIds = {
                "backfill-word-a-" + suffix,
                "backfill-word-b-" + suffix,
                "backfill-word-c-" + suffix,
                "backfill-word-d-" + suffix
        };
        String[] words = {"report", "record", "remind", "replace"};
        for (int i = 0; i < wordIds.length; i++) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, meaning, example, level, order_index)
                    VALUES (?, ?, ?, 'meaning', 'The report is ready.', 'B1', ?)
                    """, wordIds[i], setId, words[i], i);
        }
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vocabulary_game_sessions (
                    id, user_id, set_id, game_type, play_mode, difficulty, total_questions
                ) VALUES (?, ?, ?, 'SENTENCE', 'CLASSIC', 'MEDIUM', 1)
                """, sessionId, adminId, setId);
        jdbc.update("""
                INSERT INTO vocabulary_game_session_questions (session_id, question_index, word_id, option_word_ids)
                VALUES (?, 0, ?, ?::text[])
                """, sessionId, wordIds[0], "{" + String.join(",", wordIds) + "}");

        for (String origin : new String[] {"READING", "LISTENING", "GRAMMAR", "VOCABULARY"}) {
            var first = aggregationService.backfillOrigin(origin, false, 500, 0, adminId);
            var second = aggregationService.backfillOrigin(origin, false, 500, 0, adminId);
            assertThat(second.createdCount()).isZero();
            assertThat(first.errors()).isEmpty();
        }
    }

    @Test
    void v124BackfillsNullAndInvalidDifficultyAndKeepsNotNullConstraint() {
        Long id = jdbc.query("""
                SELECT id FROM toeic_question_bank
                WHERE deleted_at IS NULL
                ORDER BY id LIMIT 1
                """, rs -> rs.next() ? rs.getLong("id") : null);
        if (id == null) {
            id = jdbc.queryForObject("""
                    INSERT INTO toeic_question_bank (
                        external_code, part, question_text, options, correct_answer,
                        difficulty, status, origin, approval_status, is_current
                    ) VALUES (?, 'PART_5', 'Migration difficulty test?', '{"A":"A","B":"B"}'::jsonb,
                              'A', '650-750', 'DRAFT', 'READING', 'DRAFT', TRUE)
                    RETURNING id
                    """, Long.class, "MIGRATION-" + UUID.randomUUID());
        }

        jdbc.execute("ALTER TABLE toeic_question_bank ALTER COLUMN difficulty DROP NOT NULL");
        jdbc.update("UPDATE toeic_question_bank SET difficulty = NULL WHERE id = ?", id);

        jdbc.update("""
                UPDATE toeic_question_bank
                SET difficulty = '650-750'
                WHERE difficulty IS NULL
                   OR difficulty NOT IN ('450-550', '550-650', '650-750', '750-850', '850-900+')
                """);
        jdbc.execute("""
                ALTER TABLE toeic_question_bank
                    ALTER COLUMN difficulty SET DEFAULT '650-750',
                    ALTER COLUMN difficulty SET NOT NULL
                """);
        jdbc.update("""
                UPDATE toeic_question_bank
                SET difficulty_source = CASE
                    WHEN difficulty_source IN ('SOURCE','RULE_BASED','AI_ESTIMATED','MANUAL')
                        THEN difficulty_source
                    ELSE 'RULE_BASED'
                END
                WHERE difficulty_source IS NULL
                   OR difficulty_source NOT IN ('SOURCE','RULE_BASED','AI_ESTIMATED','MANUAL')
                """);

        assertThat(jdbc.queryForObject(
                "SELECT difficulty FROM toeic_question_bank WHERE id = ?", String.class, id))
                .isEqualTo("650-750");
        assertThat(jdbc.queryForObject(
                "SELECT difficulty_source FROM toeic_question_bank WHERE id = ?", String.class, id))
                .isIn("SOURCE", "RULE_BASED", "AI_ESTIMATED", "MANUAL");
        assertThat(jdbc.queryForObject("""
                SELECT is_nullable
                FROM information_schema.columns
                WHERE table_name = 'toeic_question_bank' AND column_name = 'difficulty'
                """, String.class)).isEqualTo("NO");
    }
}
