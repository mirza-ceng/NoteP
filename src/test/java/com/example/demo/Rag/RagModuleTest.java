package com.example.demo.Rag;

import com.example.demo.Bussiness.GeminiServiceImpl;
import com.example.demo.DTOs.ChatContext;
import com.example.demo.DTOs.RetrievedChunk;
import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Group;
import com.example.demo.Entities.Page;
import com.example.demo.Entities.User;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RagModuleTest {

    @Mock
    private PgVectorSchemaInitializer schemaInitializer;
    @Mock
    private PageRepository pageRepository;
    @Mock
    private DocumentChunkRepository chunkRepository;
    @Mock
    private EmbeddingModel embeddingModel;
    @Mock
    private ObjectProvider<EmbeddingModel> embeddingModelProvider;
    @Mock
    private ChatModel chatModel;

    @Test
    void textChunkerSplitsSemanticallyWithTitleHeaderAndOverlap() {
        String paragraph1 = "Spring Security JWT tabanlı kimlik doğrulama akışını yönetir. ".repeat(6);
        String paragraph2 = "PostgreSQL pgvector eklentisi kosinüs benzerliği ile arama yapar. ".repeat(6);
        String fullContent = paragraph1 + "\n\n" + paragraph2;

        List<String> chunks = TextChunker.chunkText("Mimari Özeti", fullContent, 350, 60);

        assertTrue(chunks.size() >= 2, "Uzun metin birden fazla parçaya bölünmeli");
        for (String chunk : chunks) {
            assertTrue(chunk.startsWith("Not Başlığı: Mimari Özeti\n"));
            assertTrue(chunk.length() <= 360);
        }
    }

    @Test
    void vectorLiteralFormatsFloatsAndRejectsNonFiniteValues() {
        assertEquals("[0.25,-0.5,1.0]", DocumentChunkRepository.toVectorLiteral(new float[]{0.25f, -0.5f, 1.0f}));
        assertThrows(IllegalArgumentException.class,
                () -> DocumentChunkRepository.toVectorLiteral(new float[]{Float.NaN}));
        assertThrows(IllegalArgumentException.class,
                () -> DocumentChunkRepository.toVectorLiteral(new float[]{}));
    }

    @Test
    void indexingServiceEmbedsAndStoresOwnerAndGroupMetadata() {
        RagProperties props = new RagProperties();
        TextChunker chunker = new TextChunker(props);
        RagIndexingService indexingService = new RagIndexingService(
                schemaInitializer, chunker, pageRepository, chunkRepository, embeddingModelProvider);

        when(schemaInitializer.isVectorStoreReady()).thenReturn(true);
        when(embeddingModelProvider.getIfAvailable()).thenReturn(embeddingModel);

        User owner = new User("Ali", "Yilmaz", "ali@test.com", "pw");
        owner.setId(5L);
        Group group = new Group("Backend", "gpw");
        group.setId(12L);
        Page page = new Page("Veritabanı Notu", "İndeksleme testi içeriği");
        page.setId(100L);
        page.setUser(owner);
        page.setGroup(group);

        when(pageRepository.findByIdWithOwnerAndGroup(100L)).thenReturn(Optional.of(page));
        when(embeddingModel.embed(anyList())).thenReturn(List.of(new float[]{0.1f, 0.2f}));

        indexingService.handlePageIndexEvent(new PageIndexEvent(100L, PageIndexEvent.Action.UPSERT));

        verify(chunkRepository).replaceChunksForPage(
                eq(100L), eq(5L), eq(12L), anyList(), anyList());
    }

    @Test
    void groupChangeUpdatesMetadataWithoutReEmbeddingWhenChunksExist() {
        RagProperties props = new RagProperties();
        RagIndexingService indexingService = new RagIndexingService(
                schemaInitializer, new TextChunker(props), pageRepository, chunkRepository, embeddingModelProvider);

        when(schemaInitializer.isVectorStoreReady()).thenReturn(true);

        User owner = new User("Ali", "Yilmaz", "ali@test.com", "pw");
        owner.setId(5L);
        Page page = new Page("Not", "İçerik");
        page.setId(100L);
        page.setUser(owner);
        page.setGroup(null); // Removed from group

        when(pageRepository.findByIdWithOwnerAndGroup(100L)).thenReturn(Optional.of(page));
        when(chunkRepository.updateGroupForPage(100L, null)).thenReturn(2);

        indexingService.handlePageIndexEvent(new PageIndexEvent(100L, PageIndexEvent.Action.GROUP_CHANGED));

        verify(chunkRepository).updateGroupForPage(100L, null);
        verifyNoInteractions(embeddingModelProvider);
    }

    @Test
    void retrievalServiceSkipsRagWhenManualPagesSelectedByDefault() {
        RagProperties props = new RagProperties(); // combineWithManual = false by default
        RagRetrievalService retrievalService = new RagRetrievalService(
                schemaInitializer, props, chunkRepository, embeddingModelProvider);

        when(schemaInitializer.isVectorStoreReady()).thenReturn(true);

        List<RetrievedChunk> results = retrievalService.retrieveRelevantChunks(1L, "Bu notu özetle", Set.of(10L));

        assertTrue(results.isEmpty(), "Varsayılan modda manuel sayfa seçiliyken RAG çalışmamalı");
        verifyNoInteractions(embeddingModelProvider, chunkRepository);
    }

    @Test
    void retrievalServiceFiltersByTenantAndFallsBackGracefullyOnError() {
        RagProperties props = new RagProperties();
        props.setTopK(4);
        props.setSimilarityThreshold(0.60);
        props.setCombineWithManual(true);

        RagRetrievalService retrievalService = new RagRetrievalService(
                schemaInitializer, props, chunkRepository, embeddingModelProvider);

        when(schemaInitializer.isVectorStoreReady()).thenReturn(true);
        when(embeddingModelProvider.getIfAvailable()).thenReturn(embeddingModel);
        when(embeddingModel.embed("Sınav ne zaman?")).thenReturn(new float[]{0.3f, 0.7f});

        RetrievedChunk hit = new RetrievedChunk(55L, "Akademik Takvim", 0, "Final sınavı 15 Ocak", 0.89);
        when(chunkRepository.searchSimilarAuthorizedChunks(
                eq(1L), any(float[].class), eq(Set.of(10L)), eq(4), eq(0.60)))
                .thenReturn(List.of(hit));

        List<RetrievedChunk> results = retrievalService.retrieveRelevantChunks(1L, "Sınav ne zaman?", Set.of(10L));
        assertEquals(1, results.size());
        assertEquals("Akademik Takvim", results.get(0).pageTitle());

        // Verify graceful fallback if embedding call fails
        when(embeddingModel.embed("Bozuk çağrı")).thenThrow(new RuntimeException("API timeout"));
        List<RetrievedChunk> fallback = retrievalService.retrieveRelevantChunks(1L, "Bozuk çağrı", Collections.emptySet());
        assertTrue(fallback.isEmpty(), "Hata durumunda sohbet çökmemeli, boş liste ile devam etmeli");
    }

    @Test
    void geminiServiceRendersRetrievedRagChunksInPrompt() {
        GeminiServiceImpl geminiService = new GeminiServiceImpl(chatModel);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("Final 15 Ocak'ta")))));

        ChatContext ctx = new ChatContext(
                "Final ne zaman?",
                Collections.emptyList(),
                List.of(new RetrievedChunk(55L, "Akademik Takvim", 0, "Not Başlığı: Akademik Takvim\nFinal 15 Ocak", 0.91)),
                Collections.emptyList()
        );

        String response = geminiService.generateResponse(ctx);
        assertEquals("Final 15 Ocak'ta", response);

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        SystemMessage sys = (SystemMessage) captor.getValue().getInstructions().get(0);
        assertTrue(sys.getText().contains("OTOMATİK BULUNAN İLGİLİ NOT PARÇALARI (RAG)"));
        assertTrue(sys.getText().contains("Akademik Takvim"));
    }
}
