package com.example.demo.AuthenticationElements;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/**
 * Kimliği doğrulanmamış (token eksik, geçersiz veya süresi dolmuş) isteklere
 * Spring Security filtre zincirinde HTTP 401 döner.
 *
 * Bu sınıf olmadan, httpBasic/formLogin tanımlı olmadığı için Spring varsayılan
 * olarak 403 döner ve GlobalExceptionHandler (yalnızca controller katmanını
 * kapsar) bu durumu hiç göremez. Yanıt gövdesi GlobalExceptionHandler ile aynı
 * şablonu kullanır: { "error", "status", "path" }.
 */
@Component
public class JsonAuthenticationEntryPoint implements AuthenticationEntryPoint {

    static final String MESSAGE = "Oturum geçersiz veya süresi dolmuş. Lütfen tekrar giriş yapın.";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", MESSAGE);
        body.put("status", HttpStatus.UNAUTHORIZED.value());
        body.put("path", request.getRequestURI());

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), body);
    }
}
