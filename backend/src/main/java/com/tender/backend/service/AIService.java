package com.tender.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tender.backend.config.AIConfig;
import com.tender.backend.model.Tender;
import com.tender.backend.repository.TenderDocumentRepository;
import java.io.EOFException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Service
public class AIService {

    private static final Logger log = LoggerFactory.getLogger(AIService.class);
    private static final int GEMINI_MAX_ATTEMPTS = 3;
    private static final Duration GEMINI_INITIAL_BACKOFF = Duration.ofSeconds(1);

    private final AIConfig aiConfig;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilder;
    private final TenderDocumentRepository tenderDocumentRepository;

    public AIService(AIConfig aiConfig, ObjectMapper objectMapper, ObjectProvider<ChatClient.Builder> chatClientBuilder) {
        this(aiConfig, objectMapper, chatClientBuilder, null);
    }

    @Autowired
    public AIService(
            AIConfig aiConfig,
            ObjectMapper objectMapper,
            ObjectProvider<ChatClient.Builder> chatClientBuilder,
            TenderDocumentRepository tenderDocumentRepository
    ) {
        this.aiConfig = aiConfig;
        this.objectMapper = objectMapper;
        this.chatClientBuilder = chatClientBuilder;
        this.tenderDocumentRepository = tenderDocumentRepository;
    }

    public ProviderAnalysis analyzeTender(Tender tender) {
        String prompt = buildAnalysisPrompt(tender);
        ProviderResponse response = callProviderWithMetadata(prompt);
        return parseAnalysis(response.content(), response.provider(), response.fallbackUsed());
    }

    public String askQuestion(Tender tender, String question) {
        return askQuestion(tender, question, List.of());
    }

    public String askQuestion(Tender tender, String question, List<String> history) {
        return askQuestionWithMetadata(tender, question, history).answer();
    }

    public ChatAnswer askQuestionWithMetadata(Tender tender, String question, List<String> history) {
        String prompt = buildChatPrompt(tender, question, history);
        ProviderResponse response = callProviderWithMetadata(prompt);
        String content = extractProviderText(response.content());
        if (content == null || content.isBlank()) {
            throw new AIProviderException("AI provider returned an empty response.");
        }
        try {
            JsonNode root = objectMapper.readTree(stripCodeFence(content));
            String answer = text(root, "answer");
            return new ChatAnswer(answer.isBlank() ? content.trim() : answer, response.provider(), response.fallbackUsed());
        } catch (JsonProcessingException ex) {
            return new ChatAnswer(content.trim(), response.provider(), response.fallbackUsed());
        }
    }

    public String chat(Tender tender, String userMessage, List<String> history) {
        return askQuestion(tender, userMessage, history);
    }

    public String provider() {
        return aiConfig.provider();
    }

    public boolean isConfigured() {
        return aiConfig.hasActiveApiKey();
    }

    private String callProvider(String prompt) {
        return callProviderWithMetadata(prompt).content();
    }

    private ProviderResponse callProviderWithMetadata(String prompt) {
        return switch (aiConfig.provider()) {
            case "gemini" -> callGeminiPrimary(prompt);
            case "openrouter" -> callOpenRouterPrimary(prompt);
            case "openai" -> callOpenAiPrimary(prompt);
            default -> throw new AIProviderException("Unsupported AI provider configuration.");
        };
    }

    private ProviderResponse callGeminiPrimary(String prompt) {
        if (!aiConfig.geminiApiKey().isBlank()) {
            return callGeminiWithOpenRouterFallback(prompt);
        }

        if (!aiConfig.geminiProjectId().isBlank()) {
            try {
                return callSpringAiProvider(prompt, "gemini");
            } catch (RuntimeException geminiFailure) {
                return fallbackToOpenRouter(prompt, geminiFailure);
            }
        }

        if (aiConfig.hasOpenRouterApiKey()) {
            log.warn("Gemini credentials are not configured; trying OpenRouter fallback.");
            return callOpenRouterAsFallback(prompt);
        }

        throw new AIProviderException("Missing Gemini API key or Vertex AI project/credentials.");
    }

