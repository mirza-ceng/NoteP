package com.example.demo.DTOs;

import com.example.demo.Entities.GroupRole;
import java.time.LocalDateTime;

/**
 * Grup üyelerini rol ve katılım tarihi bilgisiyle birlikte dönen DTO.
 * Mevcut {@link UserResponse} alan adlarını (id, name, surName, eMail) birebir korur.
 */
public class GroupMemberResponse {

    private Long id;
    private String name;
    private String surName;
    private String eMail;
    private GroupRole role;
    private LocalDateTime joinedAt;

    public GroupMemberResponse() {
    }

    public GroupMemberResponse(Long id, String name, String surName, String eMail,
            GroupRole role, LocalDateTime joinedAt) {
        this.id = id;
        this.name = name;
        this.surName = surName;
        this.eMail = eMail;
        this.role = role;
        this.joinedAt = joinedAt;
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

    public String getSurName() {
        return surName;
    }

    public void setSurName(String surName) {
        this.surName = surName;
    }

    public String geteMail() {
        return eMail;
    }

    public void seteMail(String eMail) {
        this.eMail = eMail;
    }

    public GroupRole getRole() {
        return role;
    }

    public void setRole(GroupRole role) {
        this.role = role;
    }

    public LocalDateTime getJoinedAt() {
        return joinedAt;
    }

    public void setJoinedAt(LocalDateTime joinedAt) {
        this.joinedAt = joinedAt;
    }
}
