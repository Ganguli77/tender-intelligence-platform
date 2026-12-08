package com.tender.intelligence.controller;
import org.springframework.http.ResponseEntity;
import com.tender.intelligence.entity.Tender;
import com.tender.intelligence.service.TenderService;
import com.tender.intelligence.dto.TenderRequestDTO;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import com.tender.intelligence.dto.TenderResponseDTO;

import java.util.List;

@RestController
public class TenderController {

    private final TenderService tenderService;

    public TenderController(TenderService tenderService) {
        this.tenderService = tenderService;
    }

  @GetMapping("/api/tenders")
public Page<TenderResponseDTO> getTenders(
        Pageable pageable) {

    return tenderService.getTenders(pageable);
}

@PostMapping("/api/tenders")
public ResponseEntity<TenderResponseDTO> createTender(
        @RequestBody @Valid TenderRequestDTO request) {

    TenderResponseDTO createdTender = tenderService.createTender(request);

    return ResponseEntity
            .status(201)
            .body(createdTender);
}
 @GetMapping("/api/tenders/{id}")
public ResponseEntity<TenderResponseDTO> getTenderById(@PathVariable Long id) {

    TenderResponseDTO tender = tenderService.getTenderById(id);

    return ResponseEntity.ok(tender);
}

@DeleteMapping("/api/tenders/{id}")
public ResponseEntity<Void> deleteTender(@PathVariable Long id) {

    tenderService.deleteTender(id);

    return ResponseEntity.noContent().build();
}
@GetMapping("/api/tenders/search")
public List<TenderResponseDTO> getTendersByLocation(
        @RequestParam String location) {

    return tenderService.getTendersByLocation(location);
}
@GetMapping("/api/tenders/search/filter")
public List<TenderResponseDTO> getTendersByLocationAndMinBudget(
        @RequestParam String location,
        @RequestParam Double minBudget) {

    return tenderService.getTendersByLocationAndMinBudget(
            location,
            minBudget
    );
}
@PutMapping("/api/tenders/{id}")
public ResponseEntity<TenderResponseDTO> updateTender(
        @PathVariable Long id,
        @RequestBody @Valid TenderRequestDTO request) {

    TenderResponseDTO result = tenderService.updateTender(id, request);

    if (result == null) {
        return ResponseEntity.notFound().build();
    }

    return ResponseEntity.ok(result);
}
@GetMapping("/api/tenders/sorted")
public List<TenderResponseDTO> getTendersSortedByBudget() {

    return tenderService.getTendersSortedByBudget();
}
@GetMapping("/api/tenders/sort")
public List<TenderResponseDTO> getTendersSorted(
        @RequestParam String sort,
        @RequestParam String direction) {

    return tenderService.getTendersSorted(sort, direction);
}
@GetMapping("/api/tenders/page")
public Page<TenderResponseDTO> getTendersPaginated(
        Pageable pageable) {

    return tenderService.getTendersPaginated(pageable);
}

}