package com.talksy.service.intelligence;

import com.talksy.dto.ConversationInsightDto;
import com.talksy.dto.TranscriptDto;
import com.talksy.dto.TranscriptSegmentDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.ConversationInsightRepository;
import com.talksy.repository.MeetingRepository;
import com.talksy.repository.TranscriptRepository;
import com.talksy.repository.TranscriptSegmentRepository;
import com.talksy.repository.TranscriptSpeakerMappingRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
public class TranscriptService {

    private static final Logger log = LoggerFactory.getLogger(TranscriptService.class);
    private static final double AUTO_TASK_THRESHOLD = 0.80;

    private final TranscriptRepository transcriptRepository;
    private final TranscriptSegmentRepository segmentRepository;
    private final MeetingRepository meetingRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final TranscriptParserService parserService;
    private final ConversationAnalyzer analyzer;
    private final ConversationInsightRepository insightRepository;
    private final InsightPersistenceHelper persistenceHelper;
    private final TranscriptPersistenceHelper transcriptPersistenceHelper;
    private final ConversationInsightQueryService insightQueryService;
    private final TranscriptSpeakerMappingRepository mappingRepository;
    private final GroqConversationInsightService groqInsightService;

    public TranscriptService(TranscriptRepository transcriptRepository,
                             TranscriptSegmentRepository segmentRepository,
                             MeetingRepository meetingRepository,
                             WorkspaceRepository workspaceRepository,
                             WorkspaceMembershipRepository workspaceMembershipRepository,
                             TranscriptParserService parserService,
                             ConversationAnalyzer analyzer,
                             ConversationInsightRepository insightRepository,
                             InsightPersistenceHelper persistenceHelper,
                             TranscriptPersistenceHelper transcriptPersistenceHelper,
                             ConversationInsightQueryService insightQueryService) {
        this(transcriptRepository, segmentRepository, meetingRepository, workspaceRepository,
                workspaceMembershipRepository, parserService, analyzer, insightRepository,
                persistenceHelper, transcriptPersistenceHelper, insightQueryService, null, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public TranscriptService(TranscriptRepository transcriptRepository,
                             TranscriptSegmentRepository segmentRepository,
                             MeetingRepository meetingRepository,
                             WorkspaceRepository workspaceRepository,
                             WorkspaceMembershipRepository workspaceMembershipRepository,
                             TranscriptParserService parserService,
                             ConversationAnalyzer analyzer,
                             ConversationInsightRepository insightRepository,
                             InsightPersistenceHelper persistenceHelper,
                             TranscriptPersistenceHelper transcriptPersistenceHelper,
                             ConversationInsightQueryService insightQueryService,
                             @org.springframework.beans.factory.annotation.Autowired(required = false) TranscriptSpeakerMappingRepository mappingRepository,
                             @org.springframework.beans.factory.annotation.Autowired(required = false) GroqConversationInsightService groqInsightService) {
        this.transcriptRepository = transcriptRepository;
        this.segmentRepository = segmentRepository;
        this.meetingRepository = meetingRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.parserService = parserService;
        this.analyzer = analyzer;
        this.insightRepository = insightRepository;
        this.persistenceHelper = persistenceHelper;
        this.transcriptPersistenceHelper = transcriptPersistenceHelper;
        this.insightQueryService = insightQueryService;
        this.mappingRepository = mappingRepository;
        this.groqInsightService = groqInsightService;
    }

    /**
     * Ingests pasted transcript text for a meeting.
     */
    public TranscriptDto ingestPastedText(Long workspaceId, Long meetingId, String text, String language, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("Transcript text cannot be empty");
        }

        Transcript.SourceType sourceType = Transcript.SourceType.PASTED_TEXT;
        String lang = (language != null && !language.isBlank()) ? language.trim() : "en";

        return processAndPersistTranscript(meeting, sourceType, text, null, lang, currentUser);
    }

    /**
     * Ingests an uploaded transcript file (.txt, .vtt, .srt) for a meeting.
     */
    public TranscriptDto ingestUploadedFile(Long workspaceId, Long meetingId, MultipartFile file, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file cannot be empty");
        }

        if (file.getSize() > TranscriptParserService.MAX_TRANSCRIPT_SIZE) {
            throw new IllegalArgumentException("Uploaded file exceeds 5 MB limit");
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("File name must be specified");
        }

        // Prevent path traversal
        String safeFilename = Paths.get(originalFilename).getFileName().toString();
        String extension = "";
        int dotIdx = safeFilename.lastIndexOf('.');
        if (dotIdx > 0 && dotIdx < safeFilename.length() - 1) {
            extension = safeFilename.substring(dotIdx + 1).toLowerCase();
        }

        Transcript.SourceType sourceType = switch (extension) {
            case "vtt" -> Transcript.SourceType.VTT;
            case "srt" -> Transcript.SourceType.SRT;
            case "txt" -> Transcript.SourceType.TXT;
            default -> throw new IllegalArgumentException("Unsupported file format: ." + extension + ". Supported formats are .txt, .vtt, .srt");
        };

        String content;
        try {
            content = new String(file.getBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read uploaded file: " + e.getMessage());
        }

        if (content.trim().isEmpty()) {
            throw new IllegalArgumentException("Uploaded file contains no readable text");
        }

        return processAndPersistTranscript(meeting, sourceType, content, safeFilename, "en", currentUser);
    }

    /**
     * Ingests segments produced by audio/video transcription.
     */
    public TranscriptDto ingestMediaTranscript(Meeting meeting,
                                               MeetingMedia media,
                                               List<TranscriptParserService.ParsedSegment> parsedSegments,
                                               String rawText,
                                               String language,
                                               User currentUser) {
        return ingestMediaTranscript(meeting, media, parsedSegments, rawText, language, null, null, currentUser);
    }

    public TranscriptDto ingestMediaTranscript(Meeting meeting,
                                               MeetingMedia media,
                                               List<TranscriptParserService.ParsedSegment> parsedSegments,
                                               String rawText,
                                               String language,
                                               String diarizationStatus,
                                               Integer speakerCount,
                                               User currentUser) {
        Transcript.SourceType sourceType = (media.getMediaType() == MeetingMedia.MediaType.VIDEO)
                ? Transcript.SourceType.VIDEO_TRANSCRIPTION
                : Transcript.SourceType.AUDIO_TRANSCRIPTION;

        // Clean up any previous failed transcript for this media to ensure idempotency on retry
        transcriptPersistenceHelper.deleteExistingMediaTranscript(media.getId());

        Transcript transcript = new Transcript();
        transcript.setMeeting(meeting);
        transcript.setSourceMedia(media);
        transcript.setSourceType(sourceType);
        transcript.setOriginalText(rawText != null ? rawText : "");
        transcript.setSourceFilename(media.getOriginalFilename());
        transcript.setLanguage(language != null && !language.isBlank() ? language.trim() : "en");
        transcript.setProcessingStatus(Transcript.ProcessingStatus.PROCESSING);

        if (diarizationStatus != null) {
            try {
                transcript.setDiarizationStatus(Transcript.DiarizationStatus.valueOf(diarizationStatus.toUpperCase()));
            } catch (Exception ignored) {}
        }
        if (speakerCount != null) {
            transcript.setSpeakerCount(speakerCount);
        }

        List<TranscriptSegment> segments = new ArrayList<>();
        if (parsedSegments != null) {
            for (TranscriptParserService.ParsedSegment p : parsedSegments) {
                TranscriptSegment segment = new TranscriptSegment(
                        transcript,
                        p.sequenceOrder(),
                        p.speakerLabel(),
                        p.speakerLabelSource(),
                        p.speakerConfidence(),
                        p.startTime(),
                        p.endTime(),
                        p.content()
                );
                segments.add(segment);
            }
        }

        Transcript savedTranscript = transcriptPersistenceHelper.saveTranscriptAndSegments(transcript, segments);
        List<TranscriptSegment> savedSegments = savedTranscript.getSegments();

        try {
            extractInsightsFromSegments(meeting, savedTranscript, savedSegments, currentUser);
            transcriptPersistenceHelper.updateProcessingStatus(savedTranscript.getId(), Transcript.ProcessingStatus.PROCESSED, null);
            savedTranscript.setProcessingStatus(Transcript.ProcessingStatus.PROCESSED);
        } catch (Exception e) {
            log.error("Failed processing intelligence for media transcript id {} for meeting {}: {}",
                    savedTranscript.getId(), meeting.getId(), e.getMessage(), e);
            transcriptPersistenceHelper.updateProcessingStatus(savedTranscript.getId(), Transcript.ProcessingStatus.FAILED, e.getMessage());
            savedTranscript.setProcessingStatus(Transcript.ProcessingStatus.FAILED);
            savedTranscript.setErrorMessage(e.getMessage());
            throw e;
        }

        return toTranscriptDto(savedTranscript, true);
    }

    /**
     * Internal pipeline: parses raw text, commits initial transcript & segments,
     * extracts insights and tasks, and marks transcript PROCESSED.
     */
    private TranscriptDto processAndPersistTranscript(Meeting meeting,
                                                      Transcript.SourceType sourceType,
                                                      String rawText,
                                                      String filename,
                                                      String language,
                                                      User currentUser) {
        // 1. Parse raw text into segments before database work
        List<TranscriptParserService.ParsedSegment> parsed = parserService.parse(rawText, sourceType.name());
        List<TranscriptSegment> segments = new ArrayList<>();

        Transcript transcript = new Transcript();
        transcript.setMeeting(meeting);
        transcript.setSourceType(sourceType);
        transcript.setOriginalText(rawText);
        transcript.setSourceFilename(filename);
        transcript.setLanguage(language);
        transcript.setProcessingStatus(Transcript.ProcessingStatus.PROCESSING);

        for (TranscriptParserService.ParsedSegment p : parsed) {
            TranscriptSegment segment = new TranscriptSegment(
                    transcript,
                    p.sequenceOrder(),
                    p.speakerLabel(),
                    p.speakerLabelSource(),
                    p.speakerConfidence(),
                    p.startTime(),
                    p.endTime(),
                    p.content()
            );
            segments.add(segment);
        }

        // 2. Persist and commit transcript + segments in an atomic transaction
        Transcript savedTranscript = transcriptPersistenceHelper.saveTranscriptAndSegments(transcript, segments);
        List<TranscriptSegment> savedSegments = savedTranscript.getSegments();

        try {
            // 3. Extract insights and auto-create qualifying tasks
            extractInsightsFromSegments(meeting, savedTranscript, savedSegments, currentUser);

            // 4. Mark status as PROCESSED
            transcriptPersistenceHelper.updateProcessingStatus(savedTranscript.getId(), Transcript.ProcessingStatus.PROCESSED, null);
            savedTranscript.setProcessingStatus(Transcript.ProcessingStatus.PROCESSED);

            log.info("Successfully processed transcript id {} with {} segments for meeting {}",
                    savedTranscript.getId(), savedSegments.size(), meeting.getId());

        } catch (Exception e) {
            log.error("Failed processing intelligence for transcript id {} for meeting {}: {}",
                    savedTranscript.getId(), meeting.getId(), e.getMessage(), e);
            transcriptPersistenceHelper.updateProcessingStatus(savedTranscript.getId(), Transcript.ProcessingStatus.FAILED, e.getMessage());
            savedTranscript.setProcessingStatus(Transcript.ProcessingStatus.FAILED);
            savedTranscript.setErrorMessage(e.getMessage());
            throw e;
        }

        return toTranscriptDto(savedTranscript, true);
    }

    /**
     * Extracts Conversation Intelligence insights from transcript segments and auto-creates qualifying tasks.
     */
    private void extractInsightsFromSegments(Meeting meeting,
                                            Transcript transcript,
                                            List<TranscriptSegment> segments,
                                            User currentUser) {
        Workspace workspace = meeting.getWorkspace();

        for (TranscriptSegment segment : segments) {
            String text = segment.getContent();
            if (text == null || text.isBlank()) continue;

            List<ConversationAnalyzer.AnalysisResult> results = analyzer.analyze(text, currentUser, workspace);
            for (ConversationAnalyzer.AnalysisResult result : results) {
                String fingerprint = computeMeetingFingerprint(workspace.getId(), meeting.getId(),
                        segment.getSequenceOrder(), result.insightType().name(), text);

                if (insightRepository.existsByWorkspaceIdAndContentFingerprint(workspace.getId(), fingerprint)) {
                    log.debug("Duplicate fingerprint for meeting {} segment {} type {} — skipping",
                            meeting.getId(), segment.getSequenceOrder(), result.insightType());
                    continue;
                }

                ConversationInsight insight = new ConversationInsight();
                insight.setWorkspace(workspace);
                insight.setInsightType(result.insightType());
                insight.setTitle(result.title());
                insight.setDetail(result.detail());
                insight.setSourceQuote(result.sourceQuote() != null ? result.sourceQuote() : text);
                insight.setAssignee(result.resolvedAssignee());
                insight.setEventDate(result.date());
                insight.setEventTime(result.time());
                insight.setConfidenceScore(BigDecimal.valueOf(result.confidenceScore()));
                insight.setConfidenceLabel(result.confidenceLabel());
                insight.setSourceType(ConversationInsight.SourceType.MEETING_TRANSCRIPT);
                insight.setSourceMeeting(meeting);
                insight.setSourceTranscriptSegment(segment);
                insight.setContentFingerprint(fingerprint);
                insight.setReviewStatus(ConversationInsight.ReviewStatus.PENDING);

                Task task = null;
                if (result.insightType() == ConversationInsight.InsightType.TASK
                        && result.confidenceScore() >= AUTO_TASK_THRESHOLD) {
                    task = new Task();
                    task.setWorkspace(workspace);
                    task.setTitle(result.title());
                    task.setDescription(result.detail());
                    task.setStatus("PENDING");
                    task.setPriority("MEDIUM");
                    task.setAssignee(result.resolvedAssignee() != null ? result.resolvedAssignee() : currentUser);
                    task.setCreator(currentUser);
                    task.setDueDate(result.date());
                    task.setDueTime(result.time());
                    task.setChannelTag("Meeting: " + meeting.getTitle());
                    task.setSource("AI");
                    task.setSourceMeeting(meeting);
                    task.setSourceQuote(result.sourceQuote() != null ? result.sourceQuote() : text);
                    task.setSourceAuthorName(segment.getSpeakerLabel() != null ? segment.getSpeakerLabel() : currentUser.getFullName());
                }

                try {
                    persistenceHelper.saveInsightWithTask(insight, task);
                } catch (DataIntegrityViolationException e) {
                    log.warn("Concurrent duplicate for meeting {} segment {} — skipping", meeting.getId(), segment.getId());
                }
            }
        }

        // Enhance with Groq AI conversation insights if available
        if (groqInsightService != null && groqInsightService.isGroqAvailable()) {
            try {
                groqInsightService.extractAndPersistGroqInsights(meeting, transcript, segments, currentUser);
            } catch (Exception e) {
                log.warn("Groq insight enhancement skipped during ingestion: {}", e.getMessage());
            }
        }
    }

    /**
     * Retrieves the latest transcript for a meeting.
     */
    @Transactional(readOnly = true)
    public TranscriptDto getMeetingTranscript(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        getMeetingEntity(workspaceId, meetingId);

        Transcript transcript = transcriptRepository.findFirstByMeetingIdOrderByCreatedAtDesc(meetingId)
                .orElseThrow(() -> new ResourceNotFoundException("Transcript", "meetingId", meetingId));

        return toTranscriptDto(transcript, true);
    }

    /**
     * Retrieves segments for a meeting transcript.
     */
    @Transactional(readOnly = true)
    public List<TranscriptSegmentDto> getTranscriptSegments(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        getMeetingEntity(workspaceId, meetingId);

        Transcript transcript = transcriptRepository.findFirstByMeetingIdOrderByCreatedAtDesc(meetingId)
                .orElseThrow(() -> new ResourceNotFoundException("Transcript", "meetingId", meetingId));

        // Build speaker display-name map so mapped names appear in segment results
        Map<String, String> speakerDisplayNames = new HashMap<>();
        if (mappingRepository != null) {
            List<TranscriptSpeakerMapping> mappings = mappingRepository.findByTranscriptId(transcript.getId());
            for (TranscriptSpeakerMapping m : mappings) {
                speakerDisplayNames.put(m.getSpeakerLabel(), m.resolveDisplayName());
            }
        }

        List<TranscriptSegment> segments = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(transcript.getId());
        return segments.stream().map(s -> toSegmentDto(s, speakerDisplayNames)).toList();
    }

    /**
     * Retrieves Conversation Intelligence insights originating from a meeting.
     */
    @Transactional(readOnly = true)
    public List<ConversationInsightDto> getMeetingInsights(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        getMeetingEntity(workspaceId, meetingId);

        List<ConversationInsight> insights = insightRepository.findBySourceMeetingIdOrderByCreatedAtDesc(meetingId);
        return insights.stream().map(insightQueryService::toDto).toList();
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private Meeting getMeetingEntity(Long workspaceId, Long meetingId) {
        Meeting meeting = meetingRepository.findById(meetingId)
                .orElseThrow(() -> new ResourceNotFoundException("Meeting", "id", meetingId));
        if (!meeting.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Meeting", "id", meetingId);
        }
        return meeting;
    }

    private void validateWorkspaceMembership(Long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of workspace id " + workspaceId);
        }
    }

    public static String computeMeetingFingerprint(Long workspaceId, Long meetingId, Integer sequenceOrder,
                                                   String insightType, String content) {
        String raw = workspaceId + "|MEETING|" + meetingId + "|" + sequenceOrder + "|" + insightType + "|"
                + (content == null ? "" : content.trim().toLowerCase());
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return String.valueOf(raw.hashCode());
        }
    }

