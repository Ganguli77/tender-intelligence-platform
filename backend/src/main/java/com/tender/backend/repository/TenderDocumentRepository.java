package com.tender.backend.repository;

import com.tender.backend.model.TenderDocument;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TenderDocumentRepository extends JpaRepository<TenderDocument, Long> {
    List<TenderDocument> findByTender_IdOrderByUploadedAtDesc(Long tenderId);
}
