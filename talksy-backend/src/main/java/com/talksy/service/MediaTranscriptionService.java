package com.talksy.service;

import com.talksy.dto.ImportMediaUrlRequest;
import com.talksy.dto.MediaDto;
import com.talksy.dto.TranscriptionJobDto;
import com.talksy.dto.UploadMediaResponse;
import com.talksy.entity.Meeting;
import com.talksy.entity.MeetingMedia;
import com.talksy.entity.Transcript;
import com.talksy.entity.TranscriptionJob;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.MeetingMediaRepository;
import com.talksy.repository.MeetingRepository;
import com.talksy.repository.TranscriptionJobRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import com.talksy.service.intelligence.TranscriptParserService;
import com.talksy.service.intelligence.TranscriptService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

@Service
public class MediaTranscriptionService {

    private static final Logger log = LoggerFactory.getLogger(MediaTranscriptionService.class);

    private final MeetingMediaRepository mediaRepository;
    private final TranscriptionJobRepository jobRepository;
    private final MeetingRepository meetingRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final MediaStorageService mediaStorageService;
    private final TranscriptionWorkerClient workerClient;
    private final TranscriptService transcriptService;
    private final com.talksy.repository.TranscriptRepository transcriptRepository;
    private final com.talksy.repository.TranscriptSegmentRepository segmentRepository;
    private final RemoteMediaFetchService remoteMediaFetchService;
    private final TranscriptParserService transcriptParserService;
    private final Executor transcriptionExecutor;

    public MediaTranscriptionService(
            MeetingMediaRepository mediaRepository,
            TranscriptionJobRepository jobRepository,
            MeetingRepository meetingRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            MediaStorageService mediaStorageService,
            TranscriptionWorkerClient workerClient,
            TranscriptService transcriptService,
            Executor transcriptionExecutor
    ) {
        this(mediaRepository, jobRepository, meetingRepository, workspaceRepository,
                workspaceMembershipRepository, mediaStorageService, workerClient,
                transcriptService, null, null, null, null, transcriptionExecutor);
    }

