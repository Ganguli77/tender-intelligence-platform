package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tender.backend.config.AIConfig;
import com.tender.backend.model.AIAnalysis;
import com.tender.backend.model.Tender;
import com.tender.backend.model.TenderDocument;
import com.tender.backend.repository.AIAnalysisRepository;
import com.tender.backend.repository.TenderDocumentRepository;
import com.tender.backend.repository.TenderRepository;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

class AITenderDocumentCacheInvalidationTest {

    @Test
    void uploadedExtractedDocumentInvalidatesOldAnalysisAndEntersNextAnalysisPrompt() throws Exception {
        TenderRepository tenderRepository = mock(TenderRepository.class);
        AIAnalysisRepository analysisRepository = mock(AIAnalysisRepository.class);
        TenderDocumentRepository documentRepository = mock(TenderDocumentRepository.class);
        Tender tender = new Tender();
        tender.setId(12L);
        tender.setTitle("Water supply tender");
        tender.setDeadline(LocalDate.now().plusDays(10));

        List<TenderDocument> uploadedDocuments = new ArrayList<>();
        AIAnalysis previousAnalysis = new AIAnalysis();
        previousAnalysis.setTender(tender);
        previousAnalysis.setSummary("Analysis without the new document.");
        previousAnalysis.setAnalyzedAt(LocalDateTime.now());
        AtomicReference<AIAnalysis> storedAnalysis = new AtomicReference<>(previousAnalysis);

        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));
        when(analysisRepository.findByTenderId(12L))
                .thenAnswer(invocation -> Optional.ofNullable(storedAnalysis.get()));
        doAnswer(invocation -> {
            storedAnalysis.set(null);
            return null;
        }).when(analysisRepository).deleteByTenderId(12L);
        when(analysisRepository.save(any(AIAnalysis.class))).thenAnswer(invocation -> {
            AIAnalysis saved = invocation.getArgument(0);
            storedAnalysis.set(saved);
            return saved;
        });
        when(documentRepository.save(any(TenderDocument.class))).thenAnswer(invocation -> {
            TenderDocument document = invocation.getArgument(0);
            if (!uploadedDocuments.contains(document)) {
                uploadedDocuments.add(document);
            }
            return document;
        });
        when(documentRepository.findByTender_IdOrderByUploadedAtDesc(12L))
                .thenAnswer(invocation -> List.copyOf(uploadedDocuments));

        TenderDocumentService documentService = new TenderDocumentService(documentRepository, analysisRepository);
        String extractedRequirement = "Minimum turnover is INR 50 lakh";
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "water-supply.pdf",
                "application/pdf",
                pdfWithText(extractedRequirement)
        );
        documentService.upload(tender, file);

        AtomicReference<String> prompt = new AtomicReference<>();
        AIService aiService = createAiService(documentRepository, prompt);
        AITenderService aiTenderService = new AITenderService(
                tenderRepository,
                analysisRepository,
                mock(TenderAiSummaryService.class),
                aiService
        );

        AIAnalysis refreshedAnalysis = aiTenderService.analyzeTender(12L);

        assertNotSame(previousAnalysis, refreshedAnalysis);
        assertEquals("Analysis using the uploaded document.", refreshedAnalysis.getSummary());
        assertTrue(prompt.get().contains(extractedRequirement));
    }

    private AIService createAiService(
            TenderDocumentRepository documentRepository,
            AtomicReference<String> prompt
    ) {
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
        return new AIService(config, new ObjectMapper(), chatClientBuilder, documentRepository) {
            @Override
            public ProviderAnalysis analyzeTender(Tender tender) {
                prompt.set((String) ReflectionTestUtils.invokeMethod(this, "buildAnalysisPrompt", tender));
                return new ProviderAnalysis(
                        "Analysis using the uploaded document.",
                        75,
                        "Medium",
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        "Review",
                        50,
                        List.of(),
                        null,
                        "gemini",
                        false
                );
            }
        };
    }

    private byte[] pdfWithText(String text) throws Exception {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            pdf.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(25, 700);
                content.showText(text);
                content.endText();
            }
            pdf.save(output);
            return output.toByteArray();
        }
    }
}
