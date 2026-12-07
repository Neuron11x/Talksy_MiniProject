package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.CreateReminderRequest;
import com.talksy.dto.ReminderDto;
import com.talksy.dto.UpdateReminderRequest;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.CurrentUserResolver;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import com.talksy.service.ReminderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ReminderController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class ReminderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ReminderService reminderService;

    @MockitoBean
    private CurrentUserResolver currentUserResolver;

    private User testUser;
    private ReminderDto sampleReminder;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("alex@talksy.local");
        testUser.setFullName("Alex Chen");

        when(currentUserResolver.resolve(any())).thenReturn(testUser);

        sampleReminder = new ReminderDto();
        sampleReminder.setId(200L);
        sampleReminder.setUserId(1L);
        sampleReminder.setTitle("Handover call");
        sampleReminder.setRemindAt(LocalDateTime.of(2026, 10, 25, 17, 0));
        sampleReminder.setIsCompleted(false);
    }

    @Test
    void listRemindersReturns200WithList() throws Exception {
        when(reminderService.getReminders(isNull(), eq(testUser))).thenReturn(List.of(sampleReminder));

        mockMvc.perform(get("/api/reminders")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(200))
                .andExpect(jsonPath("$[0].title").value("Handover call"))
                .andExpect(jsonPath("$[0].isCompleted").value(false));
    }

    @Test
    void createReminderWithValidBodyReturns201Created() throws Exception {
        CreateReminderRequest req = new CreateReminderRequest();
        req.setTitle("Team sync");
        req.setRemindAt(LocalDateTime.of(2026, 10, 25, 10, 0));

        when(reminderService.createReminder(any(CreateReminderRequest.class), eq(testUser)))
                .thenReturn(sampleReminder);

        mockMvc.perform(post("/api/reminders")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(200))
                .andExpect(jsonPath("$.title").value("Handover call"));
    }

    @Test
    void createReminderWithMissingTitleReturns400() throws Exception {
        CreateReminderRequest req = new CreateReminderRequest();
        req.setTitle("");
        req.setRemindAt(LocalDateTime.of(2026, 10, 25, 10, 0));

        mockMvc.perform(post("/api/reminders")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.title").isNotEmpty());
    }

    @Test
    void getReminderReturns200WhenOwned() throws Exception {
        when(reminderService.getReminderById(eq(200L), eq(testUser))).thenReturn(sampleReminder);

        mockMvc.perform(get("/api/reminders/200")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(200));
    }

    @Test
    void getReminderReturns403WhenBelongsToAnotherUser() throws Exception {
        when(reminderService.getReminderById(eq(200L), eq(testUser)))
                .thenThrow(new AccessDeniedException("Access denied: reminder belongs to another user"));

        mockMvc.perform(get("/api/reminders/200")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    void toggleReminderReturns200WithToggledStatus() throws Exception {
        sampleReminder.setIsCompleted(true);
        when(reminderService.toggleReminderComplete(eq(200L), eq(testUser))).thenReturn(sampleReminder);

        mockMvc.perform(patch("/api/reminders/200/toggle")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isCompleted").value(true));
    }

    @Test
    void deleteReminderReturns204NoContent() throws Exception {
        doNothing().when(reminderService).deleteReminder(eq(200L), eq(testUser));

        mockMvc.perform(delete("/api/reminders/200")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isNoContent());

        verify(reminderService, times(1)).deleteReminder(200L, testUser);
    }

    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        mockMvc.perform(get("/api/reminders"))
                .andExpect(status().isUnauthorized());
    }
}
