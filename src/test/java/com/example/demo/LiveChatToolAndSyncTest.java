package com.example.demo;

import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.ChatService;
import com.example.demo.Bussiness.GeminiLiveSessionService;
import com.example.demo.Bussiness.IAiService;
import com.example.demo.DTOs.ChatMessageResponse;
import com.example.demo.DTOs.LiveToolSearchRequest;
import com.example.demo.DTOs.LiveToolSearchResponse;
import com.example.demo.DTOs.LiveTurnSyncRequest;
import com.example.demo.DTOs.RetrievedChunk;
import com.example.demo.DataAccess.ChatMessageRepository;
import com.example.demo.DataAccess.ConversationRepository;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.ChatMessage;
import com.example.demo.Entities.Conversation;
import com.example.demo.Entities.Role;
import com.example.demo.Entities.User;
import com.example.demo.Rag.DocumentChunkRepository;
import com.example.demo.Rag.PgVectorSchemaInitializer;
import com.example.demo.Rag.RagProperties;
import com.example.demo.Rag.RagRetrievalService;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LiveChatToolAndSyncTest {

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

    @Mock
    private PgVectorSchemaInitializer schemaInitializer;
    @Mock
    private DocumentChunkRepository chunkRepository;
    @Mock
    private ObjectProvider<EmbeddingModel> embeddingModelProvider;
    @Mock
    private EmbeddingModel embeddingModel;

    @Test
    void searchNotesForLiveToolDelegatesWithNullFilteredExcludedIds() {
        ChatService chatService = new ChatService(
                pageRepository, aiService, conversationRepository,
                chatMessageRepository, securityContextUtil, ragRetrievalService);

        User user = new User("Mirza", "Test", "mirza@test.com", "pw");
        user.setId(7L);
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);

        RetrievedChunk chunk = new RetrievedChunk(20L, "Final Özeti", 0, "Normalizasyon kuralları...", 0.88);
        when(ragRetrievalService.retrieveRelevantChunksForTool(eq(7L), eq("normalizasyon"), eq(Set.of(10L))))
                .thenReturn(List.of(chunk));

        LiveToolSearchResponse res = chatService.searchNotesForLiveTool(
                new LiveToolSearchRequest("normalizasyon", Arrays.asList(10L, null)));

        assertEquals(1, res.chunks().size());
        assertEquals("Final Özeti", res.chunks().get(0).pageTitle());
    }

    @Test
    void retrieveRelevantChunksForToolRunsEvenWhenCombineWithManualIsFalse() {
        RagProperties props = new RagProperties();
        props.setEnabled(true);
        props.setCombineWithManual(false);
        props.setTopK(5);
        props.setSimilarityThreshold(0.45);

        RagRetrievalService service = new RagRetrievalService(schemaInitializer, props, chunkRepository, embeddingModelProvider);

        when(schemaInitializer.isVectorStoreReady()).thenReturn(true);
        when(embeddingModelProvider.getIfAvailable()).thenReturn(embeddingModel);
        when(embeddingModel.embed("sınav tarihi")).thenReturn(new float[]{0.1f, 0.2f});

        RetrievedChunk hit = new RetrievedChunk(30L, "Takvim", 0, "Vize 24 Kasım", 0.91);
        when(chunkRepository.searchSimilarAuthorizedChunks(eq(7L), any(), eq(Set.of(10L)), eq(5), eq(0.45)))
                .thenReturn(List.of(hit));

        // Normal retrieval skips when excludedPageIds is non-empty and combineWithManual=false
        assertTrue(service.retrieveRelevantChunks(7L, "sınav tarihi", Set.of(10L)).isEmpty());

        // Explicit tool retrieval MUST execute and return hits
        List<RetrievedChunk> toolHits = service.retrieveRelevantChunksForTool(7L, "sınav tarihi", Set.of(10L));
        assertEquals(1, toolHits.size());
        assertEquals(30L, toolHits.get(0).pageId());
    }

    @Test
    void syncLiveTurnPersistsUserAndAssistantTranscriptsAndUpdatesDefaultTitle() {
        ChatService chatService = new ChatService(
                pageRepository, aiService, conversationRepository,
                chatMessageRepository, securityContextUtil, ragRetrievalService);

        User user = new User("Mirza", "Test", "mirza@test.com", "pw");
        user.setId(7L);
        Conversation conv = new Conversation(user, "Sesli Sohbet");
        conv.setId(55L);

        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(conversationRepository.findByIdAndUserId(55L, 7L)).thenReturn(Optional.of(conv));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(m.getRole() == Role.USER ? 100L : 101L);
            return m;
        });

        String longUserText = "Yarınki veritabanı sınavında hangi konular çıkacak bana özetler misin?";
        List<ChatMessageResponse> saved = chatService.syncLiveTurn(
                55L, new LiveTurnSyncRequest(longUserText, "Notlarına göre normalizasyon ve indeksleme çıkıyor.", false));

        assertEquals(2, saved.size());
        assertEquals(Role.USER, saved.get(0).role());
        assertEquals(Role.ASSISTANT, saved.get(1).role());
        assertEquals("Yarınki veritabanı sınavında h...", conv.getTitle());
        verify(conversationRepository).save(conv);
    }

    @Test
    void syncLiveTurnRejectsUnauthorizedConversationAndSkipsEmptyTranscripts() {
        ChatService chatService = new ChatService(
                pageRepository, aiService, conversationRepository,
                chatMessageRepository, securityContextUtil, ragRetrievalService);

        User user = new User("Mirza", "Test", "mirza@test.com", "pw");
        user.setId(7L);
        when(securityContextUtil.getAuthenticatedUser()).thenReturn(user);
        when(conversationRepository.findByIdAndUserId(999L, 7L)).thenReturn(Optional.empty());

        assertThrows(SecurityException.class,
                () -> chatService.syncLiveTurn(999L, new LiveTurnSyncRequest("Merhaba", "Selam", false)));

        Conversation conv = new Conversation(user, "Sesli Sohbet");
        conv.setId(56L);
        when(conversationRepository.findByIdAndUserId(56L, 7L)).thenReturn(Optional.of(conv));

        List<ChatMessageResponse> emptyRes = chatService.syncLiveTurn(56L, new LiveTurnSyncRequest("   ", null, false));
        assertTrue(emptyRes.isEmpty());
        verify(chatMessageRepository, never()).save(any());
    }
}
