package com.talksy.controller;

import com.talksy.dto.CreateTaskRequest;
import com.talksy.dto.TaskDto;
import com.talksy.dto.UpdateTaskRequest;
import com.talksy.dto.UpdateTaskStatusRequest;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.TaskService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/tasks")
public class TaskController {

    private final TaskService taskService;
    private final CurrentUserResolver currentUserResolver;

    public TaskController(TaskService taskService, CurrentUserResolver currentUserResolver) {
        this.taskService = taskService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public ResponseEntity<List<TaskDto>> listTasks(
            @PathVariable Long workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String search,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        List<TaskDto> tasks = taskService.getTasks(workspaceId, status, assigneeId, source, search, currentUser);
        return ResponseEntity.ok(tasks);
    }

    @PostMapping
    public ResponseEntity<TaskDto> createTask(
            @PathVariable Long workspaceId,
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        TaskDto created = taskService.createTask(workspaceId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{taskId}")
    public ResponseEntity<TaskDto> getTask(
            @PathVariable Long workspaceId,
            @PathVariable Long taskId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        TaskDto task = taskService.getTaskById(workspaceId, taskId, currentUser);
        return ResponseEntity.ok(task);
    }

    @PutMapping("/{taskId}")
    public ResponseEntity<TaskDto> updateTask(
            @PathVariable Long workspaceId,
            @PathVariable Long taskId,
            @Valid @RequestBody UpdateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        TaskDto updated = taskService.updateTask(workspaceId, taskId, request, currentUser);
        return ResponseEntity.ok(updated);
    }

    @PatchMapping("/{taskId}/status")
    public ResponseEntity<TaskDto> updateTaskStatus(
            @PathVariable Long workspaceId,
            @PathVariable Long taskId,
            @Valid @RequestBody UpdateTaskStatusRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        TaskDto updated = taskService.updateTaskStatus(workspaceId, taskId, request.getStatus(), currentUser);
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/{taskId}")
    public ResponseEntity<Void> deleteTask(
            @PathVariable Long workspaceId,
            @PathVariable Long taskId,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        taskService.deleteTask(workspaceId, taskId, currentUser);
        return ResponseEntity.noContent().build();
    }
}
