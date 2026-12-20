package com.example.demo.Bussiness;

import com.example.demo.ExceptionHandling.UpstreamAiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Google Gemini Live API (v1beta/auth_tokens) üzerinden kilitli Ephemeral Token üreten HTTP istemcisi.
 */
@Component
public class GoogleAuthTokenClient {

    private static final Logger log = LoggerFactory.getLogger(GoogleAuthTokenClient.class);
    private static final URI AUTH_TOKENS_URI = URI.create("https://generativelanguage.googleapis.com/v1beta/auth_tokens");
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public GoogleAuthTokenClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
    }

    public String createEphemeralToken(String apiKey, Map<String, Object> authTokenPayload) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new UpstreamAiException("Gemini API anahtarı sunucuda yapılandırılmamış.");
        }

        try {
            String requestJson = objectMapper.writeValueAsString(authTokenPayload);
            HttpRequest request = HttpRequest.newBuilder(AUTH_TOKENS_URI)
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.error("Google auth_tokens isteği başarısız oldu (HTTP {}): {}",
                        response.statusCode(), sanitizeLog(response.body()));
                throw new UpstreamAiException("Canlı ses oturumu için Google token üretilemedi (HTTP " + response.statusCode() + ").");
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode nameNode = root.get("name");
            if (nameNode == null || nameNode.asText().isBlank()) {
                throw new UpstreamAiException("Google token servisinden geçersiz yanıt alındı.");
            }
            return nameNode.asText();
        } catch (UpstreamAiException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new UpstreamAiException("Google token servisi bağlantısı kesildi.", ex);
        } catch (Exception ex) {
            log.error("Google auth_tokens çağrısında beklenmeyen hata: {}", ex.getMessage());
            throw new UpstreamAiException("Canlı ses oturumu başlatılırken dış servis hatası oluştu.", ex);
        }
    }

    private static String sanitizeLog(String body) {
        if (body == null) {
            return "";
        }
        return body.length() > 400 ? body.substring(0, 400) + "..." : body;
    }
}
