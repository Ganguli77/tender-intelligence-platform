package com.tender.backend.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tender.backend.model.BidDocument;
import com.tender.backend.model.BidSubmission;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.repository.BidSubmissionRepository;
import com.tender.backend.repository.TenderRepository;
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
}
