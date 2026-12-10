package com.tender.backend.service;

import com.tender.backend.model.BidPermissionRequest;
import com.tender.backend.model.BidPermissionRequest.Status;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.model.UserNotification;
import com.tender.backend.repository.BidPermissionRequestRepository;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserNotificationRepository;
import com.tender.backend.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BidPermissionRequestService {

    private static final List<Status> ACTIVE_STATUSES = List.of(Status.PENDING, Status.APPROVED);

    private final BidPermissionRequestRepository requestRepository;
    private final TenderRepository tenderRepository;
    private final UserRepository userRepository;
    private final UserNotificationRepository notificationRepository;

    public BidPermissionRequestService(
            BidPermissionRequestRepository requestRepository,
            TenderRepository tenderRepository,
            UserRepository userRepository,
            UserNotificationRepository notificationRepository
    ) {
        this.requestRepository = requestRepository;
        this.tenderRepository = tenderRepository;
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public BidPermissionRequest create(Long tenderId, Authentication authentication) {
        Tender tender = tenderRepository.findLockedById(tenderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tender not found"));
        User requester = userFor(authentication);
        BidSubmissionService.validateTenderEligibility(tender);

        if (!requestRepository.findByTender_IdAndRequester_IdAndStatusIn(
                tenderId,
                requester.getId(),
                ACTIVE_STATUSES
        ).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A pending or approved request already exists");
        }

        BidPermissionRequest request = new BidPermissionRequest();
        request.setTender(tender);
        request.setRequester(requester);
        request.setStatus(Status.PENDING);
        BidPermissionRequest saved = requestRepository.save(request);

        UserNotification requesterNotification = new UserNotification();
        requesterNotification.setRecipientEmail(requester.getEmail());
        requesterNotification.setTitle("Bid permission request submitted");
        requesterNotification.setMessage("Your request to bid on " + tender.getTitle() + " is waiting for approval.");
        requesterNotification.setTenderId(tender.getId());
        notificationRepository.save(requesterNotification);

        if (tender.getOwnerEmail() != null
                && !tender.getOwnerEmail().equalsIgnoreCase(authentication.getName())) {
            UserNotification notification = new UserNotification();
            notification.setRecipientEmail(tender.getOwnerEmail());
            notification.setTitle("Bid permission requested");
            notification.setMessage(requester.getName() + " requested permission to bid on " + tender.getTitle());
            notification.setTenderId(tender.getId());
            notificationRepository.save(notification);
        }
        return saved;
    }

    @Transactional(readOnly = true)
    public BidPermissionRequest getCurrent(Long tenderId, Authentication authentication) {
        User requester = userFor(authentication);
        if (!tenderRepository.existsById(tenderId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Tender not found");
        }
        return requestRepository.findFirstByTender_IdAndRequester_IdOrderByRequestedAtDescIdDesc(
                        tenderId,
                        requester.getId()
                )
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public List<BidPermissionRequest> getForTender(Long tenderId, Authentication authentication) {
        Tender tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tender not found"));
        requireTenderManager(tender, authentication);
        return requestRepository.findByTender_IdOrderByRequestedAtDescIdDesc(tenderId);
    }

    @Transactional
    public BidPermissionRequest approve(Long tenderId, Long requestId, Authentication authentication) {
        return review(tenderId, requestId, authentication, Status.APPROVED);
    }

    @Transactional
    public BidPermissionRequest reject(Long tenderId, Long requestId, Authentication authentication) {
        return review(tenderId, requestId, authentication, Status.REJECTED);
    }

    private BidPermissionRequest review(
            Long tenderId,
            Long requestId,
            Authentication authentication,
            Status nextStatus
    ) {
        BidPermissionRequest request = requestRepository.findLockedById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bid permission request not found"));
        if (!request.getTender().getId().equals(tenderId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bid permission request not found");
        }

        Tender tender = request.getTender();
        requireTenderManager(tender, authentication);
        User reviewer = userFor(authentication);
        if (request.getRequester().getId().equals(reviewer.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot review your own bid permission request");
        }
        if (request.getStatus() != Status.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending requests can be reviewed");
        }
        if (nextStatus == Status.APPROVED) {
            BidSubmissionService.validateTenderEligibility(tender);
        }

        request.setStatus(nextStatus);
        request.setReviewedAt(LocalDateTime.now());
        request.setReviewedBy(reviewer);
        BidPermissionRequest saved = requestRepository.save(request);

        UserNotification notification = new UserNotification();
        notification.setRecipientEmail(request.getRequester().getEmail());
        notification.setTitle(nextStatus == Status.APPROVED ? "Bid permission approved" : "Bid permission rejected");
        notification.setMessage("Your request to bid on " + tender.getTitle()
                + (nextStatus == Status.APPROVED ? " has been approved." : " has been rejected."));
        notification.setTenderId(tender.getId());
        notificationRepository.save(notification);
        return saved;
    }

    private User userFor(Authentication authentication) {
        if (authentication == null || authentication.getName() == null || authentication.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required");
        }
        return userRepository.findByIdentifier(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user was not found"));
    }

    private void requireTenderManager(Tender tender, Authentication authentication) {
        if (authentication == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required");
        }
        boolean isPlatformAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        boolean isOwner = tender.getOwnerEmail() != null
                && tender.getOwnerEmail().equalsIgnoreCase(authentication.getName());
        if (!isPlatformAdmin && !isOwner) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the tender owner or an ADMIN can review requests");
        }
    }
}
