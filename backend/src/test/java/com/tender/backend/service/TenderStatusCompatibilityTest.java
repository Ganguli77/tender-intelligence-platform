package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tender.backend.model.Tender;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class TenderStatusCompatibilityTest {

    @Test
    void historicalPublicStatusesRemainPublic() {
        for (String status : new String[]{null, "Open", "Active", "Published"}) {
            Tender tender = new Tender();
            tender.setStatus(status);
            tender.setDeadline(LocalDate.now().plusDays(5));
            assertTrue(TenderService.isPubliclyPublishable(tender), "Status should remain public: " + status);
        }
    }

    @Test
    void draftClosedAndExpiredTendersAreNotPublic() {
        Tender draft = new Tender();
        draft.setStatus("DRAFT");
        draft.setDeadline(LocalDate.now().plusDays(5));
        assertFalse(TenderService.isPubliclyPublishable(draft));

        Tender closed = new Tender();
        closed.setStatus("Closed");
        closed.setDeadline(LocalDate.now().plusDays(5));
        assertFalse(TenderService.isPubliclyPublishable(closed));

        Tender expired = new Tender();
        expired.setStatus("Open");
        expired.setDeadline(LocalDate.now().minusDays(1));
        assertFalse(TenderService.isPubliclyPublishable(expired));
    }
}
