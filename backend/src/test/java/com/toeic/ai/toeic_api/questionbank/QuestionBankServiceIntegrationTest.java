package com.toeic.ai.toeic_api.questionbank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class QuestionBankServiceIntegrationTest {
    @Autowired
    private QuestionBankService questionBankService;

    @Test
    void createsListsUpdatesAndDeletesQuestionBankRecords() {
        QuestionBankQuestion created = questionBankService.createQuestion(request("Question bank integration test"));

        assertThat(created.id()).isNotBlank();
        assertThat(created.code()).startsWith("P5-");
        assertThat(created.options()).hasSize(2);
        assertThat(created.options()).filteredOn(option -> option.isCorrect())
                .extracting(option -> option.id()).containsExactly("B");
        assertThat(questionBankService.listQuestions()).extracting(question -> question.id())
                .contains(created.id());

        QuestionBankQuestion updated = questionBankService.updateQuestion(
                Long.parseLong(created.id()), request("Updated question bank integration test"));

        assertThat(updated.questionText()).isEqualTo("Updated question bank integration test");
        assertThat(updated.code()).isEqualTo(created.code());
        assertThat(updated.status()).isEqualTo("DRAFT");
        assertThat(updated.difficulty()).isEqualTo("850-900+");

        questionBankService.deleteQuestion(Long.parseLong(created.id()));

        assertThat(questionBankService.listQuestions()).extracting(question -> question.id())
                .doesNotContain(created.id());
    }

    @Test
    void bulkDeletesUnreferencedQuestionBankRecords() {
        QuestionBankQuestion first = questionBankService.createQuestion(request("Bulk delete first question"));
        QuestionBankQuestion second = questionBankService.createQuestion(request("Bulk delete second question"));

        int deletedCount = questionBankService.deleteQuestions(
                List.of(Long.parseLong(first.id()), Long.parseLong(second.id())));

        assertThat(deletedCount).isEqualTo(2);
        assertThat(questionBankService.listQuestions()).extracting(question -> question.id())
                .doesNotContain(first.id(), second.id());
    }

    @Test
    void rejectsInvalidRequestBoundariesBeforeWriting() {
        assertThatThrownBy(() -> questionBankService.createQuestion(null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> questionBankService.createQuestion(new QuestionBankQuestionRequest(
                null, "Part 5", "Question", null, null, null,
                List.of(new QuestionBankOption("A", "Only one", false)), "A", "Skill", "650-750", null, "DRAFT")))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> questionBankService.createQuestion(new QuestionBankQuestionRequest(
                null, "Part 5", "Question", null, null, null,
                List.of(new QuestionBankOption("A", "Answer A", false), new QuestionBankOption("E", "Answer E", true)),
                "E", "Skill", "650-750", null, "DRAFT")))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void importsListeningQuestionArrayAndSkipsInvalidListeningPayloads() throws Exception {
        var mapper = new ObjectMapper();
        var payload = mapper.readTree("""
                {"code":"IT-LISTENING","part":"PART 1","audioUrl":"/audio.mp3","questions":[
                  {"questionNumber":1,"question":"What is shown?","answer":"a","options":{"a":"A desk","b":"A chair"}},
                  {"question":"","answer":"","options":{"a":"A","b":"B"}},
                  {"question":"Unsupported part","answer":"A","part":"PART 5","options":{"a":"A","b":"B"}}
                ]}
                """);

        questionBankService.syncFromListeningImportItem(payload);

        var imported = questionBankService.listQuestions().stream()
                .filter(question -> question.code() != null && question.code().startsWith("IT-LISTENING-1"))
                .findFirst().orElseThrow();
        assertThat(imported.part()).isEqualTo("Part 1");
        assertThat(imported.questionText()).isEqualTo("What is shown?");
        assertThat(imported.audioUrl()).isEqualTo("/audio.mp3");
        assertThat(imported.status()).isEqualTo("PUBLISHED");
        assertThat(questionBankService.listQuestions()).noneMatch(q -> "Unsupported part".equals(q.questionText()));
    }

    @Test
    void importsTopLevelListeningQuestionAndIgnoresUnrecognizedPayload() throws Exception {
        var mapper = new ObjectMapper();
        questionBankService.syncFromListeningImportItem(mapper.readTree("""
                {"id":"IT-TOP","part":"2","question":"Could you help?","fullTranscript":"Could you help?","answer":"B",
                 "options":[{"id":"A","text":"Yes"},{"id":"B","text":"Certainly"}]}
                """));
        questionBankService.syncFromListeningImportItem(mapper.readTree("{\"metadata\":\"nothing to import\"}"));

        assertThat(questionBankService.listQuestions()).anySatisfy(question -> {
            if (question.code() != null && question.code().startsWith("IT-TOP-")) {
                assertThat(question.part()).isEqualTo("Part 2");
                assertThat(question.questionText()).isEqualTo("Could you help?");
            }
        });
    }

    @Test
    void uploadsSupportedMediaAndRejectsInvalidFiles() {
        var uploaded = questionBankService.uploadMedia(new MockMultipartFile(
                "file", "../lesson\ncover.PNG", "image/png", "image-data".getBytes(StandardCharsets.UTF_8)));
        assertThat(uploaded.url()).startsWith("/api/media-assets/");
        assertThat(uploaded.fileName()).doesNotContain("/", "\\", "\n");
        assertThat(uploaded.contentType()).isEqualTo("image/png");
        assertThat(uploaded.sizeBytes()).isEqualTo(10);

        assertThatThrownBy(() -> questionBankService.uploadMedia(new MockMultipartFile(
                "file", "empty.jpg", "image/jpeg", new byte[0])))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> questionBankService.uploadMedia(new MockMultipartFile(
                "file", "notes.txt", "text/plain", "text".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> questionBankService.uploadMedia(new MockMultipartFile(
                "file", "large.jpg", "image/jpeg", new byte[10 * 1024 * 1024 + 1])))
                .isInstanceOf(ResponseStatusException.class);
    }

    private QuestionBankQuestionRequest request(String questionText) {
        return new QuestionBankQuestionRequest(
                null,
                "Part 5",
                questionText,
                null,
                null,
                null,
                List.of(
                        new QuestionBankOption("A", "First answer", false),
                        new QuestionBankOption("B", "Correct answer", true)),
                "B",
                "Grammar (Ngữ pháp)",
                questionText.startsWith("Updated") ? "850-900+" : "650-750",
                "Integration test explanation",
                questionText.startsWith("Updated") ? "DRAFT" : "PUBLISHED");
    }
}