    private ProviderResponse callOpenRouterPrimary(String prompt) {
        if (!aiConfig.hasOpenRouterApiKey()) {
            throw new AIProviderException("Missing OpenRouter API key.");
        }
        try {
            return new ProviderResponse(callOpenRouter(prompt), "openrouter", false);
        } catch (RuntimeException providerFailure) {
            throw safeProviderException(providerFailure);
        }
    }

    private ProviderResponse callOpenAiPrimary(String prompt) {
        if (aiConfig.openAiApiKey().isBlank()) {
            throw new AIProviderException("Missing OpenAI API key.");
        }
        return callSpringAiProvider(prompt, "openai");
    }

    private ProviderResponse callSpringAiProvider(String prompt, String provider) {
        ChatClient.Builder builder = chatClientBuilder.getIfAvailable();
        if (builder == null) {
            throw new AIProviderException("Spring AI ChatClient is not configured for provider " + provider + ".");
        }

        try {
            CompletableFuture<String> request = CompletableFuture.supplyAsync(() -> builder.build()
                    .prompt()
                    .system("You are a tender intelligence analyst for NexTender AI. Return valid JSON when JSON is requested.")
                    .user(prompt)
                    .call()
                    .content());
            String response = request.get(aiConfig.timeout().toSeconds(), TimeUnit.SECONDS);
            if (response == null || response.isBlank()) {
                throw new AIProviderException("AI provider returned an empty response.");
            }
            return new ProviderResponse(response, provider, false);
        } catch (RestClientResponseException ex) {
            log.warn("{} request failed with HTTP status {}.", provider, ex.getStatusCode().value());
            throw safeProviderException(ex);
        } catch (TimeoutException ex) {
            throw new AIProviderException("AI provider timeout.", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AIProviderException("AI provider request was interrupted.", ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            String message = classifyProviderFailure(cause);
            log.warn("AI provider request failed: {}.", message);
            throw new AIProviderException(message, cause);
        }
    }

    private ProviderResponse fallbackToOpenRouter(String prompt, RuntimeException geminiFailure) {
        if (!aiConfig.hasOpenRouterApiKey()) {
            throw safeProviderException(geminiFailure);
        }

        log.warn("Gemini request failed ({}); trying OpenRouter fallback.", classifyProviderFailure(geminiFailure));
        return callOpenRouterAsFallback(prompt);
    }

    private ProviderResponse callOpenRouterAsFallback(String prompt) {
        try {
            return new ProviderResponse(callOpenRouter(prompt), "openrouter", true);
        } catch (RuntimeException fallbackException) {
            log.warn("OpenRouter fallback request failed.");
            throw new AIProviderException("AI provider temporarily unavailable. Please try again later.", fallbackException);
        }
    }

    private AIProviderException safeProviderException(RuntimeException failure) {
        if (failure instanceof AIProviderException providerException) {
            return providerException;
        }
        return new AIProviderException(classifyProviderFailure(failure), failure);
    }

    private String callGeminiDeveloperApi(String prompt) {
        RestClient client = RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com/v1beta")
                .requestFactory(ClientHttpRequestFactories.withTimeout(aiConfig.timeout()))
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader("x-goog-api-key", aiConfig.geminiApiKey())
                .build();

        var body = java.util.Map.of(
                "contents", List.of(java.util.Map.of(
                        "role", "user",
                        "parts", List.of(java.util.Map.of("text", prompt))
                )),
                "generationConfig", java.util.Map.of(
                        "temperature", 0.2,
                        "responseMimeType", "application/json"
                )
        );

        return executeGeminiWithRetry(() -> client.post()
                .uri("/models/{model}:generateContent", aiConfig.geminiModel())
                .body(body)
                .retrieve()
                .body(String.class));
    }

    private ProviderResponse callGeminiWithOpenRouterFallback(String prompt) {
        try {
            return new ProviderResponse(callGeminiDeveloperApi(prompt), "gemini", false);
        } catch (RuntimeException geminiFailure) {
            if (!aiConfig.hasOpenRouterApiKey()) {
                if (geminiFailure instanceof AIProviderException providerException) {
                    throw providerException;
                }
                throw new AIProviderException(classifyProviderFailure(geminiFailure), geminiFailure);
            }

            log.warn("Gemini request failed ({}); trying OpenRouter fallback.", classifyProviderFailure(geminiFailure));
            try {
                String content = callOpenRouter(prompt);
                log.info("OpenRouter request succeeded.");
                return new ProviderResponse(content, "openrouter", true);
            } catch (RuntimeException fallbackException) {
                log.warn("OpenRouter fallback request failed.");
                throw new AIProviderException("AI provider temporarily unavailable. Please try again later.", fallbackException);
            }
        }
    }

    String callGeminiWithOpenRouterFallback(Supplier<String> geminiRequest, Supplier<String> openRouterRequest) {
        try {
            return geminiRequest.get();
        } catch (RuntimeException ex) {
            if (!aiConfig.hasOpenRouterApiKey()) {
                throw ex;
            }

            log.warn("Gemini request failed ({}); trying OpenRouter fallback.", classifyProviderFailure(ex));
            try {
                return openRouterRequest.get();
            } catch (RuntimeException fallbackException) {
                log.warn("OpenRouter fallback request failed.");
                throw new AIProviderException("AI provider temporarily unavailable. Please try again later.", fallbackException);
            }
        }
    }

    public record ChatAnswer(String answer, String provider, boolean fallbackUsed) { }

    private record ProviderResponse(String content, String provider, boolean fallbackUsed) { }

    private String callOpenRouter(String prompt) {
        RestClient client = RestClient.builder()
                .baseUrl("https://openrouter.ai/api/v1")
                .requestFactory(ClientHttpRequestFactories.withTimeout(aiConfig.timeout()))
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + aiConfig.openRouterApiKey())
                .build();

        return callOpenRouter(prompt, client);
    }

    String callOpenRouter(String prompt, RestClient client) {
        var body = java.util.Map.of(
                "model", aiConfig.openRouterModel(),
                "messages", List.of(
                        java.util.Map.of(
                                "role", "system",
                                "content", "You are a tender intelligence analyst for NexTender AI. Return valid JSON when JSON is requested."
                        ),
                        java.util.Map.of("role", "user", "content", prompt)
                )
        );

        try {
            String response = client.post()
                    .uri("/chat/completions")
                    .body(body)
                    .retrieve()
                    .body(String.class);
            if (response == null || response.isBlank()) {
                throw new AIProviderException("AI provider temporarily unavailable. Please try again later.");
            }

            String content = objectMapper.readTree(response)
                    .path("choices")
                    .path(0)
                    .path("message")
                    .path("content")
                    .asText("");
            if (content.isBlank()) {
                throw new AIProviderException("AI provider temporarily unavailable. Please try again later.");
            }
            return content;
        } catch (RestClientException | JsonProcessingException ex) {
            throw new AIProviderException("AI provider temporarily unavailable. Please try again later.", ex);
        }
    }

    String executeGeminiWithRetry(Supplier<String> request) {
        for (int attempt = 1; attempt <= GEMINI_MAX_ATTEMPTS; attempt++) {
            try {
                String response = request.get();
                if (response == null || response.isBlank()) {
                    throw new AIProviderException("AI provider returned an empty response.");
                }
                return response;
            } catch (RestClientResponseException ex) {
                int status = ex.getStatusCode().value();
                if (!isRetryableGeminiStatus(status)) {
                    String message = geminiErrorMessage(ex);
                    log.warn("Gemini request failed with permanent HTTP status {}.", status);
                    throw new AIProviderException(message, ex);
                }
                if (attempt == GEMINI_MAX_ATTEMPTS) {
                    log.warn("Gemini request failed after {} attempts with HTTP status {}.", attempt, status);
                    throw new TransientAIProviderException(ex);
                }

                Duration delay = geminiRetryDelay(attempt);
                log.warn(
                        "Gemini request attempt {}/{} failed with HTTP status {}. Retrying in {} ms.",
                        attempt,
                        GEMINI_MAX_ATTEMPTS,
                        status,
                        delay.toMillis()
                );
                waitBeforeGeminiRetry(delay);
            } catch (RestClientException ex) {
                if (!isTransientNetworkFailure(ex)) {
                    if (ex instanceof ResourceAccessException) {
                        log.warn("Gemini request failed with a non-transient network error.");
                        throw new AIProviderException("Network failure while calling AI provider.", ex);
                    }
                    throw ex;
                }
                if (attempt == GEMINI_MAX_ATTEMPTS) {
                    log.warn("Gemini request failed after {} attempts due to transient network errors.", attempt);
                    throw new TransientAIProviderException(ex);
                }

                Duration delay = geminiRetryDelay(attempt);
                log.warn(
                        "Gemini request attempt {}/{} failed due to a transient network error. Retrying in {} ms.",
                        attempt,
                        GEMINI_MAX_ATTEMPTS,
                        delay.toMillis()
                );
                waitBeforeGeminiRetry(delay);
            } catch (RuntimeException ex) {
                if (!isTransientNetworkFailure(ex)) {
                    throw ex;
                }
                if (attempt == GEMINI_MAX_ATTEMPTS) {
                    log.warn("Gemini request attempt {}/{} failed due to a timeout/network transient.", attempt, GEMINI_MAX_ATTEMPTS);
                    throw new TransientAIProviderException(ex);
                }
                Duration delay = geminiRetryDelay(attempt);
                log.warn("Gemini request attempt {}/{} failed due to a timeout/network transient. Retrying in {} ms.",
                        attempt, GEMINI_MAX_ATTEMPTS, delay.toMillis());
                waitBeforeGeminiRetry(delay);
            }
        }
        throw new AIProviderException("AI provider temporarily unavailable. Please try again later.");
    }

    private boolean isRetryableGeminiStatus(int status) {
        return status == 408 || status == 429 || (status >= 500 && status <= 599);
    }

    private Duration geminiRetryDelay(int failedAttempt) {
        return GEMINI_INITIAL_BACKOFF.multipliedBy(1L << (failedAttempt - 1));
    }

    private void waitBeforeGeminiRetry(Duration delay) {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AIProviderException("AI provider request was interrupted.", ex);
        }
    }

