package com.tender.backend.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tender.backend.model.BidDocument;
import com.tender.backend.model.BidSubmission;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.model.UserNotification;
import com.tender.backend.repository.BidSubmissionRepository;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserNotificationRepository;
import com.tender.backend.repository.UserRepository;
import com.tender.backend.security.JwtService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.ResultActions;

@AutoConfigureMockMvc
@SpringBootTest
@Transactional
class BidSubmissionControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private BidSubmissionRepository bidSubmissionRepository;

    @Autowired
    private TenderRepository tenderRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserNotificationRepository notificationRepository;

    @Autowired
    private JwtService jwtService;

    @Test
    void myBidsReturnsEmptyListWhenAuthenticatedUserHasNoSubmissions() throws Exception {
        User bidder = user("empty-bidder", "empty-bidder@example.com", "USER");

        mockMvc.perform(get("/api/bids/my").header("Authorization", bearer(bidder)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void myBidsReturnsEmailAndLegacyUsernameSubmissionsWithoutLeakingOtherUsersBids() throws Exception {
        User bidder = user("alpha-bidder", "alpha@example.com", "USER");
        User otherBidder = user("beta-bidder", "beta@example.com", "USER");
        Tender firstTender = tender("First Platform Tender", "Pune, Maharashtra", "owner@example.com");
        Tender secondTender = tender("Second Platform Tender", "Jaipur, Rajasthan", "owner@example.com");

        submission(firstTender, bidder.getEmail(), LocalDateTime.now(), true);
        submission(secondTender, bidder.getUsername(), LocalDateTime.now().minusDays(1), false);
        submission(firstTender, otherBidder.getEmail(), LocalDateTime.now().plusDays(1), false);

        mockMvc.perform(get("/api/bids/my")
                        .param("supplierEmail", otherBidder.getEmail())
                        .param("username", otherBidder.getUsername())
                        .header("Authorization", bearer(bidder)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].tenderTitle").value("First Platform Tender"))
                .andExpect(jsonPath("$[0].tenderLocation").value("Pune, Maharashtra"))
                .andExpect(jsonPath("$[0].amountValue").value(275000))
                .andExpect(jsonPath("$[0].proposal").value("Bid proposal"))
                .andExpect(jsonPath("$[0].status").value("Submitted"))
                .andExpect(jsonPath("$[0].submittedAt").exists())
                .andExpect(jsonPath("$[0].documents", hasSize(1)))
                .andExpect(jsonPath("$[0].documents[0].documentId").exists())
                .andExpect(jsonPath("$[0].documents[0].filename").value("proposal.pdf"))
                .andExpect(jsonPath("$[0].documents[0].content").doesNotExist())
                .andExpect(jsonPath("$[0].supplierEmail").doesNotExist())
                .andExpect(jsonPath("$[0].contactEmail").doesNotExist())
                .andExpect(jsonPath("$[1].tenderTitle").value("Second Platform Tender"));
    }

    @Test
    void legacyUsernameJwtResolvesTheSameAccountAndItsBids() throws Exception {
        User bidder = user("legacy-bidder", "legacy@example.com", "USER");
        Tender tender = tender("Legacy Tender", "Nagpur, Maharashtra", "owner@example.com");
        submission(tender, bidder.getUsername(), LocalDateTime.now(), false);

        mockMvc.perform(get("/api/bids/my")
                        .header("Authorization", "Bearer " + jwtService.generateToken(bidder.getUsername(), "USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].tenderTitle").value("Legacy Tender"));
    }

    @Test
    void adminMyBidsContainsOnlySubmissionsAssociatedWithAdminAccount() throws Exception {
        User admin = user("admin-bidder", "admin-bidder@example.com", "ADMIN");
        User otherBidder = user("other-bidder", "other-bidder@example.com", "USER");
        Tender tender = tender("Shared Tender", "Delhi", "owner@example.com");
        submission(tender, admin.getEmail(), LocalDateTime.now(), false);
        submission(tender, otherBidder.getEmail(), LocalDateTime.now().minusDays(1), false);

        mockMvc.perform(get("/api/bids/my").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].tenderTitle").value("Shared Tender"));
    }

    @Test
    void myBidsRejectsUnauthenticatedRequests() throws Exception {
        mockMvc.perform(get("/api/bids/my"))
                .andExpect(status().isForbidden());
    }

    @Test
    void existingTenderSubmissionListAndBidDocumentAuthorizationRemainScoped() throws Exception {
        User owner = user("tender-owner", "tender-owner@example.com", "USER");
        User bidder = user("document-bidder", "document-bidder@example.com", "USER");
        User outsider = user("bid-outsider", "bid-outsider@example.com", "USER");
        Tender tender = tender("Owner Review Tender", "Mumbai, Maharashtra", owner.getEmail());
        BidSubmission bid = submission(tender, bidder.getEmail(), LocalDateTime.now(), true);
        Long tenderId = tender.getId();
        Long bidId = bid.getId();
        Long documentId = bid.getDocuments().get(0).getId();

        mockMvc.perform(get("/api/tenders/{id}/submissions", tenderId)
                        .header("Authorization", bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        mockMvc.perform(get("/api/tenders/{id}/submissions", tenderId)
                        .header("Authorization", bearer(outsider)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/tenders/{tenderId}/submissions/{bidId}/documents/{documentId}", tenderId, bidId, documentId)
                        .header("Authorization", bearer(bidder)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(content().bytes("%PDF-1.7 test".getBytes()));

        mockMvc.perform(get("/api/tenders/{tenderId}/submissions/{bidId}/documents/{documentId}", tenderId, bidId, documentId)
                        .header("Authorization", bearer(outsider)))
                .andExpect(status().isForbidden());
    }

    @Test
    void tenderOwnerCanMoveBidThroughReviewAndBidderReceivesCanonicalEmailNotifications() throws Exception {
        User owner = user("status-owner", "status-owner@example.com", "USER");
        User bidder = user("status-bidder", "status-bidder@example.com", "USER");
        Tender tender = tender("Status Tender", "Pune", owner.getEmail());
        BidSubmission bid = submission(tender, bidder.getUsername(), LocalDateTime.now(), false);

        updateStatus(tender.getId(), bid.getId(), owner, "Under Review")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Under Review"));

        UserNotification underReview = notificationRepository
                .findByRecipientEmailOrderByCreatedAtDesc(bidder.getEmail()).get(0);
        assertEquals("Bid under review", underReview.getTitle());
        assertEquals("Your bid for Status Tender is now under review.", underReview.getMessage());
        assertEquals(tender.getId(), underReview.getTenderId());
        assertEquals(bid.getId(), underReview.getSubmissionId());

        mockMvc.perform(get("/api/notifications").header("Authorization", bearer(bidder)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].recipientEmail").value(bidder.getEmail()))
                .andExpect(jsonPath("$[0].title").value("Bid under review"));

        updateStatus(tender.getId(), bid.getId(), owner, "Accepted")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Accepted"));

        UserNotification accepted = notificationRepository
                .findByRecipientEmailOrderByCreatedAtDesc(bidder.getEmail()).get(0);
        assertEquals("Bid accepted", accepted.getTitle());
        assertEquals("Your bid for Status Tender has been accepted.", accepted.getMessage());
        assertEquals(tender.getId(), accepted.getTenderId());
        assertEquals(bid.getId(), accepted.getSubmissionId());
        assertEquals("Accepted", bidSubmissionRepository.findById(bid.getId()).orElseThrow().getStatus());
        mockMvc.perform(get("/api/bids/my").header("Authorization", bearer(bidder)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("Accepted"));

        User secondBidder = user("review-reject-bidder", "review-reject@example.com", "USER");
        BidSubmission rejectedBid = submission(tender, secondBidder.getUsername(), LocalDateTime.now().minusMinutes(1), false);
        updateStatus(tender.getId(), rejectedBid.getId(), owner, "Under Review")
                .andExpect(status().isOk());
        updateStatus(tender.getId(), rejectedBid.getId(), owner, "Rejected")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Rejected"));
        UserNotification rejected = notificationRepository
                .findByRecipientEmailOrderByCreatedAtDesc(secondBidder.getEmail()).get(0);
        assertEquals("Bid rejected", rejected.getTitle());
        assertEquals("Your bid for Status Tender has been rejected.", rejected.getMessage());
    }

    @Test
    void ownerCanDecideDirectlyFromSubmittedAndTerminalStatesCannotChange() throws Exception {
        User owner = user("direct-owner", "direct-owner@example.com", "USER");
        User bidder = user("direct-bidder", "direct-bidder@example.com", "USER");
        User secondBidder = user("second-direct-bidder", "second-direct-bidder@example.com", "USER");
        Tender tender = tender("Direct Decision Tender", "Delhi", owner.getEmail());
        BidSubmission acceptedBid = submission(tender, bidder.getEmail(), LocalDateTime.now(), false);
        BidSubmission rejectedBid = submission(tender, secondBidder.getEmail(), LocalDateTime.now().minusMinutes(1), false);

        updateStatus(tender.getId(), acceptedBid.getId(), owner, "Accepted")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Accepted"));
        updateStatus(tender.getId(), rejectedBid.getId(), owner, "Rejected")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Rejected"));

        updateStatus(tender.getId(), acceptedBid.getId(), owner, "Rejected")
                .andExpect(status().isConflict());
        updateStatus(tender.getId(), rejectedBid.getId(), owner, "Accepted")
                .andExpect(status().isConflict());
        updateStatus(tender.getId(), acceptedBid.getId(), owner, "Under Review")
                .andExpect(status().isConflict());
        assertEquals("Accepted", bidSubmissionRepository.findById(acceptedBid.getId()).orElseThrow().getStatus());
        assertEquals("Rejected", bidSubmissionRepository.findById(rejectedBid.getId()).orElseThrow().getStatus());
    }

    @Test
    void onlyTenderOwnerCanChangeBidStatusAndClientSuppliedOwnerIdentityIsIgnored() throws Exception {
        User owner = user("owner-only", "owner-only@example.com", "USER");
        User bidder = user("bidder-only", "bidder-only@example.com", "USER");
        User anotherBidder = user("another-bidder-only", "another-bidder-only@example.com", "USER");
        User otherUser = user("other-only", "other-only@example.com", "USER");
        User admin = user("admin-only", "admin-only@example.com", "ADMIN");
        Tender tender = tender("Owner Only Tender", "Surat", owner.getEmail());
        BidSubmission bid = submission(tender, bidder.getEmail(), LocalDateTime.now(), false);
        BidSubmission anotherBid = submission(tender, anotherBidder.getEmail(), LocalDateTime.now().minusMinutes(1), false);
        String forgedOwnerPayload = "{\"status\":\"Accepted\",\"ownerEmail\":\"" + owner.getEmail()
                + "\",\"username\":\"" + owner.getUsername() + "\",\"userId\":" + owner.getId() + "}";

        updateStatusWithBody(tender.getId(), bid.getId(), bidder, forgedOwnerPayload)
                .andExpect(status().isForbidden());
        updateStatus(tender.getId(), anotherBid.getId(), bidder, "Accepted")
                .andExpect(status().isForbidden());
        updateStatus(tender.getId(), bid.getId(), otherUser, "Accepted")
                .andExpect(status().isForbidden());
        updateStatus(tender.getId(), bid.getId(), admin, "Accepted")
                .andExpect(status().isForbidden());
        Tender adminOwnedTender = tender("Admin-Owned Tender", "Surat", admin.getEmail());
        BidSubmission adminOwnedBid = submission(adminOwnedTender, bidder.getEmail(), LocalDateTime.now(), false);
        updateStatus(adminOwnedTender.getId(), adminOwnedBid.getId(), admin, "Accepted")
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/tenders/{tenderId}/submissions/{submissionId}/status", tender.getId(), bid.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"Accepted\"}"))
                .andExpect(status().isForbidden());

        assertEquals("Submitted", bidSubmissionRepository.findById(bid.getId()).orElseThrow().getStatus());
        assertEquals("Submitted", bidSubmissionRepository.findById(anotherBid.getId()).orElseThrow().getStatus());
        assertEquals("Submitted", bidSubmissionRepository.findById(adminOwnedBid.getId()).orElseThrow().getStatus());
        assertEquals(0, notificationRepository.findByRecipientEmailOrderByCreatedAtDesc(bidder.getEmail()).size());
    }

    @Test
    void rejectsCrossTenderSubmissionIdWithoutChangingStatusOrNotifyingBidder() throws Exception {
        User ownerA = user("tender-a-owner", "tender-a-owner@example.com", "USER");
        User bidder = user("cross-tender-bidder", "cross-tender-bidder@example.com", "USER");
        Tender tenderA = tender("Tender A", "A", ownerA.getEmail());
        Tender tenderB = tender("Tender B", "B", "tender-b-owner@example.com");
        BidSubmission bidB = submission(tenderB, bidder.getEmail(), LocalDateTime.now(), false);

        updateStatus(tenderA.getId(), bidB.getId(), ownerA, "Accepted")
                .andExpect(status().isNotFound());

        assertEquals("Submitted", bidSubmissionRepository.findById(bidB.getId()).orElseThrow().getStatus());
        assertEquals(0, notificationRepository.findByRecipientEmailOrderByCreatedAtDesc(bidder.getEmail()).size());
    }

    @Test
    void rejectsUnknownStatusAndUnderReviewCannotReturnToSubmitted() throws Exception {
        User owner = user("transition-owner", "transition-owner@example.com", "USER");
        User bidder = user("transition-bidder", "transition-bidder@example.com", "USER");
        Tender tender = tender("Transition Tender", "Nashik", owner.getEmail());
        BidSubmission bid = submission(tender, bidder.getEmail(), LocalDateTime.now(), false);

        updateStatus(tender.getId(), bid.getId(), owner, "UNDER_REVIEW")
                .andExpect(status().isBadRequest());
        assertEquals("Submitted", bidSubmissionRepository.findById(bid.getId()).orElseThrow().getStatus());
        assertEquals(0, notificationRepository.findByRecipientEmailOrderByCreatedAtDesc(bidder.getEmail()).size());

        updateStatus(tender.getId(), bid.getId(), owner, "Under Review")
                .andExpect(status().isOk());
        updateStatus(tender.getId(), bid.getId(), owner, "Submitted")
                .andExpect(status().isConflict());
        assertEquals("Under Review", bidSubmissionRepository.findById(bid.getId()).orElseThrow().getStatus());
    }

    private User user(String username, String email, String role) {
        User user = new User();
        user.setName(username);
        user.setUsername(username);
        user.setEmail(email);
        user.setPassword("not-used-in-token-test");
        user.setRole(role);
        return userRepository.saveAndFlush(user);
    }

    private Tender tender(String title, String location, String ownerEmail) {
        Tender tender = new Tender();
        tender.setTitle(title);
        tender.setLocation(location);
        tender.setOwnerEmail(ownerEmail);
        tender.setStatus("PUBLISHED");
        tender.setSubmissionMode("PLATFORM");
        tender.setDeadline(LocalDate.now().plusDays(10));
        return tenderRepository.saveAndFlush(tender);
    }

    private BidSubmission submission(Tender tender, String supplierIdentity, LocalDateTime submittedAt, boolean withDocument) {
        BidSubmission bid = new BidSubmission();
        bid.setTender(tender);
        bid.setSupplierEmail(supplierIdentity);
        bid.setSupplierOrganization("Test Supplier Ltd");
        bid.setContactName("Test Contact");
        bid.setContactEmail("contact@example.com");
        bid.setAmountValue(275000L);
        bid.setProposal("Bid proposal");
        bid.setStatus("Submitted");
        bid.setSubmittedAt(submittedAt);

        if (withDocument) {
            BidDocument document = new BidDocument();
            document.setSubmission(bid);
            document.setFileName("proposal.pdf");
            document.setContentType("application/pdf");
            document.setContent("%PDF-1.7 test".getBytes());
            bid.getDocuments().add(document);
        }

        return bidSubmissionRepository.saveAndFlush(bid);
    }

    private String bearer(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    private ResultActions updateStatus(Long tenderId, Long submissionId, User actor, String status) throws Exception {
        return updateStatusWithBody(tenderId, submissionId, actor,
                "{\"status\":\"" + status + "\"}");
    }

    private ResultActions updateStatusWithBody(Long tenderId, Long submissionId, User actor, String body) throws Exception {
        return mockMvc.perform(put("/api/tenders/{tenderId}/submissions/{submissionId}/status", tenderId, submissionId)
                .header("Authorization", bearer(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
