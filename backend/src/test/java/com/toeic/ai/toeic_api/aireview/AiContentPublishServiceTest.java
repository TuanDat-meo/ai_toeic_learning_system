package com.toeic.ai.toeic_api.aireview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.grammar.GrammarService;
import com.toeic.ai.toeic_api.questionbank.QuestionBankQuestion;
import com.toeic.ai.toeic_api.questionbank.QuestionBankQuestionRequest;
import com.toeic.ai.toeic_api.questionbank.QuestionBankService;
import com.toeic.ai.toeic_api.reading.ReadingExerciseCard;
import com.toeic.ai.toeic_api.reading.ReadingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.springframework.web.server.ResponseStatusException;

class AiContentPublishServiceTest {
    private final QuestionBankService questions = mock(QuestionBankService.class);
    private final ReadingService reading = mock(ReadingService.class);
    private final GrammarService grammar = mock(GrammarService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private AiContentPublishService service;

    @BeforeEach
    void setUp() {
        service = new AiContentPublishService(questions, reading, grammar);
    }

    @Test
    void rejectsNullNonObjectAndUnsupportedPayloads() {
        assertBadRequest(() -> service.publish("QUESTION", null, null));
        assertBadRequest(() -> service.publish("QUESTION", mapper.createArrayNode(), null));
        assertBadRequest(() -> service.publish("OTHER", mapper.createObjectNode(), null));
    }

    @Test
    void rejectsQuestionWithoutTextOrEnoughOptions() throws Exception {
        assertBadRequest(() -> service.publish("QUESTION", json("{\"options\":{\"A\":\"x\",\"B\":\"y\"}}"), null));
        assertBadRequest(() -> service.publish("QUESTION", json("{\"question\":\"Q?\",\"options\":{\"A\":\"x\"}}"), null));
        org.mockito.Mockito.verifyNoInteractions(questions);
    }

    @Test
    void publishesQuestionUsingAliasesAndNormalizesCorrectAnswerText() throws Exception {
        QuestionBankQuestion created = mock(QuestionBankQuestion.class);
        when(created.id()).thenReturn("question-12");
        when(created.code()).thenReturn("QB-12");
        when(questions.createQuestion(any(QuestionBankQuestionRequest.class))).thenReturn(created);

        var target = service.publish(" question ", json("""
                {"stem":"Select the correct answer", "choices":["went","go","gone"],
                 "answer":"go", "section":"Part 6", "level":"hard", "topic":"Grammar"}
                """), null);

        assertThat(target.targetType()).isEqualTo("QUESTION_BANK");
        assertThat(target.targetId()).isEqualTo("question-12");
        assertThat(target.targetLabel()).contains("QB-12");
        org.mockito.ArgumentCaptor<QuestionBankQuestionRequest> captor = org.mockito.ArgumentCaptor.forClass(QuestionBankQuestionRequest.class);
        verify(questions).createQuestion(captor.capture());
        assertThat(captor.getValue().part()).isEqualTo("PART_6");
        assertThat(captor.getValue().difficulty()).isEqualTo("750-850");
        assertThat(captor.getValue().correctAnswer()).isEqualTo("B");
        assertThat(captor.getValue().options()).hasSize(3);
    }

    @Test
    void publishesQuestionWithFallbackIdLabelAndDefaultNormalization() throws Exception {
        QuestionBankQuestion created = mock(QuestionBankQuestion.class);
        when(created.id()).thenReturn("id-1");
        when(created.code()).thenReturn(" ");
        when(questions.createQuestion(any(QuestionBankQuestionRequest.class))).thenReturn(created);
        var target = service.publish("QUESTION", json("""
                {"question":"Q", "options":{"a":"one", "b":"two"}, "correctAnswer":"unknown"}
                """), null);
        assertThat(target.targetLabel()).contains("#id-1");
        org.mockito.ArgumentCaptor<QuestionBankQuestionRequest> captor = org.mockito.ArgumentCaptor.forClass(QuestionBankQuestionRequest.class);
        verify(questions).createQuestion(captor.capture());
        assertThat(captor.getValue().part()).isEqualTo("PART_5");
        assertThat(captor.getValue().difficulty()).isEqualTo("650-750");
        assertThat(captor.getValue().correctAnswer()).isEqualTo("A");
    }

    @Test
    void publishesReadingAndMapsValidQuestionsAndLongPassage() throws Exception {
        UUID admin = UUID.randomUUID();
        ReadingExerciseCard card = mock(ReadingExerciseCard.class);
        when(card.id()).thenReturn("reading-1");
        when(card.title()).thenReturn("Office notice");
        when(reading.createCard(any(), eq(admin))).thenReturn(card);
        String passage = "A".repeat(180);
        var target = service.publish("READING", json("""
                {"heading":"Office notice","passage":"%s", "translation":"Bản dịch",
                 "questions":[{"stem":"When?", "options":["Today","Tomorrow"], "answer":"Tomorrow", "translation":"Khi nào?"}, {"question":"incomplete"}]}
                """.formatted(passage)), admin);
        assertThat(target.targetType()).isEqualTo("READING_CARD");
        assertThat(target.targetId()).isEqualTo("reading-1");
        org.mockito.ArgumentCaptor<Map<String, Object>> captor = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(reading).createCard(captor.capture(), eq(admin));
        Map<String, Object> body = captor.getValue();
        assertThat(body.get("category")).isEqualTo("part7");
        assertThat(body.get("totalQuestions")).isEqualTo(1);
        assertThat(body.get("passageTextVi")).isEqualTo("Bản dịch");
    }

    @Test
    void publishesReadingWithSingleQuestionFallbackAndDefaults() throws Exception {
        ReadingExerciseCard card = mock(ReadingExerciseCard.class);
        when(card.id()).thenReturn("r2");
        when(card.title()).thenReturn("Title");
        when(reading.createCard(any(), any())).thenReturn(card);
        service.publish("READING", json("""
                {"title":"Title", "passage":"short", "question":"Q", "options":{"A":"x","B":"y"}, "answer":"B"}
                """), null);
        org.mockito.ArgumentCaptor<Map<String, Object>> captor = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(reading).createCard(captor.capture(), any());
        assertThat(captor.getValue().get("category")).isEqualTo("part6");
        assertThat(captor.getValue().get("totalQuestions")).isEqualTo(1);
    }

    @Test
    void rejectsGrammarExerciseWithoutCompleteFourOptionQuestion() throws Exception {
        assertBadRequest(() -> service.publish("EXERCISE", json("{\"question\":\"Q\",\"options\":{\"A\":\"x\",\"B\":\"y\"}}"), null));
        org.mockito.Mockito.verifyNoInteractions(grammar);
    }

    @Test
    void publishesGrammarExerciseWithMetadataExamplesAndQuestionArray() throws Exception {
        GrammarService.GrammarTopic created = mock(GrammarService.GrammarTopic.class);
        when(created.id()).thenReturn("grammar-1");
        when(created.title()).thenReturn("Verb tenses");
        when(grammar.createTopic(any(GrammarService.CreateGrammarTopicRequest.class))).thenReturn(created);
        var target = service.publish("EXERCISE", json("""
                {"title":"Verb tenses", "englishTitle":"Tenses", "part":"6", "difficulty":"hard",
                 "grammarGroup":"verb_tenses", "signalWords":["already",""], "traps":["tense"],
                 "examples":[{"en":"She has worked.","vi":"Cô ấy đã làm.","analysis":"Present perfect"}, {"en":"bad"}],
                 "questions":[{"stem":"She ___ here.", "options":{"A":"work","B":"works","C":"worked","D":"working"}, "answer":"works"}]}
                """), null);
        assertThat(target.targetType()).isEqualTo("GRAMMAR_TOPIC");
        assertThat(target.targetId()).isEqualTo("grammar-1");
        org.mockito.ArgumentCaptor<GrammarService.CreateGrammarTopicRequest> captor = org.mockito.ArgumentCaptor.forClass(GrammarService.CreateGrammarTopicRequest.class);
        verify(grammar).createTopic(captor.capture());
        assertThat(captor.getValue().part()).isEqualTo("Part 6");
        assertThat(captor.getValue().difficulty()).isEqualTo("HARD");
        assertThat(captor.getValue().questions()).hasSize(1);
        assertThat(captor.getValue().signalWords()).containsExactly("already");
        assertThat(captor.getValue().examples()).hasSize(1);
    }

    private JsonNode json(String text) throws Exception { return mapper.readTree(text); }

    private void assertBadRequest(ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400 BAD_REQUEST");
    }
}
