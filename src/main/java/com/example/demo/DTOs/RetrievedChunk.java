package com.example.demo.DTOs;

/**
 * Represents a tenant-authorized note chunk retrieved via pgvector cosine similarity.
 */
public record RetrievedChunk(
        Long pageId,
        String pageTitle,
        int chunkIndex,
        String content,
        double similarity
) {
}
