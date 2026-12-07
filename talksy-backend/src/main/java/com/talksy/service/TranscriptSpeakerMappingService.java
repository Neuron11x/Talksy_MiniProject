package com.talksy.service;

import com.talksy.dto.SaveSpeakerMappingRequest;
import com.talksy.dto.SpeakerMappingDto;
import com.talksy.dto.SpeakerSummaryDto;
import com.talksy.entity.*;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TranscriptSpeakerMappingService {

    private static final Logger log = LoggerFactory.getLogger(TranscriptSpeakerMappingService.class);

    private static final Pattern TIME_PATTERN = Pattern.compile("^(?:(\\d+):)?(\\d{1,2}):(\\d{1,2}(?:\\.\\d+)?)$");

    private final TranscriptRepository transcriptRepository;
    private final TranscriptSegmentRepository segmentRepository;
    private final TranscriptSpeakerMappingRepository mappingRepository;
    private final MeetingRepository meetingRepository;
    private final MeetingParticipantRepository participantRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;

    public TranscriptSpeakerMappingService(
            TranscriptRepository transcriptRepository,
            TranscriptSegmentRepository segmentRepository,
            TranscriptSpeakerMappingRepository mappingRepository,
            MeetingRepository meetingRepository,
            MeetingParticipantRepository participantRepository,
            WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository workspaceMembershipRepository
    ) {
        this.transcriptRepository = transcriptRepository;
        this.segmentRepository = segmentRepository;
        this.mappingRepository = mappingRepository;
        this.meetingRepository = meetingRepository;
        this.participantRepository = participantRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
    }

    /**
     * Retrieves aggregated speaker statistics and identity mappings for a meeting's transcript.
     */
    @Transactional(readOnly = true)
    public List<SpeakerSummaryDto> getSpeakers(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        Transcript transcript = transcriptRepository.findFirstByMeetingIdOrderByCreatedAtDesc(meeting.getId())
                .orElse(null);

        if (transcript == null) {
            return Collections.emptyList();
        }

        List<TranscriptSegment> segments = segmentRepository.findByTranscriptIdOrderBySequenceOrderAsc(transcript.getId());
        if (segments == null || segments.isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, TranscriptSpeakerMapping> mappingMap = new HashMap<>();
        List<TranscriptSpeakerMapping> existingMappings = mappingRepository.findByTranscriptId(transcript.getId());
        for (TranscriptSpeakerMapping m : existingMappings) {
            mappingMap.put(m.getSpeakerLabel(), m);
        }

        // Aggregate turns and durations per distinct speakerLabel
        Map<String, Integer> turnsMap = new LinkedHashMap<>();
        Map<String, Double> durationMap = new LinkedHashMap<>();

        for (TranscriptSegment seg : segments) {
            String label = seg.getSpeakerLabel();
            if (label == null || label.isBlank()) {
                continue;
            }
            label = label.trim();
            turnsMap.put(label, turnsMap.getOrDefault(label, 0) + 1);

            double duration = calculateDurationSeconds(seg.getStartTime(), seg.getEndTime());
            durationMap.put(label, durationMap.getOrDefault(label, 0.0) + duration);
        }

        List<SpeakerSummaryDto> summaries = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : turnsMap.entrySet()) {
            String label = entry.getKey();
            int turns = entry.getValue();
            double duration = Math.round(durationMap.getOrDefault(label, 0.0) * 10.0) / 10.0;

            TranscriptSpeakerMapping mapping = mappingMap.get(label);
            summaries.add(toSummaryDto(label, turns, duration, mapping));
        }

        return summaries;
    }

    /**
     * Persists or updates a participant/custom identity mapping for a speaker label.
     */
    @Transactional
    public SpeakerMappingDto saveMapping(Long workspaceId, Long meetingId, String speakerLabel,
                                         SaveSpeakerMappingRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        if (speakerLabel == null || speakerLabel.isBlank()) {
            throw new IllegalArgumentException("Speaker label cannot be empty");
        }
        String cleanLabel = speakerLabel.trim();

        Transcript transcript = transcriptRepository.findFirstByMeetingIdOrderByCreatedAtDesc(meeting.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Transcript", "meetingId", meetingId));

        MeetingParticipant participant = null;
        if (request.getParticipantId() != null) {
            participant = participantRepository.findByIdAndMeetingId(request.getParticipantId(), meeting.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("MeetingParticipant", "id", request.getParticipantId()));
        }

        String customLabel = request.getCustomDisplayLabel() != null ? request.getCustomDisplayLabel().trim() : null;
        if (customLabel != null && customLabel.isEmpty()) {
            customLabel = null;
        }

        TranscriptSpeakerMapping mapping = mappingRepository.findByTranscriptIdAndSpeakerLabel(transcript.getId(), cleanLabel)
                .orElse(null);

        if (mapping == null) {
            mapping = new TranscriptSpeakerMapping(transcript, cleanLabel, participant, customLabel, currentUser);
        } else {
            mapping.setParticipant(participant);
            mapping.setCustomDisplayLabel(customLabel);
            mapping.setAssignedBy(currentUser);
        }

        TranscriptSpeakerMapping saved = mappingRepository.save(mapping);
        log.info("Saved speaker mapping for transcript {} [{} -> {}] by user {}",
                transcript.getId(), cleanLabel, saved.resolveDisplayName(), currentUser.getId());

        return toDto(saved);
    }

    /**
     * Removes an identity mapping for a speaker label, reverting to anonymous speaker label.
     */
    @Transactional
    public void deleteMapping(Long workspaceId, Long meetingId, String speakerLabel, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        if (speakerLabel == null || speakerLabel.isBlank()) {
            return;
        }

        Transcript transcript = transcriptRepository.findFirstByMeetingIdOrderByCreatedAtDesc(meeting.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Transcript", "meetingId", meetingId));

        mappingRepository.deleteByTranscriptIdAndSpeakerLabel(transcript.getId(), speakerLabel.trim());
        log.info("Deleted speaker mapping for transcript {} label {} by user {}",
                transcript.getId(), speakerLabel, currentUser.getId());
    }

    private double calculateDurationSeconds(String startTime, String endTime) {
        double start = parseTimeToSeconds(startTime);
        double end = parseTimeToSeconds(endTime);
        return Math.max(0.0, end - start);
    }

    private double parseTimeToSeconds(String timeStr) {
        if (timeStr == null || timeStr.isBlank()) {
            return 0.0;
        }
        Matcher matcher = TIME_PATTERN.matcher(timeStr.trim());
        if (matcher.matches()) {
            double h = matcher.group(1) != null ? Double.parseDouble(matcher.group(1)) : 0.0;
            double m = Double.parseDouble(matcher.group(2));
            double s = Double.parseDouble(matcher.group(3));
            return h * 3600.0 + m * 60.0 + s;
        }
        try {
            return Math.max(0.0, Double.parseDouble(timeStr.trim()));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private SpeakerSummaryDto toSummaryDto(String speakerLabel, int turns, double duration, TranscriptSpeakerMapping mapping) {
        if (mapping == null) {
            return new SpeakerSummaryDto(
                    speakerLabel,
                    turns,
                    duration,
                    null,
                    null,
                    null,
                    speakerLabel,
                    false
            );
        }

        Long participantId = mapping.getParticipant() != null ? mapping.getParticipant().getId() : null;
        String participantName = null;
        if (mapping.getParticipant() != null && mapping.getParticipant().getUser() != null) {
            User u = mapping.getParticipant().getUser();
            participantName = (u.getDisplayName() != null && !u.getDisplayName().isBlank()) ? u.getDisplayName() : u.getFullName();
        }

        return new SpeakerSummaryDto(
                speakerLabel,
                turns,
                duration,
                participantId,
                participantName,
                mapping.getCustomDisplayLabel(),
                mapping.resolveDisplayName(),
                true
        );
    }

    public SpeakerMappingDto toDto(TranscriptSpeakerMapping mapping) {
        SpeakerMappingDto dto = new SpeakerMappingDto();
        dto.setId(mapping.getId());
        dto.setTranscriptId(mapping.getTranscript() != null ? mapping.getTranscript().getId() : null);
        dto.setSpeakerLabel(mapping.getSpeakerLabel());

        if (mapping.getParticipant() != null) {
            dto.setParticipantId(mapping.getParticipant().getId());
            if (mapping.getParticipant().getUser() != null) {
                User u = mapping.getParticipant().getUser();
                dto.setParticipantName((u.getDisplayName() != null && !u.getDisplayName().isBlank()) ? u.getDisplayName() : u.getFullName());
            }
        }

        dto.setCustomDisplayLabel(mapping.getCustomDisplayLabel());
        dto.setResolvedDisplayName(mapping.resolveDisplayName());

        if (mapping.getAssignedBy() != null) {
            dto.setAssignedById(mapping.getAssignedBy().getId());
            User u = mapping.getAssignedBy();
            dto.setAssignedByName((u.getDisplayName() != null && !u.getDisplayName().isBlank()) ? u.getDisplayName() : u.getFullName());
        }

        dto.setUpdatedAt(mapping.getUpdatedAt());
        return dto;
    }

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
}

