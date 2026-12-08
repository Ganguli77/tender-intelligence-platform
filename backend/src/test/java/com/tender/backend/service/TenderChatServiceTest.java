package com.tender.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tender.backend.dto.ChatRequest;
import com.tender.backend.model.AIConversation;
import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.repository.AIConversationRepository;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserRepository;
import com.tender.backend.service.TenderAiSummaryService.AiTenderSummary;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

class TenderChatServiceTest {

    private final TenderRepository tenderRepository = org.mockito.Mockito.mock(TenderRepository.class);
    private final UserRepository userRepository = org.mockito.Mockito.mock(UserRepository.class);
    private final AIConversationRepository conversationRepository =
            org.mockito.Mockito.mock(AIConversationRepository.class);
    private final AIService aiService = org.mockito.Mockito.mock(AIService.class);
    private final TenderAiSummaryService tenderAiSummaryService =
            org.mockito.Mockito.mock(TenderAiSummaryService.class);
    private final TenderChatService service = new TenderChatService(
            tenderRepository,
            userRepository,
            conversationRepository,
            aiService,
            tenderAiSummaryService
    );

    @BeforeEach
    void setUp() {
        when(tenderRepository.findById(22L)).thenReturn(Optional.of(new Tender()));
        when(conversationRepository.findByTenderIdAndUserIdOrderByCreatedAtAsc(eq(22L), any()))
                .thenReturn(List.of());
        when(conversationRepository.save(any(AIConversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(aiService.askQuestion(any(Tender.class), eq("Question"), anyList())).thenReturn("Answer");
        when(aiService.askQuestionWithMetadata(any(Tender.class), eq("Question"), anyList()))
                .thenReturn(new AIService.ChatAnswer("Answer", "gemini", false));
        when(aiService.provider()).thenReturn("gemini");
    }

    @Test
    void chatFindsUserByJwtIdBeforeSubject() {
        User user = new User();
        user.setId(42L);
        Authentication authentication = authentication("user@example.com", Map.of("id", 42L));
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));

        service.chat(22L, new ChatRequest("Question"), authentication);

        verify(userRepository).findById(42L);
        verify(userRepository, never()).findByIdentifier(any());
        verify(conversationRepository).findByTenderIdAndUserIdOrderByCreatedAtAsc(22L, 42L);
        verify(aiService).askQuestionWithMetadata(any(Tender.class), eq("Question"), anyList());
    }

    @Test
    void persistsActualOpenRouterFallbackMetadata() {
        User user = new User();
        user.setId(45L);
        when(userRepository.findById(45L)).thenReturn(Optional.of(user));
        when(aiService.askQuestionWithMetadata(any(Tender.class), eq("Question"), anyList()))
                .thenReturn(new AIService.ChatAnswer("Answer", "openrouter", true));

        service.chat(22L, new ChatRequest("Question"), authentication("user@example.com", Map.of("id", 45L)));

        org.mockito.ArgumentCaptor<AIConversation> saved = org.mockito.ArgumentCaptor.forClass(AIConversation.class);
        verify(conversationRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        AIConversation assistant = saved.getAllValues().get(1);
        assertEquals("openrouter", assistant.getProvider());
        assertEquals(true, assistant.getFallbackUsed());
    }

    @Test
    void fallbackReplyIsTransparentWithoutExposingProviderErrors() {
        User user = new User();
        user.setId(46L);
        when(userRepository.findById(46L)).thenReturn(Optional.of(user));
        when(aiService.askQuestionWithMetadata(any(Tender.class), eq("Question"), anyList()))
                .thenThrow(new AIService.AIProviderException("Sensitive provider detail"));
        when(tenderAiSummaryService.summarize(any(Tender.class))).thenReturn(new AiTenderSummary(
                "Tender",
                "Buyer",
                "General",
                null,
                "Tender summary",
                60,
                "Unknown",
                "Unknown",
                null,
                "Ideal bidder",
                "Win strategy",
                "Scope",
                "No deadline is listed.",
                "Eligibility",
                List.of(),
                List.of(),
                List.of(),
                "Review before bidding.",
                "Why",
                List.of()
        ));

        service.chat(22L, new ChatRequest("Question"), authentication("user@example.com", Map.of("id", 46L)));

        org.mockito.ArgumentCaptor<AIConversation> saved = org.mockito.ArgumentCaptor.forClass(AIConversation.class);
        verify(conversationRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        AIConversation assistant = saved.getAllValues().get(1);
        assertEquals("deterministic", assistant.getProvider());
        assertTrue(assistant.getFallbackUsed());
        assertTrue(assistant.getMessage().startsWith(
                "Live AI is currently unavailable. This rules-based response uses the tender information available."
        ));
        assertFalse(assistant.getMessage().contains("Sensitive provider detail"));
    }

    @Test
    void chatFallsBackToSubjectWhenJwtIdIsMissing() {
        User user = new User();
        user.setId(43L);
        Authentication authentication = authentication("user@example.com", Map.of("role", "USER"));
        when(userRepository.findByIdentifier("user@example.com")).thenReturn(Optional.of(user));

        service.chat(22L, new ChatRequest("Question"), authentication);

        verify(userRepository, never()).findById(any());
        verify(userRepository).findByIdentifier("user@example.com");
        verify(conversationRepository).findByTenderIdAndUserIdOrderByCreatedAtAsc(22L, 43L);
    }

    @Test
    void chatFallsBackToSubjectWhenJwtIdDoesNotExist() {
        User user = new User();
        user.setId(44L);
        Authentication authentication = authentication("user@example.com", Map.of("id", 999L));
        when(userRepository.findById(999L)).thenReturn(Optional.empty());
        when(userRepository.findByIdentifier("user@example.com")).thenReturn(Optional.of(user));

        service.chat(22L, new ChatRequest("Question"), authentication);

        verify(userRepository).findById(999L);
        verify(userRepository).findByIdentifier("user@example.com");
        verify(conversationRepository).findByTenderIdAndUserIdOrderByCreatedAtAsc(22L, 44L);
    }

    @Test
    void chatPreservesRequiredUserErrorWhenAuthenticationIsMissing() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.chat(22L, new ChatRequest("Question"), null)
        );

        assertEquals("Authenticated user is required.", exception.getMessage());
    }

    @Test
    void chatPreservesNotFoundErrorWhenIdAndSubjectDoNotResolve() {
        Authentication authentication = authentication("missing@example.com", Map.of("id", 999L));
        when(userRepository.findById(999L)).thenReturn(Optional.empty());
        when(userRepository.findByIdentifier("missing@example.com")).thenReturn(Optional.empty());

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.chat(22L, new ChatRequest("Question"), authentication)
        );

        assertEquals("Authenticated user was not found.", exception.getMessage());
    }

    private Authentication authentication(String subject, Object details) {
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(subject, null, List.of());
        authentication.setDetails(details);
        return authentication;
    }
}
