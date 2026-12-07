package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.AuthResponse;
import com.talksy.dto.LoginRequest;
import com.talksy.dto.RegisterRequest;
import com.talksy.dto.UserDto;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import com.talksy.service.AuthService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AuthService authService;

    @Test
    void csrfEndpointReturnsTokenAndSetsCookie() throws Exception {
        mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.headerName").isNotEmpty());
    }

    @Test
    void registerSuccessfullyReturns201AndSetsCookie() throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setFullName("Alex Chen");
        req.setEmail("alex@example.com");
        req.setPassword("ValidStrongPassword123!");
        req.setWorkspaceName("Acme Corp");
        req.setWorkspaceSlug("acme-corp");

        UserDto user = new UserDto();
        user.setId(1L);
        user.setEmail("alex@example.com");
        user.setFullName("Alex Chen");

        AuthResponse authResponse = new AuthResponse();
        authResponse.setAccessToken("fake-jwt-token");
        authResponse.setUser(user);

        when(authService.register(any(RegisterRequest.class)))
                .thenReturn(new AuthService.AuthResult(authResponse, "raw-refresh-token-123"));

        mockMvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(cookie().exists("talksy_refresh_token"))
                .andExpect(cookie().httpOnly("talksy_refresh_token", true))
                .andExpect(cookie().value("talksy_refresh_token", "raw-refresh-token-123"))
                .andExpect(jsonPath("$.accessToken").value("fake-jwt-token"))
                .andExpect(jsonPath("$.user.email").value("alex@example.com"));
    }

    @Test
    void registerFailsWithoutCsrf() throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setFullName("Alex Chen");
        req.setEmail("alex@example.com");
        req.setPassword("ValidStrongPassword123!");
        req.setWorkspaceName("Acme Corp");
        req.setWorkspaceSlug("acme-corp");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }

    @Test
    void registerWithInvalidDataReturns400() throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setFullName(""); // blank
        req.setEmail("not-an-email");
        req.setPassword("short");

        mockMvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors").exists());
    }

    @Test
    void loginSuccessfullyReturns200AndSetsCookie() throws Exception {
        LoginRequest req = new LoginRequest();
        req.setEmail("alex@example.com");
        req.setPassword("ValidStrongPassword123!");

        UserDto user = new UserDto();
        user.setId(1L);
        user.setEmail("alex@example.com");

        AuthResponse authResponse = new AuthResponse();
        authResponse.setAccessToken("fake-jwt-token");
        authResponse.setUser(user);

        when(authService.login(any(LoginRequest.class)))
                .thenReturn(new AuthService.AuthResult(authResponse, "raw-refresh-token-456"));

        mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(cookie().value("talksy_refresh_token", "raw-refresh-token-456"))
                .andExpect(jsonPath("$.accessToken").value("fake-jwt-token"));
    }

    @Test
    void loginFailsWithoutCsrf() throws Exception {
        LoginRequest req = new LoginRequest();
        req.setEmail("alex@example.com");
        req.setPassword("ValidStrongPassword123!");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }

    @Test
    void loginWithWrongPasswordReturns401() throws Exception {
        LoginRequest req = new LoginRequest();
        req.setEmail("alex@example.com");
        req.setPassword("wrong-password");

        when(authService.login(any(LoginRequest.class)))
                .thenThrow(new BadCredentialsException("Invalid email or password"));

        mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Invalid email or password"));
    }

    @Test
    void refreshSucceedsWithValidCookieAndCsrf() throws Exception {
        AuthResponse authResponse = new AuthResponse();
        authResponse.setAccessToken("new-jwt-token");

        when(authService.refresh("valid-refresh-token"))
                .thenReturn(new AuthService.AuthResult(authResponse, "rotated-refresh-token"));

        mockMvc.perform(post("/api/auth/refresh")
                        .with(csrf())
                        .cookie(new Cookie("talksy_refresh_token", "valid-refresh-token")))
                .andExpect(status().isOk())
                .andExpect(cookie().value("talksy_refresh_token", "rotated-refresh-token"))
                .andExpect(jsonPath("$.accessToken").value("new-jwt-token"));
    }

    @Test
    void refreshFailsWithoutCsrf() throws Exception {
        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("talksy_refresh_token", "valid-refresh-token")))
                .andExpect(status().isForbidden());
    }

    @Test
    void refreshFailsWithoutCookie() throws Exception {
        mockMvc.perform(post("/api/auth/refresh")
                        .with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutClearsCookieWithCsrf() throws Exception {
        mockMvc.perform(post("/api/auth/logout")
                        .with(csrf())
                        .cookie(new Cookie("talksy_refresh_token", "token-to-revoke")))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge("talksy_refresh_token", 0))
                .andExpect(jsonPath("$.message").value("Logged out successfully"));
    }

    @Test
    void logoutFailsWithoutCsrf() throws Exception {
        mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie("talksy_refresh_token", "token-to-revoke")))
                .andExpect(status().isForbidden());
    }

    @Test
    void meEndpointRejectsUnauthenticated() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meEndpointReturnsUserProfileWhenAuthenticated() throws Exception {
        UserDto user = new UserDto();
        user.setId(1L);
        user.setEmail("alex@example.com");
        user.setFullName("Alex Chen");

        when(authService.getCurrentUser("alex@example.com")).thenReturn(user);

        mockMvc.perform(get("/api/auth/me")
                        .with(jwt().jwt(builder -> builder.subject("alex@example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alex@example.com"))
                .andExpect(jsonPath("$.fullName").value("Alex Chen"));
    }
}
