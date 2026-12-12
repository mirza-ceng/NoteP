package com.example.demo.DTOs;

import java.util.Collections;
import java.util.List;

/**
 * Outbound DTO for Page entities (includes all associated groupIds and attachments).
 */
public class PageResponse {

    private Long id;
    private String title;
    private String content;
    private List<Long> groupIds;
    private Long ownerId;
    private String ownerName;
    private List<AttachmentResponse> attachments;

    public PageResponse(Long id, String title, String content, List<Long> groupIds,
            Long ownerId, String ownerName, List<AttachmentResponse> attachments) {
        this.id = id;
        this.title = title;
        this.content = content;
        this.groupIds = groupIds != null ? groupIds : Collections.emptyList();
        this.ownerId = ownerId;
        this.ownerName = ownerName;
        this.attachments = attachments != null ? attachments : Collections.emptyList();
    }

    public List<AttachmentResponse> getAttachments() {
        return attachments;
    }

    public void setAttachments(List<AttachmentResponse> attachments) {
        this.attachments = attachments;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public List<Long> getGroupIds() {
        return groupIds;
    }

    public void setGroupIds(List<Long> groupIds) {
        this.groupIds = groupIds;
    }

    public Long getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(Long ownerId) {
        this.ownerId = ownerId;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }
}
