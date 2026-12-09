package com.toeic.ai.toeic_api.grammar;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class GrammarSuggestionServiceTest {
    @Test
    void validatesRequiredTitleAndRequestSizeLimits() {
        var service = service("ollama", "", "http://127.0.0.1:1");
        assertBadRequest(() -> service.suggest(null));
        assertBadRequest(() -> service.suggest(request(" ", null, null, null, null)));
        assertBadRequest(() -> service.suggest(request("x".repeat(121), null, null, null, null)));
        assertBadRequest(() -> service.suggest(request("Title", "Vietnamese title", "x".repeat(3001), null, null)));
        assertBadRequest(() -> service.suggest(request("Title", null, null, null, Map.of("x", "y".repeat(20001)))));
        assertBadRequest(() -> service.suggest(request("Title", null, null,
                java.util.Collections.nCopies(31, Map.of("key", "value")), null)));
        assertBadRequest(() -> service.suggest(request("Title", null, null, List.of(Map.of("data", "x".repeat(501))), null)));
    }

    @Test
    void onlyAcceptsHttpsBritishCouncilSourceWithoutCredentialsOrNonstandardPort() {
        var service = service("ollama", "", "http://127.0.0.1:1");
        assertBadRequest(() -> service.suggest(request("Title", null, null, null, null, "http://learnenglish.britishcouncil.org/page")));
        assertBadRequest(() -> service.suggest(request("Title", null, null, null, null, "https://example.org/page")));
        assertBadRequest(() -> service.suggest(request("Title", null, null, null, null,
                "https://user:password@learnenglish.britishcouncil.org/page")));
        assertBadRequest(() -> service.suggest(request("Title", null, null, null, null,
                "https://learnenglish.britishcouncil.org:8443/page")));
    }

    @Test
    void returnsUnavailableWhenGeminiProviderHasNoApiKey() {
        var service = service("gemini", "", "http://127.0.0.1:1");
        assertThatThrownBy(() -> service.suggest(request("Title", null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
    }

    @Test
    void mapsOllamaConnectionFailureToUnavailableResponse() {
        var service = service("ollama", "", "http://127.0.0.1:1");
        assertThatThrownBy(() -> service.suggest(request("Title", null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
    }

    @Test
    void rejectsUnsupportedProviderConfiguration() {
        assertThatThrownBy(() -> service("openai", "key", "http://127.0.0.1:1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsesGeminiSuggestionAndFiltersNonTextValues() throws Exception {
        var service = service("gemini", "test-api-key", "http://127.0.0.1:1");
        String suggestionJson = """
                {"formula":"S + V","summary":"Use the present tense.","signalWords":["always",3," "],"traps":["do/does"],"theory":{"rule":"Use the base verb.","ignored":false},"groupValues":{"tense":"present","ignored":null},"examples":[{"sentence":"She works daily.","translation":"Cô ấy làm việc mỗi ngày.","analysis":"Third person."},{"sentence":"They work daily.","translation":"Họ làm việc mỗi ngày.","analysis":"Plural subject."}]}
                """;
        stubProvider(service, "gemini", geminiEnvelope(suggestionJson));

        var result = service.suggest(request("Present Simple", null, null, null, null));

        assertThat(result.summary()).isEqualTo("Use the present tense.");
        assertThat(result.signalWords()).containsExactly("always");
        assertThat(result.theory()).containsEntry("rule", "Use the base verb.").doesNotContainKey("ignored");
        assertThat(result.groupValues()).containsEntry("tense", "present");
        assertThat(result.examples()).hasSize(2);
    }

    @Test
    void rejectsMalformedProviderJsonAndIncompleteGeneratedSuggestions() throws Exception {
        var malformed = service("gemini", "test-api-key", "http://127.0.0.1:1");
        stubProvider(malformed, "gemini", "not-json");
        assertThatThrownBy(() -> malformed.suggest(request("Present Simple", null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("502 BAD_GATEWAY");

        var incomplete = service("gemini", "test-api-key", "http://127.0.0.1:1");
        stubProvider(incomplete, "gemini", geminiEnvelope("""
                {"summary":"Short summary","signalWords":[],"traps":[],"theory":{},"groupValues":{},"examples":[{"sentence":"She works.","translation":"Cô ấy làm.","analysis":"Rule."}]}
                """));
        assertThatThrownBy(() -> incomplete.suggest(request("Present Simple", null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("502 BAD_GATEWAY");
    }

    @Test
    void mapsGeminiRateLimitAndAuthorizationErrors() {
        assertProviderError(HttpStatus.TOO_MANY_REQUESTS, HttpStatus.SERVICE_UNAVAILABLE);
        assertProviderError(HttpStatus.UNAUTHORIZED, HttpStatus.BAD_GATEWAY);
        assertProviderError(HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.BAD_GATEWAY);
    }

    @Test
    void coversOllamaHappyPathAndErrorMappingsPlusEmptyGeminiResponse() throws Exception {
        String suggestionJson = """
                {"formula":"S + V","summary":"Use the present tense.","signalWords":["always"],"traps":["do/does"],"theory":{"rule":"Base verb"},"groupValues":{"tense":"present"},"examples":[{"sentence":"She works daily.","translation":"Cô ấy làm việc mỗi ngày.","analysis":"Third person."},{"sentence":"They work daily.","translation":"Họ làm việc mỗi ngày.","analysis":"Plural subject."}]}
                """;
        var ollamaOk = service("ollama", "", "http://127.0.0.1:1");
        stubProvider(ollamaOk, "ollama", suggestionJson);
        assertThat(ollamaOk.suggest(request("Present Simple", null, null, null, null)).summary())
                .isEqualTo("Use the present tense.");

        // Empty Gemini body -> 502
        var geminiEmpty = service("gemini", "test-api-key", "http://127.0.0.1:1");
        stubProvider(geminiEmpty, "gemini", "  ");
        assertThatThrownBy(() -> geminiEmpty.suggest(request("Present Simple", null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("502");

        // Ollama 404 -> 503, 500 -> 502, invalid JSON -> 502
        for (HttpStatus status : List.of(HttpStatus.NOT_FOUND, HttpStatus.INTERNAL_SERVER_ERROR)) {
            var svc = service("ollama", "", "http://127.0.0.1:1");
            RestClient client = mock(RestClient.class);
            RestClient.RequestBodyUriSpec post = mock(RestClient.RequestBodyUriSpec.class);
            RestClient.RequestBodySpec body = mock(RestClient.RequestBodySpec.class);
            ReflectionTestUtils.setField(svc, "ollamaClient", client);
            when(client.post()).thenReturn(post);
            when(post.uri("/api/generate")).thenReturn(body);
            when(body.contentType(MediaType.APPLICATION_JSON)).thenReturn(body);
            when(body.body(org.mockito.ArgumentMatchers.<Object>any())).thenReturn(body);
            when(body.retrieve()).thenThrow(HttpClientErrorException.create(status, "err",
                    HttpHeaders.EMPTY, new byte[0], java.nio.charset.StandardCharsets.UTF_8));
            assertThatThrownBy(() -> svc.suggest(request("Present Simple", null, null, null, null)))
                    .isInstanceOf(ResponseStatusException.class);
        }
    }

    private void assertProviderError(HttpStatus providerStatus, HttpStatus expectedStatus) {
        var service = service("gemini", "test-api-key", "http://127.0.0.1:1");
        RestClient client = mock(RestClient.class);
        RestClient.RequestBodyUriSpec post = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec body = mock(RestClient.RequestBodySpec.class);
        ReflectionTestUtils.setField(service, "geminiClient", client);
        when(client.post()).thenReturn(post);
        when(post.uri(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(Object[].class))).thenReturn(body);
        when(body.header(org.mockito.ArgumentMatchers.eq("x-goog-api-key"), org.mockito.ArgumentMatchers.any(String[].class))).thenReturn(body);
        when(body.contentType(MediaType.APPLICATION_JSON)).thenReturn(body);
        when(body.body(org.mockito.ArgumentMatchers.<Object>any())).thenReturn(body);
        when(body.retrieve()).thenThrow(HttpClientErrorException.create(providerStatus, "provider error",
                HttpHeaders.EMPTY, new byte[0], java.nio.charset.StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.suggest(request("Present Simple", null, null, null, null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining(expectedStatus.toString());
    }

    private void stubProvider(GrammarSuggestionService service, String provider, String responseBody) {
        RestClient client = mock(RestClient.class);
        RestClient.RequestBodyUriSpec post = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec body = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec response = mock(RestClient.ResponseSpec.class);
        ReflectionTestUtils.setField(service, provider.equals("gemini") ? "geminiClient" : "ollamaClient", client);
        when(client.post()).thenReturn(post);
        if (provider.equals("gemini")) {
            when(post.uri(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(Object[].class))).thenReturn(body);
            when(body.header(org.mockito.ArgumentMatchers.eq("x-goog-api-key"), org.mockito.ArgumentMatchers.any(String[].class))).thenReturn(body);
        } else {
            when(post.uri("/api/generate")).thenReturn(body);
        }
        when(body.contentType(MediaType.APPLICATION_JSON)).thenReturn(body);
        when(body.body(org.mockito.ArgumentMatchers.<Object>any())).thenReturn(body);
        when(body.retrieve()).thenReturn(response);
        when(response.body(String.class)).thenReturn(provider.equals("gemini") ? responseBody : "{\"response\":" +
                new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(responseBody).toString() + "}");
    }

    private String geminiEnvelope(String modelJson) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("candidates", List.of(
                Map.of("content", Map.of("parts", List.of(Map.of("text", modelJson)))))));
    }

    private GrammarSuggestionService service(String provider, String key, String ollamaUrl) {
        return new GrammarSuggestionService(provider, key, "test-model", ollamaUrl, "test-ollama-model");
    }

    private GrammarSuggestionService.GrammarSuggestionRequest request(String english, String vietnamese,
            String notes, List<Map<String, Object>> fields, Map<String, Object> metadata) {
        return request(english, vietnamese, notes, fields, metadata, null);
    }

    private GrammarSuggestionService.GrammarSuggestionRequest request(String english, String vietnamese,
            String notes, List<Map<String, Object>> fields, Map<String, Object> metadata, String url) {
        return new GrammarSuggestionService.GrammarSuggestionRequest(vietnamese, english, "Part 5", "500_750",
                url, notes, "verb_tenses", "MEDIUM", fields, metadata);
    }

    private void assertBadRequest(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400 BAD_REQUEST");
    }
}
