package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.ChatService;
import com.example.demo.Bussiness.IAiService;
import com.example.demo.DTOs.ChatContext;
import com.example.demo.DTOs.ChatResponse;
import com.example.demo.DTOs.RetrievedChunk;
import com.example.demo.DataAccess.ChatMessageRepository;
import com.example.demo.DataAccess.ConversationRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Attachment;
import com.example.demo.Entities.ChatMessage;
import com.example.demo.Entities.Conversation;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.Role;
import com.example.demo.Entities.User;
import com.example.demo.Rag.RagRetrievalService;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private PageRepository pageRepository;
    @Mock
    private IAiService aiService;
    @Mock
    private ConversationRepository conversationRepository;
    @Mock
    private ChatMessageRepository chatMessageRepository;
    @Mock
    private SecurityContextUtil securityContextUtil;
    @Mock
    private RagRetrievalService ragRetrievalService;

    private ChatService chatService;
    private User user;

    @BeforeEach
    void setUp() {
        chatService = new ChatService(
                pageRepository, aiService, conversationRepository,
                chatMessageRepository, securityContextUtil, ragRetrievalService);
        user = new User("Ali", "Yilmaz", "ali@test.com", "hashed");
        user.setId(1L);
    }

    @Test
    void newConversationCombinesSelectedNotesAndComplementaryRagChunks() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(conversationRepository.save(any(Conversation.class))).thenAnswer(inv -> {
            Conversation c = inv.getArgument(0);
            c.setId(42L);
            return c;
        });

        Page p1 = new Page("Not 1", "İçerik 1");
        p1.setId(10L);
        p1.addAttachment(new Attachment("rapor.pdf", "https://example.com/rapor.pdf", "application/pdf", 120L));

        Page p2 = new Page("Not 2", "İçerik 2");
        p2.setId(20L);

        when(pageRepository.findAllAuthorizedWithAttachments(eq(Set.of(10L, 20L)), eq(1L)))
                .thenReturn(List.of(p1, p2));
        when(ragRetrievalService.retrieveRelevantChunks(eq(1L), eq("Özetle"), eq(Set.of(10L, 20L))))
                .thenReturn(List.of(new RetrievedChunk(30L, "Grup Notu 3", 0, "Ek RAG bilgisi", 0.84)));
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(eq(42L), any()))
                .thenReturn(Collections.emptyList());
        when(aiService.generateResponse(any(ChatContext.class)))
                .thenReturn("İşte birleşik özet");

        ChatResponse response = chatService.handleChatWithContext("Özetle", Arrays.asList(10L, 20L, 10L), null);

        assertNotNull(response.conversationId(), "Yeni sohbette conversationId null dönmemeli");
        assertEquals(42L, response.conversationId());
        assertEquals("İşte birleşik özet", response.response());

        ArgumentCaptor<ChatContext> ctxCaptor = ArgumentCaptor.forClass(ChatContext.class);
        verify(aiService).generateResponse(ctxCaptor.capture());
        ChatContext sentCtx = ctxCaptor.getValue();
        assertEquals(2, sentCtx.selectedNotes().size());
        assertEquals(1, sentCtx.retrievedChunks().size());
        assertEquals(30L, sentCtx.retrievedChunks().get(0).pageId());

        verify(pageRepository, times(1)).findAllAuthorizedWithAttachments(anyCollection(), eq(1L));
        verify(chatMessageRepository, times(2)).save(any());
    }

    @Test
    void unauthorizedPageIdThrowsSecurityExceptionAndPreventsAiCall() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(conversationRepository.save(any(Conversation.class))).thenAnswer(inv -> {
            Conversation c = inv.getArgument(0);
            c.setId(99L);
            return c;
        });

        Page p1 = new Page("Not 1", "İçerik 1");
        p1.setId(10L);
        when(pageRepository.findAllAuthorizedWithAttachments(anyCollection(), eq(1L)))
                .thenReturn(List.of(p1));

        assertThrows(SecurityException.class,
                () -> chatService.handleChatWithContext("Merhaba", List.of(10L, 999L), null));

        verifyNoInteractions(aiService);
        verifyNoInteractions(ragRetrievalService);
    }

    @Test
    void nullPageIdsStillPerformsRagRetrievalAndFallsBackCleanly() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(conversationRepository.save(any(Conversation.class))).thenAnswer(inv -> {
            Conversation c = inv.getArgument(0);
            c.setId(7L);
            return c;
        });
        when(ragRetrievalService.retrieveRelevantChunks(eq(1L), eq("Selam"), eq(Collections.emptySet())))
                .thenReturn(Collections.emptyList());
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(eq(7L), any()))
                .thenReturn(Collections.emptyList());
        when(aiService.generateResponse(any(ChatContext.class)))
                .thenReturn("Merhaba!");

        ChatResponse response = chatService.handleChatWithContext("Selam", null, null);

        assertEquals(7L, response.conversationId());
        assertEquals("Merhaba!", response.response());
        verifyNoInteractions(pageRepository);
        verify(ragRetrievalService).retrieveRelevantChunks(eq(1L), eq("Selam"), eq(Collections.emptySet()));
    }

    @Test
    void recentHistoryFetchedDescendingIsReversedToChronologicalOrderForAi() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        Conversation conv = new Conversation(user, "Sohbet");
        conv.setId(55L);
        when(conversationRepository.findByIdAndUserId(55L, 1L)).thenReturn(java.util.Optional.of(conv));
        when(ragRetrievalService.retrieveRelevantChunks(eq(1L), anyString(), anySet()))
                .thenReturn(Collections.emptyList());

        // Repository returns newest first (DESC): [msg2 (en yeni), msg1 (daha eski)]
        ChatMessage older = new ChatMessage(Role.USER, "İlk mesaj", conv);
        ChatMessage newer = new ChatMessage(Role.ASSISTANT, "Son cevap", conv);
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateDescIdDesc(eq(55L), any()))
                .thenReturn(List.of(newer, older));
        when(aiService.generateResponse(any(ChatContext.class))).thenReturn("Güncel yanıt");

        chatService.handleChatWithContext("Bir önceki mesajım neydi?", null, 55L);

        ArgumentCaptor<ChatContext> captor = ArgumentCaptor.forClass(ChatContext.class);
        verify(aiService).generateResponse(captor.capture());
        List<ChatMessage> sentHistory = captor.getValue().history();
        assertEquals(2, sentHistory.size());
        assertEquals("İlk mesaj", sentHistory.get(0).getContent());
        assertEquals("Son cevap", sentHistory.get(1).getContent());
    }
}
