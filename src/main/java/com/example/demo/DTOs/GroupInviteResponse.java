package com.example.demo.DTOs;

import com.example.demo.Entities.GroupRole;
import java.time.LocalDateTime;

/**
 * Grup daveti / QR token yanıt DTO'su.
 */
public class GroupInviteResponse {

    private Long id;
    private String token;
    private Long groupId;
    private String groupName;
    private Long createdById;
    private String createdByName;
    private GroupRole defaultRole;
    private LocalDateTime expiresAt;
    private Integer maxUses;
    private int usedCount;
    private boolean revoked;
    private LocalDateTime createdAt;

    public GroupInviteResponse() {
    }

    public GroupInviteResponse(
            Long id,
            String token,
            Long groupId,
            String groupName,
            Long createdById,
            String createdByName,
            GroupRole defaultRole,
            LocalDateTime expiresAt,
            Integer maxUses,
            int usedCount,
            boolean revoked,
            LocalDateTime createdAt) {
        this.id = id;
        this.token = token;
        this.groupId = groupId;
        this.groupName = groupName;
        this.createdById = createdById;
        this.createdByName = createdByName;
        this.defaultRole = defaultRole;
        this.expiresAt = expiresAt;
        this.maxUses = maxUses;
        this.usedCount = usedCount;
        this.revoked = revoked;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public Long getCreatedById() {
        return createdById;
    }

    public void setCreatedById(Long createdById) {
        this.createdById = createdById;
    }

    public String getCreatedByName() {
        return createdByName;
    }

    public void setCreatedByName(String createdByName) {
        this.createdByName = createdByName;
    }

    public GroupRole getDefaultRole() {
        return defaultRole;
    }

    public void setDefaultRole(GroupRole defaultRole) {
        this.defaultRole = defaultRole;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Integer getMaxUses() {
        return maxUses;
    }

    public void setMaxUses(Integer maxUses) {
        this.maxUses = maxUses;
    }

    public int getUsedCount() {
        return usedCount;
    }

    public void setUsedCount(int usedCount) {
        this.usedCount = usedCount;
    }

    public boolean isRevoked() {
        return revoked;
    }

    public void setRevoked(boolean revoked) {
        this.revoked = revoked;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
