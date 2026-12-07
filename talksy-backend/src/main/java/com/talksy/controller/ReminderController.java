package com.talksy.controller;

import com.talksy.dto.CreateReminderRequest;
import com.talksy.dto.ReminderDto;
import com.talksy.dto.UpdateReminderRequest;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.ReminderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/reminders")
public class ReminderController {

    private final ReminderService reminderService;
    private final CurrentUserResolver currentUserResolver;

    public ReminderController(ReminderService reminderService, CurrentUserResolver currentUserResolver) {
        this.reminderService = reminderService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public ResponseEntity<List<ReminderDto>> listReminders(
            @RequestParam(required = false) Boolean completed,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        List<ReminderDto> reminders = reminderService.getReminders(completed, currentUser);
        return ResponseEntity.ok(reminders);
    }

    @PostMapping
    public ResponseEntity<ReminderDto> createReminder(
            @Valid @RequestBody CreateReminderRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        ReminderDto created = reminderService.createReminder(request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ReminderDto> getReminder(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        ReminderDto reminder = reminderService.getReminderById(id, currentUser);
        return ResponseEntity.ok(reminder);
    }

    @PutMapping("/{id}")
    public ResponseEntity<ReminderDto> updateReminder(
            @PathVariable Long id,
            @Valid @RequestBody UpdateReminderRequest request,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        ReminderDto updated = reminderService.updateReminder(id, request, currentUser);
        return ResponseEntity.ok(updated);
    }

    @PatchMapping("/{id}/toggle")
    public ResponseEntity<ReminderDto> toggleReminder(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        ReminderDto updated = reminderService.toggleReminderComplete(id, currentUser);
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteReminder(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        reminderService.deleteReminder(id, currentUser);
        return ResponseEntity.noContent().build();
    }
}
