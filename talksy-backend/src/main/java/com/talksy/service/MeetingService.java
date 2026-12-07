package com.talksy.service;

import com.talksy.dto.*;
import com.talksy.entity.Meeting;
import com.talksy.entity.MeetingParticipant;
import com.talksy.entity.Transcript;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class MeetingService {

    private final MeetingRepository meetingRepository;
    private final MeetingParticipantRepository participantRepository;
    private final TranscriptRepository transcriptRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository workspaceMembershipRepository;
    private final UserRepository userRepository;

    public MeetingService(MeetingRepository meetingRepository,
                          MeetingParticipantRepository participantRepository,
                          TranscriptRepository transcriptRepository,
                          WorkspaceRepository workspaceRepository,
                          WorkspaceMembershipRepository workspaceMembershipRepository,
                          UserRepository userRepository) {
        this.meetingRepository = meetingRepository;
        this.participantRepository = participantRepository;
        this.transcriptRepository = transcriptRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceMembershipRepository = workspaceMembershipRepository;
        this.userRepository = userRepository;
    }

    /**
     * Lists all meetings for a workspace with optional status filter and search term.
     */
    @Transactional(readOnly = true)
    public List<MeetingDto> getMeetings(Long workspaceId, String status, String search, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        Meeting.MeetingStatus meetingStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                meetingStatus = Meeting.MeetingStatus.valueOf(status.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                // Ignore invalid status filter, returning all
            }
        }

        String cleanSearch = (search != null && !search.isBlank()) ? search.trim() : null;
        List<Meeting> meetings = meetingRepository.searchMeetings(workspaceId, meetingStatus, cleanSearch);
        return meetings.stream().map(this::toMeetingDto).toList();
    }

    /**
     * Creates a new meeting and automatically adds the creator as HOST.
     */
    @Transactional
    public MeetingDto createMeeting(Long workspaceId, CreateMeetingRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());

        if (request.getScheduledStartTime().isAfter(request.getScheduledEndTime())) {
            throw new IllegalArgumentException("Meeting start time must be before end time");
        }

        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace", "id", workspaceId));

        Meeting meeting = new Meeting();
        meeting.setWorkspace(workspace);
        meeting.setTitle(request.getTitle().trim());
        meeting.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);
        meeting.setCreatedBy(currentUser);
        meeting.setScheduledStartTime(request.getScheduledStartTime());
        meeting.setScheduledEndTime(request.getScheduledEndTime());
        meeting.setTimezone(request.getTimezone() != null ? request.getTimezone().trim() : "UTC");
        meeting.setStatus(Meeting.MeetingStatus.SCHEDULED);
        meeting.setMeetingUrl(request.getMeetingUrl() != null ? request.getMeetingUrl().trim() : null);
        meeting.setSourceChannelId(request.getSourceChannelId());
        meeting.setSourceDmConversationId(request.getSourceDmConversationId());
        meeting.setSourceMessageIdsJson(request.getSourceMessageIdsJson());

        Meeting saved = meetingRepository.save(meeting);

        // Add creator as HOST
        MeetingParticipant host = new MeetingParticipant(
                saved,
                currentUser,
                MeetingParticipant.ParticipantRole.HOST,
                MeetingParticipant.ParticipantStatus.ACCEPTED
        );
        participantRepository.save(host);

        // Add initial participants if provided
        if (request.getParticipantIds() != null) {
            for (Long participantId : request.getParticipantIds()) {
                if (participantId.equals(currentUser.getId())) continue;

                // Validate that participant belongs to this workspace
                if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, participantId)) {
                    throw new IllegalArgumentException("User id " + participantId + " is not a member of this workspace");
                }

                User participantUser = userRepository.findById(participantId)
                        .orElseThrow(() -> new ResourceNotFoundException("User", "id", participantId));

                MeetingParticipant p = new MeetingParticipant(
                        saved,
                        participantUser,
                        MeetingParticipant.ParticipantRole.ATTENDEE,
                        MeetingParticipant.ParticipantStatus.INVITED
                );
                participantRepository.save(p);
            }
        }

        return toMeetingDto(saved);
    }

    /**
     * Retrieves a meeting by ID, verifying workspace tenancy.
     */
    @Transactional(readOnly = true)
    public MeetingDto getMeetingById(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);
        return toMeetingDto(meeting);
    }

    /**
     * Updates permitted meeting fields.
     */
    @Transactional
    public MeetingDto updateMeeting(Long workspaceId, Long meetingId, UpdateMeetingRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            meeting.setTitle(request.getTitle().trim());
        }
        if (request.getDescription() != null) {
            meeting.setDescription(request.getDescription().trim());
        }
        if (request.getScheduledStartTime() != null) {
            meeting.setScheduledStartTime(request.getScheduledStartTime());
        }
        if (request.getScheduledEndTime() != null) {
            meeting.setScheduledEndTime(request.getScheduledEndTime());
        }
        if (meeting.getScheduledStartTime().isAfter(meeting.getScheduledEndTime())) {
            throw new IllegalArgumentException("Meeting start time must be before end time");
        }
        if (request.getTimezone() != null && !request.getTimezone().isBlank()) {
            meeting.setTimezone(request.getTimezone().trim());
        }
        if (request.getMeetingUrl() != null) {
            meeting.setMeetingUrl(request.getMeetingUrl().trim());
        }
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            try {
                meeting.setStatus(Meeting.MeetingStatus.valueOf(request.getStatus().trim().toUpperCase()));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid meeting status: " + request.getStatus());
            }
        }

        Meeting updated = meetingRepository.save(meeting);
        return toMeetingDto(updated);
    }

    /**
     * Cancels a meeting.
     */
    @Transactional
    public MeetingDto cancelMeeting(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);
        meeting.setStatus(Meeting.MeetingStatus.CANCELLED);
        Meeting updated = meetingRepository.save(meeting);
        return toMeetingDto(updated);
    }

    /**
     * Retrieves participants for a meeting.
     */
    @Transactional(readOnly = true)
    public List<MeetingParticipantDto> getParticipants(Long workspaceId, Long meetingId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        getMeetingEntity(workspaceId, meetingId); // ensure existence and workspace ownership

        List<MeetingParticipant> participants = participantRepository.findByMeetingIdWithUser(meetingId);
        return participants.stream().map(this::toParticipantDto).toList();
    }

    /**
     * Adds an eligible workspace member as a participant.
     */
    @Transactional
    public MeetingParticipantDto addParticipant(Long workspaceId, Long meetingId, AddParticipantRequest request, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        Meeting meeting = getMeetingEntity(workspaceId, meetingId);

        Long targetUserId = request.getUserId();
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, targetUserId)) {
            throw new IllegalArgumentException("User id " + targetUserId + " is not a member of this workspace");
        }

        if (participantRepository.existsByMeetingIdAndUserId(meetingId, targetUserId)) {
            throw new IllegalArgumentException("User is already a participant in this meeting");
        }

        User user = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", targetUserId));

        MeetingParticipant.ParticipantRole role = MeetingParticipant.ParticipantRole.ATTENDEE;
        if (request.getRole() != null && !request.getRole().isBlank()) {
            try {
                role = MeetingParticipant.ParticipantRole.valueOf(request.getRole().trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                // fallback to ATTENDEE
            }
        }

        MeetingParticipant participant = new MeetingParticipant(
                meeting,
                user,
                role,
                MeetingParticipant.ParticipantStatus.INVITED
        );
        MeetingParticipant saved = participantRepository.save(participant);
        return toParticipantDto(saved);
    }

    /**
     * Removes a participant from a meeting.
     */
    @Transactional
    public void removeParticipant(Long workspaceId, Long meetingId, Long targetUserId, User currentUser) {
        validateWorkspaceMembership(workspaceId, currentUser.getId());
        getMeetingEntity(workspaceId, meetingId);

        if (!participantRepository.existsByMeetingIdAndUserId(meetingId, targetUserId)) {
            throw new ResourceNotFoundException("MeetingParticipant", "userId", targetUserId);
        }

        participantRepository.deleteByMeetingIdAndUserId(meetingId, targetUserId);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    public Meeting getMeetingEntity(Long workspaceId, Long meetingId) {
        Meeting meeting = meetingRepository.findById(meetingId)
                .orElseThrow(() -> new ResourceNotFoundException("Meeting", "id", meetingId));
        if (!meeting.getWorkspace().getId().equals(workspaceId)) {
            throw new ResourceNotFoundException("Meeting", "id", meetingId);
        }
        return meeting;
    }

    public void validateWorkspaceMembership(Long workspaceId, Long userId) {
        if (!workspaceRepository.existsById(workspaceId)) {
            throw new ResourceNotFoundException("Workspace", "id", workspaceId);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(workspaceId, userId)) {
            throw new AccessDeniedException("Access denied: you are not a member of workspace id " + workspaceId);
        }
    }

    public MeetingDto toMeetingDto(Meeting meeting) {
        MeetingDto dto = new MeetingDto();
        dto.setId(meeting.getId());
        dto.setWorkspaceId(meeting.getWorkspace() != null ? meeting.getWorkspace().getId() : null);
        dto.setTitle(meeting.getTitle());
        dto.setDescription(meeting.getDescription());
        if (meeting.getCreatedBy() != null) {
            dto.setCreatedBy(toUserSummaryDto(meeting.getCreatedBy()));
        }
        dto.setScheduledStartTime(meeting.getScheduledStartTime());
        dto.setScheduledEndTime(meeting.getScheduledEndTime());
        dto.setTimezone(meeting.getTimezone());
        dto.setStatus(meeting.getStatus() != null ? meeting.getStatus().name() : null);
        dto.setMeetingUrl(meeting.getMeetingUrl());

        List<MeetingParticipant> participants = participantRepository.findByMeetingId(meeting.getId());
        dto.setParticipantCount(participants.size());

        Transcript transcript = transcriptRepository.findFirstByMeetingIdOrderByCreatedAtDesc(meeting.getId()).orElse(null);
        if (transcript != null) {
            dto.setHasTranscript(true);
            dto.setTranscriptStatus(transcript.getProcessingStatus().name());
        } else {
            dto.setHasTranscript(false);
            dto.setTranscriptStatus(null);
        }

        dto.setCreatedAt(meeting.getCreatedAt());
        dto.setUpdatedAt(meeting.getUpdatedAt());
        dto.setSourceChannelId(meeting.getSourceChannelId());
        dto.setSourceDmConversationId(meeting.getSourceDmConversationId());
        dto.setSourceMessageIdsJson(meeting.getSourceMessageIdsJson());
        return dto;
    }

    public MeetingParticipantDto toParticipantDto(MeetingParticipant p) {
        MeetingParticipantDto dto = new MeetingParticipantDto();
        dto.setId(p.getId());
        dto.setMeetingId(p.getMeeting() != null ? p.getMeeting().getId() : null);
        if (p.getUser() != null) {
            dto.setUser(toUserSummaryDto(p.getUser()));
        }
        dto.setRole(p.getRole() != null ? p.getRole().name() : null);
        dto.setStatus(p.getStatus() != null ? p.getStatus().name() : null);
        dto.setJoinedAt(p.getJoinedAt());
        dto.setLeftAt(p.getLeftAt());
        dto.setCreatedAt(p.getCreatedAt());
        return dto;
    }

    private UserSummaryDto toUserSummaryDto(User user) {
        return new UserSummaryDto(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getDisplayName(),
                user.getInitials(),
                user.getAvatarColor()
        );
    }
}

