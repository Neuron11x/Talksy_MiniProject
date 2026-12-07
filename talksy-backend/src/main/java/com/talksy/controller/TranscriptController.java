package com.talksy.controller;

import com.talksy.dto.ConversationInsightDto;
import com.talksy.dto.IngestTranscriptTextRequest;
import com.talksy.dto.TranscriptDto;
import com.talksy.dto.TranscriptSegmentDto;
import com.talksy.entity.User;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.intelligence.TranscriptService;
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
@RequestMapping("/api/workspaces/{workspaceId}/meetings/{meetingId}")
public class TranscriptController {

    private final TranscriptService transcriptService;
    private final CurrentUserResolver currentUserResolver;
    private final com.talksy.service.intelligence.GroqConversationInsightService groqConversationInsightService;

    public TranscriptController(
            TranscriptService transcriptService,
            CurrentUserResolver currentUserResolver,
            com.talksy.service.intelligence.GroqConversationInsightService groqConversationInsightService) {
        this.transcriptService = transcriptService;
        this.currentUserResolver = currentUserResolver;
        this.groqConversationInsightService = groqConversationInsightService;
    }

    @PostMapping("/transcript/text")
    public ResponseEntity<TranscriptDto> ingestText(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @Valid @RequestBody IngestTranscriptTextRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        TranscriptDto result = transcriptService.ingestPastedText(workspaceId, meetingId,
                request.getText(), request.getLanguage(), currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PostMapping(value = "/transcript/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TranscriptDto> ingestFile(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        TranscriptDto result = transcriptService.ingestUploadedFile(workspaceId, meetingId, file, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @GetMapping("/transcript")
    public ResponseEntity<TranscriptDto> getTranscript(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        TranscriptDto transcript = transcriptService.getMeetingTranscript(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(transcript);
    }

    @GetMapping("/transcript/segments")
    public ResponseEntity<List<TranscriptSegmentDto>> getTranscriptSegments(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        List<TranscriptSegmentDto> segments = transcriptService.getTranscriptSegments(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(segments);
    }

    @GetMapping("/insights")
    public ResponseEntity<List<ConversationInsightDto>> getMeetingInsights(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        List<ConversationInsightDto> insights = transcriptService.getMeetingInsights(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(insights);
    }

    /**
     * Generate or regenerate AI Conversation Insights using Groq LLM.
     * Deduplicates against existing insights so calling repeatedly is safe.
     */
    @PostMapping(value = {"/insights", "/insights/generate"})
    public ResponseEntity<List<ConversationInsightDto>> generateMeetingInsights(
            @PathVariable Long workspaceId,
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Jwt jwt) {
        User currentUser = currentUserResolver.resolve(jwt);
        List<ConversationInsightDto> insights = groqConversationInsightService
                .generateAndPersistMeetingInsights(workspaceId, meetingId, currentUser);
        return ResponseEntity.ok(insights);
    }
}

