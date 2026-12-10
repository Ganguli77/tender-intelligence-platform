package com.tender.backend.service;

import com.tender.backend.dto.BidSubmissionRequest;
import com.tender.backend.dto.BidStatusUpdateRequest;
import com.tender.backend.dto.MyBidResponse;
import com.tender.backend.model.BidDocument;
import com.tender.backend.model.BidPermissionRequest;
import com.tender.backend.model.BidSubmission;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.model.UserNotification;
import com.tender.backend.repository.BidPermissionRequestRepository;
import com.tender.backend.repository.BidSubmissionRepository;
import com.tender.backend.repository.UserNotificationRepository;
import com.tender.backend.repository.UserRepository;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import io.jsonwebtoken.Claims;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BidSubmissionService {

    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final int MAX_FILES = 5;
    private static final String SUBMITTED = "Submitted";
    private static final String UNDER_REVIEW = "Under Review";
    private static final String ACCEPTED = "Accepted";
    private static final String REJECTED = "Rejected";

    private final BidSubmissionRepository bidSubmissionRepository;
    private final BidPermissionRequestRepository bidPermissionRequestRepository;
    private final UserNotificationRepository notificationRepository;
    private final UserRepository userRepository;

    public BidSubmissionService(
            BidSubmissionRepository bidSubmissionRepository,
            BidPermissionRequestRepository bidPermissionRequestRepository,
            UserNotificationRepository notificationRepository,
            UserRepository userRepository
    ) {
        this.bidSubmissionRepository = bidSubmissionRepository;
        this.bidPermissionRequestRepository = bidPermissionRequestRepository;
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public BidSubmission submit(Tender tender, String supplierEmail, BidSubmissionRequest request, List<MultipartFile> files) {
        validateTenderEligibility(tender);
        if (bidSubmissionRepository.findByTender_IdAndSupplierEmail(tender.getId(), supplierEmail).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Your organization has already submitted a bid for this tender");
        }

        User supplier = userRepository.findByIdentifier(supplierEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "An approved bid permission request is required"));
        boolean approved = bidPermissionRequestRepository.existsByTender_IdAndRequester_IdAndStatus(
                tender.getId(),
                supplier.getId(),
                BidPermissionRequest.Status.APPROVED
        );
        if (!approved) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An approved bid permission request is required");
        }

        List<MultipartFile> uploadedFiles = files == null ? List.of() : files.stream().filter(file -> !file.isEmpty()).toList();
        if (uploadedFiles.size() > MAX_FILES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload no more than five PDF files");
        }

        BidSubmission submission = new BidSubmission();
        submission.setTender(tender);
        submission.setSupplierEmail(supplierEmail);
        submission.setSupplierOrganization(request.supplierOrganization().trim());
        submission.setContactName(request.contactName().trim());
        submission.setContactEmail(request.contactEmail().trim());
        submission.setAmountValue(request.amountValue());
        submission.setProposal(request.proposal().trim());
        submission.setSubmittedAt(LocalDateTime.now());

        for (MultipartFile file : uploadedFiles) {
            validatePdf(file);
            try {
                BidDocument document = new BidDocument();
                document.setSubmission(submission);
                document.setFileName(safeFileName(file.getOriginalFilename()));
                document.setContentType("application/pdf");
                document.setContent(file.getBytes());
                submission.getDocuments().add(document);
            } catch (IOException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A bid document could not be read");
            }
        }

        BidSubmission saved = bidSubmissionRepository.save(submission);
        if (tender.getOwnerEmail() != null && !tender.getOwnerEmail().equalsIgnoreCase(supplierEmail)) {
            UserNotification notification = new UserNotification();
            notification.setRecipientEmail(tender.getOwnerEmail());
            notification.setTitle("New bid received");
            notification.setMessage(submission.getSupplierOrganization() + " submitted a bid for " + tender.getTitle());
            notification.setTenderId(tender.getId());
            notification.setSubmissionId(saved.getId());
            notificationRepository.save(notification);
        }
        return saved;
    }

    public static void validateTenderEligibility(Tender tender) {
        String status = tender.getStatus() == null ? "" : tender.getStatus().trim();
        if ("DRAFT".equalsIgnoreCase(status) || "CLOSED".equalsIgnoreCase(status)
                || tender.getDeadline() != null && tender.getDeadline().isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This tender is closed");
        }
        if (!"PLATFORM".equalsIgnoreCase(tender.getSubmissionMode())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This tender accepts bids through its official external portal");
        }
        if (tender.getDeadline() != null && tender.getDeadline().isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The submission deadline has passed");
        }
    }

    @Transactional(readOnly = true)
    public List<BidSubmission> getForTender(Long tenderId) {
        return bidSubmissionRepository.findByTender_IdOrderBySubmittedAtDesc(tenderId);
    }

    @Transactional
    public BidSubmission updateStatus(
            Long tenderId,
            Long submissionId,
            BidStatusUpdateRequest request,
            Authentication authentication
    ) {
        BidSubmission submission = bidSubmissionRepository.findById(submissionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bid submission not found"));
        Tender tender = submission.getTender();
        if (tender == null || !tenderId.equals(tender.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bid submission not found for this tender");
        }

        User actor = resolveAuthenticatedUser(authentication);
        boolean isPlatformAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        if (isPlatformAdmin || !isTenderOwner(actor, tender.getOwnerEmail())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the tender owner can update bid status");
        }

        String nextStatus = request.status();
        if (!isAllowedBidStatus(nextStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid bid status");
        }
        if (!isAllowedStatusTransition(submission.getStatus(), nextStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This bid status transition is not allowed");
        }

        User bidder = userRepository.findByIdentifier(submission.getSupplierEmail())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Bidder account could not be resolved"));
        if (bidder.getEmail() == null || bidder.getEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bidder account email is unavailable");
        }

        submission.setStatus(nextStatus);
        BidSubmission saved = bidSubmissionRepository.save(submission);

        UserNotification notification = new UserNotification();
        notification.setRecipientEmail(bidder.getEmail());
        notification.setTitle(notificationTitle(nextStatus));
        notification.setMessage(notificationMessage(nextStatus, tender.getTitle()));
        notification.setTenderId(tender.getId());
        notification.setSubmissionId(saved.getId());
        notificationRepository.save(notification);

        return saved;
    }

    private boolean isAllowedBidStatus(String status) {
        return SUBMITTED.equals(status) || UNDER_REVIEW.equals(status)
                || ACCEPTED.equals(status) || REJECTED.equals(status);
    }

    private boolean isTenderOwner(User actor, String ownerIdentity) {
        if (ownerIdentity == null || ownerIdentity.isBlank()) {
            return false;
        }
        String identity = ownerIdentity.trim();
        Optional<User> emailOwner = userRepository.findByEmailIgnoreCase(identity);
        Optional<User> usernameOwner = userRepository.findByUsernameIgnoreCase(identity);
        boolean belongsToActor = emailOwner.filter(user -> user.getId().equals(actor.getId())).isPresent()
                || usernameOwner.filter(user -> user.getId().equals(actor.getId())).isPresent();
        boolean claimedByAnotherAccount = emailOwner.filter(user -> !user.getId().equals(actor.getId())).isPresent()
                || usernameOwner.filter(user -> !user.getId().equals(actor.getId())).isPresent();
        return belongsToActor && !claimedByAnotherAccount;
    }

    private boolean isAllowedStatusTransition(String currentStatus, String nextStatus) {
        if (SUBMITTED.equals(currentStatus)) {
            return UNDER_REVIEW.equals(nextStatus) || ACCEPTED.equals(nextStatus) || REJECTED.equals(nextStatus);
        }
        if (UNDER_REVIEW.equals(currentStatus)) {
            return ACCEPTED.equals(nextStatus) || REJECTED.equals(nextStatus);
        }
        return false;
    }

    private String notificationTitle(String status) {
        return switch (status) {
            case UNDER_REVIEW -> "Bid under review";
            case ACCEPTED -> "Bid accepted";
            case REJECTED -> "Bid rejected";
            default -> throw new IllegalArgumentException("Submitted is not a review notification status");
        };
    }

    private String notificationMessage(String status, String tenderTitle) {
        return switch (status) {
            case UNDER_REVIEW -> "Your bid for " + tenderTitle + " is now under review.";
            case ACCEPTED -> "Your bid for " + tenderTitle + " has been accepted.";
            case REJECTED -> "Your bid for " + tenderTitle + " has been rejected.";
            default -> throw new IllegalArgumentException("Submitted is not a review notification status");
        };
    }

    @Transactional(readOnly = true)
    public List<MyBidResponse> getMyBids(Authentication authentication) {
        User bidder = resolveAuthenticatedUser(authentication);
        Set<String> identities = new LinkedHashSet<>();
        addOwnedIdentity(identities, bidder, bidder.getEmail());
        addOwnedIdentity(identities, bidder, bidder.getUsername());

        if (identities.isEmpty()) {
            return List.of();
        }

        return bidSubmissionRepository.findBySupplierIdentitiesWithTenderAndDocuments(identities).stream()
                .map(MyBidResponse::from)
                .toList();
    }

    private User resolveAuthenticatedUser(Authentication authentication) {
        if (authentication == null || authentication.getName() == null || authentication.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required");
        }

        if (authentication.getDetails() instanceof Claims claims) {
            Object userId = claims.get("id");
            if (userId instanceof Number number) {
                return userRepository.findById(number.longValue())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Authenticated account was not found"));
            }

            Object email = claims.get("email");
            if (email instanceof String emailAddress && !emailAddress.isBlank()) {
                return userRepository.findByEmailIgnoreCase(emailAddress.trim())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Authenticated account was not found"));
            }

            return userRepository.findByUsernameIgnoreCase(authentication.getName().trim())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Authenticated account was not found"));
        }

        return userRepository.findByIdentifier(authentication.getName().trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Authenticated account was not found"));
    }

    private void addOwnedIdentity(Set<String> identities, User bidder, String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return;
        }

        String normalized = candidate.trim().toLowerCase(Locale.ROOT);
        Optional<User> emailOwner = userRepository.findByEmailIgnoreCase(candidate.trim());
        Optional<User> usernameOwner = userRepository.findByUsernameIgnoreCase(candidate.trim());
        boolean belongsToBidder = emailOwner
                .filter(user -> user.getId().equals(bidder.getId()))
                .isPresent()
                || usernameOwner
                .filter(user -> user.getId().equals(bidder.getId()))
                .isPresent();
        boolean claimedByAnotherAccount = emailOwner
                .filter(user -> !user.getId().equals(bidder.getId()))
                .isPresent()
                || usernameOwner
                .filter(user -> !user.getId().equals(bidder.getId()))
                .isPresent();

        if (belongsToBidder && !claimedByAnotherAccount) {
            identities.add(normalized);
        }
    }

    @Transactional(readOnly = true)
    public BidDocument getDocument(Long tenderId, Long submissionId, Long documentId, Authentication authentication) {
        BidSubmission submission = bidSubmissionRepository.findById(submissionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bid submission not found"));
        if (!submission.getTender().getId().equals(tenderId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bid document not found");
        }
        boolean isOwner = submission.getTender().getOwnerEmail() != null
                && submission.getTender().getOwnerEmail().equalsIgnoreCase(authentication.getName());
        boolean isPlatformAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        boolean isSupplier = submission.getSupplierEmail().equalsIgnoreCase(authentication.getName());
        if (!isOwner && !isPlatformAdmin && !isSupplier) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot access this bid document");
        }
        return submission.getDocuments().stream()
                .filter(document -> document.getId().equals(documentId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bid document not found"));
    }

    private void validatePdf(MultipartFile file) {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        if (file.getSize() > MAX_FILE_SIZE || !name.toLowerCase().endsWith(".pdf")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each attachment must be a PDF no larger than 10 MB");
        }
        try {
            byte[] header = file.getBytes();
            if (header.length < 5 || header[0] != '%' || header[1] != 'P' || header[2] != 'D' || header[3] != 'F' || header[4] != '-') {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An attachment is not a valid PDF file");
            }
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A bid document could not be read");
        }
    }

    private String safeFileName(String name) {
        String safe = name == null ? "bid-document.pdf" : name.replaceAll("[^a-zA-Z0-9._-]", "-");
        return safe.isBlank() ? "bid-document.pdf" : safe;
    }
}
