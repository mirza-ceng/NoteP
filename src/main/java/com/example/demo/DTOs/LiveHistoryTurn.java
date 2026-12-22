package com.example.demo.DTOs;

/**
 * Canlı sesli oturum başlangıcında sendClientContent ile yüklenecek tekil geçmiş mesaj turu.
 */
public record LiveHistoryTurn(
        String role,
        String text
) {
}
