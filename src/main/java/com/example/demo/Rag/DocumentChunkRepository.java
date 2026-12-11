package com.example.demo.Rag;

import com.example.demo.DTOs.RetrievedChunk;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * JDBC repository for pgvector operations on document_chunk, enforcing strict
 * user_id / group_members multi-tenant filtering on every retrieval query.
 */
@Repository
public class DocumentChunkRepository {

    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedJdbc;

    public DocumentChunkRepository(JdbcTemplate jdbcTemplate, NamedParameterJdbcTemplate namedJdbc) {
        this.jdbcTemplate = jdbcTemplate;
        this.namedJdbc = namedJdbc;
    }

    @Transactional
    public void replaceChunksForPage(Long pageId, Long userId, Long groupId,
            List<String> chunkContents, List<float[]> embeddings) {
        deleteByPageId(pageId);

        if (chunkContents == null || chunkContents.isEmpty()) {
            return;
        }
        if (embeddings == null || chunkContents.size() != embeddings.size()) {
            throw new IllegalArgumentException("Chunk sayısı ile embedding sayısı eşleşmiyor.");
        }

        String insertSql = """
                INSERT INTO document_chunk (page_id, user_id, group_id, chunk_index, content, embedding)
                VALUES (?, ?, ?, ?, ?, CAST(? AS vector))
                """;

        jdbcTemplate.batchUpdate(insertSql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ps.setLong(1, pageId);
                ps.setLong(2, userId);
                if (groupId != null) {
                    ps.setLong(3, groupId);
                } else {
                    ps.setNull(3, Types.BIGINT);
                }
                ps.setInt(4, i);
                ps.setString(5, chunkContents.get(i));
                ps.setString(6, toVectorLiteral(embeddings.get(i)));
            }

            @Override
            public int getBatchSize() {
                return chunkContents.size();
            }
        });
    }

    @Transactional
    public int updateGroupForPage(Long pageId, Long groupId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("pageId", pageId)
                .addValue("groupId", groupId, Types.BIGINT);
        return namedJdbc.update(
                "UPDATE document_chunk SET group_id = :groupId WHERE page_id = :pageId",
                params);
    }

    @Transactional
    public void deleteByPageId(Long pageId) {
        jdbcTemplate.update("DELETE FROM document_chunk WHERE page_id = ?", pageId);
    }

    public List<Long> findUnindexedPageIds(int limit) {
        String sql = """
                SELECT p.page_id
                FROM page p
                LEFT JOIN document_chunk dc ON dc.page_id = p.page_id
                WHERE dc.id IS NULL
                ORDER BY p.page_id ASC
                LIMIT ?
                """;
        return jdbcTemplate.queryForList(sql, Long.class, limit);
    }

    public List<RetrievedChunk> searchSimilarAuthorizedChunks(
            Long userId,
            float[] queryEmbedding,
            Set<Long> excludedPageIds,
            int topK,
            double similarityThreshold) {
        if (userId == null || queryEmbedding == null || queryEmbedding.length == 0 || topK <= 0) {
            return Collections.emptyList();
        }

        Set<Long> safeExcluded = (excludedPageIds == null || excludedPageIds.isEmpty())
                ? Collections.singleton(-1L)
                : excludedPageIds;

        String sql = """
                SELECT dc.page_id,
                       p.title AS page_title,
                       dc.chunk_index,
                       dc.content,
                       (1 - (dc.embedding <=> CAST(:queryVector AS vector))) AS similarity
                FROM document_chunk dc
                JOIN page p ON p.page_id = dc.page_id
                WHERE (
                        dc.user_id = :userId
                        OR (
                            dc.group_id IS NOT NULL
                            AND EXISTS (
                                SELECT 1
                                FROM group_members gm
                                WHERE gm.group_id = dc.group_id
                                  AND gm.user_id = :userId
                            )
                        )
                      )
                  AND dc.page_id NOT IN (:excludedPageIds)
                  AND (1 - (dc.embedding <=> CAST(:queryVector AS vector))) >= :threshold
                ORDER BY dc.embedding <=> CAST(:queryVector AS vector) ASC
                LIMIT :topK
                """;

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("queryVector", toVectorLiteral(queryEmbedding))
                .addValue("excludedPageIds", safeExcluded)
                .addValue("threshold", similarityThreshold)
                .addValue("topK", topK);

        return namedJdbc.query(sql, params, (rs, rowNum) -> new RetrievedChunk(
                rs.getLong("page_id"),
                rs.getString("page_title"),
                rs.getInt("chunk_index"),
                rs.getString("content"),
                rs.getDouble("similarity")
        ));
    }

    public static String toVectorLiteral(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("Embedding vektörü boş olamaz.");
        }
        StringBuilder sb = new StringBuilder(vector.length * 10 + 2);
        sb.append('[');
        for (int i = 0; i < vector.length; i++) {
            float val = vector[i];
            if (!Float.isFinite(val)) {
                throw new IllegalArgumentException("Geçersiz embedding bileşeni: " + val);
            }
            if (i > 0) {
                sb.append(',');
            }
            sb.append(val);
        }
        sb.append(']');
        return sb.toString();
    }
}
