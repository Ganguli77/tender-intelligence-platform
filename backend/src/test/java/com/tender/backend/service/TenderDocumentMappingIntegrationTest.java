package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tender.backend.config.AIConfig;
import com.tender.backend.controller.AIController;
import com.tender.backend.controller.TenderController;
import com.tender.backend.model.Tender;
import com.tender.backend.model.TenderDocument;
import com.tender.backend.repository.AIAnalysisRepository;
import com.tender.backend.repository.TenderDocumentRepository;
import com.tender.backend.repository.TenderRepository;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=update")
@Transactional
class TenderDocumentMappingIntegrationTest {

    @Autowired
    private TenderRepository tenderRepository;

    @Autowired
    private TenderDocumentRepository documentRepository;

    @Autowired
    private AIAnalysisRepository analysisRepository;

    @Autowired
    private TenderController tenderController;

    @Autowired
    private AIConfig aiConfig;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void uploadedPdfUsesSeparateTablePreservesChecklistAndReachesAiPrompt() throws Exception {
        Tender tender = new Tender();
        tender.setTitle("Water supply tender");
        tender.setOwnerEmail("owner@example.com");
        tender.setStatus("PUBLISHED");
        tender.setSubmissionMode("PLATFORM");
        tender.setDeadline(LocalDate.now().plusDays(10));
        tender.setDocuments(List.of("GST registration certificate"));
        tender = tenderRepository.saveAndFlush(tender);
        Long tenderId = tender.getId();

        assertEquals(
                List.of("GST registration certificate"),
                tenderRepository.findById(tenderId).orElseThrow().getDocuments()
        );

        Set<String> uploadedDocumentColumns = tableColumns("tender_uploaded_documents");
        assertTrue(uploadedDocumentColumns.containsAll(Set.of(
                "id",
                "tender_id",
                "filename",
                "mime_type",
                "file_size",
                "content",
                "extracted_text",
                "extraction_status",
                "uploaded_at"
        )));
        Set<String> legacyChecklistColumns = tableColumns("tender_documents");
        assertTrue(legacyChecklistColumns.containsAll(Set.of("tender_id", "documents")));
        assertFalse(legacyChecklistColumns.contains("filename"));

        String extractedRequirement = "Minimum turnover is INR 50 lakh";
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "water-supply.pdf",
                "application/pdf",
                pdfWithText(extractedRequirement)
        );
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(tenderController).build();
        mockMvc.perform(MockMvcRequestBuilders.multipart("/api/tenders/{id}/documents", tenderId)
                        .file(file)
                        .with(request -> {
                            request.setUserPrincipal(ownerAuthentication());
                            return request;
                        }))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.extractionStatus").value("EXTRACTED"));

        List<TenderDocument> documents = documentRepository.findByTender_IdOrderByUploadedAtDesc(tenderId);
        assertEquals(1, documents.size());
        assertEquals("EXTRACTED", documents.get(0).getExtractionStatus());
        assertTrue(documents.get(0).getExtractedText().contains(extractedRequirement));

        mockMvc.perform(MockMvcRequestBuilders.get("/api/tenders/{id}/documents", tenderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fileName").value("water-supply.pdf"))
                .andExpect(jsonPath("$[0].extractionStatus").value("EXTRACTED"));

        AtomicReference<String> prompt = new AtomicReference<>();
        AIService provider = aiServiceCapturingPrompt(prompt);
        AITenderService aiTenderService = new AITenderService(
                tenderRepository,
                analysisRepository,
                mock(TenderAiSummaryService.class),
                provider
        );
        AIController aiController = new AIController(aiTenderService, aiConfig, tenderRepository);

        assertEquals(200, aiController.analyzeTender(tenderId, ownerAuthentication()).getStatusCode().value());

        assertTrue(prompt.get().contains(extractedRequirement));
    }

    private Set<String> tableColumns(String tableName) {
        return Set.copyOf(jdbcTemplate.queryForList(
                "SELECT LOWER(column_name) FROM information_schema.columns WHERE LOWER(table_name) = ?",
                String.class,
                tableName
        ));
    }

    private AIService aiServiceCapturingPrompt(AtomicReference<String> prompt) {
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatClient.Builder> chatClientBuilder = mock(ObjectProvider.class);
        return new AIService(aiConfig, new ObjectMapper(), chatClientBuilder, documentRepository) {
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

    private UsernamePasswordAuthenticationToken ownerAuthentication() {
        return new UsernamePasswordAuthenticationToken(
                "owner@example.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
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
