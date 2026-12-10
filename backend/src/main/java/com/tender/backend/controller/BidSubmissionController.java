package com.tender.backend.controller;

import com.tender.backend.dto.MyBidResponse;
import com.tender.backend.service.BidSubmissionService;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/bids")
public class BidSubmissionController {

    private final BidSubmissionService bidSubmissionService;

    public BidSubmissionController(BidSubmissionService bidSubmissionService) {
        this.bidSubmissionService = bidSubmissionService;
    }

    @GetMapping("/my")
    public List<MyBidResponse> getMyBids(Authentication authentication) {
        return bidSubmissionService.getMyBids(authentication);
    }
}
