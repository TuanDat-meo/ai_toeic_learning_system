package com.toeic.ai.toeic_api.vocabulary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.List;
import java.time.LocalDate;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class VocabularyLearningServiceIntegrationTest {
    @Autowired
    private VocabularyService vocabularyService;

    @Autowired
    private JdbcTemplate jdbc;

    private final UUID studentId = UUID.randomUUID();
    private final String setId = "test-vocabulary-" + UUID.randomUUID();
    private final String wordId = "test-word-" + UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc.update("""
                INSERT INTO users (id, email, password_hash, full_name, role, status)
                VALUES (?, ?, 'unused', 'Vocabulary test student', 'STUDENT', 'ACTIVE')
                """, studentId, studentId + "@example.test");
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status)
                VALUES (?, 'Vocabulary integration test', '2026', 'TEST', 1, 'PUBLISHED')
                """, setId);
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index)
                VALUES (?, ?, 'invoice', 'Noun', 'hÃ³a Ä‘Æ¡n', 0)
                """, wordId, setId);
        syncTestSetWords(setId);
    }

    private void syncTestSetWords(String... setIds) {
        String placeholders = String.join(",", java.util.Collections.nCopies(setIds.length, "?"));
        String sql = """
                INSERT INTO vocabulary_set_words (set_id, word_id, order_index)
                SELECT set_id, id, order_index
                FROM vocabulary_items
                WHERE set_id IN (
                """ + placeholders + """
                )
                ON CONFLICT (set_id, word_id) DO NOTHING
                """;
        jdbc.update(sql, (Object[]) setIds);
    }

    @Test
    void recordsOneIdempotentAnswerAndUpdatesOnlyThatWordsReviewSchedule() {
        UUID requestId = UUID.randomUUID();
        var correct = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                requestId, wordId, "PRACTICE", "VIETNAMESE_TO_ENGLISH", " INVOICE! ", null, 2_500, null, null));
        var duplicate = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                requestId, wordId, "PRACTICE", "VIETNAMESE_TO_ENGLISH", " INVOICE! ", null, 2_500, null, null));

        assertThat(correct.correct()).isTrue();
        assertThat(correct.status()).isEqualTo("REVIEWING");
        assertThat(correct.nextReviewAt()).isNotBlank();
        assertThat(duplicate.duplicate()).isTrue();
        assertThat(duplicate.eventId()).isEqualTo(correct.eventId());
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM vocabulary_learning_events WHERE user_id = ? AND word_id = ?",
                Integer.class, studentId, wordId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT completed_new_words FROM vocabulary_daily_goals WHERE user_id = ? AND goal_date = (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date",
                Integer.class, studentId)).isEqualTo(1);

        var incorrect = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "PRACTICE", "VIETNAMESE_TO_ENGLISH", "receipt", null, 1_300, null, null));

        assertThat(incorrect.correct()).isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT incorrect_count FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ?",
                Integer.class, studentId, wordId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT completed_review FROM vocabulary_daily_goals WHERE user_id = ? AND goal_date = (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date",
                Integer.class, studentId)).isEqualTo(1);
        assertThat(vocabularyService.getLearningHistory(studentId, 20, "PRACTICE"))
                .hasSize(2)
                .extracting(historyItem -> historyItem.word())
                .containsOnly("invoice");
        assertThat(vocabularyService.getWeakVocabularyWords(studentId, 10))
                .singleElement()
                .satisfies(weakWord -> {
                    assertThat(weakWord.wordId()).isEqualTo(wordId);
                    assertThat(weakWord.incorrectCount()).isEqualTo(1);
                });
        assertThat(vocabularyService.getWeakVocabularyWords(UUID.randomUUID(), 10)).isEmpty();
        assertThat(vocabularyService.getDueReviewWords(studentId, null, 100))
                .noneMatch(word -> word.id().equals(wordId));
        assertThat(vocabularyService.getDailyLearningStats(studentId))
                .singleElement()
                .satisfies(stat -> {
                    assertThat(stat.answerCount()).isEqualTo(2);
                    assertThat(stat.correctCount()).isEqualTo(1);
                });
        assertThat(vocabularyService.getDueReviewWords(UUID.randomUUID(), null, 50)).isEmpty();
        vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "PRACTICE", "VIETNAMESE_TO_ENGLISH", "invoice", null, 900, null, null));
        assertThat(jdbc.queryForObject(
                "SELECT incorrect_count FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ?",
                Integer.class, studentId, wordId)).isZero();
        assertThat(vocabularyService.getWeakVocabularyWords(studentId, 10)).isEmpty();
        assertThatThrownBy(() -> vocabularyService.recordAnswer(studentId,
                new VocabularyService.RecordVocabularyAnswerRequest(
                        requestId, wordId, "PRACTICE", "VIETNAMESE_TO_ENGLISH", "receipt", null, 2_500, null, null)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void derivesAndPersistsGameScoresFromServerValidatedAnswers() {
        String secondWordId = "test-word-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index)
                VALUES (?, ?, 'receipt', 'Noun', 'biÃªn nháº­n', 1)
                """, secondWordId, setId);
        String thirdWordId = "test-word-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index)
                VALUES (?, ?, 'refund', 'Noun', 'hoÃ n tiá»n', 2)
                """, thirdWordId, setId);
        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "battle"));
        vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "GAME", "VIETNAMESE_TO_ENGLISH", "invoice", null, 900, session.id(), 0));
        vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), secondWordId, "GAME", "VIETNAMESE_TO_ENGLISH", "receipt", null, 1_100, session.id(), 1));
        vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), thirdWordId, "GAME", "VIETNAMESE_TO_ENGLISH", "invoice", null, 1_400, session.id(), 2));

        var completed = vocabularyService.completeGameSession(studentId, session.id());
        var repeatedCompletion = vocabularyService.completeGameSession(studentId, session.id());

        assertThat(completed.score()).isEqualTo(25);
        assertThat(completed.correctCount()).isEqualTo(2);
        assertThat(completed.wrongCount()).isEqualTo(1);
        assertThat(completed.totalQuestions()).isEqualTo(3);
        assertThat(completed.maxCombo()).isEqualTo(2);
        assertThat(completed.completedAt()).isNotBlank();
        assertThat(repeatedCompletion).isEqualTo(completed);
        assertThat(vocabularyService.getGameScores(studentId, setId))
                .singleElement()
                .satisfies(score -> {
                    assertThat(score.gameType()).isEqualTo("BATTLE");
                    assertThat(score.bestScore()).isEqualTo(25);
                    assertThat(score.completedPlays()).isEqualTo(1);
                });
        assertThat(vocabularyService.getWeakVocabularyWords(studentId, 10))
                .singleElement()
                .satisfies(weakWord -> assertThat(weakWord.incorrectCount()).isEqualTo(1));
        assertThatThrownBy(() -> vocabularyService.recordAnswer(studentId,
                new VocabularyService.RecordVocabularyAnswerRequest(
                        UUID.randomUUID(), thirdWordId, "GAME", "VIETNAMESE_TO_ENGLISH", "invoice", null, 500, session.id(), 3)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> vocabularyService.completeGameSession(UUID.randomUUID(), session.id()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void createsSentenceQuestionPlanAndRejectsAnswerForAnotherWord() {
        jdbc.update("""
                UPDATE vocabulary_items
                SET example = 'The invoice is due tomorrow.', level = 'B1'
                WHERE id = ?
                """, wordId);
        for (String distractor : new String[] {"receipt", "refund", "payment"}) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, level, order_index)
                    VALUES (?, ?, ?, 'Noun', 'test meaning', 'B1', 1)
                    """, "test-word-" + UUID.randomUUID(), setId, distractor);
        }

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "SENTENCE", null, "CLASSIC", null, 10));

        assertThat(session.mode()).isEqualTo("CLASSIC");
        assertThat(session.difficulty()).isEqualTo("MEDIUM");
        assertThat(session.questions()).hasSize(1);
        var question = session.questions().getFirst();
        assertThat(question.questionIndex()).isZero();
        assertThat(question.optionWordIds()).hasSize(4).contains(question.wordId());

        String correctWord = jdbc.queryForObject(
                "SELECT word FROM vocabulary_items WHERE id = ?", String.class, question.wordId());
        var answer = vocabularyService.recordAnswer(studentId,
                new VocabularyService.RecordVocabularyAnswerRequest(
                        UUID.randomUUID(), question.wordId(), "GAME", "FILL_IN_BLANK", correctWord, null,
                        1_000, session.id(), 0));
        assertThat(answer.correct()).isTrue();

        String distractorId = question.optionWordIds().stream()
                .filter(optionId -> !optionId.equals(question.wordId()))
                .findFirst()
                .orElseThrow();
        assertThatThrownBy(() -> vocabularyService.recordAnswer(studentId,
                new VocabularyService.RecordVocabularyAnswerRequest(
                        UUID.randomUUID(), distractorId, "GAME", "FILL_IN_BLANK", "receipt", null,
                        1_000, session.id(), 0)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void filtersSentenceQuestionPlanBySelectedDifficulty() {
        jdbc.update("""
                UPDATE vocabulary_items
                SET example = 'The invoice is due tomorrow.', level = 'B1'
                WHERE id = ?
                """, wordId);
        for (String distractor : new String[] {"receipt", "refund", "payment"}) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, level, order_index)
                    VALUES (?, ?, ?, 'Noun', 'test meaning', 'B1', 1)
                    """, "test-word-" + UUID.randomUUID(), setId, distractor);
        }

        String easyWordId = "test-word-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, level, example, order_index)
                VALUES (?, ?, 'scholarship', 'Noun', 'test meaning', 'A2', 'She received a scholarship.', 5)
                """, easyWordId, setId);
        for (String distractor : new String[] {"allowance", "salary", "fee"}) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, level, order_index)
                    VALUES (?, ?, ?, 'Noun', 'test meaning', 'A2', 6)
                    """, "test-word-" + UUID.randomUUID(), setId, distractor);
        }

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(
                        setId, "SENTENCE", null, "CLASSIC", null, 10, "EASY"));

        assertThat(session.difficulty()).isEqualTo("EASY");
        assertThat(session.questions()).singleElement()
                .satisfies(question -> assertThat(question.wordId()).isEqualTo(easyWordId));
    }

    @Test
    void createsAllLevelSentenceQuestionsAcrossEverySelectedDeck() {
        String secondSetId = "test-vocabulary-mixed-" + UUID.randomUUID();
        jdbc.update("""
                INSERT INTO vocabulary_test_sets (id, title, year, category, word_count, status)
                VALUES (?, 'Second vocabulary deck', '2026', 'TEST', 3, 'PUBLISHED')
                """, secondSetId);
        jdbc.update("""
                UPDATE vocabulary_items
                SET example = 'The invoice is due tomorrow.', level = 'C2'
                WHERE id = ?
                """, wordId);
        for (String distractor : new String[] {"receipt", "refund", "payment"}) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, level, order_index)
                    VALUES (?, ?, ?, 'Noun', 'test meaning', 'C2', 1)
                    """, "test-word-" + UUID.randomUUID(), secondSetId, distractor);
        }

        syncTestSetWords(setId, secondSetId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(
                        setId, "SENTENCE", java.util.List.of(setId, secondSetId), "CLASSIC", null, 10, "ALL"));

        assertThat(session.difficulty()).isEqualTo("ALL");
        assertThat(session.questions()).hasSize(1);
        assertThat(session.questions().getFirst().wordId()).isEqualTo(wordId);
        assertThat(session.questions().getFirst().optionWordIds())
                .filteredOn(optionId -> !optionId.equals(wordId))
                .allSatisfy(optionId -> assertThat(jdbc.queryForObject(
                        "SELECT set_id FROM vocabulary_items WHERE id = ?", String.class, optionId))
                        .isEqualTo(secondSetId));
    }

    @Test
    void startsTimeAttackWithServerEnforcedDurationAndScoringMode() {
        jdbc.update("""
                UPDATE vocabulary_items
                SET example = 'The invoice is due tomorrow.', level = 'B1'
                WHERE id = ?
                """, wordId);
        for (String distractor : new String[] {"receipt", "refund", "payment"}) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, level, order_index)
                    VALUES (?, ?, ?, 'Noun', 'test meaning', 'B1', 1)
                    """, "test-word-" + UUID.randomUUID(), setId, distractor);
        }

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "SENTENCE", null, "TIME_ATTACK", 60, null));

        assertThat(session.mode()).isEqualTo("TIME_ATTACK");
        assertThat(session.timeLimitSeconds()).isEqualTo(60);
        assertThat(session.questions()).hasSize(1);
        var shortSession = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "SENTENCE", null, "TIME_ATTACK", 30, null));
        assertThat(shortSession.timeLimitSeconds()).isEqualTo(30);
        assertThatThrownBy(() -> vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "SENTENCE", null, "TIME_ATTACK", 45, null)))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void enforcesTimeAttackExpiryAndCalculatesSpeedBonusFromServerTime() {
        jdbc.update("""
                UPDATE vocabulary_items
                SET example = 'The invoice is due tomorrow.', level = 'B1'
                WHERE id = ?
                """, wordId);
        for (String distractor : new String[] {"receipt", "refund", "payment"}) {
            jdbc.update("""
                    INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, level, order_index)
                    VALUES (?, ?, ?, 'Noun', 'test meaning', 'B1', 1)
                    """, "test-word-" + UUID.randomUUID(), setId, distractor);
        }

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "SENTENCE", null, "TIME_ATTACK", 60, null));
        var question = session.questions().getFirst();
        String correctWord = jdbc.queryForObject(
                "SELECT word FROM vocabulary_items WHERE id = ?", String.class, question.wordId());
        UUID requestId = UUID.randomUUID();
        vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                requestId, question.wordId(), "GAME", "FILL_IN_BLANK", correctWord, null,
                600_000, session.id(), question.questionIndex()));
        jdbc.update("""
                UPDATE vocabulary_game_sessions
                SET started_at = now() - interval '61 seconds'
                WHERE id = ?
                """, session.id());
        jdbc.update("""
                UPDATE vocabulary_learning_events
                SET attempted_at = (
                    SELECT started_at + interval '1 second'
                    FROM vocabulary_game_sessions
                    WHERE id = ?
                )
                WHERE user_id = ? AND request_id = ?
                """, session.id(), studentId, requestId);
        vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                requestId, question.wordId(), "GAME", "FILL_IN_BLANK", correctWord, null,
                600_000, session.id(), question.questionIndex()));

        var completed = vocabularyService.completeGameSession(studentId, session.id());
        assertThat(completed.score()).isEqualTo(15);

        var expiredSession = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "SENTENCE", null, "TIME_ATTACK", 60, null));
        jdbc.update("""
                UPDATE vocabulary_game_sessions
                SET started_at = now() - interval '61 seconds'
                WHERE id = ?
                """, expiredSession.id());
        var expiredQuestion = expiredSession.questions().getFirst();
        String expiredWord = jdbc.queryForObject(
                "SELECT word FROM vocabulary_items WHERE id = ?", String.class, expiredQuestion.wordId());

        assertThatThrownBy(() -> vocabularyService.recordAnswer(studentId,
                new VocabularyService.RecordVocabularyAnswerRequest(
                        UUID.randomUUID(), expiredQuestion.wordId(), "GAME", "FILL_IN_BLANK", expiredWord,
                        null, 1_000, expiredSession.id(), expiredQuestion.questionIndex())))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void acceptsMoreThanFortyAnswersIncludingInSessionWordReview() {
        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "typing"));

        for (int questionIndex = 0; questionIndex <= 41; questionIndex++) {
            var answer = vocabularyService.recordAnswer(studentId,
                    new VocabularyService.RecordVocabularyAnswerRequest(
                            UUID.randomUUID(), wordId, "GAME", "VIETNAMESE_TO_ENGLISH", "invoice",
                            null, 900, session.id(), questionIndex));
            assertThat(answer.correct()).isTrue();
        }

        var completed = vocabularyService.completeGameSession(studentId, session.id());
        assertThat(completed.totalQuestions()).isEqualTo(42);
        assertThat(completed.correctCount()).isEqualTo(42);
        assertThat(completed.wrongCount()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT srs_interval_days FROM user_vocabulary_progress WHERE user_id = ? AND word_id = ?",
                Integer.class, studentId, wordId)).isEqualTo(365);
    }

    @Test
    void recordsFlashcardRatingsAsOrderedGameAnswers() {
        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "flashcard"));
        var answer = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "GAME", "FLASHCARD_RATING", null, "GOOD", 1_000, session.id(), 0));

        assertThat(answer.correct()).isTrue();
        var completed = vocabularyService.completeGameSession(studentId, session.id());
        assertThat(completed.score()).isEqualTo(10);
        assertThat(completed.correctCount()).isEqualTo(1);
        assertThat(completed.maxCombo()).isEqualTo(1);
    }

    @Test
    void matchingConsecutiveCorrectAttempts_completesWithThreeStars() {
        String wordId2 = "test-word2-" + UUID.randomUUID();
        String wordId3 = "test-word3-" + UUID.randomUUID();
        jdbc.update("INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index) VALUES (?, ?, 'contract', 'Noun', 'há»£p Ä‘á»“ng', 1)", wordId2, setId);
        jdbc.update("INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index) VALUES (?, ?, 'payment', 'Noun', 'thanh toÃ¡n', 2)", wordId3, setId);

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "matching"));

        String[] words = { wordId, wordId2, wordId3 };
        for (int i = 0; i < words.length; i++) {
            UUID reqId = UUID.randomUUID();
            var res = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                    reqId, words[i], "GAME", "ENGLISH_TO_VIETNAMESE", words[i], null, 1_000,
                    session.id(), i, null, null, null, null, null, null, null, words[i], words[i]));
            assertThat(res.correct()).isTrue();
            assertThat(res.result()).isEqualTo("correct");
        }

        var completed = vocabularyService.completeGameSession(studentId, session.id());
        assertThat(completed.correctCount()).isEqualTo(3);
        assertThat(completed.wrongCount()).isZero();
        assertThat(completed.totalQuestions()).isEqualTo(3);
        assertThat(completed.stars()).isEqualTo(3);
        assertThat(completed.won()).isTrue();
    }

    @Test
    void matchingWrongAttempt_recordsExactlyOneEventWithoutIndexDrift() {
        String wordId2 = "test-word2-" + UUID.randomUUID();
        jdbc.update("INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index) VALUES (?, ?, 'contract', 'Noun', 'há»£p Ä‘á»“ng', 1)", wordId2, setId);

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "matching"));

        // Attempt 0: mismatch wordId and wordId2
        var wrongAttempt = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "GAME", "ENGLISH_TO_VIETNAMESE", wordId2, null, 1_200,
                session.id(), 0, null, null, null, null, null, null, null, wordId, wordId2));
        assertThat(wrongAttempt.correct()).isFalse();
        assertThat(wrongAttempt.result()).isEqualTo("wrong");

        // Attempt 1: match wordId correctly -> index 1 succeeds without index drift!
        var correctAttempt1 = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "GAME", "ENGLISH_TO_VIETNAMESE", wordId, null, 800,
                session.id(), 1, null, null, null, null, null, null, null, wordId, wordId));
        assertThat(correctAttempt1.correct()).isTrue();

        // Attempt 2: match wordId2 correctly -> index 2 succeeds!
        var correctAttempt2 = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId2, "GAME", "ENGLISH_TO_VIETNAMESE", wordId2, null, 900,
                session.id(), 2, null, null, null, null, null, null, null, wordId2, wordId2));
        assertThat(correctAttempt2.correct()).isTrue();

        var completed = vocabularyService.completeGameSession(studentId, session.id());
        assertThat(completed.correctCount()).isEqualTo(2);
        assertThat(completed.wrongCount()).isEqualTo(1);
    }

    @Test
    void matchingNearAnswer_isScoredAsWrongWithoutLevenshtein() {
        String wordId2 = "test-word2-" + UUID.randomUUID();
        jdbc.update("INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index) VALUES (?, ?, 'invoices', 'Noun', 'cÃ¡c hÃ³a Ä‘Æ¡n', 1)", wordId2, setId);

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "matching"));

        // Even though meanings or strings might be similar, matching must compare IDs only
        var res = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "GAME", "ENGLISH_TO_VIETNAMESE", wordId2, null, 1_000,
                session.id(), 0, null, null, null, null, null, null, null, wordId, wordId2));
        assertThat(res.correct()).isFalse();
        assertThat(res.result()).isEqualTo("wrong");
    }

    @Test
    void matchingIdempotency_sameRequestIdReturnsDuplicate_differentPayloadThrowsConflict() {
        String wordId2 = "test-word2-" + UUID.randomUUID();
        jdbc.update("INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index) VALUES (?, ?, 'contract', 'Noun', 'há»£p Ä‘á»“ng', 1)", wordId2, setId);

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "matching"));

        UUID reqId = UUID.randomUUID();
        var first = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                reqId, wordId, "GAME", "ENGLISH_TO_VIETNAMESE", wordId, null, 1_000,
                session.id(), 0, null, null, null, null, null, null, null, wordId, wordId));
        assertThat(first.duplicate()).isFalse();

        // Duplicate with exact same payload
        var dup = vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                reqId, wordId, "GAME", "ENGLISH_TO_VIETNAMESE", wordId, null, 1_000,
                session.id(), 0, null, null, null, null, null, null, null, wordId, wordId));
        assertThat(dup.duplicate()).isTrue();

        // Same requestId with different payload -> 409 CONFLICT
        assertThatThrownBy(() -> vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                reqId, wordId, "GAME", "ENGLISH_TO_VIETNAMESE", wordId2, null, 1_000,
                session.id(), 0, null, null, null, null, null, null, null, wordId, wordId2)))
                .isInstanceOf(ResponseStatusException.class)
                .matches(ex -> ((ResponseStatusException) ex).getStatusCode().value() == 409);
    }

    @Test
    void matchingSessionCompletion_withZeroCorrect_returnsIncompleteTierAndWrongWords() {
        String wordId2 = "test-word2-" + UUID.randomUUID();
        jdbc.update("INSERT INTO vocabulary_items (id, set_id, word, part_of_speech, meaning, order_index) VALUES (?, ?, 'invoice', 'Noun', 'hÃ³a Ä‘Æ¡n', 2)", wordId2, setId);

        syncTestSetWords(setId);
        var session = vocabularyService.startGameSession(studentId,
                new VocabularyService.StartVocabularyGameRequest(setId, "matching", null, "CLASSIC", null, 2, "MEDIUM"));

        // Record 1 incorrect attempt: user flipped wordId (EN) and wordId2 (VN)
        vocabularyService.recordAnswer(studentId, new VocabularyService.RecordVocabularyAnswerRequest(
                UUID.randomUUID(), wordId, "GAME", "ENGLISH_TO_VIETNAMESE", wordId2, null, 1_000,
                session.id(), 0, null, null, null, null, null, null, null, wordId, wordId2));

        var completed = vocabularyService.completeGameSession(studentId, session.id());

        assertThat(completed.tier()).isEqualTo("INCOMPLETE");
        assertThat(completed.stars()).isEqualTo(0);
        assertThat(completed.score()).isEqualTo(0);
        assertThat(completed.correctCount()).isEqualTo(0);
        assertThat(completed.wrongCount()).isEqualTo(1);
        assertThat(completed.wrongWords()).isNotEmpty();
        assertThat(completed.wrongWords()).anyMatch(w -> w.vocabularyId().equals(wordId) && !w.matched());
    }

    @Test
    void createsAndUpdatesDailyGoalsWithBoundsAndDashboardDefaultStudyMinutes() {
        var initial = vocabularyService.getDailyGoal(studentId);
        assertThat(initial.newWordsGoal()).isEqualTo(10);
        assertThat(initial.reviewGoal()).isEqualTo(20);
        assertThatThrownBy(() -> vocabularyService.upsertDailyGoal(studentId, 501, 10))
                .isInstanceOf(ResponseStatusException.class);

        var updated = vocabularyService.upsertDailyGoal(studentId, 0, 500);
        assertThat(updated.newWordsGoal()).isZero();
        assertThat(updated.reviewGoal()).isEqualTo(500);
        assertThat(updated.reachedNewGoal()).isTrue();
        assertThat(updated.reachedReviewGoal()).isFalse();
        var dashboard = vocabularyService.getStudentDashboard(studentId);
        assertThat(dashboard.totalWords()).isGreaterThanOrEqualTo(1);
        assertThat(dashboard.dailyStudyMinutesGoal()).isEqualTo(30);
        assertThat(dashboard.streakDays()).isZero();
    }

    @Test
    void calculatesCurrentConsecutiveLearningDayStreak() {
        jdbc.update("""
                INSERT INTO vocabulary_learning_events
                    (id, user_id, word_id, request_id, activity_type, question_type, student_answer,
                     correct_answer, is_correct, response_time_ms, attempted_at)
                VALUES (?, ?, ?, ?, 'PRACTICE', 'ENGLISH_TO_VIETNAMESE', 'invoice', 'invoice', true, 100,
                        ((now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - INTERVAL '1 day') AT TIME ZONE 'Asia/Ho_Chi_Minh')
                """, UUID.randomUUID(), studentId, wordId, UUID.randomUUID());

        assertThat(vocabularyService.getStudentDashboard(studentId).streakDays()).isEqualTo(1);

        jdbc.update("""
                INSERT INTO vocabulary_learning_events
                    (id, user_id, word_id, request_id, activity_type, question_type, student_answer,
                     correct_answer, is_correct, response_time_ms, attempted_at)
                VALUES (?, ?, ?, ?, 'PRACTICE', 'ENGLISH_TO_VIETNAMESE', 'invoice', 'invoice', true, 100,
                        ((now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - INTERVAL '2 days') AT TIME ZONE 'Asia/Ho_Chi_Minh')
                """, UUID.randomUUID(), studentId, wordId, UUID.randomUUID());

        assertThat(vocabularyService.getStudentDashboard(studentId).streakDays()).isEqualTo(2);
    }

    @Test
    void syncsVocabularyImportAliasesSensesAndDuplicateMeanings() throws Exception {
        String importedSet = "sync-vocab-" + UUID.randomUUID();
        ObjectMapper mapper = new ObjectMapper();
        var payload = mapper.readTree("""
                {"word":"allocate","meaning":"","setId":"%s","pos":"verb","exampleEn":"They allocate funds.",
                 "meaningSource":"MINHQND","senses":[
                   {"part_of_speech":"verb","meaning_vi":"assign resources","example_en":"Allocate funds."},
                   {"pos":"verb","definition_en":"to distribute resources"}],
                 "synonyms":["assign","apportion"]}
                """.formatted(importedSet));

        vocabularyService.syncFromImportItem(payload);

        String createdId = jdbc.queryForObject("SELECT id FROM vocabulary_items WHERE word = 'allocate'", String.class);
        assertThat(jdbc.queryForObject("SELECT meaning FROM vocabulary_items WHERE id = ?", String.class, createdId))
                .isEqualTo("assign resources");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vocabulary_item_senses WHERE vocabulary_item_id = ?",
                Integer.class, createdId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vocabulary_item_relations WHERE source_word_id = ?",
                Integer.class, createdId)).isZero();

        vocabularyService.syncFromImportItem(mapper.readTree("""
                {"word":"allocate","meaning":"distribute","setId":"%s","pos":"verb","duplicateResolution":"CREATE_NEW"}
                """.formatted(importedSet)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM vocabulary_items WHERE word = 'allocate'", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void managesSetAndWordLifecycleIncludingDuplicateMergeAndAdminDraftVisibility() {
        String draftSetId = "test-vocabulary-draft-" + UUID.randomUUID();
        var createdSet = vocabularyService.createSet(new VocabularyService.CreateSetRequest(
                draftSetId, "  Admin set  ", "2026", "  Business ", "DRAFT", null));
        assertThat(createdSet.title()).isEqualTo("Admin set");
        assertThat(vocabularyService.listSets(null, studentId)).noneMatch(set -> set.id().equals(draftSetId));
        assertThat(vocabularyService.listAdminSetSummaries(null)).anyMatch(set -> set.id().equals(draftSetId));
        assertThatThrownBy(() -> vocabularyService.updateSet("missing-set", new VocabularyService.UpdateSetRequest(
                "x", "2026", "Business", "DRAFT", null))).isInstanceOf(ResponseStatusException.class);

        var word = vocabularyService.addWord(draftSetId, new VocabularyService.CreateWordRequest(
                null, "  invoice ", "", "Noun", "bill", "EDITOR", true,
                "The invoice is due.", "HÃ³a Ä‘Æ¡n Ä‘áº¿n háº¡n.", "B1", "", "US", "Finance", "billing",
                List.of(), List.of(),
                "WORD", "https://en.wiktionary.org/wiki/invoice"));
        assertThat(word.word()).isEqualTo("invoice");
        assertThat(word.audioUrl()).contains("invoice");
        var merged = vocabularyService.addWord(draftSetId, new VocabularyService.CreateWordRequest(
                null, "INVOICE", "/ËˆÉªn.vÉ”Éªs/", "Noun", "a bill", "EDITOR", null,
                null, null, "B1", "", null, null, null, List.of(), List.of(), "WORD", null));
        assertThat(merged.id()).isEqualTo(word.id());
        assertThat(vocabularyService.getWordsForSet(draftSetId, null)).hasSize(1);

        assertThatThrownBy(() -> vocabularyService.deleteSet("missing-set")).isInstanceOf(ResponseStatusException.class);
        vocabularyService.deleteSet(draftSetId);
        assertThatThrownBy(() -> vocabularyService.deleteWord("missing-word")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void validatesVocabularyPracticeIdentityAndReturnsEmptySetsForNoData() {
        assertThatThrownBy(() -> vocabularyService.getStudentDashboard(null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> vocabularyService.getDueReviewWords(null, null, 10)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> vocabularyService.getLearningHistory(null, 10, null)).isInstanceOf(ResponseStatusException.class);
        assertThat(vocabularyService.getDueReviewWords(studentId, setId, 0)).isEmpty();
        assertThat(vocabularyService.getLearningHistory(studentId, 0, " ")).isEmpty();
        assertThat(vocabularyService.getGameScores(studentId, "unknown-set")).isEmpty();
    }
}
