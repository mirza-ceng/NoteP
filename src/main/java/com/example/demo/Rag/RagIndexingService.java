package com.example.demo.Rag;

import com.example.demo.DataAccess.PageRepository;
import com.example.demo.Entities.Page;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Asynchronous RAG ingestion service that chunks and embeds Page contents
 * into pgvector whenever pages are created, updated, grouped, or deleted.
 */
@Service
public class RagIndexingService {

    private static final Logger log = LoggerFactory.getLogger(RagIndexingService.class);
    private static final int BACKFILL_BATCH_LIMIT = 500;

    private final PgVectorSchemaInitializer schemaInitializer;
    private final TextChunker textChunker;
    private final PageRepository pageRepository;
    private final DocumentChunkRepository chunkRepository;
    private final ObjectProvider<EmbeddingModel> embeddingModelProvider;

    public RagIndexingService(PgVectorSchemaInitializer schemaInitializer,
            TextChunker textChunker,
            PageRepository pageRepository,
            DocumentChunkRepository chunkRepository,
            ObjectProvider<EmbeddingModel> embeddingModelProvider) {
        this.schemaInitializer = schemaInitializer;
        this.textChunker = textChunker;
        this.pageRepository = pageRepository;
        this.chunkRepository = chunkRepository;
        this.embeddingModelProvider = embeddingModelProvider;
    }

    @Async("ragTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handlePageIndexEvent(PageIndexEvent event) {
        if (event == null || event.pageId() == null || !schemaInitializer.isVectorStoreReady()) {
            return;
        }

        try {
            switch (event.action()) {
                case DELETE -> chunkRepository.deleteByPageId(event.pageId());
                case GROUP_CHANGED -> syncGroupChange(event.pageId());
                case UPSERT -> indexPage(event.pageId());
            }
        } catch (Exception ex) {
            log.warn("RAG indeksleme olayı işlenemedi (pageId={}, action={}): {}",
                    event.pageId(), event.action(), ex.getMessage());
        }
    }

    @Async("ragTaskExecutor")
    @EventListener
    public void onReadyForBackfill(PgVectorSchemaInitializer.RagReadyForBackfillEvent event) {
        if (!schemaInitializer.isVectorStoreReady()) {
            return;
        }
        EmbeddingModel embeddingModel = embeddingModelProvider.getIfAvailable();
        if (embeddingModel == null) {
            log.warn("EmbeddingModel bean bulunamadığı için RAG başlangıç backfill işlemi atlandı.");
            return;
        }

        try {
            List<Long> unindexedIds = chunkRepository.findUnindexedPageIds(BACKFILL_BATCH_LIMIT);
            if (unindexedIds.isEmpty()) {
                return;
            }
            log.info("RAG backfill başlatıldı: {} adet indekslenmemiş not bulundu.", unindexedIds.size());
            int successCount = 0;
            for (Long pageId : unindexedIds) {
                if (indexPage(pageId)) {
                    successCount++;
                }
            }
            log.info("RAG backfill tamamlandı: {}/{} not indekslendi.", successCount, unindexedIds.size());
        } catch (Exception ex) {
            log.warn("RAG backfill sırasında hata oluştu: {}", ex.getMessage());
        }
    }

    public boolean indexPage(Long pageId) {
        if (!schemaInitializer.isVectorStoreReady()) {
            return false;
        }
        EmbeddingModel embeddingModel = embeddingModelProvider.getIfAvailable();
        if (embeddingModel == null) {
            log.debug("EmbeddingModel mevcut değil; pageId={} indekslenemedi.", pageId);
            return false;
        }

        Optional<Page> pageOpt = pageRepository.findByIdWithOwnerAndGroup(pageId);
        if (pageOpt.isEmpty()) {
            chunkRepository.deleteByPageId(pageId);
            return false;
        }

        Page page = pageOpt.get();
        List<String> chunks = textChunker.chunkNote(page.getTitle(), page.getContent());
        if (chunks.isEmpty()) {
            chunkRepository.deleteByPageId(pageId);
            return true;
        }

        List<float[]> embeddings = embeddingModel.embed(chunks);
        Long ownerId = page.getUser().getId();
        Long groupId = page.getGroup() != null ? page.getGroup().getId() : null;

        chunkRepository.replaceChunksForPage(pageId, ownerId, groupId, chunks, embeddings);
        log.debug("Not RAG indeksine kaydedildi (pageId={}, chunkSayısı={}).", pageId, chunks.size());
        return true;
    }

    private void syncGroupChange(Long pageId) {
        Optional<Page> pageOpt = pageRepository.findByIdWithOwnerAndGroup(pageId);
        if (pageOpt.isEmpty()) {
            chunkRepository.deleteByPageId(pageId);
            return;
        }
        Page page = pageOpt.get();
        Long groupId = page.getGroup() != null ? page.getGroup().getId() : null;
        int updatedRows = chunkRepository.updateGroupForPage(pageId, groupId);
        if (updatedRows == 0) {
            // Page had no chunks yet; perform full indexing
            indexPage(pageId);
        }
    }
}
