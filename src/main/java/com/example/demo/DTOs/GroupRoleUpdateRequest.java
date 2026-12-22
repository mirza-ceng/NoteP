package com.example.demo.DTOs;

import com.example.demo.Entities.GroupRole;
import jakarta.validation.constraints.NotNull;

/**
 * Grup üyesinin rolünü güncellemek için kullanılan istek DTO'su (yalnızca OWNER).
 */
public class GroupRoleUpdateRequest {

    @NotNull(message = "Rol alanı boş bırakılamaz!")
    private GroupRole role;

    public GroupRoleUpdateRequest() {
    }

    public GroupRoleUpdateRequest(GroupRole role) {
        this.role = role;
    }

    public GroupRole getRole() {
        return role;
    }

    public void setRole(GroupRole role) {
        this.role = role;
    }
}
