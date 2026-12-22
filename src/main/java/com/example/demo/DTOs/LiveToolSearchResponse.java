package com.example.demo.DTOs;

import java.util.List;

/**
 * Canlı sesli sohbet {@code search_notes} tool çağrısı için yetkili pgvector RAG yanıtı.
 */
public record LiveToolSearchResponse(
        List<RetrievedChunk> chunks
) {
}
