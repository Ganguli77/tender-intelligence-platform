package com.tender.backend.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tender.backend.dto.TenderRequest;
import com.tender.backend.model.Tender;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserRepository;
import com.tender.backend.service.BidSubmissionService;
import com.tender.backend.service.TenderAiInsightsService;
import com.tender.backend.service.TenderAiSummaryService;
import com.tender.backend.service.TenderDocumentService;
import com.tender.backend.service.TenderRecommendationService;
import com.tender.backend.service.TenderService;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

class TenderLifecycleTest {

    private TenderRepository tenderRepository;
    private TenderAiSummaryService summaryService;
    private TenderController controller;

    @BeforeEach
    void setUp() {
        tenderRepository = mock(TenderRepository.class);
        summaryService = mock(TenderAiSummaryService.class);
        controller = new TenderController(
                tenderRepository,
                mock(TenderService.class),
                summaryService,
                mock(TenderAiInsightsService.class),
                mock(TenderRecommendationService.class),
                mock(BidSubmissionService.class),
                mock(TenderDocumentService.class)
        );
    }

    @Test
    void draftCanBePublished() {
        Tender tender = tender("DRAFT", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));
        when(tenderRepository.save(any(Tender.class))).thenAnswer(invocation -> invocation.getArgument(0));

        controller.publishTender(12L, ownerAuth());

        assertEquals("PUBLISHED", tender.getStatus());
    }

    @Test
    void publishedTenderCanBeClosed() {
        Tender tender = tender("PUBLISHED", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));
        when(tenderRepository.save(any(Tender.class))).thenAnswer(invocation -> invocation.getArgument(0));

        controller.closeTender(12L, ownerAuth());

        assertEquals("CLOSED", tender.getStatus());
    }

    @Test
    void draftCannotBeClosedDirectly() {
        Tender tender = tender("DRAFT", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> controller.closeTender(12L, ownerAuth())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    @Test
    void closedTenderCannotBePublished() {
        Tender tender = tender("CLOSED", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> controller.publishTender(12L, ownerAuth())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    @Test
    void expiredTenderCannotBePublished() {
        Tender tender = tender("DRAFT", "owner@example.com", LocalDate.now().minusDays(1));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> controller.publishTender(12L, ownerAuth())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    @Test
    void tenderCreateRejectsExpiredPublishedStatus() {
        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> controller.createTender(request("PUBLISHED", LocalDate.now().minusDays(1)), ownerAuth())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(tenderRepository, never()).save(any(Tender.class));
    }

    @Test
    void adminTenderCreateRejectsExpiredPublishedStatus() {
        AdminController adminController = new AdminController(
                mock(UserRepository.class),
                tenderRepository,
                mock(BCryptPasswordEncoder.class)
        );

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> adminController.createTender(
                        request("Published", LocalDate.now().minusDays(1)),
                        () -> "owner@example.com"
                )
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(tenderRepository, never()).save(any(Tender.class));
    }

    @Test
    void unauthenticatedUserCannotReadDraftAiSummary() {
        Tender tender = tender("DRAFT", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));

        assertEquals(HttpStatus.NOT_FOUND, controller.getTenderAiSummary(12L, null).getStatusCode());
        verify(summaryService, never()).summarize(tender);
    }

    @Test
    void unauthorizedLifecycleOperationIsRejected() {
        Tender tender = tender("DRAFT", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));

        assertThrows(
                ResponseStatusException.class,
                () -> controller.publishTender(12L, new UsernamePasswordAuthenticationToken(
                        "other@example.com", null, List.of(new SimpleGrantedAuthority("ROLE_USER"))))
        );
    }

    @Test
    void putRejectsLifecycleStatusChanges() {
        Tender tender = tender("PUBLISHED", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));
        TenderRequest request = request("CLOSED");

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> controller.updateTender(12L, request, ownerAuth())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("PUBLISHED", tender.getStatus());
    }

    @Test
    void normalTenderFieldsCanBeEditedWithoutChangingStatus() {
        Tender tender = tender("PUBLISHED", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));
        when(tenderRepository.save(any(Tender.class))).thenAnswer(invocation -> invocation.getArgument(0));
        TenderRequest request = request("PUBLISHED");

        controller.updateTender(12L, request, ownerAuth());

        assertEquals("PUBLISHED", tender.getStatus());
        assertEquals("Updated title", tender.getTitle());
    }

    @Test
    void alreadyPublishedTenderCannotBePublishedAgain() {
        Tender tender = tender("PUBLISHED", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> controller.publishTender(12L, ownerAuth())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    @Test
    void alreadyClosedTenderCannotBeClosedAgain() {
        Tender tender = tender("CLOSED", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> controller.closeTender(12L, ownerAuth())
        );

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("CLOSED", tender.getStatus());
    }

    @Test
    void closedTenderCanStillBeEditedWithoutChangingStatus() {
        Tender tender = tender("CLOSED", "owner@example.com", LocalDate.now().plusDays(5));
        when(tenderRepository.findById(12L)).thenReturn(Optional.of(tender));
        when(tenderRepository.save(any(Tender.class))).thenAnswer(invocation -> invocation.getArgument(0));
        TenderRequest request = request("CLOSED");

        controller.updateTender(12L, request, ownerAuth());

        assertEquals("CLOSED", tender.getStatus());
        assertEquals("Updated title", tender.getTitle());
    }

    private Tender tender(String status, String owner, LocalDate deadline) {
        Tender tender = new Tender();
        tender.setId(12L);
        tender.setStatus(status);
        tender.setOwnerEmail(owner);
        tender.setDeadline(deadline);
        tender.setSubmissionMode("PLATFORM");
        return tender;
    }

    private TenderRequest request(String status) {
        return request(status, LocalDate.now().plusDays(5));
    }

    private TenderRequest request(String status, LocalDate deadline) {
        return new TenderRequest(
                "Updated title",
                "Organization",
                "REF-12",
                "Government",
                "IT",
                "Kolkata",
                100L,
                "100",
                "100",
                status,
                LocalDate.now(),
                deadline,
                "owner@example.com",
                List.of(),
                List.of(),
                "Updated description",
                "PLATFORM",
                null
        );
    }

    private UsernamePasswordAuthenticationToken ownerAuth() {
        return new UsernamePasswordAuthenticationToken(
                "owner@example.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
    }
}
