package com.talksy.service;

import com.talksy.dto.CreateTaskRequest;
import com.talksy.dto.TaskDto;
import com.talksy.dto.UpdateTaskRequest;
import com.talksy.entity.Task;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskServiceTest {

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private WorkspaceRepository workspaceRepository;

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ChannelMessageRepository channelMessageRepository;

    @InjectMocks
    private TaskService taskService;

    private User currentUser;
    private User assigneeUser;
    private Workspace workspace;
    private Task task;

    @BeforeEach
    void setUp() {
        currentUser = new User();
        currentUser.setId(10L);
        currentUser.setEmail("creator@example.com");
        currentUser.setFullName("Creator User");

        assigneeUser = new User();
        assigneeUser.setId(20L);
        assigneeUser.setEmail("assignee@example.com");
        assigneeUser.setFullName("Assignee User");

        workspace = new Workspace();
        workspace.setId(1L);
        workspace.setName("Acme Workspace");
        workspace.setSlug("acme-ws");

        task = new Task();
        task.setId(100L);
        task.setWorkspace(workspace);
        task.setCreator(currentUser);
        task.setAssignee(assigneeUser);
        task.setTitle("Design Authentication Flow");
        task.setDescription("Review JWT tokens and refresh rotations");
        task.setStatus("PENDING");
        task.setPriority("HIGH");
        task.setDueDate(LocalDate.now().plusDays(1));
        task.setDueTime("5:00 PM");
        task.setChannelTag("#proj-auth");
        task.setSource("MANUAL");
    }

    @Test
    void getTasksSuccessfullyReturnsListWhenMember() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(taskRepository.searchTasks(1L, "PENDING", null, null, null)).thenReturn(List.of(task));

        List<TaskDto> result = taskService.getTasks(1L, "PENDING", null, null, null, currentUser);

        assertEquals(1, result.size());
        assertEquals("Design Authentication Flow", result.get(0).getTitle());
        assertEquals("HIGH", result.get(0).getPriority());
        assertEquals(20L, result.get(0).getAssignee().getId());
        assertEquals("Tomorrow, 5:00 PM", result.get(0).getDueLabel());
    }

    @Test
    void getTasksThrowsAccessDeniedWhenNotMember() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(false);

        assertThrows(AccessDeniedException.class, () ->
                taskService.getTasks(1L, null, null, null, null, currentUser));
    }

    @Test
    void getTaskByIdReturnsTaskDetails() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(taskRepository.findByIdAndWorkspaceIdWithDetails(100L, 1L)).thenReturn(Optional.of(task));

        TaskDto dto = taskService.getTaskById(1L, 100L, currentUser);

        assertNotNull(dto);
        assertEquals(100L, dto.getId());
        assertEquals("Design Authentication Flow", dto.getTitle());
    }

    @Test
    void getTaskByIdThrowsNotFoundWhenTaskMissing() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(taskRepository.findByIdAndWorkspaceIdWithDetails(999L, 1L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
                taskService.getTaskById(1L, 999L, currentUser));
    }

    @Test
    void createTaskSuccessfullyPersistsAndReturnsDto() {
        CreateTaskRequest req = new CreateTaskRequest();
        req.setTitle("New Staging Task");
        req.setDescription("Prepare staging smoke test");
        req.setPriority("MEDIUM");
        req.setAssigneeId(20L);
        req.setDueDate(LocalDate.now());
        req.setDueTime("6:00 PM");
        req.setChannelTag("#general");

        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(workspaceRepository.findById(1L)).thenReturn(Optional.of(workspace));
        when(userRepository.findById(20L)).thenReturn(Optional.of(assigneeUser));
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 20L)).thenReturn(true);
        when(taskRepository.save(any(Task.class))).thenAnswer(invocation -> {
            Task t = invocation.getArgument(0);
            t.setId(101L);
            return t;
        });

        TaskDto created = taskService.createTask(1L, req, currentUser);

        assertNotNull(created);
        assertEquals(101L, created.getId());
        assertEquals("New Staging Task", created.getTitle());
        assertEquals("PENDING", created.getStatus());
        assertEquals("Today, 6:00 PM", created.getDueLabel());
        verify(taskRepository, times(1)).save(any(Task.class));
    }

    @Test
    void createTaskThrowsIllegalArgumentWhenAssigneeNotInWorkspace() {
        CreateTaskRequest req = new CreateTaskRequest();
        req.setTitle("Task with outsider assignee");
        req.setAssigneeId(99L);

        User outsider = new User();
        outsider.setId(99L);

        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(workspaceRepository.findById(1L)).thenReturn(Optional.of(workspace));
        when(userRepository.findById(99L)).thenReturn(Optional.of(outsider));
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 99L)).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () ->
                taskService.createTask(1L, req, currentUser));
    }

    @Test
    void updateTaskUpdatesFieldsSuccessfully() {
        UpdateTaskRequest updateReq = new UpdateTaskRequest();
        updateReq.setTitle("Updated Task Title");
        updateReq.setStatus("IN_PROGRESS");
        updateReq.setPriority("URGENT");

        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(taskRepository.findById(100L)).thenReturn(Optional.of(task));
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        TaskDto updated = taskService.updateTask(1L, 100L, updateReq, currentUser);

        assertEquals("Updated Task Title", updated.getTitle());
        assertEquals("IN_PROGRESS", updated.getStatus());
        assertEquals("URGENT", updated.getPriority());
    }

    @Test
    void updateTaskStatusModifiesStatusField() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(taskRepository.findById(100L)).thenReturn(Optional.of(task));
        when(taskRepository.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        TaskDto updated = taskService.updateTaskStatus(1L, 100L, "COMPLETED", currentUser);

        assertEquals("COMPLETED", updated.getStatus());
    }

    @Test
    void deleteTaskRemovesEntityWhenMember() {
        when(workspaceRepository.existsById(1L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(taskRepository.findById(100L)).thenReturn(Optional.of(task));

        taskService.deleteTask(1L, 100L, currentUser);

        verify(taskRepository, times(1)).delete(task);
    }
}
