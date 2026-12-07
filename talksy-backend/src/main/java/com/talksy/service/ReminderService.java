package com.talksy.service;

import com.talksy.dto.CreateReminderRequest;
import com.talksy.dto.ReminderDto;
import com.talksy.dto.UpdateReminderRequest;
import com.talksy.entity.Reminder;
import com.talksy.entity.Task;
import com.talksy.entity.User;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.ReminderRepository;
import com.talksy.repository.TaskRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ReminderService {

    private final ReminderRepository reminderRepository;
    private final TaskRepository taskRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;

    public ReminderService(ReminderRepository reminderRepository,
                           TaskRepository taskRepository,
                           WorkspaceMembershipRepository workspaceMembershipRepository) {
        this.reminderRepository = reminderRepository;
        this.taskRepository = taskRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
    }

    /**
     * Lists reminders for the authenticated user, optionally filtered by completed status.
     */
    @Transactional(readOnly = true)
    public List<ReminderDto> getReminders(Boolean isCompleted, User currentUser) {
        List<Reminder> reminders;
        if (isCompleted == null) {
            reminders = reminderRepository.findByUserIdWithTaskOrderByRemindAtAsc(currentUser.getId());
        } else {
            reminders = reminderRepository.findByUserIdAndIsCompletedWithTaskOrderByRemindAtAsc(currentUser.getId(), isCompleted);
        }
        return reminders.stream().map(this::toReminderDto).toList();
    }

    /**
     * Retrieves a single reminder by ID, verifying user ownership.
     */
    @Transactional(readOnly = true)
    public ReminderDto getReminderById(Long reminderId, User currentUser) {
        Reminder reminder = findAndVerifyOwnership(reminderId, currentUser);
        return toReminderDto(reminder);
    }

    /**
     * Creates a new reminder for the authenticated user.
     */
    @Transactional
    public ReminderDto createReminder(CreateReminderRequest request, User currentUser) {
        Task task = null;
        if (request.getTaskId() != null) {
            task = taskRepository.findById(request.getTaskId())
                    .orElseThrow(() -> new ResourceNotFoundException("Task", "id", request.getTaskId()));

            if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(task.getWorkspace().getId(), currentUser.getId())) {
                throw new AccessDeniedException("Cannot link reminder to task in workspace you do not belong to");
            }
        }

        Reminder reminder = new Reminder();
        reminder.setUser(currentUser);
        reminder.setTask(task);
        reminder.setTitle(request.getTitle().trim());
        reminder.setRemindAt(request.getRemindAt());
        reminder.setIsCompleted(false);

        Reminder saved = reminderRepository.save(reminder);
        return toReminderDto(saved);
    }

    /**
     * Updates an existing reminder, verifying ownership.
     */
    @Transactional
    public ReminderDto updateReminder(Long reminderId, UpdateReminderRequest request, User currentUser) {
        Reminder reminder = findAndVerifyOwnership(reminderId, currentUser);

        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            reminder.setTitle(request.getTitle().trim());
        }
        if (request.getRemindAt() != null) {
            reminder.setRemindAt(request.getRemindAt());
        }
        if (request.getIsCompleted() != null) {
            reminder.setIsCompleted(request.getIsCompleted());
        }
        if (request.getTaskId() != null) {
            if (request.getTaskId() <= 0) {
                reminder.setTask(null);
            } else {
                Task task = taskRepository.findById(request.getTaskId())
                        .orElseThrow(() -> new ResourceNotFoundException("Task", "id", request.getTaskId()));

                if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(task.getWorkspace().getId(), currentUser.getId())) {
                    throw new AccessDeniedException("Cannot link reminder to task in workspace you do not belong to");
                }
                reminder.setTask(task);
            }
        }

        Reminder updated = reminderRepository.save(reminder);
        return toReminderDto(updated);
    }

    /**
     * Toggles the completed status of an existing reminder.
     */
    @Transactional
    public ReminderDto toggleReminderComplete(Long reminderId, User currentUser) {
        Reminder reminder = findAndVerifyOwnership(reminderId, currentUser);
        reminder.setIsCompleted(!Boolean.TRUE.equals(reminder.getIsCompleted()));

        Reminder updated = reminderRepository.save(reminder);
        return toReminderDto(updated);
    }

    /**
     * Deletes a reminder, verifying user ownership.
     */
    @Transactional
    public void deleteReminder(Long reminderId, User currentUser) {
        Reminder reminder = findAndVerifyOwnership(reminderId, currentUser);
        reminderRepository.delete(reminder);
    }

    private Reminder findAndVerifyOwnership(Long reminderId, User currentUser) {
        return reminderRepository.findById(reminderId)
                .map(r -> {
                    if (!r.getUser().getId().equals(currentUser.getId())) {
                        throw new AccessDeniedException("Access denied: reminder belongs to another user");
                    }
                    return r;
                })
                .orElseThrow(() -> new ResourceNotFoundException("Reminder", "id", reminderId));
    }

    public ReminderDto toReminderDto(Reminder reminder) {
        ReminderDto dto = new ReminderDto();
        dto.setId(reminder.getId());
        dto.setUserId(reminder.getUser() != null ? reminder.getUser().getId() : null);

        if (reminder.getTask() != null) {
            dto.setTaskId(reminder.getTask().getId());
            dto.setTaskTitle(reminder.getTask().getTitle());
        }

        dto.setTitle(reminder.getTitle());
        dto.setRemindAt(reminder.getRemindAt());
        dto.setIsCompleted(reminder.getIsCompleted());
        dto.setCreatedAt(reminder.getCreatedAt());
        dto.setUpdatedAt(reminder.getUpdatedAt());

        return dto;
    }
}
