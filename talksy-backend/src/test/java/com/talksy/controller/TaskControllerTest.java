package com.talksy.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.CreateTaskRequest;
import com.talksy.dto.TaskDto;
import com.talksy.dto.UpdateTaskRequest;
import com.talksy.dto.UpdateTaskStatusRequest;
import com.talksy.entity.User;
import com.talksy.exception.GlobalExceptionHandler;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.security.CustomAccessDeniedHandler;
import com.talksy.security.CustomAuthenticationEntryPoint;
import com.talksy.security.CurrentUserResolver;
import com.talksy.security.JwtService;
import com.talksy.security.SecurityConfig;
import com.talksy.service.TaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TaskController.class)
@Import({SecurityConfig.class, JwtService.class, CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class, GlobalExceptionHandler.class})
class TaskControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private TaskService taskService;

    @MockitoBean
    private CurrentUserResolver currentUserResolver;

    private User testUser;
    private TaskDto sampleTask;

    @BeforeEach
    void setUp() {
        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("alex@talksy.local");
        testUser.setFullName("Alex Chen");

        when(currentUserResolver.resolve(any())).thenReturn(testUser);

        sampleTask = new TaskDto();
        sampleTask.setId(100L);
        sampleTask.setWorkspaceId(1L);
        sampleTask.setTitle("Implement Tasks API");
        sampleTask.setStatus("PENDING");
        sampleTask.setPriority("HIGH");
        sampleTask.setDueDate(LocalDate.of(2026, 10, 25));
        sampleTask.setDueTime("5:00 PM");
        sampleTask.setDueLabel("Tomorrow, 5:00 PM");
    }

    @Test
    void listTasksReturns200WithTaskList() throws Exception {
        when(taskService.getTasks(eq(1L), any(), any(), any(), any(), eq(testUser)))
                .thenReturn(List.of(sampleTask));

        mockMvc.perform(get("/api/workspaces/1/tasks")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(100))
                .andExpect(jsonPath("$[0].title").value("Implement Tasks API"))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
    }

    @Test
    void createTaskWithValidPayloadReturns201Created() throws Exception {
        CreateTaskRequest req = new CreateTaskRequest();
        req.setTitle("Finish WebSocket STOMP");
        req.setDescription("Subscribe to channel topics");
        req.setPriority("HIGH");

        when(taskService.createTask(eq(1L), any(CreateTaskRequest.class), eq(testUser)))
                .thenReturn(sampleTask);

        mockMvc.perform(post("/api/workspaces/1/tasks")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.title").value("Implement Tasks API"));
    }

    @Test
    void createTaskWithBlankTitleReturns400BadRequest() throws Exception {
        CreateTaskRequest req = new CreateTaskRequest();
        req.setTitle("   "); // blank title fails validation

        mockMvc.perform(post("/api/workspaces/1/tasks")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.title").isNotEmpty());
    }

    @Test
    void getTaskReturns200WhenFound() throws Exception {
        when(taskService.getTaskById(eq(1L), eq(100L), eq(testUser))).thenReturn(sampleTask);

        mockMvc.perform(get("/api/workspaces/1/tasks/100")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(100))
                .andExpect(jsonPath("$.title").value("Implement Tasks API"));
    }

    @Test
    void getTaskReturns403WhenUserIsNotWorkspaceMember() throws Exception {
        when(taskService.getTaskById(eq(1L), eq(100L), eq(testUser)))
                .thenThrow(new AccessDeniedException("User is not a member of this workspace"));

        mockMvc.perform(get("/api/workspaces/1/tasks/100")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    void getTaskReturns404WhenTaskNotFound() throws Exception {
        when(taskService.getTaskById(eq(1L), eq(999L), eq(testUser)))
                .thenThrow(new ResourceNotFoundException("Task", "id", 999L));

        mockMvc.perform(get("/api/workspaces/1/tasks/999")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void updateTaskStatusReturns200WithUpdatedStatus() throws Exception {
        sampleTask.setStatus("COMPLETED");
        when(taskService.updateTaskStatus(eq(1L), eq(100L), eq("COMPLETED"), eq(testUser)))
                .thenReturn(sampleTask);

        UpdateTaskStatusRequest req = new UpdateTaskStatusRequest("COMPLETED");

        mockMvc.perform(patch("/api/workspaces/1/tasks/100/status")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void deleteTaskReturns204NoContent() throws Exception {
        doNothing().when(taskService).deleteTask(eq(1L), eq(100L), eq(testUser));

        mockMvc.perform(delete("/api/workspaces/1/tasks/100")
                        .with(jwt().jwt(j -> j.claim("userId", 1L).subject("alex@talksy.local"))))
                .andExpect(status().isNoContent());

        verify(taskService, times(1)).deleteTask(1L, 100L, testUser);
    }

    @Test
    void unauthenticatedRequestReturns401Unauthorized() throws Exception {
        mockMvc.perform(get("/api/workspaces/1/tasks"))
                .andExpect(status().isUnauthorized());
    }
}
