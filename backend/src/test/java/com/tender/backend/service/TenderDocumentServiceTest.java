package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tender.backend.model.Tender;
import com.tender.backend.repository.TenderDocumentRepository;
import com.tender.backend.repository.AIAnalysisRepository;
import com.tender.backend.model.TenderDocument;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.mock.web.MockMultipartFile;

class TenderDocumentServiceTest {

    private final TenderDocumentRepository repository = mock(TenderDocumentRepository.class);
    private final AIAnalysisRepository analysisRepository = mock(AIAnalysisRepository.class);
    private final TenderDocumentService service = new TenderDocumentService(repository, analysisRepository);

    @Test
    void rejectsNonPdfFile() {
        Tender tender = new Tender();
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "notes.txt",
                "text/plain",
                "not a pdf".getBytes()
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.upload(tender, file)
        );

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsInvalidPdfHeader() {
        Tender tender = new Tender();
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "fake.pdf",
                "application/pdf",
                "not a pdf".getBytes()
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.upload(tender, file)
        );

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void uploadingDocumentInvalidatesExistingAnalysis() {
        Tender tender = new Tender();
        tender.setId(12L);
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "tender.pdf",
                "application/pdf",
                "%PDF-1.7 invalid-pdf-content".getBytes()
        );
        when(repository.save(org.mockito.ArgumentMatchers.any(TenderDocument.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.upload(tender, file);

        verify(analysisRepository).deleteByTenderId(12L);
    }

    @Test
    void deletingDocumentInvalidatesExistingAnalysis() {
        Tender tender = new Tender();
        tender.setId(12L);
        TenderDocument document = new TenderDocument();
        document.setId(44L);
        document.setTender(tender);
        when(repository.findById(44L)).thenReturn(Optional.of(document));

        service.delete(12L, 44L);

        verify(repository).delete(document);
        verify(analysisRepository).deleteByTenderId(12L);
    }

    @Test
    void extractedContextIsEmptyWhenNoExtractedDocumentExists() {
        when(repository.findByTender_IdOrderByUploadedAtDesc(12L)).thenReturn(List.of());

        assertEquals("", service.extractedContext(12L));
    }

    @Test
    void extractedContextUsesOnlyExtractedDocumentText() {
        Tender tender = new Tender();
        tender.setId(12L);
        TenderDocument extracted = new TenderDocument();
        extracted.setTender(tender);
        extracted.setFileName("NIT.pdf");
        extracted.setExtractionStatus("EXTRACTED");
        extracted.setExtractedText("Minimum turnover is INR 50 lakh.");
        TenderDocument failed = new TenderDocument();
        failed.setTender(tender);
        failed.setFileName("scan.pdf");
        failed.setExtractionStatus("FAILED");
        failed.setExtractedText("ignored");
        when(repository.findByTender_IdOrderByUploadedAtDesc(12L))
                .thenReturn(List.of(extracted, failed));

        assertEquals(
                "Document: NIT.pdf\nMinimum turnover is INR 50 lakh.",
                service.extractedContext(12L)
        );
    }
}
