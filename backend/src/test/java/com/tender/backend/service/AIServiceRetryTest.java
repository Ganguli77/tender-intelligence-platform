package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tender.backend.config.AIConfig;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

class AIServiceRetryTest {

    @Test
    void defaultsToGeminiAndConfiguredDefaultModels() {
        AIConfig config = new AIConfig(
                null,
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "us-central1",
                "",
                30
        );

        assertEquals("gemini", config.provider());
        assertEquals("gemini-3.8-flash", config.activeModel());
        assertEquals("openrouter/free", config.openRouterModel());
        assertFalse(config.hasActiveApiKey());
    }

    @Test
    void geminiIsActiveWithoutAnOpenAiKey() {
        AIConfig config = new AIConfig(
                null,
                "",
                "gpt-4o-mini",
                "",
                "openrouter/free",
                "test-gemini-key",
                "gemini-3.8-flash",
                "",
                "us-central1",
                "",
                30
        );

        assertEquals("gemini", config.provider());
        assertEquals("gemini-3.8-flash", config.activeModel());
        assertTrue(config.openAiApiKey().isBlank());
        assertTrue(config.hasActiveApiKey());
    }

    @Test
    void configuredOpenRouterKeepsGeminiChatAvailableWhenGeminiCredentialIsMissing() {
        AIConfig config = new AIConfig(
                "gemini",
                "",
                "gpt-4o-mini",
                "test-openrouter-key",
                "openrouter/free",
                "",
                "gemini-3.8-flash",
                "",
                "us-central1",
                "",
                30
        );

        assertTrue(config.hasActiveApiKey());
        assertEquals("gemini-3.8-flash", config.activeModel());
    }

    @Test
    void openRouterCanBeSelectedAsAnIndependentProvider() {
        AIConfig config = new AIConfig(
                "openrouter",
                "",
                "gpt-4o-mini",
                "test-openrouter-key",
                "",
                "",
                "gemini-3.8-flash",
                "",
                "us-central1",
                "",
                30
        );

        assertEquals("openrouter", config.provider());
        assertEquals("openrouter/free", config.activeModel());
        assertEquals("test-openrouter-key", config.activeApiKey());
        assertTrue(config.hasActiveApiKey());
        assertTrue(config.openAiApiKey().isBlank());
    }

    @Test
    void retriesGemini503AndReturnsTheSuccessfulResponseUnchanged() {
        AIService service = service();
        AtomicInteger attempts = new AtomicInteger();
        String response = """
                {"candidates":[{"content":{"parts":[{"text":"{\\"answer\\":\\"Ready\\"}"}]}}]}
                """.trim();

        String actual = service.executeGeminiWithRetry(() -> {
            if (attempts.incrementAndGet() < 3) {
                throw responseException(503);
            }
            return response;
        });

        assertEquals(3, attempts.get());
        assertEquals(response, actual);
    }

    @Test
    void retries429AtMostThreeTimesAndReturnsASafeError() {
        AIService service = service();
        AtomicInteger attempts = new AtomicInteger();
        AIService.AIProviderException exception = assertThrows(
                AIService.AIProviderException.class,
                () -> service.executeGeminiWithRetry(() -> {
                    attempts.incrementAndGet();
                    throw responseException(429);
                })
        );

        assertEquals(3, attempts.get());
        assertEquals("AI provider temporarily unavailable. Please try again later.", exception.getMessage());
        assertFalse(exception.getMessage().contains("429"));
    }

    @Test
    void geminiSuccessDoesNotCallOpenRouter() {
        AIService service = service();
        AtomicInteger fallbackCalls = new AtomicInteger();

        String response = service.callGeminiWithOpenRouterFallback(
                () -> "gemini response",
                () -> {
                    fallbackCalls.incrementAndGet();
                    return "openrouter response";
                }
        );

        assertEquals("gemini response", response);
        assertEquals(0, fallbackCalls.get());
    }

    @Test
    void geminiRetrySuccessDoesNotCallOpenRouter() {
        AIService service = service();
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();

        String response = service.callGeminiWithOpenRouterFallback(
                () -> service.executeGeminiWithRetry(() -> {
                    if (attempts.incrementAndGet() == 1) {
                        throw responseException(503);
                    }
                    return "gemini response";
                }),
                () -> {
                    fallbackCalls.incrementAndGet();
                    return "openrouter response";
                }
        );

        assertEquals("gemini response", response);
        assertEquals(2, attempts.get());
        assertEquals(0, fallbackCalls.get());
    }

    @Test
    void exhaustedGemini503FallsBackOnceAndReturnsOpenRouterContent() {
        AIService service = service();
        AtomicInteger geminiAttempts = new AtomicInteger();
        MockOpenRouter mockOpenRouter = mockOpenRouter(HttpStatus.OK, """
                {"choices":[{"message":{"content":"{\\"answer\\":\\"OpenRouter answer\\"}"}}]}
                """.trim());

        String response = service.callGeminiWithOpenRouterFallback(
                () -> service.executeGeminiWithRetry(() -> {
                    geminiAttempts.incrementAndGet();
                    throw responseException(503);
                }),
                () -> service.callOpenRouter("Tender question", mockOpenRouter.client())
        );

        assertEquals(3, geminiAttempts.get());
        assertEquals("{\"answer\":\"OpenRouter answer\"}", response);
        mockOpenRouter.server().verify();
    }

    @Test
    void exhaustedWrappedSocketTimeoutFallsBackOnce() {
        AIService service = service();
        AtomicInteger geminiAttempts = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();

        String response = service.callGeminiWithOpenRouterFallback(
                () -> service.executeGeminiWithRetry(() -> {
                    geminiAttempts.incrementAndGet();
                    throw wrappedSocketTimeout();
                }),
                () -> {
                    fallbackCalls.incrementAndGet();
                    return "OpenRouter response";
                }
        );

        assertEquals(3, geminiAttempts.get());
        assertEquals(1, fallbackCalls.get());
        assertEquals("OpenRouter response", response);
    }