    public MediaTranscriptionService(
            MeetingMediaRepository mediaRepository,
            TranscriptionJobRepository jobRepository,
            MeetingRepository meetingRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            MediaStorageService mediaStorageService,
            TranscriptionWorkerClient workerClient,
            TranscriptService transcriptService,
            com.talksy.repository.TranscriptRepository transcriptRepository,
            com.talksy.repository.TranscriptSegmentRepository segmentRepository,
            @Qualifier("transcriptionExecutor") Executor transcriptionExecutor
    ) {
        this(mediaRepository, jobRepository, meetingRepository, workspaceRepository,
                workspaceMembershipRepository, mediaStorageService, workerClient,
                transcriptService, transcriptRepository, segmentRepository, null, null, transcriptionExecutor);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public MediaTranscriptionService(
            MeetingMediaRepository mediaRepository,
            TranscriptionJobRepository jobRepository,
            MeetingRepository meetingRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository,
            MediaStorageService mediaStorageService,
            TranscriptionWorkerClient workerClient,
            TranscriptService transcriptService,
            com.talksy.repository.TranscriptRepository transcriptRepository,
            com.talksy.repository.TranscriptSegmentRepository segmentRepository,
            RemoteMediaFetchService remoteMediaFetchService,
            TranscriptParserService transcriptParserService,
            @Qualifier("transcriptionExecutor") Executor transcriptionExecutor
    ) {
        this.mediaRepository = mediaRepository;
        this.jobRepository = jobRepository;
        this.meetingRepository = meetingRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.mediaStorageService = mediaStorageService;
        this.workerClient = workerClient;
        this.transcriptService = transcriptService;
        this.transcriptRepository = transcriptRepository;
        this.segmentRepository = segmentRepository;
        this.remoteMediaFetchService = remoteMediaFetchService;
        this.transcriptParserService = transcriptParserService != null ? transcriptParserService : new TranscriptParserService();
        this.transcriptionExecutor = transcriptionExecutor;
    }

    /**
     * Uploads an audio/video file for a meeting, stores it safely on disk,
     * creates MeetingMedia and TranscriptionJob records, and starts async transcription.
     */
    public UploadMediaResponse uploadMedia(Long workspaceId, Long meetingId, MultipartFile file, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        // Store file safely on disk
        MediaStorageService.StoredMediaInfo storedInfo = mediaStorageService.storeMediaFile(workspaceId, meetingId, file);

        // Persist MeetingMedia
        MeetingMedia media = new MeetingMedia(
                meeting.getWorkspace(),
                meeting,
                currentUser,
                storedInfo.originalFilename(),
                storedInfo.mediaType(),
                storedInfo.contentType(),
                storedInfo.fileSize(),
                storedInfo.checksumSha256(),
                storedInfo.storagePath()
        );
        MeetingMedia savedMedia = mediaRepository.save(media);

        // Create initial transcription job
        TranscriptionJob job = new TranscriptionJob(savedMedia);
        TranscriptionJob savedJob = jobRepository.save(job);

        // Dispatch async processing
        transcriptionExecutor.execute(() -> processTranscriptionJob(savedJob.getId(), currentUser));

        return new UploadMediaResponse(toMediaDto(savedMedia, savedJob), toJobDto(savedJob));
    }

    /**
     * Validates an external recording URL, checks for duplicate imports, creates tracking records,
     * and dispatches asynchronous download + transcription using the existing worker pipeline.
     */
    public UploadMediaResponse importMediaFromUrl(Long workspaceId, Long meetingId, ImportMediaUrlRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        if (remoteMediaFetchService == null) {
            throw new IllegalStateException("Remote media fetch service is not configured.");
        }
        if (request == null || request.getUrl() == null) {
            throw new IllegalArgumentException("Recording URL is required.");
        }

        RemoteMediaFetchService.ValidatedSourceUrl validated;
        try {
            validated = remoteMediaFetchService.validateSourceUrl(request.getUrl());
        } catch (RemoteMediaFetchService.RemoteFetchException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }

        List<MeetingMedia> existingByUrl = mediaRepository.findByMeetingIdAndSourceUrlSha256OrderByCreatedAtDesc(
                meeting.getId(), validated.urlSha256());
        for (MeetingMedia existing : existingByUrl) {
            TranscriptionJob latest = jobRepository.findFirstByMediaIdOrderByCreatedAtDesc(existing.getId()).orElse(null);
            if (latest == null) {
                throw new IllegalStateException("This recording URL is already associated with this meeting.");
            }
            if (latest.getStatus() == TranscriptionJob.Status.COMPLETED) {
                throw new IllegalStateException("This recording URL has already been imported and transcribed for this meeting.");
            }
            if (latest.getStatus() != TranscriptionJob.Status.FAILED) {
                throw new IllegalStateException("This recording URL is already being imported and processed (" + latest.getStatus() + ").");
            }
        }

        String displayFilename = (request.getTitle() != null && !request.getTitle().isBlank())
                ? truncateFilename(request.getTitle().trim())
                : truncateFilename(validated.suggestedFilename());

        MeetingMedia media = new MeetingMedia(
                meeting.getWorkspace(),
                meeting,
                currentUser,
                displayFilename,
                validated.suggestedMediaType(),
                "application/octet-stream",
                0L,
                validated.urlSha256(),
                "PENDING_REMOTE_FETCH"
        );
        media.setSourceOrigin(MeetingMedia.SourceOrigin.URL_IMPORT);
        media.setSourceUrl(validated.normalizedUrl());
        media.setSourceUrlSha256(validated.urlSha256());
        media.setSourceProvider(validated.provider().name());
        MeetingMedia savedMedia = mediaRepository.save(media);

        TranscriptionJob job = new TranscriptionJob(savedMedia);
        TranscriptionJob savedJob = jobRepository.save(job);

        transcriptionExecutor.execute(() -> processTranscriptionJob(savedJob.getId(), currentUser));

        return new UploadMediaResponse(toMediaDto(savedMedia, savedJob), toJobDto(savedJob));
    }

    /**
     * Retries a failed transcription job.
     */
    public TranscriptionJobDto retryJob(Long workspaceId, Long meetingId, Long mediaId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        MeetingMedia media = mediaRepository.findByIdAndMeetingId(mediaId, meeting.getId())
                .orElseThrow(() -> new ResourceNotFoundException("MeetingMedia", "id", mediaId));

        TranscriptionJob latestJob = jobRepository.findFirstByMediaIdOrderByCreatedAtDesc(media.getId())
                .orElseThrow(() -> new ResourceNotFoundException("TranscriptionJob", "mediaId", mediaId));

        if (latestJob.getStatus() != TranscriptionJob.Status.FAILED) {
            throw new IllegalStateException("Only failed transcription jobs can be retried. Current status: " + latestJob.getStatus());
        }

        latestJob.setStatus(TranscriptionJob.Status.QUEUED);
        latestJob.setAttemptCount(latestJob.getAttemptCount() + 1);
        latestJob.setErrorCode(null);
        latestJob.setErrorMessage(null);
        latestJob.setStartedAt(null);
        latestJob.setCompletedAt(null);
        TranscriptionJob updatedJob = jobRepository.save(latestJob);

        transcriptionExecutor.execute(() -> processTranscriptionJob(updatedJob.getId(), currentUser));

        return toJobDto(updatedJob);
    }

    /**
     * Retrieves all media uploaded for a meeting.
     */
    @Transactional(readOnly = true)
    public List<MediaDto> getMeetingMediaList(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        List<MeetingMedia> list = mediaRepository.findByMeetingIdOrderByCreatedAtDesc(meeting.getId());
        return list.stream().map(m -> {
            TranscriptionJob job = jobRepository.findFirstByMediaIdOrderByCreatedAtDesc(m.getId()).orElse(null);
            return toMediaDto(m, job);
        }).toList();
    }

    /**
     * Retrieves single media item with latest job.
     */
    @Transactional(readOnly = true)
    public MediaDto getMeetingMedia(Long workspaceId, Long meetingId, Long mediaId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        MeetingMedia media = mediaRepository.findByIdAndMeetingId(mediaId, meeting.getId())
                .orElseThrow(() -> new ResourceNotFoundException("MeetingMedia", "id", mediaId));

        TranscriptionJob job = jobRepository.findFirstByMediaIdOrderByCreatedAtDesc(media.getId()).orElse(null);
        return toMediaDto(media, job);
    }

    /**
     * Execution pipeline for transcription jobs.
     */
    public void processTranscriptionJob(Long jobId, User user) {
        TranscriptionJob job = jobRepository.findByIdWithDetails(jobId).orElse(null);
        if (job == null) {
            log.error("TranscriptionJob {} not found for processing", jobId);
            return;
        }

        MeetingMedia media = job.getMedia();
        if (media == null) {
            markJobFailed(job, "MEDIA_NOT_FOUND", "MeetingMedia reference is missing");
            return;
        }
        final Meeting meeting = media.getMeeting();
        final Workspace workspace = meeting != null ? meeting.getWorkspace() : media.getWorkspace();

        try {
            // 1. Validating
            job.setStatus(TranscriptionJob.Status.VALIDATING);
            job.setStartedAt(Instant.now());
            jobRepository.save(job);

            // 1b. Fetch remote recording if imported from URL and not yet stored on local disk
            if (media.getSourceOrigin() == MeetingMedia.SourceOrigin.URL_IMPORT && needsRemoteFetch(media)) {
                if (remoteMediaFetchService == null) {
                    markJobFailed(job, "CONFIG_ERROR", "Remote media fetch service is not available.");
                    return;
                }
                job.setStatus(TranscriptionJob.Status.FETCHING_MEDIA);
                jobRepository.save(job);

                log.info("Fetching remote media for media {} (provider: {}, url: {})",
                        media.getId(), media.getSourceProvider(), safeRedactedUrl(media.getSourceUrl()));

                RemoteMediaFetchService.RemoteFetchResult fetched = remoteMediaFetchService.fetchAndStore(
                        media.getWorkspace().getId(),
                        media.getMeeting().getId(),
                        media.getSourceUrl()
                );

                media.setSourceProvider(fetched.provider().name());
                media.setSourceMetadataJson(fetched.metadataJson());

                if (fetched.isCaption()) {
                    completeRemoteCaptionImport(job, media, meeting, fetched, user);
                    return;
                }

                MediaStorageService.StoredMediaInfo stored = fetched.storedMedia();
                if ("remote-recording.mp4".equals(media.getOriginalFilename()) && stored.originalFilename() != null) {
                    media.setOriginalFilename(truncateFilename(stored.originalFilename()));
                }
                media.setMediaType(stored.mediaType());
                media.setContentType(stored.contentType());
                media.setFileSize(stored.fileSize());
                media.setChecksumSha256(stored.checksumSha256());
                media.setStoragePath(stored.storagePath());
                mediaRepository.save(media);
            }

            Path mediaPath = mediaStorageService.resolvePath(media.getStoragePath());
            if (!Files.exists(mediaPath)) {
                markJobFailed(job, "FILE_NOT_FOUND", "Media file does not exist at path: " + mediaPath);
                return;
            }

            // 2. Transcribing
            job.setStatus(TranscriptionJob.Status.TRANSCRIBING);
            jobRepository.save(job);

            log.info("Calling transcription worker for media {} at {}", media.getId(), mediaPath);
            TranscriptionWorkerClient.TranscriptionResult result = workerClient.transcribe(
                    mediaPath.toString(),
                    null,
                    job.getModelName()
            );

            if (result == null || !"COMPLETED".equalsIgnoreCase(result.status())) {
                String code = (result != null && result.error_code() != null) ? result.error_code() : "WORKER_FAILED";
                String msg = (result != null && result.error_message() != null) ? result.error_message() : "Worker returned null or non-success status";
                markJobFailed(job, code, msg);
                return;
            }

            // 3. Persisting transcript
            job.setStatus(TranscriptionJob.Status.PERSISTING_TRANSCRIPT);
            job.setProcessingDevice(result.processing_device());
            job.setComputeType(result.compute_type());
            job.setDetectedLanguage(result.detected_language());
            job.setLanguageProbability(result.language_probability());

            // Map BLOCKED_NO_TOKEN diarization outcome to SKIPPED (token missing, not an error in transcription)
            String rawDiarStatus = result.diarization_status() != null ? result.diarization_status() : "NOT_REQUESTED";
            String resolvedDiarStatus = resolveDiarizationJobStatus(rawDiarStatus, result.diarization_error_message());
            job.setDiarizationStatus(resolvedDiarStatus);
            job.setDiarizationDevice(result.diarization_device());
            job.setDiarizationErrorMessage(result.diarization_error_message());
            job.setSpeakerCount(result.speaker_count() != null ? result.speaker_count() : 0);
            if (result.duration_seconds() != null && result.duration_seconds() > 0) {
                media.setDurationSeconds(result.duration_seconds());
                mediaRepository.save(media);
            }
            jobRepository.save(job);

            // Convert segments
            List<TranscriptParserService.ParsedSegment> parsedSegments = new ArrayList<>();
            if (result.segments() != null) {
                for (TranscriptionWorkerClient.WorkerSegment ws : result.segments()) {
                    parsedSegments.add(new TranscriptParserService.ParsedSegment(
                            ws.sequence_order() != null ? ws.sequence_order() : (parsedSegments.size() + 1),
                            ws.speaker_label(),
                            ws.start_time(),
                            ws.end_time(),
                            ws.content() != null ? ws.content() : "",
                            ws.speaker_label_source(),
                            ws.speaker_confidence()
                    ));
                }
            }

            // 4. Ingest and extract intelligence
            job.setStatus(TranscriptionJob.Status.ANALYZING);
            jobRepository.save(job);

            transcriptService.ingestMediaTranscript(
                    meeting != null ? meeting : media.getMeeting(),
                    media,
                    parsedSegments,
                    result.raw_text(),
                    result.detected_language(),
                    resolvedDiarStatus,
                    result.speaker_count(),
                    user
            );

            // 5. Complete
            job.setStatus(TranscriptionJob.Status.COMPLETED);
            job.setCompletedAt(Instant.now());
            jobRepository.save(job);

            log.info("Successfully completed transcription job {} for media {} (device: {}, segments: {})",
                    job.getId(), media.getId(), job.getProcessingDevice(), parsedSegments.size());

        } catch (RemoteMediaFetchService.RemoteFetchException e) {
            log.warn("Remote media fetch failed for job {} ({}): {}", jobId, e.getErrorCode(), e.getMessage());
            markJobFailed(job, e.getErrorCode(), e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error in transcription job {}: {}", jobId, e.getMessage(), e);
            markJobFailed(job, "INTERNAL_ERROR", "Internal processing error: " + e.getMessage());
        }
    }

    private boolean needsRemoteFetch(MeetingMedia media) {
        String path = media.getStoragePath();
        if (path == null || path.isBlank() || "PENDING_REMOTE_FETCH".equals(path) || "REMOTE_CAPTION".equals(path)) {
            return true;
        }
        try {
            return !Files.exists(mediaStorageService.resolvePath(path));
        } catch (Exception e) {
            return true;
        }
    }

    private void completeRemoteCaptionImport(
            TranscriptionJob job,
            MeetingMedia media,
            Meeting meeting,
            RemoteMediaFetchService.RemoteFetchResult fetched,
            User user
    ) {
        job.setStatus(TranscriptionJob.Status.PERSISTING_TRANSCRIPT);
        job.setDiarizationStatus("NOT_REQUESTED");
        List<TranscriptParserService.ParsedSegment> parsedSegments =
                transcriptParserService.parse(fetched.captionText(), fetched.captionFormat());
        int speakerCount = (int) parsedSegments.stream()
                .map(TranscriptParserService.ParsedSegment::speakerLabel)
                .filter(Objects::nonNull)
                .filter(s -> !s.isBlank())
                .distinct()
                .count();
        job.setSpeakerCount(speakerCount);
        media.setContentType("SRT".equals(fetched.captionFormat()) ? "application/x-subrip" : "text/vtt");
        media.setFileSize((long) fetched.captionText().getBytes(StandardCharsets.UTF_8).length);
        media.setStoragePath("REMOTE_CAPTION");
        mediaRepository.save(media);
        jobRepository.save(job);

        job.setStatus(TranscriptionJob.Status.ANALYZING);
        jobRepository.save(job);

        transcriptService.ingestMediaTranscript(
                meeting != null ? meeting : media.getMeeting(),
                media,
                parsedSegments,
                fetched.captionText(),
                "en",
                "NOT_REQUESTED",
                speakerCount,
                user
        );

        job.setStatus(TranscriptionJob.Status.COMPLETED);
        job.setCompletedAt(Instant.now());
        jobRepository.save(job);
        log.info("Successfully imported remote caption track for job {} (media {}, segments: {})",
                job.getId(), media.getId(), parsedSegments.size());
    }

    private String truncateFilename(String name) {
        if (name == null || name.isBlank()) return "remote-recording.mp4";
        return name.length() > 255 ? name.substring(0, 255) : name;
    }

    private String safeRedactedUrl(String url) {
        if (url == null || url.isBlank()) return null;
        try {
            return RemoteMediaFetchService.redactUrl(URI.create(url));
        } catch (Exception e) {
            return null;
        }
    }

    private void markJobFailed(TranscriptionJob job, String errorCode, String errorMessage) {
        try {
            job.setStatus(TranscriptionJob.Status.FAILED);
            job.setErrorCode(errorCode);
            job.setErrorMessage(errorMessage);
            job.setCompletedAt(Instant.now());
            jobRepository.save(job);
        } catch (Exception e) {
            log.error("Failed to mark job {} as FAILED: {}", job.getId(), e.getMessage());
        }
    }

    /**
     * Maps raw diarization worker status strings to valid {@link Transcript.DiarizationStatus} names.
     * <p>
     * A worker result of {@code FAILED} that carries a {@code BLOCKED_NO_TOKEN} error code or
     * message represents a configuration gap (no Hugging Face token), not a transcription error.
     * Those are stored as {@code SKIPPED} so the UI can distinguish them from real failures and
     * prompt the user to add their token rather than suggesting the recording is broken.
     * </p>
     */
    private String resolveDiarizationJobStatus(String rawStatus, String errorMessage) {
        if (rawStatus == null) return "NOT_REQUESTED";
        if ("SKIPPED".equalsIgnoreCase(rawStatus)) return "SKIPPED";
        if ("FAILED".equalsIgnoreCase(rawStatus)) {
            if (errorMessage != null && (
                    errorMessage.contains("BLOCKED_NO_TOKEN")
                    || errorMessage.contains("Hugging Face access token is required")
                    || errorMessage.contains("access token"))) {
                return "SKIPPED";
            }
        }
        return rawStatus;
    }

    /**
     * Server startup crash recovery: mark non-terminal jobs as FAILED.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedJobs() {
        List<TranscriptionJob.Status> activeStatuses = List.of(
                TranscriptionJob.Status.VALIDATING,
                TranscriptionJob.Status.FETCHING_MEDIA,
                TranscriptionJob.Status.EXTRACTING_AUDIO,
                TranscriptionJob.Status.TRANSCRIBING,
                TranscriptionJob.Status.PERSISTING_TRANSCRIPT,
                TranscriptionJob.Status.ANALYZING
        );

        List<TranscriptionJob> interruptedJobs = jobRepository.findByStatusIn(activeStatuses);
        for (TranscriptionJob job : interruptedJobs) {
            log.warn("Marking interrupted transcription job {} as FAILED following server restart", job.getId());
            job.setStatus(TranscriptionJob.Status.FAILED);
            job.setErrorCode("SERVER_RESTARTED");
            job.setErrorMessage("Transcription was interrupted by server restart. Click Retry to re-run.");
            job.setCompletedAt(Instant.now());
            jobRepository.save(job);
        }
    }

    public MediaDto toMediaDto(MeetingMedia m, TranscriptionJob latestJob) {
        MediaDto dto = new MediaDto();
        dto.setId(m.getId());
        dto.setWorkspaceId(m.getWorkspace() != null ? m.getWorkspace().getId() : null);
        dto.setMeetingId(m.getMeeting() != null ? m.getMeeting().getId() : null);
        dto.setUploadedById(m.getUploadedBy() != null ? m.getUploadedBy().getId() : null);
        dto.setUploadedByName(m.getUploadedBy() != null ? m.getUploadedBy().getFullName() : null);
        dto.setOriginalFilename(m.getOriginalFilename());
        dto.setMediaType(m.getMediaType() != null ? m.getMediaType().name() : null);
        dto.setSourceOrigin(m.getSourceOrigin() != null ? m.getSourceOrigin().name() : MeetingMedia.SourceOrigin.UPLOAD.name());
        dto.setSourceUrl(safeRedactedUrl(m.getSourceUrl()));
        dto.setSourceProvider(m.getSourceProvider());
        dto.setSourceMetadataJson(m.getSourceMetadataJson());
        dto.setContentType(m.getContentType());
        dto.setFileSize(m.getFileSize());
        dto.setChecksumSha256(m.getChecksumSha256());
        dto.setDurationSeconds(m.getDurationSeconds());
        dto.setCreatedAt(m.getCreatedAt());
        if (latestJob != null) {
            dto.setLatestJob(toJobDto(latestJob));
        }
        return dto;
    }

    public TranscriptionJobDto toJobDto(TranscriptionJob j) {
        TranscriptionJobDto dto = new TranscriptionJobDto();
        dto.setId(j.getId());
        dto.setMediaId(j.getMedia() != null ? j.getMedia().getId() : null);
        dto.setStatus(j.getStatus() != null ? j.getStatus().name() : null);
        dto.setAttemptCount(j.getAttemptCount());
        dto.setModelName(j.getModelName());
        dto.setProcessingDevice(j.getProcessingDevice());
        dto.setComputeType(j.getComputeType());
        dto.setDetectedLanguage(j.getDetectedLanguage());
        dto.setLanguageProbability(j.getLanguageProbability());
        dto.setErrorCode(j.getErrorCode());
        dto.setErrorMessage(j.getErrorMessage());
        dto.setDiarizationStatus(j.getDiarizationStatus());
        dto.setDiarizationDevice(j.getDiarizationDevice());
        dto.setDiarizationErrorMessage(j.getDiarizationErrorMessage());
        dto.setSpeakerCount(j.getSpeakerCount());
        dto.setCreatedAt(j.getCreatedAt());
        dto.setStartedAt(j.getStartedAt());
        dto.setCompletedAt(j.getCompletedAt());
        return dto;
    }

    /**
     * Retries speaker diarization for an existing completed media transcript.
     */
    public TranscriptionJobDto retryDiarization(Long workspaceId, Long meetingId, Long mediaId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        MeetingMedia media = mediaRepository.findByIdAndMeetingId(mediaId, meeting.getId())
                .orElseThrow(() -> new ResourceNotFoundException("MeetingMedia", "id", mediaId));

        Transcript transcript = transcriptRepository.findBySourceMediaId(media.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Transcript", "sourceMediaId", mediaId));

        TranscriptionJob latestJob = jobRepository.findFirstByMediaIdOrderByCreatedAtDesc(media.getId())
                .orElseThrow(() -> new ResourceNotFoundException("TranscriptionJob", "mediaId", mediaId));

        if ("REMOTE_CAPTION".equals(media.getStoragePath()) || "PENDING_REMOTE_FETCH".equals(media.getStoragePath())) {
            throw new IllegalArgumentException("Speaker diarization requires a downloaded audio or video recording file.");
        }

        Path mediaPath = mediaStorageService.resolvePath(media.getStoragePath());
        if (!Files.exists(mediaPath)) {
            throw new ResourceNotFoundException("MediaFile", "path", mediaPath.toString());
        }

        latestJob.setDiarizationStatus("PROCESSING");
        jobRepository.save(latestJob);

        transcript.setDiarizationStatus(Transcript.DiarizationStatus.PROCESSING);
        transcriptRepository.save(transcript);

        // Async dispatch
        transcriptionExecutor.execute(() -> processDiarizationRetry(latestJob.getId(), media.getId(), transcript.getId(), mediaPath));

        return toJobDto(latestJob);
    }

    public void processDiarizationRetry(Long jobId, Long mediaId, Long transcriptId, Path mediaPath) {
        TranscriptionJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) return;

        try {
            TranscriptionWorkerClient.DiarizationResult diarResult = workerClient.diarize(mediaPath.toString(), null);
            if (diarResult != null && "COMPLETED".equalsIgnoreCase(diarResult.status())) {
                job.setDiarizationStatus("COMPLETED");
                job.setDiarizationDevice(diarResult.device());
                job.setSpeakerCount(diarResult.speaker_count() != null ? diarResult.speaker_count() : 0);
                job.setDiarizationErrorMessage(null);
                jobRepository.save(job);

                // Update segments in transcript
                transcriptRepository.findById(transcriptId).ifPresent(t -> {
                    t.setDiarizationStatus(Transcript.DiarizationStatus.COMPLETED);
                    t.setSpeakerCount(diarResult.speaker_count() != null ? diarResult.speaker_count() : 0);
                    transcriptRepository.save(t);

                    List<com.talksy.entity.TranscriptSegment> segments = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(t.getId());
                    if (segments != null && !segments.isEmpty() && diarResult.speakers() != null) {
                        alignSegmentsWithTurns(segments, diarResult.speakers());
                        segmentRepository.saveAll(segments);
                    }
                });
                log.info("Diarization retry completed successfully for media {} job {}", mediaId, jobId);
            } else {
                String errMsg = diarResult != null ? (diarResult.error_message() != null ? diarResult.error_message() : diarResult.error_code()) : "Unknown diarization error";
                String resolvedStatus = resolveDiarizationJobStatus(
                        diarResult != null ? diarResult.status() : "FAILED", errMsg);
                job.setDiarizationStatus(resolvedStatus);
                job.setDiarizationErrorMessage(errMsg);
                jobRepository.save(job);

                transcriptRepository.findById(transcriptId).ifPresent(t -> {
                    t.setDiarizationStatus(Transcript.DiarizationStatus.valueOf(resolvedStatus));
                    transcriptRepository.save(t);
                });
                log.warn("Diarization retry result '{}' for media {} job {}: {}", resolvedStatus, mediaId, jobId, errMsg);
            }
        } catch (Exception e) {
            log.error("Error during diarization retry for job {}: {}", jobId, e.getMessage(), e);
            job.setDiarizationStatus("FAILED");
            job.setDiarizationErrorMessage(e.getMessage());
            jobRepository.save(job);

            transcriptRepository.findById(transcriptId).ifPresent(t -> {
                t.setDiarizationStatus(Transcript.DiarizationStatus.FAILED);
                transcriptRepository.save(t);
            });
        }
    }

    private void alignSegmentsWithTurns(List<com.talksy.entity.TranscriptSegment> segments,
                                        List<TranscriptionWorkerClient.WorkerSpeakerTurn> turns) {
        for (com.talksy.entity.TranscriptSegment seg : segments) {
            double start = parseTimeToSeconds(seg.getStartTime());
            double end = parseTimeToSeconds(seg.getEndTime());
            double duration = Math.max(0.001, end - start);

            java.util.Map<String, Double> overlaps = new java.util.HashMap<>();
            for (TranscriptionWorkerClient.WorkerSpeakerTurn turn : turns) {
                double tStart = turn.start_time() != null ? turn.start_time() : 0.0;
                double tEnd = turn.end_time() != null ? turn.end_time() : 0.0;
                double overlap = Math.max(0.0, Math.min(end, tEnd) - Math.max(start, tStart));
                if (overlap > 0.0 && turn.speaker_label() != null) {
                    overlaps.put(turn.speaker_label(), overlaps.getOrDefault(turn.speaker_label(), 0.0) + overlap);
                }
            }

            if (!overlaps.isEmpty()) {
                java.util.Map.Entry<String, Double> best = java.util.Collections.max(
                        overlaps.entrySet(), java.util.Map.Entry.comparingByValue());
                double ratio = best.getValue() / duration;
                if (ratio >= 0.50) {
                    seg.setSpeakerLabel(best.getKey());
                    seg.setSpeakerLabelSource("DIARIZATION");
                    seg.setSpeakerConfidence(Math.round(Math.min(1.0, ratio) * 10000.0) / 10000.0);
                }
            }
        }
    }

    private double parseTimeToSeconds(String timeStr) {
        if (timeStr == null || timeStr.isBlank()) return 0.0;
        try {
            String[] parts = timeStr.trim().split(":");
            if (parts.length == 3) {
                return Double.parseDouble(parts[0]) * 3600.0 + Double.parseDouble(parts[1]) * 60.0 + Double.parseDouble(parts[2]);
            } else if (parts.length == 2) {
                return Double.parseDouble(parts[0]) * 60.0 + Double.parseDouble(parts[1]);
            } else {
                return Double.parseDouble(timeStr.trim());
            }
        } catch (Exception e) {
            return 0.0;
        }
    }

    private Meeting getMeetingEntity(Long workspaceId, Long meetingId) {
        return meetingRepository.findByIdAndWorkspaceId(meetingId, workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Meeting", "id", meetingId));
    }

    private void validateWorkspaceMembership(Long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of workspace id " + workspaceId);
        }
    }
}
