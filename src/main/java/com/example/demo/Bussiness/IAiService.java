package com.example.demo.Bussiness;

import com.example.demo.DTOs.ChatContext;
import com.example.demo.DTOs.SelectedNoteContext;
import com.example.demo.Entities.ChatMessage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Abstraction for LLM chat generation supporting both manual note context and RAG chunks.
 */
public interface IAiService {

    /**
     * Generates an AI response from the unified {@link ChatContext} (manual notes + RAG chunks + history).
     */
    String generateResponse(ChatContext chatContext);

    /**
     * Legacy bridge converting map-based note contexts into {@link ChatContext}.
     */
    @SuppressWarnings("unchecked")
    default String generateResponse(String userMessage, List<Map<String, Object>> contexts, List<ChatMessage> history) {
        List<SelectedNoteContext> notes = new ArrayList<>();
        if (contexts != null) {
            for (Map<String, Object> ctx : contexts) {
                String title = ctx.get("title") != null ? String.valueOf(ctx.get("title")) : null;
                String content = ctx.get("content") != null ? String.valueOf(ctx.get("content")) : null;
                List<SelectedNoteContext.AttachmentItem> items = new ArrayList<>();

                List<Map<String, String>> attachmentMetas = (List<Map<String, String>>) ctx.get("attachments");
                if (attachmentMetas != null && !attachmentMetas.isEmpty()) {
                    for (Map<String, String> meta : attachmentMetas) {
                        items.add(new SelectedNoteContext.AttachmentItem(
                                meta.get("fileName"),
                                meta.get("fileUrl"),
                                meta.get("fileType")
                        ));
                    }
                } else {
                    List<String> urls = (List<String>) ctx.get("fileUrls");
                    if (urls != null) {
                        for (String url : urls) {
                            items.add(new SelectedNoteContext.AttachmentItem(null, url, null));
                        }
                    }
                }
                notes.add(new SelectedNoteContext(null, title, content, items));
            }
        }
        return generateResponse(new ChatContext(userMessage, notes, Collections.emptyList(), history));
    }
}
