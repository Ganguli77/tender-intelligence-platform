package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tender.backend.model.AIAnalysis;
import com.tender.backend.model.Tender;
import com.tender.backend.repository.AIAnalysisRepository;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.service.TenderAiSummaryService.AiTenderSummary;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AITenderServiceFallbackMetadataTest {

    @Test
    void reportsDeterministicSourceWhenProviderAnalysisFallsBackToTenderRules() {
        TenderRepository tenderRepository = mock(TenderRepository.class);
        AIAnalysisRepository analysisRepository = mock(AIAnalysisRepository.class);
        TenderAiSummaryService summaryService = mock(TenderAiSummaryService.class);
        AIService aiService = mock(AIService.class);
        Tender tender = mock(Tender.class);
        AiTenderSummary summary = new AiTenderSummary(
                "Tender",
                "Buyer",
                "General",
                null,
                "Summary",
                60,
                "Unknown",
                "Low",
                null,
                "Ideal bidder",
                "Win strategy",
                "Scope",
                "No deadline",
                "Eligibility",
                List.of(),
                List.of(),
                List.of(),
                "Review",
                "Why",
                List.of()
        );

        when(tenderRepository.findById(35L)).thenReturn(Optional.of(tender));
        when(analysisRepository.findByTenderId(35L)).thenReturn(Optional.empty());
        when(aiService.analyzeTender(tender))
                .thenThrow(new AIService.AIProviderException("AI provider temporarily unavailable. Please try again later."));
        when(summaryService.summarize(tender)).thenReturn(summary);
        when(analysisRepository.save(any(AIAnalysis.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AITenderService service = new AITenderService(
                tenderRepository,
                analysisRepository,
                summaryService,
                aiService
        );

        AIAnalysis result = service.analyzeTender(35L);

        assertEquals("deterministic", result.getProvider());
        assertTrue(result.getFallbackUsed());
    }
}
