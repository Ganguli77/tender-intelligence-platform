package com.tender.backend.controller;

import com.tender.backend.dto.AIAnalysisResponse;
import com.tender.backend.config.AIConfig;
import com.tender.backend.model.AIAnalysis;
import com.tender.backend.service.AITenderService;
import com.tender.backend.service.AITenderService.DashboardInsights;
import com.tender.backend.model.Tender;
import com.tender.backend.repository.TenderRepository;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
public class AIController {

    private final AITenderService aiTenderService;
    private final AIConfig aiConfig;
    private final TenderRepository tenderRepository;

    public AIController(AITenderService aiTenderService, AIConfig aiConfig, TenderRepository tenderRepository) {
        this.aiTenderService = aiTenderService;
        this.aiConfig = aiConfig;
        this.tenderRepository = tenderRepository;
    }

    @GetMapping("/dashboard")
    public DashboardInsights getDashboardInsights() {
        return aiTenderService.getDashboardInsights();
    }

    @GetMapping("/status")
    public Map<String, Object> getAiStatus() {
        return Map.of(
                "provider", aiConfig.provider(),
                "activeModel", aiConfig.activeModel(),
                "configured", aiConfig.hasActiveApiKey(),
                "openAiKeyPresent", !aiConfig.openAiApiKey().isBlank(),
                "geminiApiKeyPresent", !aiConfig.geminiApiKey().isBlank(),
                "openRouterApiKeyPresent", aiConfig.hasOpenRouterApiKey(),
                "geminiProjectPresent", !aiConfig.geminiProjectId().isBlank()
        );
    }

    @GetMapping("/{tenderId}")
    public ResponseEntity<AIAnalysisResponse> getTenderAnalysis(@PathVariable Long tenderId, Authentication authentication) {
        requireTenderVisibleToAI(tenderId, authentication);
        AIAnalysis analysis = aiTenderService.getAnalysis(tenderId);
        if (analysis == null || Boolean.TRUE.equals(analysis.getFallbackUsed())) {
            analysis = aiTenderService.analyzeTender(tenderId);
        }
        return ResponseEntity.ok(AIAnalysisResponse.from(analysis));
    }

    @PostMapping("/analyze/{tenderId}")
    public ResponseEntity<AIAnalysisResponse> analyzeTender(@PathVariable Long tenderId, Authentication authentication) {
        requireTenderVisibleToAI(tenderId, authentication);
        return ResponseEntity.ok(AIAnalysisResponse.from(aiTenderService.analyzeTender(tenderId)));
    }

    @GetMapping("/tenders/{tenderId}")
    public ResponseEntity<AIAnalysisResponse> getTenderAnalysisLegacy(@PathVariable Long tenderId, Authentication authentication) {
        return getTenderAnalysis(tenderId, authentication);
    }

    @PostMapping("/tenders/{tenderId}/analyze")
    public ResponseEntity<AIAnalysisResponse> analyzeTenderLegacy(@PathVariable Long tenderId, Authentication authentication) {
        return analyzeTender(tenderId, authentication);
    }

    @GetMapping("/analyses")
    @PreAuthorize("hasRole('ADMIN')")
    public List<AIAnalysisResponse> getAllAnalyses() {
        return aiTenderService.getAllAnalyses().stream()
                .map(AIAnalysisResponse::from)
                .toList();
    }

    private void requireTenderVisibleToAI(Long tenderId, Authentication authentication) {
        Tender tender = tenderRepository.findById(tenderId)
                .orElseThrow(() -> new IllegalArgumentException("Tender not found."));
        if (!"DRAFT".equalsIgnoreCase(tender.getStatus() == null ? "" : tender.getStatus())) {
            return;
        }
        boolean isAdmin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        boolean isOwner = authentication != null
                && tender.getOwnerEmail() != null
                && tender.getOwnerEmail().equalsIgnoreCase(authentication.getName());
        if (!isAdmin && !isOwner) {
            throw new IllegalArgumentException("You cannot access this tender draft.");
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", ex.getMessage()));
    }
}