    public TranscriptDto toTranscriptDto(Transcript t, boolean includeSegments) {
        TranscriptDto dto = new TranscriptDto();
        dto.setId(t.getId());
        dto.setMeetingId(t.getMeeting() != null ? t.getMeeting().getId() : null);
        dto.setSourceMediaId(t.getSourceMedia() != null ? t.getSourceMedia().getId() : null);
        dto.setSourceType(t.getSourceType() != null ? t.getSourceType().name() : null);
        dto.setSourceFilename(t.getSourceFilename());
        dto.setLanguage(t.getLanguage());
        dto.setProcessingStatus(t.getProcessingStatus() != null ? t.getProcessingStatus().name() : null);
        dto.setErrorMessage(t.getErrorMessage());
        dto.setDiarizationStatus(t.getDiarizationStatus() != null ? t.getDiarizationStatus().name() : "NOT_REQUESTED");
        dto.setSpeakerCount(t.getSpeakerCount() != null ? t.getSpeakerCount() : 0);

        Map<String, String> speakerDisplayNames = new HashMap<>();
        if (t.getId() != null && mappingRepository != null) {
            List<TranscriptSpeakerMapping> mappings = mappingRepository.findByTranscriptId(t.getId());
            for (TranscriptSpeakerMapping m : mappings) {
                speakerDisplayNames.put(m.getSpeakerLabel(), m.resolveDisplayName());
            }
        }

        List<TranscriptSegment> segs = t.getSegments();
        if (segs == null && t.getId() != null) {
            segs = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(t.getId());
        }
        dto.setSegmentCount(segs != null ? segs.size() : 0);

        if (includeSegments && segs != null) {
            dto.setSegments(segs.stream().map(s -> toSegmentDto(s, speakerDisplayNames)).toList());
        }

        dto.setCreatedAt(t.getCreatedAt());
        dto.setUpdatedAt(t.getUpdatedAt());
        return dto;
    }

    public TranscriptSegmentDto toSegmentDto(TranscriptSegment s) {
        return toSegmentDto(s, Collections.emptyMap());
    }

    public TranscriptSegmentDto toSegmentDto(TranscriptSegment s, Map<String, String> speakerDisplayNames) {
        TranscriptSegmentDto dto = new TranscriptSegmentDto();
        dto.setId(s.getId());
        dto.setTranscriptId(s.getTranscript() != null ? s.getTranscript().getId() : null);
        dto.setSequenceOrder(s.getSequenceOrder());
        dto.setSpeakerLabel(s.getSpeakerLabel());
        dto.setSpeakerLabelSource(s.getSpeakerLabelSource());
        dto.setSpeakerConfidence(s.getSpeakerConfidence());
        if (s.getSpeakerLabel() != null && !s.getSpeakerLabel().isBlank()) {
            dto.setSpeakerDisplayName(speakerDisplayNames.getOrDefault(s.getSpeakerLabel(), s.getSpeakerLabel()));
        }
        dto.setStartTime(s.getStartTime());
        dto.setEndTime(s.getEndTime());
        dto.setContent(s.getContent());
        dto.setCreatedAt(s.getCreatedAt());
        return dto;
    }
}
