package com.example.demo.DTOs;

import java.util.List;

/**
 * Outbound DTO for Group entities (includes owner metadata, members, and pages).
 */
public class GroupResponse {

    private Long id;
    private String name;
    private Long ownerId;
    private String ownerName;
    private List<GroupMemberResponse> members;
    private List<PageResponse> pages;

    public GroupResponse(Long id, String name, List<GroupMemberResponse> members, List<PageResponse> pages) {
        this(id, name, null, null, members, pages);
    }

    public GroupResponse(Long id, String name, Long ownerId, String ownerName,
            List<GroupMemberResponse> members, List<PageResponse> pages) {
        this.id = id;
        this.name = name;
        this.ownerId = ownerId;
        this.ownerName = ownerName;
        this.members = members;
        this.pages = pages;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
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

    public List<GroupMemberResponse> getMembers() {
        return members;
    }

    public void setMembers(List<GroupMemberResponse> members) {
        this.members = members;
    }

    public List<PageResponse> getPages() {
        return pages;
    }

    public void setPages(List<PageResponse> pages) {
        this.pages = pages;
    }
}
