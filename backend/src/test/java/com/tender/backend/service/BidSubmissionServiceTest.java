package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.ArgumentCaptor;
import com.tender.backend.dto.BidSubmissionRequest;
import com.tender.backend.model.BidPermissionRequest;
import com.tender.backend.model.BidSubmission;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.model.UserNotification;
import com.tender.backend.repository.BidPermissionRequestRepository;
import com.tender.backend.repository.BidSubmissionRepository;
import com.tender.backend.repository.UserNotificationRepository;
import com.tender.backend.repository.UserRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class BidSubmissionServiceTest {

    private final BidSubmissionRepository submissions = org.mockito.Mockito.mock(BidSubmissionRepository.class);
    private final BidPermissionRequestRepository permissionRequests = org.mockito.Mockito.mock(BidPermissionRequestRepository.class);
    private final UserNotificationRepository notifications = org.mockito.Mockito.mock(UserNotificationRepository.class);
    private final UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
    private final BidSubmissionService service = new BidSubmissionService(submissions, permissionRequests, notifications, users);

    @Test
    void savesPlatformBidAndNotifiesTenderOwner() {
        Tender tender = tender("PLATFORM");
        when(submissions.findByTender_IdAndSupplierEmail(12L, "supplier@example.com")).thenReturn(Optional.empty());
        when(users.findByIdentifier("supplier@example.com")).thenReturn(Optional.of(user(8L, "supplier@example.com")));
        when(permissionRequests.existsByTender_IdAndRequester_IdAndStatus(
                12L, 8L, BidPermissionRequest.Status.APPROVED
        )).thenReturn(true);
        when(submissions.save(any(BidSubmission.class))).thenAnswer(invocation -> {
            BidSubmission saved = invocation.getArgument(0);
            saved.setId(41L);
            return saved;
        });
        MockMultipartFile pdf = new MockMultipartFile("files", "proposal.pdf", "application/pdf", "%PDF-1.7 proposal".getBytes());
        BidSubmissionRequest request = new BidSubmissionRequest(
                "Supplier Ltd", "Sam Supplier", "sam@example.com", 250000L, "Delivery plan and experience"
        );

        BidSubmission saved = service.submit(tender, "supplier@example.com", request, List.of(pdf));

        assertEquals(41L, saved.getId());
        assertEquals("proposal.pdf", saved.getDocuments().get(0).getFileName());
        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications).save(notificationCaptor.capture());
        assertEquals("issuer@example.com", notificationCaptor.getValue().getRecipientEmail());
    }

    @Test
    void rejectsSubmissionWithoutApprovedPermission() {
        Tender tender = tender("PLATFORM");
        when(users.findByIdentifier("supplier@example.com")).thenReturn(Optional.of(user(8L, "supplier@example.com")));
        when(permissionRequests.existsByTender_IdAndRequester_IdAndStatus(
                12L, 8L, BidPermissionRequest.Status.APPROVED
        )).thenReturn(false);
        BidSubmissionRequest request = new BidSubmissionRequest(
                "Supplier Ltd", "Sam Supplier", "sam@example.com", null, "Proposal"
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(tender, "supplier@example.com", request, List.of())
        );

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(submissions, never()).save(any(BidSubmission.class));
    }

    @Test
    void preservesExistingDuplicateBidRejectionBeforePermissionLookup() {
        when(submissions.findByTender_IdAndSupplierEmail(12L, "supplier@example.com"))
                .thenReturn(Optional.of(new BidSubmission()));
        BidSubmissionRequest request = new BidSubmissionRequest(
                "Supplier Ltd", "Sam Supplier", "sam@example.com", null, "Proposal"
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(tender("PLATFORM"), "supplier@example.com", request, List.of())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(users, never()).findByIdentifier("supplier@example.com");
        verify(submissions, never()).save(any(BidSubmission.class));
    }

    @Test
    void rejectsPlatformSubmissionForExternalTender() {
        Tender tender = tender("EXTERNAL_LINK");
        BidSubmissionRequest request = new BidSubmissionRequest(
                "Supplier Ltd", "Sam Supplier", "sam@example.com", null, "Proposal"
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(tender, "supplier@example.com", request, List.of())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(submissions, never()).save(any(BidSubmission.class));
        verify(notifications, never()).save(any(UserNotification.class));
    }

    @Test
    void rejectsSubmissionForDraftTender() {
        Tender tender = tender("PLATFORM");
        tender.setStatus("DRAFT");
        BidSubmissionRequest request = new BidSubmissionRequest(
                "Supplier Ltd", "Sam Supplier", "sam@example.com", null, "Proposal"
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(tender, "supplier@example.com", request, List.of())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("This tender is closed", error.getReason());
    }

    @Test
    void rejectsSubmissionForClosedTender() {
        Tender tender = tender("PLATFORM");
        tender.setStatus("CLOSED");
        BidSubmissionRequest request = new BidSubmissionRequest(
                "Supplier Ltd", "Sam Supplier", "sam@example.com", null, "Proposal"
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(tender, "supplier@example.com", request, List.of())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("This tender is closed", error.getReason());
    }

    @Test
    void rejectsSubmissionForExpiredTender() {
        Tender tender = tender("PLATFORM");
        tender.setDeadline(LocalDate.now().minusDays(1));
        BidSubmissionRequest request = new BidSubmissionRequest(
                "Supplier Ltd", "Sam Supplier", "sam@example.com", null, "Proposal"
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(tender, "supplier@example.com", request, List.of())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("This tender is closed", error.getReason());
        verify(submissions, never()).save(any(BidSubmission.class));
    }

    private Tender tender(String mode) {
        Tender tender = new Tender();
        tender.setId(12L);
        tender.setTitle("Water pipeline tender");
        tender.setOwnerEmail("issuer@example.com");
        tender.setSubmissionMode(mode);
        tender.setDeadline(LocalDate.now().plusDays(5));
        return tender;
    }

    private User user(Long id, String username) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setEmail(username);
        user.setName("Supplier");
        return user;
    }
}
