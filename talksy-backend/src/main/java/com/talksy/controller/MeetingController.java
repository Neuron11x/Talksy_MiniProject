package com.talksy.controller;

import com.talksy.dto.*;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.MeetingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/meetings")
public class MeetingController {

    private final MeetingService meetingService;
    private final CurrentUserResolver currentUserResolver;

    public MeetingController(MeetingService meetingService, CurrentUserResolver currentUserResolver) {
        this.meetingService = meetingService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public ResponseEntity<List<MeetingDto>> listMeetings(
            @PathVariable Long workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        List<MeetingDto> meetings = meetingService.getMeetings(workspaceId, status, search, currentUser);
        return ResponseEntity.ok(meetings);
    }

    @PostMapping
    public ResponseEntity<MeetingDto> createMeeting(
            @PathVariable Long workspaceId,
            @Valid @RequestBody CreateMeetingRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        MeetingDto created = meetingService.createMeeting(workspaceId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{meetingId}")
    public ResponseEntity<MeetingDto> getMeeting(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        MeetingDto meeting = meetingService.getMeetingById(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(meeting);
    }

    @PatchMapping("/{meetingId}")
    public ResponseEntity<MeetingDto> updateMeeting(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @Valid @RequestBody UpdateMeetingRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        MeetingDto updated = meetingService.updateMeeting(workspaceId, meetingId, request, currentUser);
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/{meetingId}")
    public ResponseEntity<MeetingDto> cancelMeeting(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        MeetingDto cancelled = meetingService.cancelMeeting(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(cancelled);
    }

    @GetMapping("/{meetingId}/participants")
    public ResponseEntity<List<MeetingParticipantDto>> listParticipants(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        List<MeetingParticipantDto> participants = meetingService.getParticipants(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(participants);
    }

    @PostMapping("/{meetingId}/participants")
    public ResponseEntity<MeetingParticipantDto> addParticipant(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @Valid @RequestBody AddParticipantRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        MeetingParticipantDto added = meetingService.addParticipant(workspaceId, meetingId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(added);
    }

    @DeleteMapping("/{meetingId}/participants/{userId}")
    public ResponseEntity<Void> removeParticipant(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @PathVariable Long userId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        meetingService.removeParticipant(workspaceId, meetingId, userId, currentUser);
        return ResponseEntity.noContent().build();
    }
}

