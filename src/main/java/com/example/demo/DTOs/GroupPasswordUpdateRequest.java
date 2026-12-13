package com.example.demo.DTOs;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload for updating a group's join password (group owner only).
 */
public class GroupPasswordUpdateRequest {

    @NotBlank(message = "Şifre alanı boş bırakılamaz!")
    @Size(min = 4, max = 100, message = "Grup şifresi en az 4, en fazla 100 karakter olmalıdır!")
    private String password;

    public GroupPasswordUpdateRequest() {
    }

    public GroupPasswordUpdateRequest(String password) {
        this.password = password;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
