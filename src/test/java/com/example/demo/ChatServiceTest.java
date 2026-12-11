package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.ChatService;
import com.example.demo.Bussiness.IAiService;
import com.example.demo.DTOs.ChatResponse;
import com.example.demo.DataAccess.ChatMessageRepository;
import com.example.demo.DataAccess.ConversationRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Attachment;
import com.example.demo.Entities.Conversation;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

    private ChatService chatService;
    private User user;

    @BeforeEach
    void setUp() {
        chatService = new ChatService(pageRepository, aiService, conversationRepository, chatMessageRepository, securityContextUtil);
        user = new User("Ali", "Yilmaz", "ali@test.com", "hashed");
        user.setId(1L);
    }

    @Test
    void newConversationReturnsGeneratedIdAndPersistsAuthorizedPagesInSingleBatch() {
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
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateAsc(eq(42L), any()))
                .thenReturn(Collections.emptyList());
        when(aiService.generateResponse(eq("Özetle"), anyList(), anyList()))
                .thenReturn("İşte özet");

        ChatResponse response = chatService.handleChatWithContext("Özetle", Arrays.asList(10L, 20L, 10L), null);

        assertNotNull(response.conversationId(), "Yeni sohbette conversationId null dönmemeli");
        assertEquals(42L, response.conversationId());
        assertEquals("İşte özet", response.response());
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
        // Only page 10 is returned as authorized; page 999 is unauthorized/missing
        when(pageRepository.findAllAuthorizedWithAttachments(anyCollection(), eq(1L)))
                .thenReturn(List.of(p1));

        assertThrows(SecurityException.class,
                () -> chatService.handleChatWithContext("Merhaba", List.of(10L, 999L), null));

        verifyNoInteractions(aiService);
    }

    @Test
    void nullPageIdsHandledCleanlyForGeneralChat() {
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(conversationRepository.save(any(Conversation.class))).thenAnswer(inv -> {
            Conversation c = inv.getArgument(0);
            c.setId(7L);
            return c;
        });
        when(chatMessageRepository.findByConversationIdOrderByCreatedDateAsc(eq(7L), any()))
                .thenReturn(Collections.emptyList());
        when(aiService.generateResponse(eq("Selam"), eq(Collections.emptyList()), anyList()))
                .thenReturn("Merhaba!");

        ChatResponse response = chatService.handleChatWithContext("Selam", null, null);

        assertEquals(7L, response.conversationId());
        assertEquals("Merhaba!", response.response());
        verifyNoInteractions(pageRepository);
    }
}
