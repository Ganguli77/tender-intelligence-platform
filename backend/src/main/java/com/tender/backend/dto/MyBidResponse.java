package com.tender.backend.dto;

import com.tender.backend.model.BidDocument;
import com.tender.backend.model.BidSubmission;
import java.time.LocalDateTime;
import java.util.List;

public record MyBidResponse(
        Long id,
        Long tenderId,
        String tenderTitle,
        String tenderLocation,
        Long amountValue,
        String proposal,
        String status,
        LocalDateTime submittedAt,
        List<DocumentInfo> documents
) {
    public static MyBidResponse from(BidSubmission submission) {
        return new MyBidResponse(
                submission.getId(),
                submission.getTender().getId(),
                submission.getTender().getTitle(),
                submission.getTender().getLocation(),
                submission.getAmountValue(),
                submission.getProposal(),
                submission.getStatus(),
                submission.getSubmittedAt(),
                submission.getDocuments().stream()
                        .map(MyBidResponse::documentInfo)
                        .toList()
        );
    }

    private static DocumentInfo documentInfo(BidDocument document) {
        return new DocumentInfo(document.getId(), document.getFileName());
    }

    public record DocumentInfo(Long documentId, String filename) {
    }
}
