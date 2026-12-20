package com.example.demo.DTOs;

import java.util.List;

/**
 * Kilitli Ephemeral Token, oturum bilgisi ve son 20 mesaj geçmişini taşıyan yanıt DTO'su.
 */
public record LiveSessionResponse(
        Long conversationId,
        String ephemeralToken,
        String model,
        String expiresAt,
        List<LiveHistoryTurn> initialHistory
) {
}
