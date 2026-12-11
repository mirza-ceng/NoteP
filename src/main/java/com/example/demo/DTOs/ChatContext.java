package com.example.demo.DTOs;

import com.example.demo.Entities.ChatMessage;
import java.util.Collections;
import java.util.List;

/**
 * Unified context carrier for AI response generation, combining manually selected notes,
 * RAG-retrieved pgvector chunks, and multi-turn conversation history.
 */
public record ChatContext(
        String userMessage,
        List<SelectedNoteContext> selectedNotes,
        List<RetrievedChunk> retrievedChunks,
        List<ChatMessage> history
) {

    public ChatContext {
        selectedNotes = (selectedNotes != null) ? List.copyOf(selectedNotes) : Collections.emptyList();
        retrievedChunks = (retrievedChunks != null) ? List.copyOf(retrievedChunks) : Collections.emptyList();
        history = (history != null) ? List.copyOf(history) : Collections.emptyList();
    }
}
