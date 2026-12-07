package com.talksy.controller;

import com.talksy.dto.ImportMediaUrlRequest;
import com.talksy.dto.MediaDto;
import com.talksy.dto.TranscriptionJobDto;
import com.talksy.dto.UploadMediaResponse;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.MediaTranscriptionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/meetings/{meetingId}/media")
public class MeetingMediaController {

    private final MediaTranscriptionService mediaTranscriptionService;
    private final CurrentUserResolver currentUserResolver;

    public MeetingMediaController(MediaTranscriptionService mediaTranscriptionService,
                                  CurrentUserResolver currentUserResolver) {
        this.mediaTranscriptionService = mediaTranscriptionService;
        this.currentUserResolver = currentUserResolver;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadMediaResponse> uploadMedia(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        UploadMediaResponse response = mediaTranscriptionService.uploadMedia(workspaceId, meetingId, file, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping(path = "/from-url", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<UploadMediaResponse> importMediaFromUrl(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @Valid @RequestBody ImportMediaUrlRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        UploadMediaResponse response = mediaTranscriptionService.importMediaFromUrl(workspaceId, meetingId, request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ResponseEntity<List<MediaDto>> listMedia(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        List<MediaDto> result = mediaTranscriptionService.getMeetingMediaList(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{mediaId}")
    public ResponseEntity<MediaDto> getMedia(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @PathVariable Long mediaId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        MediaDto result = mediaTranscriptionService.getMeetingMedia(workspaceId, meetingId, mediaId, currentUser);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{mediaId}/retry")
    public ResponseEntity<TranscriptionJobDto> retryJob(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @PathVariable Long mediaId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        TranscriptionJobDto result = mediaTranscriptionService.retryJob(workspaceId, meetingId, mediaId, currentUser);
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{mediaId}/retry-diarization")
    public ResponseEntity<TranscriptionJobDto> retryDiarization(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @PathVariable Long mediaId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        TranscriptionJobDto result = mediaTranscriptionService.retryDiarization(workspaceId, meetingId, mediaId, currentUser);
        return ResponseEntity.ok(result);
    }
}

