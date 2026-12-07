package com.talksy.service.intelligence;

import com.talksy.dto.*;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import com.talksy.service.MeetingService;
import com.talksy.service.NotificationService;
import com.talksy.service.ReminderService;
import com.talksy.service.TaskService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

@Service
public class ActionSuggestionService {

    private final ActionSuggestionRepository actionSuggestionRepository;
    private final ActionSuggestionDismissalRepository dismissalRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final ChannelRepository channelRepository;
    private final ChannelMembershipRepository channelMembershipRepository;
    private final DirectConversationRepository directConversationRepository;
    private final DirectConversationMembershipRepository dmMembershipRepository;
    private final UserRepository userRepository;
    private final TaskRepository taskRepository;
    private final MeetingRepository meetingRepository;
    private final TaskService taskService;
    private final MeetingService meetingService;
    private final ReminderService reminderService;
    private final NotificationService notificationService;
    private final ActionSuggestionMapper mapper;

    public ActionSuggestionService(
            ActionSuggestionRepository actionSuggestionRepository,
            ActionSuggestionDismissalRepository dismissalRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            ChannelRepository channelRepository,
            ChannelMembershipRepository channelMembershipRepository,
            DirectConversationRepository directConversationRepository,
            DirectConversationMembershipRepository dmMembershipRepository,
            UserRepository userRepository,
            TaskRepository taskRepository,
            MeetingRepository meetingRepository,
            TaskService taskService,
            MeetingService meetingService,
            ReminderService reminderService,
            NotificationService notificationService,
            ActionSuggestionMapper mapper) {
        this.actionSuggestionRepository = actionSuggestionRepository;
        this.dismissalRepository = dismissalRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.channelRepository = channelRepository;
        this.channelMembershipRepository = channelMembershipRepository;
        this.directConversationRepository = directConversationRepository;
        this.dmMembershipRepository = dmMembershipRepository;
        this.userRepository = userRepository;
        this.taskRepository = taskRepository;
        this.meetingRepository = meetingRepository;
        this.taskService = taskService;
        this.meetingService = meetingService;
        this.reminderService = reminderService;
        this.notificationService = notificationService;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<ActionSuggestionDto> getChannelSuggestions(Long workspaceId, Long channelId, User currentUser) {
        validateWorkspaceAndChannelAccess(workspaceId, channelId, currentUser.getId());
        return actionSuggestionRepository.findVisibleByChannelId(channelId, currentUser.getId())
                .stream()
                .map(mapper::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActionSuggestionDto> getDmSuggestions(Long conversationId, User currentUser) {
        validateDmAccess(conversationId, currentUser.getId());
        return actionSuggestionRepository.findVisibleByDirectConversationId(conversationId, currentUser.getId())
                .stream()
                .map(mapper::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActionSuggestionDto> getWorkspaceSuggestions(Long workspaceId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        return actionSuggestionRepository.findVisibleByWorkspaceId(workspaceId, currentUser.getId())
                .stream()
                .filter(s -> canAccessSuggestionScope(s, currentUser.getId()))
                .map(mapper::toDto)
                .toList();
    }

    @Transactional
    public ActionSuggestionDto updateSuggestion(Long suggestionId, UpdateActionSuggestionRequest request, User currentUser) {
        ActionSuggestion s = actionSuggestionRepository.findByIdForUpdate(suggestionId)
                .orElseThrow(() -> new ResourceNotFoundException("ActionSuggestion", "id", suggestionId));
        verifySuggestionAccess(s, currentUser);

        if (s.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.ACCEPTED
                || s.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.REJECTED
                || s.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.EXPIRED) {
            throw new IllegalStateException("Cannot edit a suggestion in status " + s.getLifecycleStatus());
        }

        Long workspaceId = s.getWorkspace().getId();

        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            s.setTitle(request.getTitle().trim());
        }
        if (request.getDescription() != null) {
            s.setDescription(request.getDescription().trim());
        }
        if (request.getPriority() != null && !request.getPriority().isBlank()) {
            String p = request.getPriority().trim().toUpperCase(Locale.ROOT);
            if (!Set.of("LOW", "MEDIUM", "HIGH", "URGENT").contains(p)) {
                throw new IllegalArgumentException("Invalid priority: " + request.getPriority());
            }
            s.setPriority(p);
        }
        if (Boolean.TRUE.equals(request.getClearAssignee())) {
            s.setSuggestedAssignee(null);
            s.setSuggestedAssigneeName(null);
        } else if (request.getSuggestedAssigneeId() != null) {
            User assignee = resolveWorkspaceMember(workspaceId, request.getSuggestedAssigneeId());
            s.setSuggestedAssignee(assignee);
            s.setSuggestedAssigneeName(displayName(assignee));
        }

        if (Boolean.TRUE.equals(request.getClearDueDate())) {
            s.setDueDate(null);
            s.setDueTime(null);
        } else if (request.getDueDate() != null) {
            s.setDueDate(request.getDueDate());
        }
        if (request.getDueTime() != null) {
            s.setDueTime(request.getDueTime().isBlank() ? null : request.getDueTime().trim());
        }

        if (request.getProposedStartTime() != null) {
            s.setProposedStartTime(request.getProposedStartTime());
            s.setDueDate(null);
        }
        if (request.getProposedEndTime() != null) {
            s.setProposedEndTime(request.getProposedEndTime());
        }
        if (s.getProposedStartTime() != null && s.getProposedEndTime() != null
                && s.getProposedStartTime().isAfter(s.getProposedEndTime())) {
            throw new IllegalArgumentException("Meeting start time must be before end time");
        }
        if (request.getTimezone() != null && !request.getTimezone().isBlank()) {
            s.setTimezone(request.getTimezone().trim());
        }
        if (request.getParticipantIds() != null) {
            LinkedHashSet<Long> validIds = new LinkedHashSet<>();
            for (Long pid : request.getParticipantIds()) {
                if (pid != null) {
                    resolveWorkspaceMember(workspaceId, pid);
                    validIds.add(pid);
                }
            }
            s.setParticipantIdsJson(mapper.writeLongList(new ArrayList<>(validIds)));
        }

        if (s.getActionType() == ActionSuggestion.ActionType.MEETING) {
            List<String> missing = new ArrayList<>();
            if (s.getTitle() == null || s.getTitle().isBlank() || s.getTitle().equalsIgnoreCase("Team Meeting")) {
                if (s.getTitle() == null || s.getTitle().isBlank()) missing.add("title");
            }
            if (s.getProposedStartTime() == null) {
                if (s.getDueDate() == null) missing.add("date");
                missing.add("time");
            }
            s.setMissingFieldsJson(mapper.writeStringList(missing));
            if (missing.isEmpty()) {
                s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.PENDING);
                s.setClarificationPrompt(null);
            } else {
                s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.NEEDS_DETAILS);
            }
        }

        ActionSuggestion saved = actionSuggestionRepository.save(s);
        mapper.broadcastSuggestionEvent(saved, "UPSERT");
        return mapper.toDto(saved);
    }

    @Transactional
    public ActionSuggestionDto acceptSuggestion(Long suggestionId, AcceptActionSuggestionRequest req, User currentUser) {
        ActionSuggestion s = actionSuggestionRepository.findByIdForUpdate(suggestionId)
                .orElseThrow(() -> new ResourceNotFoundException("ActionSuggestion", "id", suggestionId));
        verifySuggestionAccess(s, currentUser);

        if (s.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.ACCEPTED
                || s.getCreatedTask() != null
                || s.getCreatedMeeting() != null) {
            throw new IllegalStateException("Action suggestion has already been accepted");
        }
        if (s.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.REJECTED
                || s.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.EXPIRED) {
            throw new IllegalStateException("Cannot accept suggestion in status " + s.getLifecycleStatus());
        }

        AcceptActionSuggestionRequest effective = req != null ? req : new AcceptActionSuggestionRequest();
        Long workspaceId = s.getWorkspace().getId();

        if (s.getActionType() == ActionSuggestion.ActionType.TASK) {
            acceptAsTask(s, effective, workspaceId, currentUser);
        } else if (s.getActionType() == ActionSuggestion.ActionType.MEETING) {
            acceptAsMeeting(s, effective, workspaceId, currentUser);
        } else {
            throw new IllegalArgumentException("Unsupported action type for acceptance: " + s.getActionType());
        }

        s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.ACCEPTED);
        s.setReviewedBy(currentUser);
        s.setReviewedAt(Instant.now());
        s.setMissingFieldsJson("[]");
        s.setClarificationPrompt(null);

        ActionSuggestion saved = actionSuggestionRepository.save(s);
        mapper.broadcastSuggestionEvent(saved, "ACCEPTED");
        return mapper.toDto(saved);
    }

    @Transactional
    public ActionSuggestionDto rejectSuggestion(Long suggestionId, RejectActionSuggestionRequest req, User currentUser) {
        ActionSuggestion s = actionSuggestionRepository.findByIdForUpdate(suggestionId)
                .orElseThrow(() -> new ResourceNotFoundException("ActionSuggestion", "id", suggestionId));
        verifySuggestionAccess(s, currentUser);

        if (s.getLifecycleStatus() == ActionSuggestion.LifecycleStatus.ACCEPTED) {
            throw new IllegalStateException("Cannot reject an already accepted suggestion");
        }

        boolean globalReject = req != null && Boolean.TRUE.equals(req.getGlobalReject());
        if (globalReject) {
            s.setLifecycleStatus(ActionSuggestion.LifecycleStatus.REJECTED);
            s.setReviewedBy(currentUser);
            s.setReviewedAt(Instant.now());
            ActionSuggestion saved = actionSuggestionRepository.save(s);
            mapper.broadcastSuggestionEvent(saved, "REJECTED");
            return mapper.toDto(saved);
        }

        // Default: personal dismissal so teammates can still act on this suggestion
        if (!dismissalRepository.existsBySuggestionIdAndUserId(s.getId(), currentUser.getId())) {
            dismissalRepository.save(new ActionSuggestionDismissal(s, currentUser));
        }
        return mapper.toDto(s);
    }

    // =========================================================================
    // Acceptance builders (reuse TaskService / MeetingService / ReminderService / NotificationService)
    // =========================================================================

    private void acceptAsTask(ActionSuggestion s,
                              AcceptActionSuggestionRequest req,
                              Long workspaceId,
                              User currentUser) {
        String title = (req.getTitle() != null && !req.getTitle().isBlank()) ? req.getTitle().trim() : s.getTitle();
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Task title is required");
        }
        String description = req.getDescription() != null ? req.getDescription().trim() : s.getDescription();
        String priority = (req.getPriority() != null && !req.getPriority().isBlank())
                ? req.getPriority().trim().toUpperCase(Locale.ROOT)
                : (s.getPriority() != null ? s.getPriority() : "MEDIUM");

        Long assigneeId = req.getAssigneeId() != null
                ? req.getAssigneeId()
                : (s.getSuggestedAssignee() != null ? s.getSuggestedAssignee().getId() : null);

        User assignee = null;
        if (assigneeId != null) {
            assignee = resolveWorkspaceMember(workspaceId, assigneeId);
        }

        LocalDate dueDate = req.getDueDate() != null ? req.getDueDate() : s.getDueDate();
        String dueTime = (req.getDueTime() != null && !req.getDueTime().isBlank())
                ? req.getDueTime().trim()
                : s.getDueTime();

        CreateTaskRequest taskReq = new CreateTaskRequest();
        taskReq.setTitle(title);
        taskReq.setDescription(description);
        taskReq.setStatus("PENDING");
        taskReq.setPriority(priority);
        taskReq.setAssigneeId(assignee != null ? assignee.getId() : null);
        taskReq.setDueDate(dueDate);
        taskReq.setDueTime(dueTime);
        taskReq.setChannelTag(s.getChannel() != null ? s.getChannel().getName() : "direct-message");
        taskReq.setSource("AI");
        taskReq.setSourceMessageId(s.getPrimaryChannelMessage() != null ? s.getPrimaryChannelMessage().getId() : null);
        taskReq.setSourceDmMessageId(s.getPrimaryDmMessage() != null ? s.getPrimaryDmMessage().getId() : null);
        taskReq.setSourceMessageIdsJson(s.getSourceMessageIdsJson());
        taskReq.setSourceQuote(s.getSourceExcerpt());
        taskReq.setSourceChannelName(s.getChannel() != null ? "#" + s.getChannel().getName() : "Direct Message");
        taskReq.setSourceAuthorName(s.getSourceAuthor() != null ? displayName(s.getSourceAuthor()) : null);
        taskReq.setSourceTimestamp(Instant.now().toString());

        TaskDto createdDto = taskService.createTask(workspaceId, taskReq, currentUser);
        Task createdTask = taskRepository.findById(createdDto.getId()).orElse(null);
        s.setCreatedTask(createdTask);

        // Reflect approved values on the suggestion record for audit trail
        s.setTitle(title);
        s.setDescription(description);
        s.setPriority(priority);
        s.setSuggestedAssignee(assignee);
        s.setSuggestedAssigneeName(assignee != null ? displayName(assignee) : null);
        s.setDueDate(dueDate);
        s.setDueTime(dueTime);

        if (dueDate != null && !Boolean.FALSE.equals(req.getCreateReminder())) {
            LocalTime reminderClock = parseLocalTimeOrDefault(dueTime, LocalTime.of(9, 0));
            CreateReminderRequest remReq = new CreateReminderRequest();
            remReq.setTitle("Task due: " + title);
            remReq.setRemindAt(LocalDateTime.of(dueDate, reminderClock));
            remReq.setTaskId(createdDto.getId());
            User reminderOwner = assignee != null ? assignee : currentUser;
            reminderService.createReminder(remReq, reminderOwner);
        }

        if (assignee != null) {
            notificationService.createNotification(
                    assignee,
                    s.getWorkspace(),
                    Notification.NotificationType.TASK_ASSIGNED,
                    "Task added from conversation",
                    title + (dueDate != null ? " (due " + dueDate + ")" : ""),
                    "/tasks",
                    createdTask,
                    null,
                    s,
                    currentUser
            );
        } else {
            notificationService.createNotification(
                    currentUser,
                    s.getWorkspace(),
                    Notification.NotificationType.TASK_CREATED,
                    "Task created from suggestion",
                    title,
                    "/tasks",
                    createdTask,
                    null,
                    s,
                    currentUser
            );
        }
    }

