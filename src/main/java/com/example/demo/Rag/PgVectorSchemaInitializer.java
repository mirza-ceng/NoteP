package com.example.demo.Rag;

import java.sql.Connection;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Initializes the PostgreSQL pgvector extension, tenant-filtered document_chunk table,
 * and HNSW cosine similarity index when running against PostgreSQL.
 * Gracefully degrades (without crashing startup) if the active database is still MySQL.
 */
@Component
public class PgVectorSchemaInitializer {

    private static final Logger log = LoggerFactory.getLogger(PgVectorSchemaInitializer.class);

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final RagProperties ragProperties;
    private final ApplicationEventPublisher eventPublisher;
    private final AtomicBoolean vectorStoreReady = new AtomicBoolean(false);

    public PgVectorSchemaInitializer(DataSource dataSource,
            JdbcTemplate jdbcTemplate,
            RagProperties ragProperties,
            ApplicationEventPublisher eventPublisher) {
        this.dataSource = dataSource;
        this.jdbcTemplate = jdbcTemplate;
        this.ragProperties = ragProperties;
        this.eventPublisher = eventPublisher;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(1)
    public void initializeSchemaIfPostgres() {
        if (!ragProperties.isEnabled()) {
            log.info("RAG modülü devre dışı (notep.rag.enabled=false).");
            return;
        }

        String dbProduct;
        try (Connection conn = dataSource.getConnection()) {
            dbProduct = conn.getMetaData().getDatabaseProductName();
        } catch (Exception ex) {
            log.warn("RAG veritabanı kontrolü yapılamadı: {}", ex.getMessage());
            return;
        }

        if (dbProduct == null || !dbProduct.toLowerCase(Locale.ROOT).contains("postgresql")) {
            log.warn("RAG aktif ancak mevcut veritabanı '{}' (PostgreSQL değil). "
                    + "pgvector şeması şimdilik atlandı; uygulama manuel not bağlamıyla çalışmaya devam edecek.", dbProduct);
            vectorStoreReady.set(false);
            return;
        }

        int dim = ragProperties.getEmbeddingDimension();
        if (dim <= 0 || dim > 4000) {
            throw new IllegalArgumentException("Geçersiz notep.rag.embedding-dimension değeri: " + dim);
        }

        try {
            jdbcTemplate.execute("CREATE EXTENSION IF NOT EXISTS vector");

            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS document_chunk (
                        id BIGSERIAL PRIMARY KEY,
                        page_id BIGINT NOT NULL REFERENCES page(page_id) ON DELETE CASCADE,
                        user_id BIGINT NOT NULL,
                        group_id BIGINT NULL,
                        chunk_index INT NOT NULL,
                        content TEXT NOT NULL,
                        embedding vector(%d) NOT NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """.formatted(dim));

            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_doc_chunk_page_id ON document_chunk(page_id)");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_doc_chunk_user_id ON document_chunk(user_id)");
            jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_doc_chunk_group_id ON document_chunk(group_id)");
            jdbcTemplate.execute(
                    "CREATE INDEX IF NOT EXISTS idx_doc_chunk_embedding_hnsw ON document_chunk USING hnsw (embedding vector_cosine_ops)");

            vectorStoreReady.set(true);
            log.info("RAG pgvector şeması hazır (boyut={}).", dim);

            if (ragProperties.isBackfillOnStartup()) {
                eventPublisher.publishEvent(new RagReadyForBackfillEvent());
            }
        } catch (Exception ex) {
            vectorStoreReady.set(false);
            log.error("pgvector eklentisi veya document_chunk tablosu hazırlanamadı. "
                    + "RAG devre dışı bırakıldı, normal sohbet çalışmaya devam edecek. Hata: {}", ex.getMessage());
        }
    }

    public boolean isVectorStoreReady() {
        return ragProperties.isEnabled() && vectorStoreReady.get();
    }

    /** Internal lifecycle event fired once pgvector schema is confirmed ready. */
    public record RagReadyForBackfillEvent() {
    }
}