    private boolean isTransientNetworkFailure(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException
                    || cause instanceof InterruptedIOException
                    || cause instanceof ConnectException
                    || cause instanceof SocketException
                    || cause instanceof EOFException
                    || cause instanceof UnknownHostException) {
                return true;
            }
            String message = cause.getMessage() == null ? "" : cause.getMessage().toLowerCase();
            if (message.contains("timeout") || message.contains("timed out")) {
                return true;
            }
        }
        return false;
    }

    private String geminiErrorMessage(RestClientResponseException ex) {
        return switch (ex.getStatusCode().value()) {
            case 400 -> "AI provider rejected the request.";
            case 401, 403 -> "AI provider rejected the API key.";
            case 408, 504 -> "AI provider timeout.";
            case 429 -> "AI provider rate limit reached.";
            default -> "AI provider returned HTTP " + ex.getStatusCode().value() + ".";
        };
    }

    ProviderAnalysis parseAnalysis(String rawResponse, String provider, boolean fallbackUsed) {
        String content = extractProviderText(rawResponse);
        if (content == null || content.isBlank()) {
            throw new AIProviderException("Invalid JSON response from AI provider.");
        }

        try {
            JsonNode root = objectMapper.readTree(stripCodeFence(content));
            return new ProviderAnalysis(
                    text(root, "summary"),
                    integer(root, "opportunityScore"),
                    text(root, "riskLevel"),
                    list(root, "eligibilityRequirements"),
                    list(root, "requiredDocuments"),
                    list(root, "riskFactors"),
                    list(root, "recommendedActions"),
                    text(root, "recommendation"),
                    integer(root, "winProbability"),
                    list(root, "importantDeadlines"),
                    rawResponse,
                    provider,
                    fallbackUsed
            );
        } catch (JsonProcessingException ex) {
            log.warn("AI provider returned an invalid JSON response.");
            throw new AIProviderException("Invalid JSON response from AI provider.", ex);
        }
    }

    String extractProviderText(String rawResponse) {
        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            if (root.has("choices")) {
                return root.path("choices").path(0).path("message").path("content").asText();
            }
            if (root.has("candidates")) {
                return root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
            }
            return rawResponse;
        } catch (JsonProcessingException ex) {
            return rawResponse;
        }
    }

    private String classifyProviderFailure(Throwable ex) {
        if (ex instanceof AIProviderException providerException) {
            return providerException.getMessage();
        }
        if (ex instanceof RestClientResponseException responseException) {
            return switch (responseException.getStatusCode().value()) {
                case 401, 403 -> "AI provider rejected the API key.";
                case 408, 504 -> "AI provider timeout.";
                case 429 -> "AI provider rate limit reached.";
                default -> "AI provider returned HTTP " + responseException.getStatusCode().value() + ".";
            };
        }
        String message = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
        if (message.contains("timeout") || message.contains("timed out")) {
            return "AI provider timeout.";
        }
        if (message.contains("429") || message.contains("rate limit")) {
            return "AI provider rate limit reached.";
        }
        if (message.contains("401") || message.contains("403") || message.contains("unauthorized")) {
            return "AI provider rejected the API key.";
        }
        if (message.contains("json")) {
            return "Invalid JSON response from AI provider.";
        }
        return "Network failure while calling AI provider.";
    }

    private String buildAnalysisPrompt(Tender tender) {
        return """
                 You are analyzing an official tender document. Use only information present in the
                 tender fields and extracted document text. Do not invent eligibility requirements,
                 deadlines, amounts, documents, experience requirements, turnover, or risks.
                 Distinguish explicit requirements, inferred risks, and unspecified information.
                 If tender fields conflict with document text, prefer the official document and identify the conflict.

                Analyze this tender and return one valid JSON object with exactly these keys:
                summary: string,
                opportunityScore: integer 0-100,
                riskLevel: "Low" | "Medium" | "High",
                eligibilityRequirements: string[],
                requiredDocuments: string[],
                riskFactors: string[],
                recommendedActions: string[],
                recommendation: string,
                winProbability: integer 0-100,
                importantDeadlines: string[].

                Tender:
                %s
                """.formatted(tenderContext(tender));
    }

    private String buildChatPrompt(Tender tender, String userMessage, List<String> history) {
        return """
                You are NexTender AI, a practical tender analyst. Answer the user's question using the tender data.
                Treat extracted tender document text as the primary source for document-derived facts.
                Do not invent requirements or facts. If the answer is not in the tender data or document,
                state that it is not specified.
                Keep the response concise, specific, and useful. Return JSON: {"answer":"..."}.

                Tender:
                %s

                Recent chat:
                %s

                User question:
                %s
                """.formatted(tenderContext(tender), String.join("\n", history), userMessage);
    }

    private String tenderContext(Tender tender) {
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE;
        return """
                ID: %s
                Reference: %s
                Title: %s
                Organization: %s
                Buyer type: %s
                Category: %s
                Location: %s
                Amount: %s
                Bid security: %s
                Status: %s
                Published date: %s
                Deadline: %s
                Contact: %s
                Eligibility: %s
                Documents: %s
                Description: %s
                Extracted tender document text:
                %s
                """.formatted(
                tender.getId(),
                tender.getReferenceNo(),
                tender.getTitle(),
                tender.getOrganization(),
                tender.getBuyerType(),
                tender.getCategory(),
                tender.getLocation(),
                tender.getAmount(),
                tender.getBidSecurity(),
                tender.getStatus(),
                tender.getPublishedDate() == null ? "Not specified" : tender.getPublishedDate().format(formatter),
                tender.getDeadline() == null ? "Not specified" : tender.getDeadline().format(formatter),
                tender.getContact(),
                tender.getEligibility(),
                tender.getDocuments(),
                tender.getDescription(),
                documentContext(tender)
        );
    }

    private String documentContext(Tender tender) {
        if (tender == null || tender.getId() == null || tenderDocumentRepository == null) {
            return "No tender document text is available.";
        }
        String context = tenderDocumentRepository.findByTender_IdOrderByUploadedAtDesc(tender.getId()).stream()
                .filter(document -> "EXTRACTED".equals(document.getExtractionStatus()))
                .filter(document -> document.getExtractedText() != null && !document.getExtractedText().isBlank())
                .map(document -> "Document " + document.getFileName() + ":\n" + document.getExtractedText())
                .limit(5)
                .reduce((left, right) -> left + "\n\n" + right)
                .orElse("No tender document text is available.");
        if (context.length() > 30_000) {
            return context.substring(0, 30_000);
        }
        return context;
    }

    private String stripCodeFence(String value) {
        String trimmed = value.trim();
        if (!trimmed.startsWith("```")) {
            return trimmed;
        }
        return trimmed.replaceFirst("^```(?:json)?", "").replaceFirst("```$", "").trim();
    }

    private String text(JsonNode root, String key) {
        JsonNode node = root.path(key);
        if ("answer".equals(key) && node.isMissingNode()) {
            node = root.path("message");
        }
        return node.isMissingNode() || node.isNull() ? "" : node.asText();
    }

    private Integer integer(JsonNode root, String key) {
        JsonNode node = root.path(key);
        if (!node.isIntegralNumber() || !node.canConvertToInt()) {
            return null;
        }
        return Math.max(0, Math.min(100, node.asInt()));
    }

    private List<String> list(JsonNode root, String key) {
        List<String> values = new ArrayList<>();
        JsonNode node = root.path(key);
        if (node.isArray()) {
            node.forEach(item -> {
                String value = item.asText("");
                if (!value.isBlank()) {
                    values.add(value);
                }
            });
        }
        return values;
    }

    public record ProviderAnalysis(
            String summary,
            Integer opportunityScore,
            String riskLevel,
            List<String> eligibilityRequirements,
            List<String> requiredDocuments,
            List<String> riskFactors,
            List<String> recommendedActions,
            String recommendation,
            Integer winProbability,
            List<String> importantDeadlines,
            String rawResponse,
            String provider,
            boolean fallbackUsed
    ) {
        public ProviderAnalysis(
                String summary,
                Integer opportunityScore,
                String riskLevel,
                List<String> eligibilityRequirements,
                List<String> requiredDocuments,
                List<String> riskFactors,
                List<String> recommendedActions,
                String recommendation,
                Integer winProbability,
                List<String> importantDeadlines,
                String rawResponse
        ) {
            this(summary, opportunityScore, riskLevel, eligibilityRequirements, requiredDocuments, riskFactors,
                    recommendedActions, recommendation, winProbability, importantDeadlines, rawResponse, "gemini", false);
        }
    }

    public static class AIProviderException extends RuntimeException {
        public AIProviderException(String message) {
            super(message);
        }

        public AIProviderException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static class TransientAIProviderException extends AIProviderException {
        TransientAIProviderException(Throwable cause) {
            super("AI provider temporarily unavailable. Please try again later.", cause);
        }
    }
}
