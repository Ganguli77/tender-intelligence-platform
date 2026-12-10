package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.ArgumentCaptor;
import com.tender.backend.model.BidPermissionRequest;
import com.tender.backend.model.BidPermissionRequest.Status;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.model.UserNotification;
import com.tender.backend.repository.BidPermissionRequestRepository;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserNotificationRepository;
import com.tender.backend.repository.UserRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

class BidPermissionRequestServiceTest {

    private final BidPermissionRequestRepository requests = org.mockito.Mockito.mock(BidPermissionRequestRepository.class);
    private final TenderRepository tenders = org.mockito.Mockito.mock(TenderRepository.class);
    private final UserRepository users = org.mockito.Mockito.mock(UserRepository.class);
    private final UserNotificationRepository notifications = org.mockito.Mockito.mock(UserNotificationRepository.class);
    private final BidPermissionRequestService service = new BidPermissionRequestService(requests, tenders, users, notifications);

    @Test
    void createsPendingRequestForAuthenticatedUserAndTender() {
        Tender tender = tender();
        User requester = user(2L, "viraj", "viraj@example.com");
        when(users.findByIdentifier("viraj@example.com")).thenReturn(Optional.of(requester));
        when(tenders.findLockedById(12L)).thenReturn(Optional.of(tender));
        when(requests.findByTender_IdAndRequester_IdAndStatusIn(12L, 2L, List.of(Status.PENDING, Status.APPROVED)))
                .thenReturn(List.of());
        when(requests.save(any(BidPermissionRequest.class))).thenAnswer(invocation -> {
            BidPermissionRequest request = invocation.getArgument(0);
            request.setId(41L);
            return request;
        });

        BidPermissionRequest saved = service.create(12L, userAuthentication("viraj@example.com"));

        assertEquals(41L, saved.getId());
        assertEquals(tender, saved.getTender());
        assertEquals(requester, saved.getRequester());
        assertEquals(Status.PENDING, saved.getStatus());
        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications, org.mockito.Mockito.times(2)).save(notificationCaptor.capture());
        assertEquals("viraj@example.com", notificationCaptor.getAllValues().get(0).getRecipientEmail());
        assertEquals("owner@example.com", notificationCaptor.getAllValues().get(1).getRecipientEmail());
    }

    @Test
    void rejectsDuplicatePendingOrApprovedRequest() {
        when(users.findByIdentifier("supplier@example.com")).thenReturn(Optional.of(user(2L, "supplier@example.com")));
        when(tenders.findLockedById(12L)).thenReturn(Optional.of(tender()));
        when(requests.findByTender_IdAndRequester_IdAndStatusIn(12L, 2L, List.of(Status.PENDING, Status.APPROVED)))
                .thenReturn(List.of(request(tender(), user(2L, "supplier@example.com"), Status.PENDING)));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.create(12L, userAuthentication("supplier@example.com"))
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void allowsNewRequestAfterRejection() {
        when(users.findByIdentifier("supplier@example.com")).thenReturn(Optional.of(user(2L, "supplier@example.com")));
        when(tenders.findLockedById(12L)).thenReturn(Optional.of(tender()));
        when(requests.findByTender_IdAndRequester_IdAndStatusIn(12L, 2L, List.of(Status.PENDING, Status.APPROVED)))
                .thenReturn(List.of());
        when(requests.save(any(BidPermissionRequest.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BidPermissionRequest created = service.create(12L, userAuthentication("supplier@example.com"));

        assertEquals(Status.PENDING, created.getStatus());
        verify(requests).save(any(BidPermissionRequest.class));
    }

    @Test
    void rejectsRequestsForDraftClosedAndExpiredTenders() {
        User requester = user(2L, "viraj", "viraj@example.com");
        when(users.findByIdentifier("supplier@example.com")).thenReturn(Optional.of(requester));

        for (Tender ineligible : List.of(
                tenderWith("DRAFT", LocalDate.now().plusDays(1)),
                tenderWith("CLOSED", LocalDate.now().plusDays(1)),
                tenderWith("PUBLISHED", LocalDate.now().minusDays(1))
        )) {
            when(tenders.findLockedById(12L)).thenReturn(Optional.of(ineligible));
            ResponseStatusException error = assertThrows(
                    ResponseStatusException.class,
                    () -> service.create(12L, userAuthentication("supplier@example.com"))
            );
            assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        }
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void normalUserCannotListOrReviewRequests() {
        Tender tender = tender();
        BidPermissionRequest request = request(tender, user(2L, "supplier@example.com"), Status.PENDING);
        when(tenders.findById(12L)).thenReturn(Optional.of(tender));
        when(requests.findLockedById(41L)).thenReturn(Optional.of(request));

        ResponseStatusException listError = assertThrows(
                ResponseStatusException.class,
                () -> service.getForTender(12L, userAuthentication("outsider@example.com"))
        );
        ResponseStatusException approveError = assertThrows(
                ResponseStatusException.class,
                () -> service.approve(12L, 41L, userAuthentication("outsider@example.com"))
        );
        ResponseStatusException rejectError = assertThrows(
                ResponseStatusException.class,
                () -> service.reject(12L, 41L, userAuthentication("outsider@example.com"))
        );

        assertEquals(HttpStatus.FORBIDDEN, listError.getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, approveError.getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, rejectError.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void requesterCannotReviewOwnRequestEvenAsTenderOwner() {
        Tender tender = tender();
        tender.setOwnerEmail("supplier@example.com");
        BidPermissionRequest request = request(tender, user(2L, "supplier@example.com"), Status.PENDING);
        when(requests.findLockedById(41L)).thenReturn(Optional.of(request));
        when(users.findByIdentifier("supplier@example.com")).thenReturn(Optional.of(request.getRequester()));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.approve(12L, 41L, userAuthentication("supplier@example.com"))
        );

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void cannotApproveAfterTenderDeadline() {
        Tender tender = tenderWith("PUBLISHED", LocalDate.now().minusDays(1));
        BidPermissionRequest request = request(tender, user(2L, "supplier@example.com"), Status.PENDING);
        when(requests.findLockedById(41L)).thenReturn(Optional.of(request));
        when(users.findByIdentifier("owner@example.com")).thenReturn(Optional.of(user(3L, "owner@example.com")));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.approve(12L, 41L, userAuthentication("owner@example.com"))
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void tenderOwnerAndAdminCanApproveOrReject() {
        Tender tender = tender();
        User requester = user(2L, "viraj", "viraj@example.com");
        User owner = user(3L, "owner@example.com");
        User admin = user(4L, "admin@example.com");
        BidPermissionRequest ownerRejectRequest = request(tender, requester, Status.PENDING);
        BidPermissionRequest ownerApproveRequest = request(tender, requester, Status.PENDING);
        BidPermissionRequest adminRejectRequest = request(tender, requester, Status.PENDING);
        BidPermissionRequest adminApproveRequest = request(tender, requester, Status.PENDING);
        ownerApproveRequest.setId(42L);
        adminRejectRequest.setId(43L);
        adminApproveRequest.setId(44L);
        when(requests.findLockedById(41L)).thenReturn(Optional.of(ownerRejectRequest));
        when(requests.findLockedById(42L)).thenReturn(Optional.of(ownerApproveRequest));
        when(requests.findLockedById(43L)).thenReturn(Optional.of(adminRejectRequest));
        when(requests.findLockedById(44L)).thenReturn(Optional.of(adminApproveRequest));
        when(users.findByIdentifier("owner@example.com")).thenReturn(Optional.of(owner));
        when(users.findByIdentifier("admin@example.com")).thenReturn(Optional.of(admin));
        when(requests.save(any(BidPermissionRequest.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BidPermissionRequest ownerRejected = service.reject(12L, 41L, userAuthentication("owner@example.com"));
        BidPermissionRequest ownerApproved = service.approve(12L, 42L, userAuthentication("owner@example.com"));
        BidPermissionRequest adminRejected = service.reject(12L, 43L, adminAuthentication("admin@example.com"));
        BidPermissionRequest adminApproved = service.approve(12L, 44L, adminAuthentication("admin@example.com"));

        assertEquals(Status.REJECTED, ownerRejected.getStatus());
        assertEquals(Status.APPROVED, ownerApproved.getStatus());
        assertEquals(Status.REJECTED, adminRejected.getStatus());
        assertEquals(Status.APPROVED, adminApproved.getStatus());
        assertEquals(owner, ownerRejected.getReviewedBy());
        assertEquals(owner, ownerApproved.getReviewedBy());
        assertEquals(admin, adminRejected.getReviewedBy());
        assertEquals(admin, adminApproved.getReviewedBy());
        assertNotNull(adminApproved.getReviewedAt());
        ArgumentCaptor<UserNotification> notificationCaptor = ArgumentCaptor.forClass(UserNotification.class);
        verify(notifications, org.mockito.Mockito.times(4)).save(notificationCaptor.capture());
        List<UserNotification> savedNotifications = notificationCaptor.getAllValues();
        assertEquals(2, savedNotifications.stream()
                .filter(notification -> notification.getTitle().contains("approved"))
                .count());
        assertEquals(2, savedNotifications.stream()
                .filter(notification -> notification.getTitle().contains("rejected"))
                .count());
        assertTrue(savedNotifications.stream()
                .filter(notification -> notification.getTitle().contains("approved"))
                .allMatch(notification -> "viraj@example.com".equals(notification.getRecipientEmail())));
        assertTrue(savedNotifications.stream()
                .filter(notification -> notification.getTitle().contains("rejected"))
                .allMatch(notification -> "viraj@example.com".equals(notification.getRecipientEmail())));
    }

    @Test
    void terminalRequestsCannotBeReviewedAgain() {
        Tender tender = tender();
        BidPermissionRequest approved = request(tender, user(2L, "supplier@example.com"), Status.APPROVED);
        when(requests.findLockedById(41L)).thenReturn(Optional.of(approved));
        when(users.findByIdentifier("owner@example.com")).thenReturn(Optional.of(user(3L, "owner@example.com")));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.reject(12L, 41L, userAuthentication("owner@example.com"))
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void rejectedRequestsCannotBeApprovedAgain() {
        BidPermissionRequest rejected = request(tender(), user(2L, "supplier@example.com"), Status.REJECTED);
        when(requests.findLockedById(41L)).thenReturn(Optional.of(rejected));
        when(users.findByIdentifier("owner@example.com")).thenReturn(Optional.of(user(3L, "owner@example.com")));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.approve(12L, 41L, userAuthentication("owner@example.com"))
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void externalSubmissionTenderCannotReceivePermissionRequest() {
        Tender tender = tender();
        tender.setSubmissionMode("EXTERNAL_LINK");
        when(users.findByIdentifier("supplier@example.com")).thenReturn(Optional.of(user(2L, "supplier@example.com")));
        when(tenders.findLockedById(12L)).thenReturn(Optional.of(tender));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.create(12L, userAuthentication("supplier@example.com"))
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void requestMustBelongToRouteTender() {
        Tender otherTender = tender();
        otherTender.setId(13L);
        BidPermissionRequest request = request(otherTender, user(2L, "supplier@example.com"), Status.PENDING);
        when(requests.findLockedById(41L)).thenReturn(Optional.of(request));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.reject(12L, 41L, adminAuthentication("admin@example.com"))
        );

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(requests, never()).save(any(BidPermissionRequest.class));
    }

    @Test
    void tenderOwnerCanListOnlyTheirTenderRequests() {
        Tender tender = tender();
        when(tenders.findById(12L)).thenReturn(Optional.of(tender));
        when(requests.findByTender_IdOrderByRequestedAtDescIdDesc(12L)).thenReturn(List.of());

        List<BidPermissionRequest> result = service.getForTender(12L, userAuthentication("owner@example.com"));

        assertTrue(result.isEmpty());
    }

    private Tender tender() {
        return tenderWith("PUBLISHED", LocalDate.now().plusDays(5));
    }

    private Tender tenderWith(String status, LocalDate deadline) {
        Tender tender = new Tender();
        tender.setId(12L);
        tender.setTitle("Water pipeline tender");
        tender.setOwnerEmail("owner@example.com");
        tender.setStatus(status);
        tender.setSubmissionMode("PLATFORM");
        tender.setDeadline(deadline);
        return tender;
    }

    private User user(Long id, String username) {
        return user(id, username, username);
    }

    private User user(Long id, String username, String email) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setEmail(email);
        user.setName(username);
        return user;
    }

    private BidPermissionRequest request(Tender tender, User requester, Status status) {
        BidPermissionRequest request = new BidPermissionRequest();
        request.setId(41L);
        request.setTender(tender);
        request.setRequester(requester);
        request.setStatus(status);
        return request;
    }

    private UsernamePasswordAuthenticationToken userAuthentication(String name) {
        return new UsernamePasswordAuthenticationToken(
                name,
                "",
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
    }

    private UsernamePasswordAuthenticationToken adminAuthentication(String name) {
        return new UsernamePasswordAuthenticationToken(
                name,
                "",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
        );
    }
}
