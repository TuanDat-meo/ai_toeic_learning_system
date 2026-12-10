package com.toeic.ai.toeic_api.aireview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import com.toeic.ai.toeic_api.audit.AuditLogService;
import com.toeic.ai.toeic_api.aireview.AiContentPublishService.PublishedTarget;
import com.toeic.ai.toeic_api.settings.SystemSettingNotifications;
import com.toeic.ai.toeic_api.settings.SystemSettings;
import com.toeic.ai.toeic_api.settings.SystemSettingsService;

class AiContentGenerationServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SystemSettingsService settings = mock(SystemSettingsService.class);
    private final AiContentPublishService publish = mock(AiContentPublishService.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final UUID adminId = UUID.randomUUID();

    @Test
    void rejectsInvalidInputsAndMissingGeminiKeyBeforeExternalCalls() {
        var service = service("");
        assertBadRequest(() -> service.generate(null, adminId, null));
        assertBadRequest(() -> service.generate(new AiContentGenerationService.GenerateRequest(" ", "topic", null, null), adminId, null));
        assertBadRequest(() -> service.generate(new AiContentGenerationService.GenerateRequest("UNKNOWN", "topic", null, null), adminId, null));
        assertBadRequest(() -> service.generate(new AiContentGenerationService.GenerateRequest("QUESTION", " ", null, null), adminId, null));
        assertBadRequest(() -> service.generate(new AiContentGenerationService.GenerateRequest("QUESTION", "x".repeat(201), null, null), adminId, null));

        assertThatThrownBy(() -> service.generate(
                new AiContentGenerationService.GenerateRequest("QUESTION", "valid topic", null, null), adminId, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verifyNoInteractions(jdbc, settings, publish, audit);
    }

    @Test
    void generatesQuestionInModerationQueueAndNormalizesModelDefaults() throws Exception {
        var service = service("test-key");
        String modelJson = "{\"question\":\"Choose the answer.\",\"options\":{\"A\":\"one\",\"B\":\"two\"}}";
        String json = geminiResponse("```json\n" + modelJson + "\n```");
        stubGemini(service, json);
        when(settings.getSettings()).thenReturn(new SystemSettings("TOEIC", "help@example.test", 30, "08:00",
                new SystemSettingNotifications(false, false, false), true, 1, Instant.now()));
        UUID interactionId = UUID.randomUUID();
        UUID contentId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class))).thenReturn(interactionId, contentId);

        var result = service.generate(new AiContentGenerationService.GenerateRequest(" question ", "Office grammar", null, null), adminId, "127.0.0.1");

        assertThat(result.moderationRequired()).isTrue();
        assertThat(result.publishedTarget()).isNull();
        assertThat(result.item().status()).isEqualTo(AiReviewStatus.PENDING);
        assertThat(result.item().contentType()).isEqualTo("QUESTION");
        verify(publish, org.mockito.Mockito.never()).publish(anyString(), any(), any());
        verify(audit).record(eq(adminId), eq("GENERATE_AI_CONTENT"), eq("AI_GENERATED_CONTENT"), eq(contentId), anyString(), eq("127.0.0.1"));
    }

    @Test
    void rejectsMalformedModelPayloadsAndMissingReadingPassage() {
        assertBadGateway("not json", "QUESTION");
        assertBadGateway("[]", "QUESTION");
        assertBadGateway("{\"options\":{\"A\":\"one\"}}", "QUESTION");
        assertBadGateway("{\"question\":\"Choose\"}", "QUESTION");
        assertBadGateway("{\"question\":\"Read\",\"options\":{\"A\":\"one\"}}", "READING");
    }

    @Test
    void autoPublishesWhenModerationIsDisabled() {
        var service = service("test-key");
        stubGemini(service, geminiResponse("{\"title\":\"Grammar\",\"question\":\"Choose\",\"options\":{\"A\":\"one\"}}"));
        when(settings.getSettings()).thenReturn(new SystemSettings("TOEIC", "help@example.test", 30, "08:00",
                new SystemSettingNotifications(false, false, false), false, 1, Instant.now()));
        UUID interactionId = UUID.randomUUID();
        UUID contentId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class))).thenReturn(interactionId, contentId);
        var target = new PublishedTarget("GRAMMAR", "topic-1", "Grammar topic", "/grammar", "/admin/grammar");
        when(publish.publish(eq("EXERCISE"), any(), eq(adminId))).thenReturn(target);

        var result = service.generate(new AiContentGenerationService.GenerateRequest("EXERCISE", "Tenses", null, null), adminId, null);

        assertThat(result.moderationRequired()).isFalse();
        assertThat(result.item().status()).isEqualTo(AiReviewStatus.APPROVED);
        assertThat(result.publishedTarget()).isEqualTo(target);
        verify(publish).publish(eq("EXERCISE"), any(), eq(adminId));
        verify(audit).record(eq(adminId), eq("AUTO_PUBLISH_AI_CONTENT"), eq("AI_GENERATED_CONTENT"), eq(contentId), anyString(), eq(null));
    }

    @Test
    void mapsGeminiRateLimitAuthorizationServerAndNetworkFailures() {
        assertProviderFailure(HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "rate limited",
                HttpHeaders.EMPTY, new byte[0], java.nio.charset.StandardCharsets.UTF_8), HttpStatus.SERVICE_UNAVAILABLE);
        assertProviderFailure(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "unauthorized",
                HttpHeaders.EMPTY, new byte[0], java.nio.charset.StandardCharsets.UTF_8), HttpStatus.BAD_GATEWAY);
        assertProviderFailure(HttpClientErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "provider error",
                HttpHeaders.EMPTY, new byte[0], java.nio.charset.StandardCharsets.UTF_8), HttpStatus.BAD_GATEWAY);
        assertProviderFailure(new RestClientException("network detail"), HttpStatus.BAD_GATEWAY);
    }

    private AiContentGenerationService service(String key) {
        return new AiContentGenerationService(jdbc, settings, publish, audit, key, "test-model");
    }

    private void stubGemini(AiContentGenerationService service, String responseBody) {
        RestClient client = mock(RestClient.class);
        RestClient.RequestBodyUriSpec post = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec request = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec response = mock(RestClient.ResponseSpec.class);
        ReflectionTestUtils.setField(service, "geminiClient", client);
        when(client.post()).thenReturn(post);
        when(post.uri(anyString(), any(Object[].class))).thenReturn(request);
        when(request.header(eq("x-goog-api-key"), any(String[].class))).thenReturn(request);
        when(request.contentType(eq(MediaType.APPLICATION_JSON))).thenReturn(request);
        when(request.body(org.mockito.ArgumentMatchers.<Object>any())).thenReturn(request);
        when(request.retrieve()).thenReturn(response);
        when(response.body(String.class)).thenReturn(responseBody);
    }

    private void assertProviderFailure(RuntimeException providerFailure, HttpStatus expectedStatus) {
        var service = service("test-key");
        RestClient client = mock(RestClient.class);
        RestClient.RequestBodyUriSpec post = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec request = mock(RestClient.RequestBodySpec.class);
        ReflectionTestUtils.setField(service, "geminiClient", client);
        when(client.post()).thenReturn(post);
        when(post.uri(anyString(), any(Object[].class))).thenReturn(request);
        when(request.header(eq("x-goog-api-key"), any(String[].class))).thenReturn(request);
        when(request.contentType(eq(MediaType.APPLICATION_JSON))).thenReturn(request);
        when(request.body(org.mockito.ArgumentMatchers.<Object>any())).thenReturn(request);
        when(request.retrieve()).thenThrow(providerFailure);

        assertThatThrownBy(() -> service.generate(
                new AiContentGenerationService.GenerateRequest("QUESTION", "Topic", null, null), adminId, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(expectedStatus));
    }

    @Test
    void generatesRawVocabularyQuestionAndValidatesKeyAndJsonPayload() {
        var unconfigured = service("");
        assertThatThrownBy(() -> unconfigured.generateRawVocabularyQuestion("invoice", "hoa don", null, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        var badJson = service("test-key");
        stubGemini(badJson, geminiResponse("not-json"));
        assertThatThrownBy(() -> badJson.generateRawVocabularyQuestion("invoice", "hoa don", "ex\n1", List.of("a", "b")))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));

        var nonObject = service("test-key");
        stubGemini(nonObject, geminiResponse("[]"));
        assertThatThrownBy(() -> nonObject.generateRawVocabularyQuestion("invoice", "hoa don", null, List.of()))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));

        var valid = service("test-key");
        stubGemini(valid, geminiResponse("{\"question\":\"Pay the ___.\",\"options\":{\"A\":\"invoice\",\"B\":\"b\",\"C\":\"c\",\"D\":\"d\"},\"correctAnswer\":\"A\",\"explanation\":\"Ok\"}"));
        var raw = valid.generateRawVocabularyQuestion("invoice", "hoa don", "Send invoice", List.of("b", "c", "d"));
        assertThat(raw.payload().path("correctAnswer").asText()).isEqualTo("A");
        assertThat(raw.model()).isEqualTo("test-model");
    }

    private void assertBadGateway(String modelText, String type) {
        var service = service("test-key");
        stubGemini(service, geminiResponse(modelText));
        assertThatThrownBy(() -> service.generate(
                new AiContentGenerationService.GenerateRequest(type, "Topic", null, null), adminId, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    private String geminiResponse(String text) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of(
                    "candidates", List.of(Map.of("content", Map.of("parts", List.of(Map.of("text", text)))))));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void assertBadRequest(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> assertThat(((ResponseStatusException) e).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
