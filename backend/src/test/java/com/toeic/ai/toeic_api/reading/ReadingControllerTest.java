package com.toeic.ai.toeic_api.reading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.toeic.ai.toeic_api.billing.ContentEntitlementGuard;
import com.toeic.ai.toeic_api.contentimport.ContentImportUploadService;
import com.toeic.ai.toeic_api.contentimport.ContentType;
import com.toeic.ai.toeic_api.contentimport.DocumentContentRecognizer;
import com.toeic.ai.toeic_api.contentimport.ImportFileParser;
import com.toeic.ai.toeic_api.contentimport.ParsedImportRow;
import com.toeic.ai.toeic_api.user.ManagedUser;
import com.toeic.ai.toeic_api.user.UserAccountService;

class ReadingControllerTest {
    private final ReadingService reading = mock(ReadingService.class);
    private final UserAccountService users = mock(UserAccountService.class);
    private final ImportFileParser parser = mock(ImportFileParser.class);
    private final ContentImportUploadService upload = mock(ContentImportUploadService.class);
    private final DocumentContentRecognizer recognizer = mock(DocumentContentRecognizer.class);
    private final ReadingController controller = new ReadingController(reading, users, parser, upload, recognizer);
    private final UUID userId = UUID.randomUUID();
    private final Authentication auth = mock(Authentication.class);

    @Test
    void guardsReadingCardListWithReadingPracticeFeature() {
        ContentEntitlementGuard guard = mock(ContentEntitlementGuard.class);
        ReflectionTestUtils.setField(controller, "contentEntitlementGuard", guard);

        controller.listCards(null, auth);

        verify(guard).check(auth, "READING_PRACTICE");
    }

    @Test
    void delegatesReadingCardsProgressAndAdminLifecycleWithParsedProgressValues() {
        when(auth.getName()).thenReturn("student@example.test");
        when(auth.isAuthenticated()).thenReturn(true);
        when(users.findManagedUser("student@example.test"))
                .thenReturn(new ManagedUser(userId, "student@example.test", "Student", "STUDENT", "ACTIVE", Instant.now()));
        Map<String, Object> body = Map.of("studiedQuestions", 4, "correctAnswers", 3, "wrongAnswers", "bad", "bookmarked", true);

        controller.listCards("Part 5", auth);
        controller.listAdminCards("Part 6", auth);
        controller.getCard("card-1", auth);
        controller.getAdminCard("card-1", auth);
        controller.saveProgress("card-1", body, auth);
        controller.saveProgress("card-1", Map.of(), auth);
        controller.createAdminCard(body, auth);
        controller.updateAdminCard("card-1", body, auth);
        controller.deleteAdminCard("card-1");
        controller.listCards(null, null);

        verify(reading).listCards("Part 5", userId);
        verify(reading).listAdminCards("Part 6", userId);
        verify(reading).getCard("card-1", userId);
        verify(reading).getAdminCard("card-1", userId);
        verify(reading).saveProgress(userId, "card-1", 4, 3, 0, true);
        verify(reading).saveProgress(userId, "card-1", 0, 0, 0, null);
        verify(reading).createCard(body, userId);
        verify(reading).updateCard("card-1", body, userId);
        verify(reading).deleteCard("card-1");
        verify(reading).listCards(null, null);
    }

    @Test
    void parsesSupportedImportRowsAndRejectsEmptyOrInvalidParserResults() throws Exception {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("reading.JSON");
        var json = new ObjectMapper().readTree("{\"title\":\"Office\"}");
        when(parser.parse(file, ContentType.READING)).thenReturn(List.of(new ParsedImportRow(1, json)));
        when(reading.normalizeCardForPreview(json)).thenReturn(Map.of("title", "Office"));

        assertThat(controller.parseReadingFile(file)).containsEntry("title", "Office");
        when(parser.parse(file, ContentType.READING)).thenReturn(List.of());
        assertThatThrownBy(() -> controller.parseReadingFile(file)).isInstanceOf(IllegalArgumentException.class);
        when(file.isEmpty()).thenReturn(true);
        assertThatThrownBy(() -> controller.parseReadingFile(file)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void usesOcrFallbackAndRejectsWhenParsingServicesAreUnavailable() {
        ReadingController ocrController = new ReadingController(reading, users, null, upload, recognizer);
        MultipartFile pdf = mock(MultipartFile.class);
        when(pdf.isEmpty()).thenReturn(false);
        when(pdf.getOriginalFilename()).thenReturn("reading.pdf");
        when(upload.extract(ContentType.READING, pdf)).thenReturn(
                new ContentImportUploadService.DocumentExtraction("reading.pdf", ContentType.READING, "recognized text", "key"));
        when(recognizer.recognize(ContentType.READING, "recognized text")).thenReturn(List.of(Map.of("title", "Office")));
        when(reading.normalizeCardForPreview(any())).thenReturn(Map.of("title", "Office"));

        assertThat(ocrController.parseReadingFile(pdf)).containsEntry("title", "Office");
        verify(upload).extract(ContentType.READING, pdf);

        ReadingController unsupported = new ReadingController(reading, users, null, null, null);
        assertThatThrownBy(() -> unsupported.parseReadingFile(pdf)).isInstanceOf(IllegalArgumentException.class);
        when(recognizer.recognize(ContentType.READING, "recognized text")).thenReturn(List.of());
        assertThatThrownBy(() -> ocrController.parseReadingFile(pdf)).isInstanceOf(IllegalArgumentException.class);
    }
}
