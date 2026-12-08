package com.tender.intelligence.service;

import com.tender.intelligence.dto.TenderRequestDTO;
import com.tender.intelligence.dto.TenderResponseDTO;
import com.tender.intelligence.entity.Tender;
import com.tender.intelligence.exception.TenderNotFoundException;
import com.tender.intelligence.repository.TenderRepository;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

@Service
public class TenderService {

    private final TenderRepository tenderRepository;

    public TenderService(TenderRepository tenderRepository) {
        this.tenderRepository = tenderRepository;
    }

   public List<TenderResponseDTO> getTenders() {

    return tenderRepository.findAll()
            .stream()
            .map(this::convertToDTO)
            .toList();
}
public List<TenderResponseDTO> getTendersByLocation(String location) {

    return tenderRepository.findByLocation(location)
            .stream()
            .map(this::convertToDTO)
            .toList();
}
public List<TenderResponseDTO> getTendersByLocationAndMinBudget(
        String location,
        Double minBudget) {

    return tenderRepository
            .findByLocationAndBudgetGreaterThanEqual(location, minBudget)
            .stream()
            .map(this::convertToDTO)
            .toList();
}

   public TenderResponseDTO createTender(TenderRequestDTO request) {

    Tender tender = new Tender();

    tender.setTitle(request.getTitle());
    tender.setLocation(request.getLocation());
    tender.setBudget(request.getBudget());

    Tender savedTender = tenderRepository.save(tender);

    return convertToDTO(savedTender);
}
   public TenderResponseDTO getTenderById(Long id) {

    Tender tender = tenderRepository.findById(id)
            .orElseThrow(() ->
                    new TenderNotFoundException(
                            "Tender with id " + id + " not found"
                    )
            );

    return convertToDTO(tender);
}
public void deleteTender(Long id) {
    tenderRepository.deleteById(id);
}
private TenderResponseDTO convertToDTO(Tender tender) {

    return new TenderResponseDTO(
            tender.getId(),
            tender.getTitle(),
            tender.getLocation(),
            tender.getBudget()
    );
}
public TenderResponseDTO updateTender(
        Long id,
        TenderRequestDTO request) {

    Tender existingTender = tenderRepository.findById(id).orElse(null);

    if (existingTender == null) {
        return null;
    }

    existingTender.setTitle(request.getTitle());
    existingTender.setLocation(request.getLocation());
    existingTender.setBudget(request.getBudget());

    Tender savedTender = tenderRepository.save(existingTender);

    return convertToDTO(savedTender);
}
public List<TenderResponseDTO> getTendersSortedByBudget() {

    return tenderRepository
            .findAll(Sort.by("budget").descending())
            .stream()
            .map(this::convertToDTO)
            .toList();
}
public List<TenderResponseDTO> getTendersSorted(
        String sort,
        String direction) {

    Sort.Direction sortDirection =
            direction.equalsIgnoreCase("asc")
                    ? Sort.Direction.ASC
                    : Sort.Direction.DESC;

    Sort sorting = Sort.by(sortDirection, sort);

    return tenderRepository
            .findAll(sorting)
            .stream()
            .map(this::convertToDTO)
            .toList();
}
public Page<TenderResponseDTO> getTendersPaginated(Pageable pageable) {

    return tenderRepository
            .findAll(pageable)
            .map(this::convertToDTO);
}
public Page<TenderResponseDTO> getTenders(Pageable pageable) {

    return tenderRepository
            .findAll(pageable)
            .map(this::convertToDTO);
}
    
}