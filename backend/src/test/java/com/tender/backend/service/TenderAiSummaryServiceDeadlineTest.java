package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tender.backend.model.Tender;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class TenderAiSummaryServiceDeadlineTest {

    private final TenderAiSummaryService summaryService = new TenderAiSummaryService();

    @Test
    void missingDeadlineIsNotClassifiedAsExpiredAndDoesNotInventRequirementsOrRisks() {
        Tender tender = new Tender();

        TenderAiSummaryService.AiTenderSummary summary = summaryService.summarize(tender);

        assertNull(summary.daysLeft());
        assertEquals("Unknown", summary.urgency());
        assertEquals("Unknown", summary.riskLevel());
        assertFalse(summary.deadlineSummary().contains("passed"));
        assertTrue(summary.bidRecommendation().contains("confirm the submission deadline"));
        assertTrue(summary.riskFactors().isEmpty());
        assertTrue(summary.keyRequirements().isEmpty());
        assertTrue(summary.requiredDocuments().isEmpty());
    }

    @Test
    void pastDeadlineIsExplicitlyMarkedAsExpired() {
        Tender tender = new Tender();
        tender.setDeadline(LocalDate.now().minusDays(1));

        TenderAiSummaryService.AiTenderSummary summary = summaryService.summarize(tender);

        assertEquals("Expired", summary.urgency());
        assertTrue(summary.deadlineSummary().contains("deadline has passed"));
        assertTrue(summary.riskFactors().contains("Deadline already passed."));
    }
}
