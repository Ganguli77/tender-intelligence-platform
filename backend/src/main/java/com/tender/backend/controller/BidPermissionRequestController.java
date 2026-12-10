package com.tender.backend.controller;

import com.tender.backend.dto.BidPermissionRequestResponse;
import com.tender.backend.model.BidPermissionRequest;
import com.tender.backend.service.BidPermissionRequestService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tenders")
public class BidPermissionRequestController {

    private final BidPermissionRequestService requestService;

    public BidPermissionRequestController(BidPermissionRequestService requestService) {
        this.requestService = requestService;
    }

    @PostMapping("/{tenderId}/bid-permission-requests")
    public ResponseEntity<BidPermissionRequestResponse> create(
            @PathVariable Long tenderId,
            Authentication authentication
    ) {
        BidPermissionRequest request = requestService.create(tenderId, authentication);
        return ResponseEntity.status(HttpStatus.CREATED).body(BidPermissionRequestResponse.from(request));
    }

    @GetMapping("/{tenderId}/bid-permission")
    public ResponseEntity<BidPermissionRequestResponse> getCurrent(
            @PathVariable Long tenderId,
            Authentication authentication
    ) {
        BidPermissionRequest request = requestService.getCurrent(tenderId, authentication);
        return request == null
                ? ResponseEntity.noContent().build()
                : ResponseEntity.ok(BidPermissionRequestResponse.from(request));
    }

    @GetMapping("/{tenderId}/bid-permission-requests")
    public List<BidPermissionRequestResponse> getForTender(
            @PathVariable Long tenderId,
            Authentication authentication
    ) {
        return requestService.getForTender(tenderId, authentication).stream()
                .map(BidPermissionRequestResponse::from)
                .toList();
    }

    @PutMapping("/{tenderId}/bid-permission-requests/{requestId}/approve")
    public BidPermissionRequestResponse approve(
            @PathVariable Long tenderId,
            @PathVariable Long requestId,
            Authentication authentication
    ) {
        return BidPermissionRequestResponse.from(requestService.approve(tenderId, requestId, authentication));
    }

    @PutMapping("/{tenderId}/bid-permission-requests/{requestId}/reject")
    public BidPermissionRequestResponse reject(
            @PathVariable Long tenderId,
            @PathVariable Long requestId,
            Authentication authentication
    ) {
        return BidPermissionRequestResponse.from(requestService.reject(tenderId, requestId, authentication));
    }
}