    @Test
    void retriesSocketTimeoutWrappedByRestClientException() {
        AIService service = service();
        AtomicInteger attempts = new AtomicInteger();

        String response = service.executeGeminiWithRetry(() -> {
            if (attempts.incrementAndGet() == 1) {
                throw new RestClientException(
                        "Gemini response reading failed",
                        new ResourceAccessException("I/O error while reading response", new SocketTimeoutException("Read timed out"))
                );
            }
            return "{\"candidates\":[]}";
        });

        assertEquals(2, attempts.get());
        assertEquals("{\"candidates\":[]}", response);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404})
    void permanentGeminiErrorsDoNotRetryAndUseConfiguredOpenRouter(int status) {
        AIService service = service();
        AtomicInteger geminiAttempts = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();

        String response = service.callGeminiWithOpenRouterFallback(
                () -> service.executeGeminiWithRetry(() -> {
                    geminiAttempts.incrementAndGet();
                    throw responseException(status);
                }),
                () -> {
                    fallbackCalls.incrementAndGet();
                    return "openrouter response";
                }
        );

        assertEquals(1, geminiAttempts.get());
        assertEquals(1, fallbackCalls.get());
        assertEquals("openrouter response", response);
    }

    @Test
    void permanentGeminiErrorDoesNotFallbackWhenOpenRouterIsNotConfigured() {
        AIService service = serviceWithoutOpenRouter();
        AtomicInteger fallbackCalls = new AtomicInteger();

        AIService.AIProviderException exception = assertThrows(
                AIService.AIProviderException.class,
                () -> service.callGeminiWithOpenRouterFallback(
                        () -> service.executeGeminiWithRetry(() -> { throw responseException(401); }),
                        () -> {
                            fallbackCalls.incrementAndGet();
                            return "openrouter response";
                        }
                )
        );

        assertEquals(0, fallbackCalls.get());
        assertEquals("AI provider rejected the API key.", exception.getMessage());
    }

    @Test
    void returnsSuccessfulResponseWithoutRetrying() {
        AIService service = service();
        AtomicInteger attempts = new AtomicInteger();
        String response = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]}}]}";

        assertEquals(response, service.executeGeminiWithRetry(() -> {
            attempts.incrementAndGet();
            return response;
        }));
        assertEquals(1, attempts.get());
    }

    @Test
    void extractsOnlyGeminiCandidateTextAndHandlesMissingCandidates() {
        AIService service = service();

        assertEquals("The eligibility answer.", service.extractProviderText("""
                {"candidates":[{"content":{"parts":[{"text":"The eligibility answer."}]}}]}
                """.trim()));
        assertEquals("", service.extractProviderText("{\"candidates\":[]}"));
    }

    @Test
    void failedOpenRouterFallbackReturnsGenericUnavailableErrorWithoutRetrying() {
        AIService service = service();
        MockOpenRouter mockOpenRouter = mockOpenRouter(HttpStatus.SERVICE_UNAVAILABLE, """
                {"error":{"message":"provider internals"}}
                """.trim());

        AIService.AIProviderException exception = assertThrows(
                AIService.AIProviderException.class,
                () -> service.callGeminiWithOpenRouterFallback(
                        () -> {
                            throw new AIService.TransientAIProviderException(responseException(503));
                        },
                        () -> service.callOpenRouter("Tender question", mockOpenRouter.client())
                )
        );

        assertEquals("AI provider temporarily unavailable. Please try again later.", exception.getMessage());
        mockOpenRouter.server().verify();
    }

    private AIService service() {
        return service("test-openrouter-key");
    }

    private AIService serviceWithoutOpenRouter() {
        return service("");
    }

    private AIService service(String openRouterApiKey) {
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatClient.Builder> chatClientBuilder = mock(ObjectProvider.class);
        AIConfig config = new AIConfig(
                "gemini",
                "",
                "gpt-4o-mini",
                openRouterApiKey,
                "openrouter/free",
                "test-gemini-key",
                "gemini-3.8-flash",
                "",
                "us-central1",
                "",
                30
        );
        return new AIService(config, new ObjectMapper(), chatClientBuilder);
    }

    private MockOpenRouter mockOpenRouter(HttpStatus status, String responseBody) {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl("https://openrouter.ai/api/v1")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer test-openrouter-key")
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(once(), requestTo("https://openrouter.ai/api/v1/chat/completions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-openrouter-key"))
                .andExpect(jsonPath("$.model").value("openrouter/free"))
                .andRespond(status.is2xxSuccessful()
                        ? withSuccess(responseBody, MediaType.APPLICATION_JSON)
                        : withStatus(status).body(responseBody).contentType(MediaType.APPLICATION_JSON));
        return new MockOpenRouter(builder.build(), server);
    }

    private RestClientException wrappedSocketTimeout() {
        return new RestClientException(
                "Gemini response reading failed",
                new ResourceAccessException("I/O error while reading response", new SocketTimeoutException("Read timed out"))
        );
    }

    private RestClientResponseException responseException(int status) {
        String body = "provider detail must not be shown after retries";
        return new RestClientResponseException(
                "Gemini HTTP " + status,
                status,
                "HTTP " + status,
                HttpHeaders.EMPTY,
                body.getBytes(StandardCharsets.UTF_8),
                StandardCharsets.UTF_8
        );
    }

    private record MockOpenRouter(RestClient client, MockRestServiceServer server) {
    }
}
