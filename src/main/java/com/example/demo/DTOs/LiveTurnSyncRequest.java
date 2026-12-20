package com.example.demo.DTOs;

/**
 * Tamamlanan veya kesilen canlı sesli konuşma turunun transkripsiyonlarını
 * mevcut {@code Conversation} altındaki {@code ChatMessage} tablosuna senkronize eden istek DTO'su.
 */
public record LiveTurnSyncRequest(
        String userTranscript,
        String assistantTranscript,
        Boolean interrupted
) {
}
