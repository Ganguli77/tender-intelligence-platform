package com.tender.backend.repository;

import com.tender.backend.model.Tender;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TenderRepository extends JpaRepository<Tender, Long>, JpaSpecificationExecutor<Tender> {
	List<Tender> findByOwnerEmailOrderByPublishedDateDesc(String ownerEmail);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select tender from Tender tender where tender.id = :tenderId")
	Optional<Tender> findLockedById(@Param("tenderId") Long tenderId);
}
