package com.talksy.controller;

import com.talksy.dto.SaveSpeakerMappingRequest;
import com.talksy.dto.SpeakerMappingDto;
import com.talksy.dto.SpeakerSummaryDto;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.TranscriptSpeakerMappingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/meetings/{meetingId}/transcript/speakers")
public class MeetingSpeakerMappingController {

    private final TranscriptSpeakerMappingService speakerMappingService;
    private final CurrentUserResolver currentUserResolver;

    public MeetingSpeakerMappingController(TranscriptSpeakerMappingService speakerMappingService,
                                           CurrentUserResolver currentUserResolver) {
        this.speakerMappingService = speakerMappingService;
        this.currentUserResolver = currentUserResolver;
    }

    @GetMapping
    public ResponseEntity<List<SpeakerSummaryDto>> getSpeakers(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        List<SpeakerSummaryDto> speakers = speakerMappingService.getSpeakers(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(speakers);
    }

    @PostMapping("/{speakerLabel}/mapping")
    public ResponseEntity<SpeakerMappingDto> saveSpeakerMapping(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @PathVariable String speakerLabel,
            @Valid @RequestBody SaveSpeakerMappingRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        SpeakerMappingDto mapping = speakerMappingService.saveMapping(
                workspaceId, meetingId, speakerLabel, request, currentUser);
        return ResponseEntity.ok(mapping);
    }

    @DeleteMapping("/{speakerLabel}/mapping")
    public ResponseEntity<Void> deleteSpeakerMapping(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @PathVariable String speakerLabel,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        speakerMappingService.deleteMapping(workspaceId, meetingId, speakerLabel, currentUser);
        return ResponseEntity.noContent().build();
    }
}

