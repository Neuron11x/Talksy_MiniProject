package com.talksy.controller;

import com.talksy.dto.ChannelMessageDto;
import com.talksy.dto.DirectMessageDto;
import com.talksy.entity.Channel;
import com.talksy.entity.User;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.ChannelRepository;
import com.talksy.repository.DirectConversationMembershipRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.security.CurrentUserResolver;
import com.talksy.service.MediaStorageService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@RestController
@RequestMapping("/api")
public class AttachmentController {

    private final MediaStorageService mediaStorageService;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final ChannelRepository channelRepository;
    private final DirectConversationMembershipRepository dmMembershipRepository;
    private final CurrentUserResolver currentUserResolver;

    public AttachmentController(MediaStorageService mediaStorageService,
                                WorkspaceMembershipRepository workspaceMembershipRepository,
                                ChannelRepository channelRepository,
                                DirectConversationMembershipRepository dmMembershipRepository,
                                CurrentUserResolver currentUserResolver) {
        this.mediaStorageService = mediaStorageService;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.channelRepository = channelRepository;
        this.dmMembershipRepository = dmMembershipRepository;
        this.currentUserResolver = currentUserResolver;
    }

    /**
     * Upload an attachment for a workspace channel.
     */
    @PostMapping(value = "/workspaces/{workspaceId}/channels/{channelId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MediaStorageService.StoredAttachmentInfo> uploadChannelAttachment(
            @PathVariable Long workspaceId,
            @PathVariable Long channelId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, currentUser.getId())) {
            throw new AccessDeniedException("You are not a member of this workspace");
        }

        MediaStorageService.StoredAttachmentInfo info = mediaStorageService.storeAttachment("channel", channelId, file);
        return ResponseEntity.ok(info);
    }

    /**
     * Upload an attachment for a direct conversation.
     */
    @PostMapping(value = "/dm/conversations/{conversationId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MediaStorageService.StoredAttachmentInfo> uploadDmAttachment(
            @PathVariable Long conversationId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt) {

        User currentUser = currentUserResolver.resolve(jwt);
        if (!dmMembershipRepository.existsByConversationIdAndUserId(conversationId, currentUser.getId())) {
            throw new AccessDeniedException("You are not a participant in this conversation");
        }

        MediaStorageService.StoredAttachmentInfo info = mediaStorageService.storeAttachment("dm", conversationId, file);
        return ResponseEntity.ok(info);
    }

    /**
     * Download or view a stored attachment.
     */
    @GetMapping("/attachments/{scope}/{scopeId}/{filename}")
    public ResponseEntity<Resource> downloadAttachment(
            @PathVariable String scope,
            @PathVariable Long scopeId,
            @PathVariable String filename) {

        Path filePath = Paths.get("./media_storage/attachments/" + scope + "_" + scopeId).resolve(filename).toAbsolutePath().normalize();
        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            return ResponseEntity.notFound().build();
        }

        try {
            String probeType = Files.probeContentType(filePath);
            MediaType mediaType = (probeType != null) ? MediaType.parseMediaType(probeType) : MediaType.APPLICATION_OCTET_STREAM;

            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\"")
                    .body(new FileSystemResource(filePath));
        } catch (IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }
}

