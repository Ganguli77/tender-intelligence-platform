package com.tender.backend.repository;

import com.tender.backend.model.BidSubmission;
import java.util.List;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BidSubmissionRepository extends JpaRepository<BidSubmission, Long> {
    List<BidSubmission> findByTender_IdOrderBySubmittedAtDesc(Long tenderId);
    Optional<BidSubmission> findByTender_IdAndSupplierEmail(Long tenderId, String supplierEmail);

    @Query("""
            select distinct submission
            from BidSubmission submission
            join fetch submission.tender tender
            left join fetch submission.documents document
            where lower(submission.supplierEmail) in :supplierIdentities
            order by submission.submittedAt desc, submission.id desc
            """)
    List<BidSubmission> findBySupplierIdentitiesWithTenderAndDocuments(
            @Param("supplierIdentities") Collection<String> supplierIdentities
    );
}
