package com.example.demo.Rag;

import com.example.demo.DTOs.RetrievedChunk;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Query-time RAG retrieval service. Embeds the user's message and retrieves
 * top-K tenant-authorized note chunks from pgvector, excluding any pages already
 * manually selected by the user.
 */
@Service
public class RagRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RagRetrievalService.class);

    private final PgVectorSchemaInitializer schemaInitializer;
    private final RagProperties ragProperties;
    private final DocumentChunkRepository chunkRepository;
    private final ObjectProvider<EmbeddingModel> embeddingModelProvider;

    public RagRetrievalService(PgVectorSchemaInitializer schemaInitializer,
            RagProperties ragProperties,
            DocumentChunkRepository chunkRepository,
            ObjectProvider<EmbeddingModel> embeddingModelProvider) {
        this.schemaInitializer = schemaInitializer;
        this.ragProperties = ragProperties;
        this.chunkRepository = chunkRepository;
        this.embeddingModelProvider = embeddingModelProvider;
    }

    public List<RetrievedChunk> retrieveRelevantChunks(Long userId, String userMessage, Set<Long> excludedPageIds) {
        if (!ragProperties.isEnabled()
                || !schemaInitializer.isVectorStoreReady()
                || userId == null
                || userMessage == null
                || userMessage.isBlank()) {
            return Collections.emptyList();
        }

        boolean hasManualSelection = excludedPageIds != null && !excludedPageIds.isEmpty();
        if (hasManualSelection && !ragProperties.isCombineWithManual()) {
            log.debug("Kullanıcı manuel not seçtiği ve notep.rag.combine-with-manual=false olduğu için RAG atlandı.");
            return Collections.emptyList();
        }

        return executeRetrieval(userId, userMessage, excludedPageIds);
    }

    /**
     * Explicit tool-call RAG search (e.g., Gemini Live {@code search_notes}).
     * Always queries pgvector even when {@code notep.rag.combine-with-manual=false},
     * while still excluding already-selected {@code excludedPageIds} to avoid duplicates.
     */
    public List<RetrievedChunk> retrieveRelevantChunksForTool(Long userId, String query, Set<Long> excludedPageIds) {
        if (!ragProperties.isEnabled()
                || !schemaInitializer.isVectorStoreReady()
                || userId == null
                || query == null
                || query.isBlank()) {
            return Collections.emptyList();
        }
        return executeRetrieval(userId, query, excludedPageIds);
    }

    private List<RetrievedChunk> executeRetrieval(Long userId, String queryText, Set<Long> excludedPageIds) {
        EmbeddingModel embeddingModel = embeddingModelProvider.getIfAvailable();
        if (embeddingModel == null) {
            log.warn("EmbeddingModel bean bulunamadı; RAG geri getirme (retrieval) çalışmıyor! (spring-ai embedding starter/api-key kontrol edin)");
            return Collections.emptyList();
        }

        try {
            float[] queryVector = embeddingModel.embed(queryText.trim());
            List<RetrievedChunk> results = chunkRepository.searchSimilarAuthorizedChunks(
                    userId,
                    queryVector,
                    excludedPageIds,
                    ragProperties.getTopK(),
                    ragProperties.getSimilarityThreshold()
            );
            log.debug("RAG araması tamamlandı (userId={}, bulunanChunk={}).", userId, results.size());
            return results;
        } catch (Exception ex) {
            log.warn("RAG vektör araması sırasında hata oluştu, manuel bağlam ile devam ediliyor: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }
}
