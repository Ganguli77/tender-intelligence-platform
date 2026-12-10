package com.tender.backend.dto;

import com.tender.backend.model.BidPermissionRequest;
import java.time.LocalDateTime;

public record BidPermissionRequestResponse(
        Long id,
        Long tenderId,
        String tenderTitle,
        String requesterName,
        String requesterEmail,
        String status,
        LocalDateTime requestedAt,
        LocalDateTime reviewedAt,
        String reviewedByName
) {
    public static BidPermissionRequestResponse from(BidPermissionRequest request) {
        return new BidPermissionRequestResponse(
                request.getId(),
                request.getTender().getId(),
                request.getTender().getTitle(),
                request.getRequester().getName(),
                request.getRequester().getEmail(),
                request.getStatus().name(),
                request.getRequestedAt(),
                request.getReviewedAt(),
                request.getReviewedBy() == null ? null : request.getReviewedBy().getName()
        );
    }
}
