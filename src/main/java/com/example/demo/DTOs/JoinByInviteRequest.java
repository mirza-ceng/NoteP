package com.example.demo.DTOs;

import jakarta.validation.constraints.NotBlank;

/**
 * QR veya davet token'ı ile gruba katılım isteği.
 */
public class JoinByInviteRequest {

    @NotBlank(message = "Davet kodu boş bırakılamaz!")
    private String token;

    public JoinByInviteRequest() {
    }

    public JoinByInviteRequest(String token) {
        this.token = token;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }
}
