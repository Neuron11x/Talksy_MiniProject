package com.talksy.config;

import com.talksy.controller.HealthController;
import com.talksy.service.DatabaseHealthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import org.springframework.context.annotation.Import;

@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class})
class CorsConfigurationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DatabaseHealthService databaseHealthService;

    @Test
    void corsPermitsConfiguredFrontendOrigin() throws Exception {
        when(databaseHealthService.isDatabaseHealthy()).thenReturn(true);

        mockMvc.perform(options("/api/health")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }
}
