package com.talksy.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "meeting_media")
public class MeetingMedia {

    public enum MediaType {
        AUDIO,
        VIDEO
    }

    public enum SourceOrigin {
        UPLOAD,
        URL_IMPORT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "meeting_id", nullable = false)
    private Meeting meeting;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by_id", nullable = false)
    private User uploadedBy;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Enumerated(EnumType.STRING)
    @Column(name = "media_type", nullable = false, length = 32)
    private MediaType mediaType;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_origin", nullable = false, length = 30)
    private SourceOrigin sourceOrigin = SourceOrigin.UPLOAD;

    @Column(name = "source_url", length = 2048)
    private String sourceUrl;

    @Column(name = "source_url_sha256", length = 64)
    private String sourceUrlSha256;

    @Column(name = "source_provider", length = 40)
    private String sourceProvider;

    @Column(name = "source_metadata_json", columnDefinition = "TEXT")
    private String sourceMetadataJson;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    @Column(name = "checksum_sha256", nullable = false, length = 64)
    private String checksumSha256;

    @Column(name = "storage_path", nullable = false, length = 500)
    private String storagePath;

    @Column(name = "duration_seconds")
    private Double durationSeconds;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public MeetingMedia() {}

    public MeetingMedia(Workspace workspace, Meeting meeting, User uploadedBy,
                        String originalFilename, MediaType mediaType, String contentType,
                        Long fileSize, String checksumSha256, String storagePath) {
        this.workspace = workspace;
        this.meeting = meeting;
        this.uploadedBy = uploadedBy;
        this.originalFilename = originalFilename;
        this.mediaType = mediaType;
        this.contentType = contentType;
        this.fileSize = fileSize;
        this.checksumSha256 = checksumSha256;
        this.storagePath = storagePath;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Workspace getWorkspace() { return workspace; }
    public void setWorkspace(Workspace workspace) { this.workspace = workspace; }

    public Meeting getMeeting() { return meeting; }
    public void setMeeting(Meeting meeting) { this.meeting = meeting; }

    public User getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(User uploadedBy) { this.uploadedBy = uploadedBy; }

    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }

    public MediaType getMediaType() { return mediaType; }
    public void setMediaType(MediaType mediaType) { this.mediaType = mediaType; }

    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }

    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }

    public String getChecksumSha256() { return checksumSha256; }
    public void setChecksumSha256(String checksumSha256) { this.checksumSha256 = checksumSha256; }

    public String getStoragePath() { return storagePath; }
    public void setStoragePath(String storagePath) { this.storagePath = storagePath; }

    public Double getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(Double durationSeconds) { this.durationSeconds = durationSeconds; }

    public SourceOrigin getSourceOrigin() { return sourceOrigin; }
    public void setSourceOrigin(SourceOrigin sourceOrigin) { this.sourceOrigin = sourceOrigin; }

    public String getSourceUrl() { return sourceUrl; }
    public void setSourceUrl(String sourceUrl) { this.sourceUrl = sourceUrl; }

    public String getSourceUrlSha256() { return sourceUrlSha256; }
    public void setSourceUrlSha256(String sourceUrlSha256) { this.sourceUrlSha256 = sourceUrlSha256; }

    public String getSourceProvider() { return sourceProvider; }
    public void setSourceProvider(String sourceProvider) { this.sourceProvider = sourceProvider; }

    public String getSourceMetadataJson() { return sourceMetadataJson; }
    public void setSourceMetadataJson(String sourceMetadataJson) { this.sourceMetadataJson = sourceMetadataJson; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}

