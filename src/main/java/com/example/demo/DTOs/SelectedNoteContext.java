package com.example.demo.DTOs;

import java.util.Collections;
import java.util.List;

/**
 * Strongly-typed representation of a manually selected note and its attachments
 * passed into the AI context.
 */
public record SelectedNoteContext(
        Long pageId,
        String title,
        String content,
        List<AttachmentItem> attachments
) {

    public SelectedNoteContext {
        attachments = (attachments != null) ? List.copyOf(attachments) : Collections.emptyList();
    }

    public record AttachmentItem(
            String fileName,
            String fileUrl,
            String fileType
    ) {
    }
}
