package com.talksy.service;

import com.talksy.dto.CreateTaskRequest;
import com.talksy.dto.TaskDto;
import com.talksy.dto.UpdateTaskRequest;
import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.ChannelMessage;
import com.talksy.entity.DirectMessage;
import com.talksy.entity.Task;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.ChannelMessageRepository;
import com.talksy.repository.DirectMessageRepository;
import com.talksy.repository.TaskRepository;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class TaskService {

    private final TaskRepository taskRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final UserRepository userRepository;
    private final ChannelMessageRepository channelMessageRepository;
    private final DirectMessageRepository directMessageRepository;

    public TaskService(TaskRepository taskRepository,
                       WorkspaceRepository workspaceRepository,
                       WorkspaceMembershipRepository workspaceMembershipRepository,
                       UserRepository userRepository,
                       ChannelMessageRepository channelMessageRepository,
                       DirectMessageRepository directMessageRepository) {
        this.taskRepository = taskRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.userRepository = userRepository;
        this.channelMessageRepository = channelMessageRepository;
        this.directMessageRepository = directMessageRepository;
    }

    /**
     * Lists tasks for a workspace with optional filters for status, assigneeId, source, and search keyword.
     */
    @Transactional(readOnly = true)
    public List<TaskDto> getTasks(Long workspaceId, String status, Long assigneeId, String source, String search, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        String cleanStatus = (status != null && !status.isBlank()) ? status.trim() : null;
        String cleanSource = (source != null && !source.isBlank()) ? source.trim() : null;
        String cleanSearch = (search != null && !search.isBlank()) ? search.trim() : null;

        List<Task> tasks = taskRepository.searchTasks(workspaceId, cleanStatus, assigneeId, cleanSource, cleanSearch);
        return tasks.stream().map(this::toTaskDto).toList();
    }

    /**
     * Retrieves a single task by ID within a workspace.
     */
    @Transactional(readOnly = true)
    public TaskDto getTaskById(Long workspaceId, Long taskId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        Task task = taskRepository.findByIdAndWorkspaceIdWithDetails(taskId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", taskId));

        return toTaskDto(task);
    }

    /**
     * Creates a new task in a workspace.
     */
    @Transactional
    public TaskDto createTask(Long workspaceId, CreateTaskRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace", "id", workspaceId));

        User assignee = null;
        if (request.getAssigneeId() != null) {
            assignee = userRepository.findById(request.getAssigneeId())
                    .orElseThrow(() -> new ResourceNotFoundException("User", "id", request.getAssigneeId()));

            if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, assignee.getId())) {
                throw new IllegalArgumentException("Assignee is not a member of this workspace");
            }
        }

        ChannelMessage sourceMessage = null;
        if (request.getSourceMessageId() != null) {
            sourceMessage = channelMessageRepository.findById(request.getSourceMessageId())
                    .filter(msg -> msg.getChannel() != null
                            && msg.getChannel().getWorkspace() != null
                            && msg.getChannel().getWorkspace().getId().equals(workspaceId))
                    .orElse(null);
        }

        DirectMessage sourceDmMessage = null;
        if (request.getSourceDmMessageId() != null) {
            sourceDmMessage = directMessageRepository.findById(request.getSourceDmMessageId())
                    .filter(msg -> msg.getConversation() != null
                            && msg.getConversation().getWorkspace() != null
                            && msg.getConversation().getWorkspace().getId().equals(workspaceId))
                    .orElse(null);
        }

        Task task = new Task();
        task.setWorkspace(workspace);
        task.setCreator(currentUser);
        task.setAssignee(assignee);
        task.setTitle(request.getTitle().trim());
        task.setDescription(request.getDescription());
        task.setStatus(request.getStatus() != null && !request.getStatus().isBlank() ? request.getStatus().trim() : "PENDING");
        task.setPriority(request.getPriority() != null && !request.getPriority().isBlank() ? request.getPriority().trim() : "MEDIUM");
        task.setDueDate(request.getDueDate());
        task.setDueTime(request.getDueTime());
        task.setChannelTag(request.getChannelTag());
        task.setSource(request.getSource() != null && !request.getSource().isBlank() ? request.getSource().trim() : "MANUAL");
        task.setSourceMessage(sourceMessage);
        task.setSourceDmMessage(sourceDmMessage);
        task.setSourceMessageIdsJson(request.getSourceMessageIdsJson());
        task.setSourceQuote(request.getSourceQuote());
        task.setSourceChannelName(request.getSourceChannelName());
        task.setSourceAuthorName(request.getSourceAuthorName());
        task.setSourceTimestamp(request.getSourceTimestamp());

        Task savedTask = taskRepository.save(task);
        return toTaskDto(savedTask);
    }

    /**
     * Updates an existing task in a workspace.
     */
    @Transactional
    public TaskDto updateTask(Long workspaceId, Long taskId, UpdateTaskRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", taskId));

        if (!task.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Task", "id", taskId);
        }

        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            task.setTitle(request.getTitle().trim());
        }
        if (request.getDescription() != null) {
            task.setDescription(request.getDescription());
        }
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            task.setStatus(request.getStatus().trim());
        }
        if (request.getPriority() != null && !request.getPriority().isBlank()) {
            task.setPriority(request.getPriority().trim());
        }
        if (request.getAssigneeId() != null) {
            if (request.getAssigneeId() <= 0) {
                task.setAssignee(null);
            } else {
                User assignee = userRepository.findById(request.getAssigneeId())
                        .orElseThrow(() -> new ResourceNotFoundException("User", "id", request.getAssigneeId()));
                if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, assignee.getId())) {
                    throw new IllegalArgumentException("Assignee is not a member of this workspace");
                }
                task.setAssignee(assignee);
            }
        }
        if (request.getDueDate() != null) {
            task.setDueDate(request.getDueDate());
        }
        if (request.getDueTime() != null) {
            task.setDueTime(request.getDueTime());
        }
        if (request.getChannelTag() != null) {
            task.setChannelTag(request.getChannelTag());
        }
        if (request.getSource() != null && !request.getSource().isBlank()) {
            task.setSource(request.getSource().trim());
        }
        if (request.getSourceMessageId() != null) {
            ChannelMessage msg = channelMessageRepository.findById(request.getSourceMessageId()).orElse(null);
            task.setSourceMessage(msg);
        }
        if (request.getSourceQuote() != null) {
            task.setSourceQuote(request.getSourceQuote());
        }
        if (request.getSourceChannelName() != null) {
            task.setSourceChannelName(request.getSourceChannelName());
        }
        if (request.getSourceAuthorName() != null) {
            task.setSourceAuthorName(request.getSourceAuthorName());
        }
        if (request.getSourceTimestamp() != null) {
            task.setSourceTimestamp(request.getSourceTimestamp());
        }

        Task updatedTask = taskRepository.save(task);
        return toTaskDto(updatedTask);
    }

    /**
     * Updates only the status of an existing task (e.g. toggling PENDING <-> COMPLETED).
     */
    @Transactional
    public TaskDto updateTaskStatus(Long workspaceId, Long taskId, String status, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", taskId));

        if (!task.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Task", "id", taskId);
        }

        task.setStatus(status.trim());
        Task updatedTask = taskRepository.save(task);
        return toTaskDto(updatedTask);
    }

    /**
     * Deletes a task from a workspace.
     */
    @Transactional
    public void deleteTask(Long workspaceId, Long taskId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task", "id", taskId));

        if (!task.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Task", "id", taskId);
        }

        taskRepository.delete(task);
    }

    /**
     * Validates that the specified user is a member of the given workspace.
     */
    private void validateWorkspaceMembership(Long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of workspace id " + workspaceId);
        }
    }

    public TaskDto toTaskDto(Task task) {
        TaskDto dto = new TaskDto();
        dto.setId(task.getId());
        dto.setWorkspaceId(task.getWorkspace() != null ? task.getWorkspace().getId() : null);
        dto.setTitle(task.getTitle());
        dto.setDescription(task.getDescription());
        dto.setStatus(task.getStatus());
        dto.setPriority(task.getPriority());

        if (task.getAssignee() != null) {
            dto.setAssignee(toUserSummaryDto(task.getAssignee()));
        }

        if (task.getCreator() != null) {
            dto.setCreator(toUserSummaryDto(task.getCreator()));
        }

        dto.setDueDate(task.getDueDate());
        dto.setDueTime(task.getDueTime());
        dto.setDueLabel(computeDueLabel(task.getDueDate(), task.getDueTime()));
        dto.setChannelTag(task.getChannelTag());
        dto.setSource(task.getSource());

        if (task.getSourceMessage() != null) {
            dto.setSourceMessageId(task.getSourceMessage().getId());
        }

        if (task.getSourceDmMessage() != null) {
            dto.setSourceDmMessageId(task.getSourceDmMessage().getId());
        }

        if (task.getSourceMeeting() != null) {
            dto.setSourceMeetingId(task.getSourceMeeting().getId());
        }

        dto.setSourceQuote(task.getSourceQuote());
        dto.setSourceChannelName(task.getSourceChannelName());
        dto.setSourceAuthorName(task.getSourceAuthorName());
        dto.setSourceTimestamp(task.getSourceTimestamp());
        dto.setSourceMessageIdsJson(task.getSourceMessageIdsJson());
        dto.setCreatedAt(task.getCreatedAt());
        dto.setUpdatedAt(task.getUpdatedAt());

        return dto;
    }

    private UserSummaryDto toUserSummaryDto(User user) {
        return new UserSummaryDto(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getDisplayName(),
                user.getInitials(),
                user.getAvatarColor()
        );
    }

    private String computeDueLabel(LocalDate dueDate, String dueTime) {
        if (dueDate == null) {
            return null;
        }
        LocalDate today = LocalDate.now();
        String timeSuffix = (dueTime != null && !dueTime.isBlank()) ? ", " + dueTime : "";
        if (dueDate.isEqual(today)) {
            return "Today" + timeSuffix;
        } else if (dueDate.isEqual(today.plusDays(1))) {
            return "Tomorrow" + timeSuffix;
        } else if (dueDate.isEqual(today.minusDays(1))) {
            return "Yesterday" + timeSuffix;
        }
        return dueDate.toString() + timeSuffix;
    }
}
