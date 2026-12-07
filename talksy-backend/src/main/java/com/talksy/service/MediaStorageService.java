package com.talksy.service;

import com.talksy.entity.MeetingMedia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class MediaStorageService {

    private static final Logger log = LoggerFactory.getLogger(MediaStorageService.class);

    private static final Set<String> SUPPORTED_AUDIO_EXTENSIONS = Set.of(
            "mp3", "wav", "m4a", "aac", "flac", "ogg", "opus"
    );

    private static final Set<String> SUPPORTED_VIDEO_EXTENSIONS = Set.of(
            "mp4", "mov", "mkv", "webm", "avi"
    );

    private static final Set<String> SUPPORTED_AVATAR_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "webp", "gif"
    );

    private static final Set<String> SUPPORTED_ATTACHMENT_EXTENSIONS = Set.of(
            "jpg", "jpeg", "png", "webp", "gif", "svg", "pdf", "txt", "csv", "doc", "docx", "xls", "xlsx", "zip", "mp3", "mp4", "wav"
    );

    private final Path rootStorageDir;
    private final long maxFileSizeBytes;

    public record StoredMediaInfo(
            String originalFilename,
            MeetingMedia.MediaType mediaType,
            String contentType,
            long fileSize,
            String checksumSha256,
            String storagePath
    ) {}

    public record StoredAttachmentInfo(
            String originalFilename,
            String contentType,
            long fileSize,
            String storagePath,
            String downloadUrl
    ) {}

    public MediaStorageService(
            @Value("${talksy.media.storage-dir:./media_storage}") String storageDir,
            @Value("${talksy.media.max-file-size-mb:500}") long maxFileSizeMb
    ) {
        this.rootStorageDir = Paths.get(storageDir).toAbsolutePath().normalize();
        this.maxFileSizeBytes = maxFileSizeMb * 1024 * 1024;
        try {
            Files.createDirectories(this.rootStorageDir);
            log.info("Initialized MediaStorageService with storage dir: {}", this.rootStorageDir);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to initialize media storage directory: " + this.rootStorageDir, e);
        }
    }

    /**
     * Validates and streams the uploaded multipart media file to disk, computing SHA-256 in a single pass.
     */
    public StoredMediaInfo storeMediaFile(Long workspaceId, Long meetingId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded media file cannot be empty");
        }

        if (file.getSize() > maxFileSizeBytes) {
            throw new IllegalArgumentException("File size exceeds maximum allowed limit of " + (maxFileSizeBytes / (1024 * 1024)) + " MB");
        }

        String rawFilename = file.getOriginalFilename();
        if (rawFilename == null || rawFilename.isBlank()) {
            throw new IllegalArgumentException("Original filename cannot be empty");
        }

        String safeBasename = Paths.get(rawFilename).getFileName().toString();
        String extension = extractExtension(safeBasename);

        MeetingMedia.MediaType mediaType;
        if (SUPPORTED_AUDIO_EXTENSIONS.contains(extension)) {
            mediaType = MeetingMedia.MediaType.AUDIO;
        } else if (SUPPORTED_VIDEO_EXTENSIONS.contains(extension)) {
            mediaType = MeetingMedia.MediaType.VIDEO;
        } else {
            throw new IllegalArgumentException("Unsupported media format: ." + extension +
                    ". Supported formats: " + SUPPORTED_AUDIO_EXTENSIONS + " and " + SUPPORTED_VIDEO_EXTENSIONS);
        }

        String sanitizedFilename = sanitizeFilename(safeBasename);
        String uniquePrefix = UUID.randomUUID().toString();
        String storedFilename = uniquePrefix + "_" + sanitizedFilename;

        Path targetDir = rootStorageDir.resolve("workspace_" + workspaceId).resolve("meeting_" + meetingId).normalize();
        try {
            Files.createDirectories(targetDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create target directory for media: " + targetDir, e);
        }

        Path targetPath = targetDir.resolve(storedFilename).normalize();
        if (!targetPath.startsWith(rootStorageDir)) {
            throw new SecurityException("Invalid storage path target: traversal detected");
        }

        String sha256Hex;
        long writtenBytes;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = file.getInputStream();
                 DigestInputStream dis = new DigestInputStream(in, md)) {
                writtenBytes = Files.copy(dis, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
            sha256Hex = HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        } catch (IOException e) {
            // Clean up partial file on failure
            try { Files.deleteIfExists(targetPath); } catch (IOException ignored) {}
            throw new IllegalStateException("Failed to stream media file to disk: " + e.getMessage(), e);
        }

        String contentType = file.getContentType();
        if (contentType == null || contentType.isBlank()) {
            contentType = (mediaType == MeetingMedia.MediaType.VIDEO) ? "video/" + extension : "audio/" + extension;
        }

        return new StoredMediaInfo(
                safeBasename,
                mediaType,
                contentType,
                writtenBytes,
                sha256Hex,
                targetPath.toString()
        );
    }

    /**
     * Validates and stores a user profile avatar image.
     */
    public StoredAttachmentInfo storeAvatar(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Avatar file cannot be empty");
        }
        if (file.getSize() > 5 * 1024 * 1024) {
            throw new IllegalArgumentException("Avatar image exceeds maximum size of 5 MB");
        }

        String rawFilename = file.getOriginalFilename();
        String safeBasename = (rawFilename != null && !rawFilename.isBlank())
                ? Paths.get(rawFilename).getFileName().toString()
                : "avatar.png";
        String extension = extractExtension(safeBasename);
        if (!SUPPORTED_AVATAR_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("Unsupported image format: ." + extension + ". Allowed: " + SUPPORTED_AVATAR_EXTENSIONS);
        }

        Path targetDir = rootStorageDir.resolve("avatars").resolve("user_" + userId).normalize();
        try {
            Files.createDirectories(targetDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create avatar directory: " + targetDir, e);
        }

        String storedFilename = "avatar_" + System.currentTimeMillis() + "." + extension;
        Path targetPath = targetDir.resolve(storedFilename).normalize();
        if (!targetPath.startsWith(rootStorageDir)) {
            throw new SecurityException("Invalid avatar path target: traversal detected");
        }

        try {
            file.transferTo(targetPath);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to save avatar image: " + e.getMessage(), e);
        }

        String contentType = file.getContentType();
        if (contentType == null || contentType.isBlank()) {
            contentType = "image/" + extension;
        }

        String downloadUrl = "/api/users/" + userId + "/avatar";
        return new StoredAttachmentInfo(safeBasename, contentType, file.getSize(), targetPath.toString(), downloadUrl);
    }

    /**
     * Validates and stores a chat or direct message attachment file.
     */
    public StoredAttachmentInfo storeAttachment(String scope, Long scopeId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Attachment file cannot be empty");
        }
        if (file.getSize() > 25 * 1024 * 1024) {
            throw new IllegalArgumentException("Attachment exceeds maximum size of 25 MB");
        }

        String rawFilename = file.getOriginalFilename();
        if (rawFilename == null || rawFilename.isBlank()) {
            throw new IllegalArgumentException("Attachment filename cannot be empty");
        }

        String safeBasename = Paths.get(rawFilename).getFileName().toString();
        String extension = extractExtension(safeBasename);
        if (!SUPPORTED_ATTACHMENT_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("Unsupported attachment format: ." + extension);
        }

        Path targetDir = rootStorageDir.resolve("attachments").resolve(scope + "_" + scopeId).normalize();
        try {
            Files.createDirectories(targetDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create attachment directory: " + targetDir, e);
        }

        String uniquePrefix = UUID.randomUUID().toString().substring(0, 12);
        String storedFilename = uniquePrefix + "_" + sanitizeFilename(safeBasename);
        Path targetPath = targetDir.resolve(storedFilename).normalize();
        if (!targetPath.startsWith(rootStorageDir)) {
            throw new SecurityException("Invalid attachment path target: traversal detected");
        }

        try {
            file.transferTo(targetPath);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to save attachment file: " + e.getMessage(), e);
        }

        String contentType = file.getContentType();
        if (contentType == null || contentType.isBlank()) {
            contentType = "application/octet-stream";
        }

        String downloadUrl = "/api/attachments/" + scope + "/" + scopeId + "/" + storedFilename;
        return new StoredAttachmentInfo(safeBasename, contentType, file.getSize(), targetPath.toString(), downloadUrl);
    }

    public void deleteMediaFile(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) return;
        try {
            Path p = Paths.get(storagePath).normalize();
            if (p.startsWith(rootStorageDir)) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            log.warn("Could not delete stored media file at {}: {}", storagePath, e.getMessage());
        }
    }

    public Path resolvePath(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            throw new IllegalArgumentException("Storage path is empty");
        }
        Path path = Paths.get(storagePath).toAbsolutePath().normalize();
        if (!path.startsWith(rootStorageDir)) {
            throw new SecurityException("Access to path outside media storage root is denied");
        }
        return path;
    }

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public boolean isSupportedAudioExtension(String extension) {
        return extension != null && SUPPORTED_AUDIO_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT));
    }

    public boolean isSupportedVideoExtension(String extension) {
        return extension != null && SUPPORTED_VIDEO_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT));
    }

    /**
     * Allocates a temporary file path within the meeting's isolated media directory for safe streaming downloads.
     */
    public Path allocateTempDownloadPath(Long workspaceId, Long meetingId) {
        Path targetDir = resolveMeetingDir(workspaceId, meetingId);
        String tempFilename = "download_" + UUID.randomUUID() + ".part";
        Path tempPath = targetDir.resolve(tempFilename).normalize();
        if (!tempPath.startsWith(rootStorageDir)) {
            throw new SecurityException("Invalid storage path target: traversal detected");
        }
        return tempPath;
    }

    /**
     * Atomically promotes a validated downloaded temporary media file into canonical storage.
     */
    public StoredMediaInfo finalizeDownloadedMedia(
            Long workspaceId,
            Long meetingId,
            Path tempFile,
            String resolvedFilename,
            MeetingMedia.MediaType mediaType,
            String contentType,
            long fileSize,
            String sha256Hex
    ) {
        if (tempFile == null || !Files.exists(tempFile)) {
            throw new IllegalStateException("Downloaded media file is missing");
        }
        String safeBasename = (resolvedFilename != null && !resolvedFilename.isBlank())
                ? Paths.get(resolvedFilename).getFileName().toString()
                : (mediaType == MeetingMedia.MediaType.AUDIO ? "recording.mp3" : "recording.mp4");
        String sanitizedFilename = sanitizeFilename(safeBasename);
        String storedFilename = UUID.randomUUID() + "_" + sanitizedFilename;

        Path targetDir = resolveMeetingDir(workspaceId, meetingId);
        Path targetPath = targetDir.resolve(storedFilename).normalize();
        if (!targetPath.startsWith(rootStorageDir)) {
            throw new SecurityException("Invalid storage path target: traversal detected");
        }

        try {
            Files.move(tempFile, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            try { Files.deleteIfExists(tempFile); } catch (IOException ignored) {}
            throw new IllegalStateException("Failed to finalize downloaded media file: " + e.getMessage(), e);
        }

        String finalContentType = (contentType != null && !contentType.isBlank())
                ? contentType
                : (mediaType == MeetingMedia.MediaType.VIDEO ? "video/mp4" : "audio/mpeg");

        return new StoredMediaInfo(
                safeBasename,
                mediaType,
                finalContentType,
                fileSize,
                sha256Hex,
                targetPath.toString()
        );
    }

    private Path resolveMeetingDir(Long workspaceId, Long meetingId) {
        Path targetDir = rootStorageDir.resolve("workspace_" + workspaceId).resolve("meeting_" + meetingId).normalize();
        if (!targetDir.startsWith(rootStorageDir)) {
            throw new SecurityException("Invalid storage directory target: traversal detected");
        }
        try {
            Files.createDirectories(targetDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create target directory for media: " + targetDir, e);
        }
        return targetDir;
    }

    private String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String sanitizeFilename(String filename) {
        return filename.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}

