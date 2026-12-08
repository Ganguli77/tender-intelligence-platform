package com.tender.intelligence.repository;

import com.tender.intelligence.entity.Tender;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TenderRepository extends JpaRepository<Tender, Long> {

    List<Tender> findByLocation(String location);
    List<Tender> findByLocationAndBudgetGreaterThanEqual(
        String location,
        Double budget
);
}