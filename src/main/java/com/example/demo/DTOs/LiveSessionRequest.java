package com.example.demo.DTOs;

import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Gemini 4 Live sesli sohbet oturumu ve kilitli Ephemeral Token başlatma isteği.
 */
public record LiveSessionRequest(
        Long conversationId,
        List<Long> pageIds,
        @Size(max = 60, message = "Ses adı en fazla 60 karakter olabilir!")
        String voiceName
) {
}
