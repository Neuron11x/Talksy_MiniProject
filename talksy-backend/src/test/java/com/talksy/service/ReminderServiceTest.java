package com.talksy.service;

import com.talksy.dto.CreateReminderRequest;
import com.talksy.dto.ReminderDto;
import com.talksy.dto.UpdateReminderRequest;
import com.talksy.entity.Reminder;
import com.talksy.entity.Task;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.ReminderRepository;
import com.talksy.repository.TaskRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReminderServiceTest {

    @Mock
    private ReminderRepository reminderRepository;

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;

    @InjectMocks
    private ReminderService reminderService;

    private User currentUser;
    private User otherUser;
    private Task task;
    private Reminder reminder;
    private LocalDateTime remindTime;

    @BeforeEach
    void setUp() {
        currentUser = new User();
        currentUser.setId(10L);
        currentUser.setEmail("user10@example.com");

        otherUser = new User();
        otherUser.setId(20L);
        otherUser.setEmail("other@example.com");

        Workspace workspace = new Workspace();
        workspace.setId(1L);

        task = new Task();
        task.setId(50L);
        task.setWorkspace(workspace);
        task.setTitle("Review Pull Request");

        remindTime = LocalDateTime.now().plusHours(3);

        reminder = new Reminder();
        reminder.setId(200L);
        reminder.setUser(currentUser);
        reminder.setTask(task);
        reminder.setTitle("Handover call");
        reminder.setRemindAt(remindTime);
        reminder.setIsCompleted(false);
    }

    @Test
    void getRemindersReturnsAllWhenCompletedIsNull() {
        when(reminderRepository.findByUserIdWithTaskOrderByRemindAtAsc(10L)).thenReturn(List.of(reminder));

        List<ReminderDto> list = reminderService.getReminders(null, currentUser);

        assertEquals(1, list.size());
        assertEquals("Handover call", list.get(0).getTitle());
        assertEquals(50L, list.get(0).getTaskId());
        assertEquals("Review Pull Request", list.get(0).getTaskTitle());
    }

    @Test
    void getRemindersFiltersByCompletedStatus() {
        when(reminderRepository.findByUserIdAndIsCompletedWithTaskOrderByRemindAtAsc(10L, false))
                .thenReturn(List.of(reminder));

        List<ReminderDto> list = reminderService.getReminders(false, currentUser);

        assertEquals(1, list.size());
        assertFalse(list.get(0).getIsCompleted());
    }

    @Test
    void getReminderByIdThrowsAccessDeniedWhenBelongsToAnotherUser() {
        Reminder foreignReminder = new Reminder();
        foreignReminder.setId(201L);
        foreignReminder.setUser(otherUser);

        when(reminderRepository.findById(201L)).thenReturn(Optional.of(foreignReminder));

        assertThrows(AccessDeniedException.class, () ->
                reminderService.getReminderById(201L, currentUser));
    }

    @Test
    void createReminderWithoutTaskSucceeds() {
        CreateReminderRequest req = new CreateReminderRequest();
        req.setTitle("Call dentist");
        req.setRemindAt(remindTime);

        when(reminderRepository.save(any(Reminder.class))).thenAnswer(inv -> {
            Reminder r = inv.getArgument(0);
            r.setId(300L);
            return r;
        });

        ReminderDto dto = reminderService.createReminder(req, currentUser);

        assertNotNull(dto);
        assertEquals(300L, dto.getId());
        assertEquals("Call dentist", dto.getTitle());
        assertNull(dto.getTaskId());
        assertFalse(dto.getIsCompleted());
    }

    @Test
    void createReminderWithTaskValidatesWorkspaceMembership() {
        CreateReminderRequest req = new CreateReminderRequest();
        req.setTitle("Deploy staging");
        req.setRemindAt(remindTime);
        req.setTaskId(50L);

        when(taskRepository.findById(50L)).thenReturn(Optional.of(task));
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(true);
        when(reminderRepository.save(any(Reminder.class))).thenAnswer(inv -> {
            Reminder r = inv.getArgument(0);
            r.setId(301L);
            return r;
        });

        ReminderDto dto = reminderService.createReminder(req, currentUser);

        assertNotNull(dto);
        assertEquals(50L, dto.getTaskId());
        assertEquals("Review Pull Request", dto.getTaskTitle());
    }

    @Test
    void createReminderWithTaskThrowsAccessDeniedWhenUserNotInWorkspace() {
        CreateReminderRequest req = new CreateReminderRequest();
        req.setTitle("Deploy staging");
        req.setRemindAt(remindTime);
        req.setTaskId(50L);

        when(taskRepository.findById(50L)).thenReturn(Optional.of(task));
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(1L, 10L)).thenReturn(false);

        assertThrows(AccessDeniedException.class, () ->
                reminderService.createReminder(req, currentUser));
    }

    @Test
    void updateReminderUpdatesTitleAndState() {
        UpdateReminderRequest req = new UpdateReminderRequest();
        req.setTitle("Updated reminder title");
        req.setIsCompleted(true);

        when(reminderRepository.findById(200L)).thenReturn(Optional.of(reminder));
        when(reminderRepository.save(any(Reminder.class))).thenAnswer(inv -> inv.getArgument(0));

        ReminderDto updated = reminderService.updateReminder(200L, req, currentUser);

        assertEquals("Updated reminder title", updated.getTitle());
        assertTrue(updated.getIsCompleted());
    }

    @Test
    void toggleReminderCompleteInvertsState() {
        when(reminderRepository.findById(200L)).thenReturn(Optional.of(reminder));
        when(reminderRepository.save(any(Reminder.class))).thenAnswer(inv -> inv.getArgument(0));

        ReminderDto toggled = reminderService.toggleReminderComplete(200L, currentUser);

        assertTrue(toggled.getIsCompleted());
    }

    @Test
    void deleteReminderDeletesWhenOwned() {
        when(reminderRepository.findById(200L)).thenReturn(Optional.of(reminder));

        reminderService.deleteReminder(200L, currentUser);

        verify(reminderRepository, times(1)).delete(reminder);
    }
}
