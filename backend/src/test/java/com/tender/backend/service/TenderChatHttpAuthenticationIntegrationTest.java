package com.tender.backend.service;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tender.backend.model.AIAnalysis;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.repository.AIAnalysisRepository;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserRepository;
import com.tender.backend.security.JwtService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@AutoConfigureMockMvc
@SpringBootTest
@Transactional
class TenderChatHttpAuthenticationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthService authService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AIAnalysisRepository aiAnalysisRepository;

    @Autowired
    private TenderRepository tenderRepository;

    @MockitoBean
    private AIService aiService;

    @Test
    void loggedInJwtIdAuthenticatesChatPostAndHistoryThroughHttpFilters() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String email = "chat-user-" + suffix + "@example.com";
        String password = "ChatPass123!";
        User registration = new User();
        registration.setName("Chat Integration User " + suffix);
        registration.setEmail(email);
        registration.setUsername("chat-user-" + suffix);
        registration.setPassword(password);
        authService.register(registration);

        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", email,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode loginResponse = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        String token = loginResponse.path("token").asText();
        User user = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        Long tokenUserId = ((Number) jwtService.parseClaims(token).get("id")).longValue();
        org.junit.jupiter.api.Assertions.assertEquals(user.getId(), tokenUserId);

        user.setEmail("updated-" + suffix + "@example.com");
        userRepository.saveAndFlush(user);

        Tender tender = new Tender();
        tender.setTitle("Chat integration tender");
        tender.setDescription("Integration test tender details");
        tender = tenderRepository.saveAndFlush(tender);

        String question = "What documents are required?";
        String answer = "The tender requires a signed proposal and company registration.";
        when(aiService.askQuestion(any(Tender.class), eq(question), anyList())).thenReturn(answer);
        when(aiService.askQuestionWithMetadata(any(Tender.class), eq(question), anyList()))
                .thenReturn(new AIService.ChatAnswer(answer, "gemini", false));
        when(aiService.provider()).thenReturn("gemini");

        mockMvc.perform(post("/api/ai/chat/{tenderId}", tender.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", question))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("assistant"))
                .andExpect(jsonPath("$.message").value(answer))
                .andExpect(jsonPath("$.provider").value("gemini"))
                .andExpect(jsonPath("$.fallbackUsed").value(false));

        mockMvc.perform(get("/api/ai/chat/{tenderId}/history", tender.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].role").value("user"))
                .andExpect(jsonPath("$[0].message").value(question))
                .andExpect(jsonPath("$[1].role").value("assistant"))
                .andExpect(jsonPath("$[1].message").value(answer));

        AIService.ProviderAnalysis providerAnalysis = new AIService.ProviderAnalysis(
                "Integration test summary",
                82,
                "Low",
                List.of("Registered supplier"),
                List.of("Signed proposal", "Company registration"),
                List.of("Short submission window"),
                List.of("Confirm eligibility"),
                "Prepare a complete bid",
                76,
                List.of("Submission deadline"),
                "{\"summary\":\"Integration test summary\"}"
        );
        when(aiService.analyzeTender(any(Tender.class))).thenReturn(providerAnalysis);

        mockMvc.perform(post("/api/ai/analyze/{tenderId}", tender.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Integration test summary"))
                .andExpect(jsonPath("$.opportunityScore").value(82))
                .andExpect(jsonPath("$.riskLevel").value("Low"))
                .andExpect(jsonPath("$.eligibilityRequirements[0]").value("Registered supplier"))
                .andExpect(jsonPath("$.requiredDocuments", hasSize(2)))
                .andExpect(jsonPath("$.provider").value("gemini"))
                .andExpect(jsonPath("$.fallbackUsed").value(false));

        AIAnalysis savedAnalysis = aiAnalysisRepository.findByTenderId(tender.getId()).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals("Integration test summary", savedAnalysis.getSummary());
        org.junit.jupiter.api.Assertions.assertEquals(82, savedAnalysis.getOpportunityScore());
        org.junit.jupiter.api.Assertions.assertEquals(List.of("Signed proposal", "Company registration"), savedAnalysis.getRequiredDocuments());
    }
}
