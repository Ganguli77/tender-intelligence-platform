package com.tender.backend.service;

import com.tender.backend.model.Tender;
import com.tender.backend.model.TenderDocument;
import com.tender.backend.repository.TenderDocumentRepository;
import com.tender.backend.repository.AIAnalysisRepository;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TenderDocumentService {

    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;

    private final TenderDocumentRepository documentRepository;
    private final AIAnalysisRepository aiAnalysisRepository;

    public TenderDocumentService(TenderDocumentRepository documentRepository) {
        this(documentRepository, null);
    }

    @Autowired
    public TenderDocumentService(TenderDocumentRepository documentRepository, AIAnalysisRepository aiAnalysisRepository) {
        this.documentRepository = documentRepository;
        this.aiAnalysisRepository = aiAnalysisRepository;
    }

    @Transactional
    public TenderDocument upload(Tender tender, MultipartFile file) {
        validatePdf(file);
        try {
            TenderDocument document = new TenderDocument();
            document.setTender(tender);
            document.setFileName(safeFileName(file.getOriginalFilename()));
            document.setContentType("application/pdf");
            document.setFileSize(file.getSize());
            document.setContent(file.getBytes());
            document.setExtractionStatus("PENDING");
            document.setUploadedAt(LocalDateTime.now());

            TenderDocument saved = documentRepository.save(document);
            extractText(saved);
            TenderDocument persisted = documentRepository.save(saved);
            invalidateAnalysis(tender.getId());
            return persisted;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The PDF document could not be read");
        }
    }

    @Transactional(readOnly = true)
    public List<TenderDocument> list(Long tenderId) {
        return documentRepository.findByTender_IdOrderByUploadedAtDesc(tenderId);
    }

    @Transactional(readOnly = true)
    public TenderDocument get(Long tenderId, Long documentId) {
        return documentRepository.findById(documentId)
                .filter(document -> document.getTender().getId().equals(tenderId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tender document not found"));
    }

    @Transactional
    public void delete(Long tenderId, Long documentId) {
        documentRepository.delete(get(tenderId, documentId));
        invalidateAnalysis(tenderId);
    }

    @Transactional(readOnly = true)
    public String extractedContext(Long tenderId) {
        return documentRepository.findByTender_IdOrderByUploadedAtDesc(tenderId).stream()
                .filter(document -> "EXTRACTED".equals(document.getExtractionStatus()))
                .filter(document -> document.getExtractedText() != null && !document.getExtractedText().isBlank())
                .map(document -> "Document: " + document.getFileName() + "\n" + document.getExtractedText())
                .limit(5)
                .reduce((left, right) -> left + "\n\n" + right)
                .orElse("");
    }

    private void invalidateAnalysis(Long tenderId) {
        if (aiAnalysisRepository != null) {
            aiAnalysisRepository.deleteByTenderId(tenderId);
        }
    }

    private void extractText(TenderDocument document) {
        try (PDDocument pdf = Loader.loadPDF(document.getContent())) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(pdf);
            if (text == null || text.isBlank()) {
                document.setExtractedText(null);
                document.setExtractionStatus("NOT_TEXT_EXTRACTABLE");
            } else {
                document.setExtractedText(trimContext(text));
                document.setExtractionStatus("EXTRACTED");
            }
        } catch (Exception ex) {
            document.setExtractedText(null);
            document.setExtractionStatus("FAILED");
        }
    }

    private String trimContext(String text) {
        String normalized = text.replace('\u0000', ' ').replaceAll("\\s+", " ").trim();
        int limit = 30_000;
        return normalized.length() <= limit ? normalized : normalized.substring(0, limit);
    }

    private void validatePdf(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF files are supported.");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File is larger than the allowed limit.");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (!name.toLowerCase().endsWith(".pdf")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF files are supported.");
        }
        if (!"application/pdf".equalsIgnoreCase(file.getContentType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only PDF files are supported.");
        }
        try {
            byte[] header = file.getBytes();
            if (header.length < 5
                    || header[0] != '%'
                    || header[1] != 'P'
                    || header[2] != 'D'
                    || header[3] != 'F'
                    || header[4] != '-') {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded file is not a valid PDF.");
            }
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The PDF document could not be read");
        }
    }

    private String safeFileName(String name) {
        String safe = name == null ? "tender-document.pdf" : name.replaceAll("[^a-zA-Z0-9._-]", "-");
        return safe.toLowerCase().endsWith(".pdf") ? safe : safe + ".pdf";
    }
}