    private void acceptAsMeeting(ActionSuggestion s,
                                 AcceptActionSuggestionRequest req,
                                 Long workspaceId,
                                 User currentUser) {
        String title = (req.getTitle() != null && !req.getTitle().isBlank()) ? req.getTitle().trim() : s.getTitle();
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Meeting title is required");
        }
        String description = req.getDescription() != null ? req.getDescription().trim() : s.getDescription();

        LocalDateTime start = req.getScheduledStartTime() != null ? req.getScheduledStartTime() : s.getProposedStartTime();
        if (start == null) {
            throw new IllegalArgumentException("Scheduled start time is required to schedule this meeting");
        }
        LocalDateTime end = req.getScheduledEndTime() != null ? req.getScheduledEndTime() : s.getProposedEndTime();
        if (end == null) {
            end = start.plusHours(1);
        }
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("Meeting start time must be before end time");
        }

        String timezone = (req.getTimezone() != null && !req.getTimezone().isBlank())
                ? req.getTimezone().trim()
                : (s.getTimezone() != null ? s.getTimezone() : "Asia/Kolkata");

        LinkedHashSet<Long> participantIds = new LinkedHashSet<>();
        if (req.getParticipantIds() != null) {
            participantIds.addAll(req.getParticipantIds());
        } else {
            participantIds.addAll(mapper.parseLongList(s.getParticipantIdsJson()));
            if (s.getSourceAuthor() != null) {
                participantIds.add(s.getSourceAuthor().getId());
            }
        }

        List<User> verifiedInvitees = new ArrayList<>();
        List<Long> validParticipantIds = new ArrayList<>();
        for (Long pid : participantIds) {
            if (pid == null) continue;
            User participant = resolveWorkspaceMember(workspaceId, pid);
            validParticipantIds.add(participant.getId());
            if (!participant.getId().equals(currentUser.getId())) {
                verifiedInvitees.add(participant);
            }
        }

        CreateMeetingRequest meetingReq = new CreateMeetingRequest();
        meetingReq.setTitle(title);
        meetingReq.setDescription(description);
        meetingReq.setScheduledStartTime(start);
        meetingReq.setScheduledEndTime(end);
        meetingReq.setTimezone(timezone);
        meetingReq.setParticipantIds(validParticipantIds);
        meetingReq.setSourceChannelId(s.getChannel() != null ? s.getChannel().getId() : null);
        meetingReq.setSourceDmConversationId(s.getDirectConversation() != null ? s.getDirectConversation().getId() : null);
        meetingReq.setSourceMessageIdsJson(s.getSourceMessageIdsJson());

        MeetingDto createdDto = meetingService.createMeeting(workspaceId, meetingReq, currentUser);
        Meeting createdMeeting = meetingRepository.findById(createdDto.getId()).orElse(null);
        s.setCreatedMeeting(createdMeeting);

        s.setTitle(title);
        s.setDescription(description);
        s.setProposedStartTime(start);
        s.setProposedEndTime(end);
        s.setTimezone(timezone);
        s.setParticipantIdsJson(mapper.writeLongList(validParticipantIds));

        String meetingLink = "/meetings/" + createdDto.getId();

        if (!Boolean.FALSE.equals(req.getCreateReminder())) {
            LocalDateTime remindAt = start.minusMinutes(15);
            CreateReminderRequest remReq = new CreateReminderRequest();
            remReq.setTitle("Meeting: " + title);
            remReq.setRemindAt(remindAt);
            reminderService.createReminder(remReq, currentUser);
            for (User invitee : verifiedInvitees) {
                reminderService.createReminder(remReq, invitee);
            }
        }

        notificationService.createNotification(
                currentUser,
                s.getWorkspace(),
                Notification.NotificationType.MEETING_SCHEDULED,
                "Meeting scheduled: " + title,
                "Scheduled for " + start.toLocalDate() + " at " + start.toLocalTime(),
                meetingLink,
                null,
                createdMeeting,
                s,
                currentUser
        );
        for (User invitee : verifiedInvitees) {
            notificationService.createNotification(
                    invitee,
                    s.getWorkspace(),
                    Notification.NotificationType.MEETING_INVITE,
                    "Invited to meeting: " + title,
                    "Scheduled for " + start.toLocalDate() + " at " + start.toLocalTime(),
                    meetingLink,
                    null,
                    createdMeeting,
                    s,
                    currentUser
            );
        }
    }

    // =========================================================================
    // Authorization & lookup helpers
    // =========================================================================

    private void verifySuggestionAccess(ActionSuggestion s, User currentUser) {
        Long workspaceId = s.getWorkspace().getId();
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, currentUser.getId())) {
            throw new AccessDeniedException("Access denied: you are not a member of this workspace");
        }
        if (!canAccessSuggestionScope(s, currentUser.getId())) {
            throw new AccessDeniedException("Access denied: you do not have access to this conversation");
        }
    }

    private boolean canAccessSuggestionScope(ActionSuggestion s, Long userId) {
        if (s.getSourceType() == ActionSuggestion.SourceType.CHANNEL_MESSAGE && s.getChannel() != null) {
            if (Boolean.TRUE.equals(s.getChannel().getIsPrivate())) {
                return channelMembershipRepository.existsByChannelIdAndUserId(s.getChannel().getId(), userId);
            }
            return true;
        }
        if (s.getSourceType() == ActionSuggestion.SourceType.DIRECT_MESSAGE && s.getDirectConversation() != null) {
            return dmMembershipRepository.existsByConversationIdAndUserId(s.getDirectConversation().getId(), userId);
        }
        return true;
    }

    private void validateWorkspaceMembership(Long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of workspace " + workspaceId);
        }
    }

    private void validateWorkspaceAndChannelAccess(Long workspaceId, Long channelId, Long userId) {
        validateWorkspaceMembership(workspaceId, userId);
        Channel channel = channelRepository.findById(channelId)
                .orElseThrow(() -> new ResourceNotFoundException("Channel", "id", channelId));
        if (!channel.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Channel", "id", channelId);
        }
        if (Boolean.TRUE.equals(channel.getIsPrivate())
                && !channelMembershipRepository.existsByChannelIdAndUserId(channelId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of private channel " + channelId);
        }
    }

    private void validateDmAccess(Long conversationId, Long userId) {
        if (!directConversationRepository.existsById(conversationId)) {
            throw new ResourceNotFoundException("DirectConversation", "id", conversationId);
        }
        if (!dmMembershipRepository.existsByConversationIdAndUserId(conversationId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of DM conversation " + conversationId);
        }
    }

    private User resolveWorkspaceMember(Long workspaceId, Long userId) {
        User u = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, u.getId())) {
            throw new IllegalArgumentException("User id " + userId + " is not a member of this workspace");
        }
        return u;
    }

    private LocalTime parseLocalTimeOrDefault(String dueTime, LocalTime fallback) {
        if (dueTime == null || dueTime.isBlank()) return fallback;
        try {
            return LocalTime.parse(dueTime.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private String displayName(User user) {
        if (user == null) return null;
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) return user.getDisplayName().trim();
        if (user.getFullName() != null && !user.getFullName().isBlank()) return user.getFullName().trim();
        return user.getEmail();
    }
}

