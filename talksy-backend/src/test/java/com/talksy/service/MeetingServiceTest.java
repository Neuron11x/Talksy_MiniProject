package com.talksy.service;

import com.talksy.dto.AddParticipantRequest;
import com.talksy.dto.CreateMeetingRequest;
import com.talksy.dto.MeetingDto;
import com.talksy.dto.MeetingParticipantDto;
import com.talksy.entity.Meeting;
import com.talksy.entity.MeetingParticipant;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.exception.ResourceNotFoundException;
import com.talksy.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MeetingServiceTest {

    @Mock
    private MeetingRepository meetingRepository;
    @Mock
    private MeetingParticipantRepository participantRepository;
    @Mock
    private TranscriptRepository transcriptRepository;
    @Mock
    private WorkspaceRepository workspaceRepository;
    @Mock
    private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private MeetingService meetingService;

    private User alice;
    private User bob;
    private Workspace workspace;

    @BeforeEach
    void setUp() {
        alice = new User();
        alice.setId(10L);
        alice.setEmail("alice@talksy.test");
        alice.setFullName("Alice Smith");

        bob = new User();
        bob.setId(20L);
        bob.setEmail("bob@talksy.test");
        bob.setFullName("Bob Jones");

        workspace = new Workspace();
        workspace.setId(100L);
        workspace.setName("Test Workspace");
    }

    @Test
    @DisplayName("createMeeting successfully persists meeting and adds creator as HOST")
    void testCreateMeeting_Success() {
        when(workspaceRepository.existsById(100L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(true);
        when(workspaceRepository.findById(100L)).thenReturn(Optional.of(workspace));

        CreateMeetingRequest request = new CreateMeetingRequest();
        request.setTitle("Sprint Review");
        request.setDescription("Quarterly sprint review");
        request.setScheduledStartTime(LocalDateTime.now().plusHours(1));
        request.setScheduledEndTime(LocalDateTime.now().plusHours(2));
        request.setTimezone("UTC");

        when(meetingRepository.save(any(Meeting.class))).thenAnswer(invocation -> {
            Meeting m = invocation.getArgument(0);
            m.setId(1L);
            return m;
        });

        MeetingDto result = meetingService.createMeeting(100L, request, alice);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(1L);
        assertThat(result.getTitle()).isEqualTo("Sprint Review");

        verify(participantRepository).save(argThat(p ->
                p.getUser().getId().equals(10L)
                        && p.getRole() == MeetingParticipant.ParticipantRole.HOST
                        && p.getStatus() == MeetingParticipant.ParticipantStatus.ACCEPTED
        ));
    }

    @Test
    @DisplayName("createMeeting fails when start time is after end time")
    void testCreateMeeting_InvalidTime() {
        when(workspaceRepository.existsById(100L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(true);

        CreateMeetingRequest request = new CreateMeetingRequest();
        request.setTitle("Invalid Meeting");
        request.setScheduledStartTime(LocalDateTime.now().plusHours(3));
        request.setScheduledEndTime(LocalDateTime.now().plusHours(1));

        assertThatThrownBy(() -> meetingService.createMeeting(100L, request, alice))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("start time must be before end time");
    }

    @Test
    @DisplayName("Non-workspace member cannot access or create meetings")
    void testAccessDenied_NonMember() {
        when(workspaceRepository.existsById(100L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(false);

        CreateMeetingRequest request = new CreateMeetingRequest();
        request.setTitle("Test");
        request.setScheduledStartTime(LocalDateTime.now().plusHours(1));
        request.setScheduledEndTime(LocalDateTime.now().plusHours(2));

        assertThatThrownBy(() -> meetingService.createMeeting(100L, request, alice))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("addParticipant validates workspace membership of target user")
    void testAddParticipant_ValidatesWorkspaceMembership() {
        when(workspaceRepository.existsById(100L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(true);

        Meeting meeting = new Meeting();
        meeting.setId(1L);
        meeting.setWorkspace(workspace);
        when(meetingRepository.findById(1L)).thenReturn(Optional.of(meeting));

        // Bob is NOT in workspace 100
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 20L)).thenReturn(false);

        AddParticipantRequest request = new AddParticipantRequest(20L, "ATTENDEE");

        assertThatThrownBy(() -> meetingService.addParticipant(100L, 1L, request, alice))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a member of this workspace");
    }

    @Test
    @DisplayName("addParticipant successfully adds workspace member to meeting")
    void testAddParticipant_Success() {
        when(workspaceRepository.existsById(100L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(true);

        Meeting meeting = new Meeting();
        meeting.setId(1L);
        meeting.setWorkspace(workspace);
        when(meetingRepository.findById(1L)).thenReturn(Optional.of(meeting));

        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 20L)).thenReturn(true);
        when(participantRepository.existsByMeetingIdAndUserId(1L, 20L)).thenReturn(false);
        when(userRepository.findById(20L)).thenReturn(Optional.of(bob));

        when(participantRepository.save(any(MeetingParticipant.class))).thenAnswer(invocation -> {
            MeetingParticipant p = invocation.getArgument(0);
            p.setId(50L);
            return p;
        });

        AddParticipantRequest request = new AddParticipantRequest(20L, "PRESENTER");
        MeetingParticipantDto result = meetingService.addParticipant(100L, 1L, request, alice);

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(50L);
        assertThat(result.getRole()).isEqualTo("PRESENTER");
    }

    @Test
    @DisplayName("Cross-workspace meeting access is blocked")
    void testMeetingWorkspaceIsolation() {
        when(workspaceRepository.existsById(100L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(100L, 10L)).thenReturn(true);

        Workspace otherWorkspace = new Workspace();
        otherWorkspace.setId(200L);

        Meeting meetingInOtherWorkspace = new Meeting();
        meetingInOtherWorkspace.setId(5L);
        meetingInOtherWorkspace.setWorkspace(otherWorkspace);

        when(meetingRepository.findById(5L)).thenReturn(Optional.of(meetingInOtherWorkspace));

        assertThatThrownBy(() -> meetingService.getMeetingById(100L, 5L, alice))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}

