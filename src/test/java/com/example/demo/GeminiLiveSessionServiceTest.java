package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.GeminiLiveSessionService;
import com.example.demo.Bussiness.GoogleAuthTokenClient;
import com.example.demo.Bussiness.LiveChatProperties;
import com.example.demo.DTOs.LiveSessionRequest;
import com.example.demo.DTOs.LiveSessionResponse;
import com.example.demo.DataAccess.ChatMessageRepository;
import com.example.demo.DataAccess.ConversationRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.ChatMessage;
import com.example.demo.Entities.Conversation;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.Role;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.GlobalExceptionHandler;
import com.example.demo.ExceptionHandling.RateLimitExceededException;
import com.example.demo.ExceptionHandling.UpstreamAiException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GeminiLiveSessionServiceTest {

    @Mock
    private GoogleAuthTokenClient googleAuthTokenClient;
    @Mock
    private ConversationRepository conversationRepository;
    @Mock
    private ChatMessageRepository chatMessageRepository;
    @Mock
    private PageRepository pageRepository;
    @Mock
    private SecurityContextUtil securityContextUtil;

    private LiveChatProperties properties;
    private GeminiLiveSessionService liveSessionService;
    private User user;

    @BeforeEach
    void setUp() {
        properties = new LiveChatProperties();
        properties.setEnabled(true);
        properties.setModel("gemini-4-live");
        properties.setDefaultVoice("Puck");
        properties.setMaxSessionsPerMinute(2);

        liveSessionService = new GeminiLiveSessionService(
                properties,
                googleAuthTokenClient,
                conversationRepository,
                chatMessageRepository,
                pageRepository,
                securityContextUtil,
                "test-gemini-api-key"
        );

        user = new User("Mirza", "German", "mirza@test.com", "pw");
        user.setId(7L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void createLiveSessionBuildsLockedSetupWithSharedPersonaAndSelectedNotes() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);

        Conversation savedConv = new Conversation(user, "Sesli Sohbet");
        savedConv.setId(101L);
        when(conversationRepository.save(any(Conversation.class))).thenReturn(savedConv);

        Page selectedNote = new Page("Vize Tarihleri", "Veritabanı vizesi 24 Kasım Salı günü.");
        selectedNote.setId(15L);
        selectedNote.setUser(user);
        when(pageRepository.findAllAuthorizedWithAttachments(any(), eq(7L))).thenReturn(List.of(selectedNote));
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(eq(101L), any(Pageable.class)))
                .thenReturn(List.of());
        when(googleAuthTokenClient.createEphemeralToken(eq("test-gemini-api-key"), any()))
                .thenReturn("auth_tokens/ephemeral-xyz");

        LiveSessionResponse res = liveSessionService.createLiveSession(
                new LiveSessionRequest(null, List.of(15L), "Kore")
        );

        assertEquals(101L, res.conversationId());
        assertEquals("auth_tokens/ephemeral-xyz", res.ephemeralToken());
        assertEquals("gemini-4-live", res.model());
        assertTrue(res.initialHistory().isEmpty());

        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(googleAuthTokenClient).createEphemeralToken(eq("test-gemini-api-key"), payloadCaptor.capture());

        Map<String, Object> payload = payloadCaptor.getValue();
        assertEquals(1, payload.get("uses"));

        Map<String, Object> setup = (Map<String, Object>) payload.get("bidiGenerateContentSetup");
        assertEquals("models/gemini-4-live", setup.get("model"));
        assertFalse(setup.containsKey("historyConfig"), "Geçmiş boşsa historyConfig kilitlenmemeli");
        assertNotNull(setup.get("inputAudioTranscription"));
        assertNotNull(setup.get("outputAudioTranscription"));

        Map<String, Object> sysInst = (Map<String, Object>) setup.get("systemInstruction");
        List<Map<String, Object>> parts = (List<Map<String, Object>>) sysInst.get("parts");
        String systemPromptText = (String) parts.get(0).get("text");
        assertTrue(systemPromptText.contains("not kankasısın"), "Yazılı asistandaki kullanıcı kişiliğini miras almalı");
        assertTrue(systemPromptText.contains("Vize Tarihleri"));
        assertTrue(systemPromptText.contains("Veritabanı vizesi 24 Kasım"));
        assertTrue(systemPromptText.contains("search_notes"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void existingConversationReversesHistoryToChronologicalAndEnablesHistoryConfig() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);

        Conversation existing = new Conversation(user, "Önceki Sohbet");
        existing.setId(55L);
        when(conversationRepository.findByIdAndUserId(55L, 7L)).thenReturn(Optional.of(existing));

        // Repository DESC döner (en yeni mesaj ilk sırada)
        ChatMessage newestAssistant = new ChatMessage(Role.ASSISTANT, "Tabii, 24 Kasım'da sınavın var.", existing);
        ChatMessage olderUser = new ChatMessage(Role.USER, "Sınavım ne zamandı?", existing);
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(eq(55L), any(Pageable.class)))
                .thenReturn(List.of(newestAssistant, olderUser));
        when(googleAuthTokenClient.createEphemeralToken(eq("test-gemini-api-key"), any()))
                .thenReturn("auth_tokens/ephemeral-resume");

        LiveSessionResponse res = liveSessionService.createLiveSession(
                new LiveSessionRequest(55L, List.of(), null)
        );

        assertEquals(2, res.initialHistory().size());
        assertEquals("user", res.initialHistory().get(0).role());
        assertEquals("Sınavım ne zamandı?", res.initialHistory().get(0).text());
        assertEquals("model", res.initialHistory().get(1).role());
        assertEquals("Tabii, 24 Kasım'da sınavın var.", res.initialHistory().get(1).text());

        ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
        verify(googleAuthTokenClient).createEphemeralToken(eq("test-gemini-api-key"), payloadCaptor.capture());
        Map<String, Object> setup = (Map<String, Object>) payloadCaptor.getValue().get("bidiGenerateContentSetup");
        Map<String, Object> historyConfig = (Map<String, Object>) setup.get("historyConfig");
        assertEquals(Boolean.TRUE, historyConfig.get("initialHistoryInClientContent"));
    }

    @Test
    void unauthorizedConversationOrPageThrowsSecurityException() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(conversationRepository.findByIdAndUserId(999L, 7L)).thenReturn(Optional.empty());

        assertThrows(SecurityException.class,
                () -> liveSessionService.createLiveSession(new LiveSessionRequest(999L, List.of(), null)));

        Conversation ownConv = new Conversation(user, "Sohbet");
        ownConv.setId(12L);
        when(conversationRepository.findByIdAndUserId(12L, 7L)).thenReturn(Optional.of(ownConv));
        when(pageRepository.findAllAuthorizedWithAttachments(any(), eq(7L))).thenReturn(List.of());

        assertThrows(SecurityException.class,
                () -> liveSessionService.createLiveSession(new LiveSessionRequest(12L, List.of(888L), null)));
    }

    @Test
    void exceedingMaxSessionsPerMinuteThrowsRateLimitExceeded() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        Conversation conv = new Conversation(user, "Sesli Sohbet");
        conv.setId(1L);
        when(conversationRepository.save(any(Conversation.class))).thenReturn(conv);
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(eq(1L), any(Pageable.class)))
                .thenReturn(List.of());
        when(googleAuthTokenClient.createEphemeralToken(any(), any())).thenReturn("auth_tokens/t1");

        // maxSessionsPerMinute = 2
        liveSessionService.createLiveSession(null);
        liveSessionService.createLiveSession(null);

        assertThrows(RateLimitExceededException.class, () -> liveSessionService.createLiveSession(null));
    }

    @Test
    void globalExceptionHandlerMaps429And502Cleanly() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        ServletWebRequest req = new ServletWebRequest(new MockHttpServletRequest("POST", "/api/chat/live/session"));

        var res429 = handler.handleRateLimitExceededException(new RateLimitExceededException("Limit doldu"), req);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, res429.getStatusCode());
        assertEquals(429, res429.getBody().get("status"));

        var res502 = handler.handleUpstreamAiException(new UpstreamAiException("Google hatası"), req);
        assertEquals(HttpStatus.BAD_GATEWAY, res502.getStatusCode());
        assertEquals(502, res502.getBody().get("status"));
    }
}
