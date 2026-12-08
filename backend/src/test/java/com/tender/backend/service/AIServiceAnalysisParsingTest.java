package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tender.backend.config.AIConfig;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;

class AIServiceAnalysisParsingTest {

    private final AIService aiService = createService();

    @Test
    void missingOrInvalidScoresRemainUnavailable() {
        AIService.ProviderAnalysis result = aiService.parseAnalysis(
                """
                {"summary":"Tender summary","opportunityScore":"unknown","riskLevel":"Medium"}
                """,
                "openrouter",
                true
        );

        assertNull(result.opportunityScore());
        assertNull(result.winProbability());
        assertEquals("openrouter", result.provider());
        org.junit.jupiter.api.Assertions.assertTrue(result.fallbackUsed());
    }

    @Test
    void parsesScoresReturnedByTheProvider() {
        AIService.ProviderAnalysis result = aiService.parseAnalysis(
                """
                {"summary":"Tender summary","opportunityScore":82,"winProbability":57}
                """,
                "gemini",
                false
        );

        assertEquals(82, result.opportunityScore());
        assertEquals(57, result.winProbability());
    }

    private AIService createService() {
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatClient.Builder> chatClientBuilder = mock(ObjectProvider.class);
        AIConfig config = new AIConfig(
                "gemini",
                "",
                "gpt-4o-mini",
                "",
                "openrouter/free",
                "",
                "gemini-3.8-flash",
                "",
                "us-central1",
                "",
                30
        );
        return new AIService(config, new ObjectMapper(), chatClientBuilder);
    }
}
