package com.tender.intelligence.dto;

public class TenderResponseDTO {

    private Long id;
    private String title;
    private String location;
    private Double budget;

    public TenderResponseDTO(
            Long id,
            String title,
            String location,
            Double budget) {

        this.id = id;
        this.title = title;
        this.location = location;
        this.budget = budget;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getLocation() {
        return location;
    }

    public Double getBudget() {
        return budget;
    }
}