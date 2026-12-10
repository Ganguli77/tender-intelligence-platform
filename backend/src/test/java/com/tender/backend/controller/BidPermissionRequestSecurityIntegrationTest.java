package com.tender.backend.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@SpringBootTest
class BidPermissionRequestSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void currentUserAndManagerRequestListsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/tenders/1/bid-permission"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/tenders/1/bid-permission-requests"))
                .andExpect(status().isForbidden());
    }
}
