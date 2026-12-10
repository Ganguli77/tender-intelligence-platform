package com.tender.backend.repository;

import com.tender.backend.model.BidPermissionRequest;
import com.tender.backend.model.BidPermissionRequest.Status;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BidPermissionRequestRepository extends JpaRepository<BidPermissionRequest, Long> {
    @EntityGraph(attributePaths = {"tender", "requester", "reviewedBy"})
    List<BidPermissionRequest> findByTender_IdOrderByRequestedAtDescIdDesc(Long tenderId);

    @EntityGraph(attributePaths = {"tender", "requester", "reviewedBy"})
    Optional<BidPermissionRequest> findFirstByTender_IdAndRequester_IdOrderByRequestedAtDescIdDesc(
            Long tenderId,
            Long requesterId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<BidPermissionRequest> findByTender_IdAndRequester_IdAndStatusIn(
            Long tenderId,
            Long requesterId,
            Collection<Status> statuses
    );

    boolean existsByTender_IdAndRequester_IdAndStatus(Long tenderId, Long requesterId, Status status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from BidPermissionRequest request where request.id = :requestId")
    Optional<BidPermissionRequest> findLockedById(@Param("requestId") Long requestId);
}
