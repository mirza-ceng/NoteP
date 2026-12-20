package com.example.demo.ExceptionHandling;

/**
 * Dış yapay zeka / token servisiyle iletişimde hata oluştuğunda fırlatılır (HTTP 502).
 */
public class UpstreamAiException extends RuntimeException {

    public UpstreamAiException(String message) {
        super(message);
    }

    public UpstreamAiException(String message, Throwable cause) {
        super(message, cause);
    }
}
