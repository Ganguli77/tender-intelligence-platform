package com.tender.backend.dto;

import com.tender.backend.model.TenderDocument;
import java.time.LocalDateTime;

public record TenderDocumentResponse(
        Long id,
        String fileName,
        String contentType,
        long fileSize,
        String extractionStatus,
        LocalDateTime uploadedAt
) {
    public static TenderDocumentResponse from(TenderDocument document) {
        return new TenderDocumentResponse(
                document.getId(),
                document.getFileName(),
                document.getContentType(),
                document.getFileSize(),
                document.getExtractionStatus(),
                document.getUploadedAt()
        );
    }
}
