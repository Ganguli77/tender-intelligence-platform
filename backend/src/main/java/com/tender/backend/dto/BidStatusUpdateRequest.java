package com.tender.backend.dto;

import jakarta.validation.constraints.NotBlank;

public record BidStatusUpdateRequest(@NotBlank String status) {
}
