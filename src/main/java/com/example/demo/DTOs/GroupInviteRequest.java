package com.example.demo.DTOs;

import com.example.demo.Entities.GroupRole;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Yeni grup daveti / QR token oluşturma isteği.
 */
public class GroupInviteRequest {

    private GroupRole defaultRole;

    @Min(value = 1, message = "Geçerlilik süresi en az 1 dakika olmalıdır!")
    @Max(value = 43200, message = "Geçerlilik süresi en fazla 43200 dakika (30 gün) olabilir!")
    private Integer expiresInMinutes;

    @Min(value = 1, message = "Maksimum kullanım sayısı en az 1 olmalıdır!")
    private Integer maxUses;

    public GroupInviteRequest() {
    }

    public GroupInviteRequest(GroupRole defaultRole, Integer expiresInMinutes, Integer maxUses) {
        this.defaultRole = defaultRole;
        this.expiresInMinutes = expiresInMinutes;
        this.maxUses = maxUses;
    }

    public GroupRole getDefaultRole() {
        return defaultRole;
    }

    public void setDefaultRole(GroupRole defaultRole) {
        this.defaultRole = defaultRole;
    }

    public Integer getExpiresInMinutes() {
        return expiresInMinutes;
    }

    public void setExpiresInMinutes(Integer expiresInMinutes) {
        this.expiresInMinutes = expiresInMinutes;
    }

    public Integer getMaxUses() {
        return maxUses;
    }

    public void setMaxUses(Integer maxUses) {
        this.maxUses = maxUses;
    }
}
