package com.example.demo.DTOs;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Canlı sesli sohbet sırasında Gemini Live {@code search_notes} tool çağrısı için RAG arama isteği.
 */
public record LiveToolSearchRequest(
        @NotBlank(message = "Arama sorgusu boş bırakılamaz!")
        @Size(max = 500, message = "Arama sorgusu en fazla 500 karakter olabilir!")
        String query,
        List<Long> excludedPageIds
) {
}
