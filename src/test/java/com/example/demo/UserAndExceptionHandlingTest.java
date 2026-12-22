package com.example.demo;

import com.example.demo.AuthenticationElements.JWTUtil;
import com.example.demo.AuthenticationElements.SecurityContextUtil;
import com.example.demo.Bussiness.UserService;
import com.example.demo.DTOs.UserMapper;
import com.example.demo.DTOs.UserRequest;
import com.example.demo.DataAccess.UserRepository;
import com.example.demo.Entities.User;
import com.example.demo.ExceptionHandling.GlobalExceptionHandler;
import com.example.demo.ExceptionHandling.ResourceNotFoundException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserAndExceptionHandlingTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private JWTUtil jwtUtil;
    @Mock
    private SecurityContextUtil securityContextUtil;

    @Test
    void registerRejectsDuplicateEmailRegardlessOfName() {
        UserService userService = new UserService(
                userRepository, new UserMapper(), jwtUtil, new BCryptPasswordEncoder(), securityContextUtil);

        UserRequest req = new UserRequest("FarkliIsim", "Test", "mevcut@test.com", "123456");

        when(userRepository.existsByEMail("mevcut@test.com")).thenReturn(true);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> userService.register(req));
        assertEquals("This User Already Existed.", ex.getMessage());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void globalExceptionHandlerSeparates403And404And400() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        WebRequest webRequest = new ServletWebRequest(new MockHttpServletRequest("GET", "/api/pages/5"));

        ResponseEntity<Map<String, Object>> forbidden = handler.handleForbiddenException(
                new AccessDeniedException("Access Denied"), webRequest);
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());
        assertEquals(403, forbidden.getBody().get("status"));

        ResponseEntity<Map<String, Object>> notFound = handler.handleResourceNotFoundException(
                new ResourceNotFoundException("Page not found"), webRequest);
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        assertEquals(404, notFound.getBody().get("status"));

        ResponseEntity<Map<String, Object>> badRequest = handler.handleRuntimeException(
                new RuntimeException("Grup ismi kullanılmış!"), webRequest);
        assertEquals(HttpStatus.BAD_REQUEST, badRequest.getStatusCode());
        assertEquals(400, badRequest.getBody().get("status"));
    }
}
