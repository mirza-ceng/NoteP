package com.example.demo.ExceptionHandling;

/**
 * Kullanıcı başına izin verilen istek/oturum hız sınırı aşıldığında fırlatılır (HTTP 429).
 */
public class RateLimitExceededException extends RuntimeException {

    public RateLimitExceededException(String message) {
        super(message);
    }
}
