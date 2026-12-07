package com.talksy.service.intelligence;

import com.talksy.dto.AcceptActionSuggestionRequest;
import com.talksy.dto.ActionSuggestionDto;
import com.talksy.dto.NotificationDto;
import com.talksy.dto.RejectActionSuggestionRequest;
import com.talksy.dto.UpdateActionSuggestionRequest;
import com.talksy.dto.UserSummaryDto;
import com.talksy.entity.*;
import com.talksy.repository.*;
import com.talksy.service.NotificationService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;

import java.time.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SmartActionExtractionIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private ChannelRepository channelRepository;
    @Autowired private ChannelMembershipRepository channelMembershipRepository;
    @Autowired private ChannelMessageRepository channelMessageRepository;
    @Autowired private DirectConversationRepository directConversationRepository;
    @Autowired private DirectConversationMembershipRepository dmMembershipRepository;
    @Autowired private DirectMessageRepository directMessageRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private MeetingRepository meetingRepository;
    @Autowired private MeetingParticipantRepository participantRepository;
    @Autowired private ReminderRepository reminderRepository;
    @Autowired private ActionSuggestionRepository suggestionRepository;
    @Autowired private ActionSuggestionDismissalRepository dismissalRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private ConversationInsightRepository insightRepository;
    @Autowired private ConversationInsightService insightService;
    @Autowired private ActionSuggestionService suggestionService;
    @Autowired private NotificationService notificationService;
    @Autowired private RuleBasedConversationAnalyzer ruleAnalyzer;
    @Autowired private ContextualActionExtractionService contextualExtractionService;
    @Autowired private ActionSuggestionMapper actionSuggestionMapper;

    private User sarah;
    private User alex;
    private User bob;
    private User charlie;
    private User outsider;
    private Workspace workspace;
    private Workspace otherWorkspace;
    private Channel channel;
    private Channel privateChannel;
    private DirectConversation dmConversation;

    @BeforeEach
    void setupIsolatedFixtures() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        sarah = createUser("sarah-" + tag + "@talksy.test", "Sarah Chen");
        alex = createUser("alex-" + tag + "@talksy.test", "Alex Rivera");
        bob = createUser("bob-" + tag + "@talksy.test", "Bob Miller");
        charlie = createUser("charlie-" + tag + "@talksy.test", "Charlie Patel");
        outsider = createUser("outsider-" + tag + "@talksy.test", "Outsider User");

        workspace = new Workspace();
        workspace.setName("SAE Workspace " + tag);
        workspace.setSlug("sae-ws-" + tag);
        workspace.setOwner(sarah);
        workspace = workspaceRepository.save(workspace);

        addWorkspaceMember(workspace, sarah, "OWNER");
        addWorkspaceMember(workspace, alex, "MEMBER");
        addWorkspaceMember(workspace, bob, "MEMBER");
        addWorkspaceMember(workspace, charlie, "MEMBER");

        otherWorkspace = new Workspace();
        otherWorkspace.setName("Other Workspace " + tag);
        otherWorkspace.setSlug("other-ws-" + tag);
        otherWorkspace.setOwner(outsider);
        otherWorkspace = workspaceRepository.save(otherWorkspace);
        addWorkspaceMember(otherWorkspace, outsider, "OWNER");

        channel = new Channel();
        channel.setWorkspace(workspace);
        channel.setName("product-" + tag);
        channel.setIsPrivate(false);
        channel.setCreatedBy(sarah);
        channel = channelRepository.save(channel);

        privateChannel = new Channel();
        privateChannel.setWorkspace(workspace);
        privateChannel.setName("secret-" + tag);
        privateChannel.setIsPrivate(true);
        privateChannel.setCreatedBy(sarah);
        privateChannel = channelRepository.save(privateChannel);

        ChannelMembership cm = new ChannelMembership();
        cm.setChannel(privateChannel);
        cm.setUser(sarah);
        cm.setRole("ADMIN");
        channelMembershipRepository.save(cm);

        dmConversation = new DirectConversation();
        dmConversation.setWorkspace(workspace);
        dmConversation = directConversationRepository.save(dmConversation);

        DirectConversationMembership dm1 = new DirectConversationMembership();
        dm1.setConversation(dmConversation);
        dm1.setUser(sarah);
        dmMembershipRepository.save(dm1);

        DirectConversationMembership dm2 = new DirectConversationMembership();
        dm2.setConversation(dmConversation);
        dm2.setUser(alex);
        dmMembershipRepository.save(dm2);
    }

    @AfterEach
    void cleanupFixtures() {
        notificationRepository.findByUserIdOrderByCreatedAtDesc(sarah.getId()).forEach(notificationRepository::delete);
        notificationRepository.findByUserIdOrderByCreatedAtDesc(alex.getId()).forEach(notificationRepository::delete);
        notificationRepository.findByUserIdOrderByCreatedAtDesc(bob.getId()).forEach(notificationRepository::delete);
        notificationRepository.findByUserIdOrderByCreatedAtDesc(charlie.getId()).forEach(notificationRepository::delete);

        reminderRepository.findByUserIdWithTaskOrderByRemindAtAsc(sarah.getId()).forEach(reminderRepository::delete);
        reminderRepository.findByUserIdWithTaskOrderByRemindAtAsc(alex.getId()).forEach(reminderRepository::delete);
        reminderRepository.findByUserIdWithTaskOrderByRemindAtAsc(bob.getId()).forEach(reminderRepository::delete);
        reminderRepository.findByUserIdWithTaskOrderByRemindAtAsc(charlie.getId()).forEach(reminderRepository::delete);

        suggestionRepository.findVisibleByWorkspaceId(workspace.getId(), sarah.getId()).forEach(suggestionRepository::delete);
        suggestionRepository.findAll().stream()
                .filter(s -> s.getWorkspace().getId().equals(workspace.getId()))
                .forEach(s -> {
                    dismissalRepository.findAll().stream()
                            .filter(d -> d.getSuggestion().getId().equals(s.getId()))
                            .forEach(dismissalRepository::delete);
                    suggestionRepository.delete(s);
                });

        taskRepository.findByWorkspaceId(workspace.getId()).forEach(taskRepository::delete);
        meetingRepository.findByWorkspaceIdOrderByScheduledStartTimeDesc(workspace.getId()).forEach(meetingRepository::delete);
        insightRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspace.getId()).forEach(insightRepository::delete);

        channelMessageRepository.findByChannelIdOrderByCreatedAtAsc(channel.getId()).forEach(channelMessageRepository::delete);
        channelMessageRepository.findByChannelIdOrderByCreatedAtAsc(privateChannel.getId()).forEach(channelMessageRepository::delete);
        channelMembershipRepository.findByChannelId(privateChannel.getId()).forEach(channelMembershipRepository::delete);
        channelRepository.delete(privateChannel);
        channelRepository.delete(channel);

        directMessageRepository.findByConversationIdOrderByCreatedAtAsc(dmConversation.getId()).forEach(directMessageRepository::delete);
        dmMembershipRepository.findByConversationId(dmConversation.getId()).forEach(dmMembershipRepository::delete);
        directConversationRepository.delete(dmConversation);

        workspaceMembershipRepository.findByWorkspaceId(workspace.getId()).forEach(workspaceMembershipRepository::delete);
        workspaceMembershipRepository.findByWorkspaceId(otherWorkspace.getId()).forEach(workspaceMembershipRepository::delete);
        workspaceRepository.delete(workspace);
        workspaceRepository.delete(otherWorkspace);

        userRepository.deleteAll(List.of(sarah, alex, bob, charlie, outsider));
    }

    @Test
    @Order(1)
    @DisplayName("Scenarios A & B: Multi-turn task assignment + agreement updates single suggestion without auto-creating Task until Accept")
    void scenariosAandB_multiTurnTaskAssignmentAndApproval() {
        // Monday Dec 7, 2026 10:00 IST
        Instant mondayMorning = LocalDateTime.of(2026, 12, 7, 10, 0).atZone(IST).toInstant();
        ChannelMessage m1 = saveChannelMsg(sarah, "Alex, can you complete the homepage design by Friday?", mondayMorning);
        insightService.processChannelMessage(m1.getId());

        // Never auto-create permanent Tasks before approval
        assertThat(taskRepository.findByWorkspaceId(workspace.getId())).isEmpty();

        ChannelMessage m2 = saveChannelMsg(alex, "Yes, I'll finish it by Thursday evening.", mondayMorning.plusSeconds(120));
        insightService.processChannelMessage(m2.getId());

        assertThat(taskRepository.findByWorkspaceId(workspace.getId())).isEmpty();

        List<ActionSuggestionDto> suggestions = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(suggestions).hasSize(1);

        ActionSuggestionDto s = suggestions.get(0);
        assertThat(s.getActionType()).isEqualTo("TASK");
        assertThat(s.getLifecycleStatus()).isEqualTo("PENDING");
        assertThat(s.getTitle()).containsIgnoringCase("homepage design");
        assertThat(s.getSuggestedAssignee()).isNotNull();
        assertThat(s.getSuggestedAssignee().getId()).isEqualTo(alex.getId());
        assertThat(s.getDueDate()).isEqualTo(LocalDate.of(2026, 12, 10)); // Thursday relative to Dec 7
        assertThat(s.getSourceMessageIds()).containsExactlyInAnyOrder(m1.getId(), m2.getId());

        // Accept by Sarah
        ActionSuggestionDto accepted = suggestionService.acceptSuggestion(s.getId(), null, sarah);
        assertThat(accepted.getLifecycleStatus()).isEqualTo("ACCEPTED");
        assertThat(accepted.getCreatedTaskId()).isNotNull();

        Task createdTask = taskRepository.findById(accepted.getCreatedTaskId()).orElseThrow();
        assertThat(createdTask.getStatus()).isEqualTo("PENDING");
        assertThat(createdTask.getAssignee().getId()).isEqualTo(alex.getId());
        assertThat(createdTask.getDueDate()).isEqualTo(LocalDate.of(2026, 12, 10));

        // Scenario N: Notification & Reminder created on task approval
        List<NotificationDto> alexNotifs = notificationService.getNotifications(false, alex);
        assertThat(alexNotifs).anyMatch(n ->
                "TASK_ASSIGNED".equals(n.getType()) && accepted.getCreatedTaskId().equals(n.getRelatedTaskId()));
        assertThat(reminderRepository.findByUserIdWithTaskOrderByRemindAtAsc(alex.getId())).isNotEmpty();
    }

    @Test
    @Order(2)
    @DisplayName("Scenarios C & D & K: Personal commitment in DM + Unassigned responsibility with missing deadline")
    void scenariosCAndDAndK_personalAndUnassignedTasks() {
        Instant dmTime = LocalDateTime.of(2026, 12, 7, 11, 0).atZone(IST).toInstant();
        DirectMessage dm = new DirectMessage();
        dm.setConversation(dmConversation);
        dm.setSender(alex);
        dm.setContent("I'll finish the API documentation by Monday.");
        dm.setCreatedAt(dmTime);
        dm = directMessageRepository.save(dm);

        insightService.processDirectMessage(dm.getId());
        assertThat(taskRepository.findByWorkspaceId(workspace.getId())).isEmpty();

        List<ActionSuggestionDto> dmSuggestions = suggestionService.getDmSuggestions(dmConversation.getId(), sarah);
        assertThat(dmSuggestions).hasSize(1);
        ActionSuggestionDto selfTask = dmSuggestions.get(0);
        assertThat(selfTask.getSuggestedAssignee().getId()).isEqualTo(alex.getId());
        assertThat(selfTask.getDueDate()).isEqualTo(LocalDate.of(2026, 12, 14)); // Next Monday from Dec 7

        // Scenario D: Unassigned team task without deadline — never invent owner or deadline
        ChannelMessage unassigned = saveChannelMsg(bob, "Someone needs to update the staging environment configuration.", dmTime);
        insightService.processChannelMessage(unassigned.getId());

        List<ActionSuggestionDto> chSuggestions = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), bob);
        assertThat(chSuggestions).hasSize(1);
        ActionSuggestionDto teamTask = chSuggestions.get(0);
        assertThat(teamTask.getSuggestedAssignee()).isNull();
        assertThat(teamTask.getDueDate()).isNull();
        assertThat(teamTask.getDueTime()).isNull();
        assertThat(teamTask.getLifecycleStatus()).isEqualTo("PENDING");
    }

    @Test
    @Order(3)
    @DisplayName("Scenarios E & M: Casual chatter, hypotheticals, questions, and historical completed work create zero suggestions")
    void scenariosEAndM_nonActionableIgnored() {
        Instant now = Instant.now();
        List<String> nonActions = List.of(
                "Hey team! How was everyone's weekend?",
                "What if we built an internal dashboard someday?",
                "Did someone see where the design link went?",
                "I finished updating the onboarding doc earlier today."
        );

        for (String body : nonActions) {
            ChannelMessage msg = saveChannelMsg(sarah, body, now);
            insightService.processChannelMessage(msg.getId());
        }

        assertThat(suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah)).isEmpty();
        assertThat(taskRepository.findByWorkspaceId(workspace.getId())).isEmpty();
        assertThat(meetingRepository.findByWorkspaceIdOrderByScheduledStartTimeDesc(workspace.getId())).isEmpty();
    }

    @Test
    @Order(4)
    @DisplayName("Scenarios F, G, H, K: Incomplete meeting (NEEDS_DETAILS) -> Multi-turn scheduling -> 3rd participant confirmation -> Accept")
    void scenariosFGHK_multiTurnMeetingAndClarification() {
        // Monday Dec 7, 2026 09:00 IST
        Instant t0 = LocalDateTime.of(2026, 12, 7, 9, 0).atZone(IST).toInstant();

        // Turn 1: Incomplete meeting request (missing date and time)
        ChannelMessage m1 = saveChannelMsg(bob, "Can we schedule a meeting about Q2 planning?", t0);
        insightService.processChannelMessage(m1.getId());
        assertThat(meetingRepository.findByWorkspaceIdOrderByScheduledStartTimeDesc(workspace.getId())).isEmpty();

        List<ActionSuggestionDto> step1 = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), bob);
        assertThat(step1).hasSize(1);
        ActionSuggestionDto needsDetails = step1.get(0);
        assertThat(needsDetails.getActionType()).isEqualTo("MEETING");
        assertThat(needsDetails.getLifecycleStatus()).isEqualTo("NEEDS_DETAILS");
        assertThat(needsDetails.getProposedStartTime()).isNull();
        assertThat(needsDetails.getMissingFields()).containsExactlyInAnyOrder("date", "time");
        assertThat(needsDetails.getClarificationPrompt()).isNotBlank();

        // Turn 2: Alex supplies date + time
        ChannelMessage m2 = saveChannelMsg(alex, "Let's do Thursday at 10 AM.", t0.plusSeconds(60));
        insightService.processChannelMessage(m2.getId());

        List<ActionSuggestionDto> step2 = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(step2).hasSize(1);
        ActionSuggestionDto pending = step2.get(0);
        assertThat(pending.getId()).isEqualTo(needsDetails.getId());
        assertThat(pending.getLifecycleStatus()).isEqualTo("PENDING");
        assertThat(pending.getProposedStartTime()).isEqualTo(LocalDateTime.of(2026, 12, 10, 10, 0));
        assertThat(pending.getParticipantIds()).contains(bob.getId(), alex.getId());

        // Turn 3: Charlie confirms availability — updates existing suggestion without duplicate
        ChannelMessage m3 = saveChannelMsg(charlie, "I'm available too", t0.plusSeconds(120));
        insightService.processChannelMessage(m3.getId());

        List<ActionSuggestionDto> step3 = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), charlie);
        assertThat(step3).hasSize(1);
        ActionSuggestionDto updated = step3.get(0);
        assertThat(updated.getParticipantIds()).containsExactlyInAnyOrder(bob.getId(), alex.getId(), charlie.getId());
        assertThat(updated.getSourceMessageIds()).containsExactlyInAnyOrder(m1.getId(), m2.getId(), m3.getId());

        // Still 0 Meetings in DB before explicit Accept
        assertThat(meetingRepository.findByWorkspaceIdOrderByScheduledStartTimeDesc(workspace.getId())).isEmpty();

        // Accept by Sarah (Sarah becomes HOST, Bob/Alex/Charlie added as ATTENDEEs)
        ActionSuggestionDto accepted = suggestionService.acceptSuggestion(updated.getId(), null, sarah);
        assertThat(accepted.getLifecycleStatus()).isEqualTo("ACCEPTED");
        assertThat(accepted.getCreatedMeetingId()).isNotNull();

        Meeting createdMeeting = meetingRepository.findById(accepted.getCreatedMeetingId()).orElseThrow();
        assertThat(createdMeeting.getStatus()).isEqualTo(Meeting.MeetingStatus.SCHEDULED);
        assertThat(createdMeeting.getScheduledStartTime()).isEqualTo(LocalDateTime.of(2026, 12, 10, 10, 0));
        assertThat(createdMeeting.getSourceChannelId()).isEqualTo(channel.getId());

        List<MeetingParticipant> parts = participantRepository.findByMeetingId(createdMeeting.getId());
        assertThat(parts).extracting(p -> p.getUser().getId())
                .containsExactlyInAnyOrder(sarah.getId(), bob.getId(), alex.getId(), charlie.getId());

        // Scenario N: Notifications for invitees & host
        assertThat(notificationService.getNotifications(false, bob))
                .anyMatch(n -> "MEETING_INVITE".equals(n.getType()) && createdMeeting.getId().equals(n.getRelatedMeetingId()));
        assertThat(notificationService.getNotifications(false, charlie))
                .anyMatch(n -> "MEETING_INVITE".equals(n.getType()));
    }

    @Test
    @Order(5)
    @DisplayName("Scenarios I & J & L: Edit without auto-create, Personal vs Global Reject, and Reprocessing Idempotency")
    void scenariosIJL_editPersonalRejectAndIdempotency() {
        Instant t0 = LocalDateTime.of(2026, 12, 7, 14, 0).atZone(IST).toInstant();
        ChannelMessage m = saveChannelMsg(sarah, "Alex, can you prepare the release checklist by Friday?", t0);
        insightService.processChannelMessage(m.getId());

        // Scenario L: Re-processing does NOT duplicate suggestion
        insightService.processChannelMessage(m.getId());
        List<ActionSuggestionDto> initial = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(initial).hasSize(1);

        // Scenario I: Edit changes fields cleanly WITHOUT creating permanent Task
        UpdateActionSuggestionRequest edit = new UpdateActionSuggestionRequest();
        edit.setTitle("Prepare v2.4 production checklist");
        edit.setPriority("HIGH");
        edit.setSuggestedAssigneeId(bob.getId());
        ActionSuggestionDto edited = suggestionService.updateSuggestion(initial.get(0).getId(), edit, sarah);
        assertThat(edited.getTitle()).isEqualTo("Prepare v2.4 production checklist");
        assertThat(edited.getPriority()).isEqualTo("HIGH");
        assertThat(edited.getSuggestedAssignee().getId()).isEqualTo(bob.getId());
        assertThat(taskRepository.findByWorkspaceId(workspace.getId())).isEmpty();

        // Scenario J: Personal dismiss hides for Alex only; Sarah & Bob still see it
        RejectActionSuggestionRequest personalReject = new RejectActionSuggestionRequest();
        personalReject.setGlobalReject(false);
        suggestionService.rejectSuggestion(edited.getId(), personalReject, alex);

        assertThat(suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), alex)).isEmpty();
        assertThat(suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), bob)).hasSize(1);

        // Global reject hides for everyone and prevents acceptance
        RejectActionSuggestionRequest globalReject = new RejectActionSuggestionRequest();
        globalReject.setGlobalReject(true);
        ActionSuggestionDto rejected = suggestionService.rejectSuggestion(edited.getId(), globalReject, sarah);
        assertThat(rejected.getLifecycleStatus()).isEqualTo("REJECTED");
        assertThat(suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), bob)).isEmpty();
        assertThatThrownBy(() -> suggestionService.acceptSuggestion(edited.getId(), null, bob))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @Order(6)
    @DisplayName("Scenario O: Multi-tenant security + Private channel isolation + Concurrent acceptance first-wins atomicity")
    void scenarioO_securityAndConcurrentAcceptAtomicity() throws Exception {
        // Private channel message
        Instant t0 = LocalDateTime.of(2026, 12, 7, 15, 0).atZone(IST).toInstant();
        ChannelMessage secretMsg = new ChannelMessage();
        secretMsg.setChannel(privateChannel);
        secretMsg.setSender(sarah);
        secretMsg.setContent("Sarah needs to audit API keys tomorrow.");
        secretMsg.setIsAiProcessed(false);
        secretMsg.setCreatedAt(t0);
        secretMsg = channelMessageRepository.save(secretMsg);
        insightService.processChannelMessage(secretMsg.getId());

        List<ActionSuggestionDto> secretList = suggestionService.getChannelSuggestions(workspace.getId(), privateChannel.getId(), sarah);
        assertThat(secretList).hasSize(1);
        Long secretId = secretList.get(0).getId();

        // Non-member of private channel cannot view or accept
        assertThatThrownBy(() -> suggestionService.getChannelSuggestions(workspace.getId(), privateChannel.getId(), bob))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> suggestionService.acceptSuggestion(secretId, null, bob))
                .isInstanceOf(AccessDeniedException.class);

        // Workspace outsider cannot view DM/channel/workspace suggestions or assign cross-workspace user
        assertThatThrownBy(() -> suggestionService.getDmSuggestions(dmConversation.getId(), outsider))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> suggestionService.getWorkspaceSuggestions(workspace.getId(), outsider))
                .isInstanceOf(AccessDeniedException.class);

        AcceptActionSuggestionRequest crossWsAccept = new AcceptActionSuggestionRequest();
        crossWsAccept.setAssigneeId(outsider.getId());
        assertThatThrownBy(() -> suggestionService.acceptSuggestion(secretId, crossWsAccept, sarah))
                .isInstanceOf(IllegalArgumentException.class);

        // Public suggestion for concurrent two-user accept test
        ChannelMessage pubMsg = saveChannelMsg(sarah, "Bob, please deploy hotfix tomorrow.", t0);
        insightService.processChannelMessage(pubMsg.getId());
        Long suggestionId = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah)
                .get(0).getId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<Boolean> attemptSarah = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                suggestionService.acceptSuggestion(suggestionId, null, sarah);
                return true;
            } catch (Exception e) {
                return false;
            }
        };
        Callable<Boolean> attemptBob = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                suggestionService.acceptSuggestion(suggestionId, null, bob);
                return true;
            } catch (Exception e) {
                return false;
            }
        };

        Future<Boolean> f1 = pool.submit(attemptSarah);
        Future<Boolean> f2 = pool.submit(attemptBob);
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        boolean r1 = f1.get(10, TimeUnit.SECONDS);
        boolean r2 = f2.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        // Exactly ONE thread wins and creates exactly ONE task
        assertThat(r1 ^ r2).isTrue();
        List<Task> tasks = taskRepository.findByWorkspaceId(workspace.getId());
        assertThat(tasks).hasSize(1);
    }

    @Test
    @Order(7)
    @DisplayName("Section 4 Meeting Example: Project Review tomorrow at 3 PM with multi-turn confirmations")
    void section4_projectReviewMeetingProposal() {
        Instant t0 = LocalDateTime.of(2026, 12, 7, 11, 0).atZone(IST).toInstant();
        ChannelMessage m1 = saveChannelMsg(sarah, "Can we schedule a project review tomorrow at 3 PM?", t0);
        insightService.processChannelMessage(m1.getId());

        ChannelMessage m2 = saveChannelMsg(alex, "Yes, that works.", t0.plusSeconds(30));
        insightService.processChannelMessage(m2.getId());

        ChannelMessage m3 = saveChannelMsg(bob, "I'm available too.", t0.plusSeconds(60));
        insightService.processChannelMessage(m3.getId());

        assertThat(meetingRepository.findByWorkspaceIdOrderByScheduledStartTimeDesc(workspace.getId())).isEmpty();

        List<ActionSuggestionDto> suggestions = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(suggestions).hasSize(1);
        ActionSuggestionDto meeting = suggestions.get(0);
        assertThat(meeting.getActionType()).isEqualTo("MEETING");
        assertThat(meeting.getLifecycleStatus()).isEqualTo("PENDING");
        assertThat(meeting.getTitle()).isEqualTo("Project Review");
        assertThat(meeting.getProposedStartTime()).isEqualTo(LocalDateTime.of(2026, 12, 8, 15, 0));
        assertThat(meeting.getParticipantIds()).containsExactlyInAnyOrder(sarah.getId(), alex.getId(), bob.getId());
    }

    @Test
    @Order(8)
    @DisplayName("Relative date & weekday resolution from Dec 3, 2026 (Asia/Kolkata), midnight/year boundaries, and AI date validation")
    void relativeDateResolutionAndAiValidation() {
        LocalDate dec3 = LocalDate.of(2026, 12, 3); // Thursday

        assertThat(ruleAnalyzer.parseDate("lets do meeting this upcoming sunday 11am", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 6));
        assertThat(ruleAnalyzer.parseDate("Tomorrow", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(ruleAnalyzer.parseDate("Day after tomorrow", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(ruleAnalyzer.parseDate("This Friday", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(ruleAnalyzer.parseDate("Next Monday", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 7));
        assertThat(ruleAnalyzer.parseDate("Next Sunday", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(ruleAnalyzer.parseDate("Coming weekend", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(ruleAnalyzer.parseDate("Next week", dec3, true))
                .isEqualTo(LocalDate.of(2026, 12, 7));

        // Year boundary: Wednesday Dec 30, 2026 -> this upcoming Sunday is Jan 3, 2027
        assertThat(ruleAnalyzer.parseDate("this upcoming sunday", LocalDate.of(2026, 12, 30), true))
                .isEqualTo(LocalDate.of(2027, 1, 3));

        // Deterministic validation overrides wrong AI weekday (Monday Dec 7) with Sunday Dec 6
        LocalDate validated = contextualExtractionService.validateAndResolveDate(
                LocalDate.of(2026, 12, 7),
                "lets do meeting this upcoming sunday 11am",
                dec3
        );
        assertThat(validated).isEqualTo(LocalDate.of(2026, 12, 6));

        // End-to-end conversation: "lets do meeting this upcoming sunday 11am" at 2026-12-03 20:00 IST (14:30 UTC)
        // and midnight UTC boundary (2026-12-03T20:00:00Z == 2026-12-04T01:30+05:30)
        Instant dec3Ist = LocalDateTime.of(2026, 12, 3, 20, 0).atZone(IST).toInstant();
        ChannelMessage m1 = saveChannelMsg(sarah, "lets do meeting this upcoming sunday 11am", dec3Ist);
        insightService.processChannelMessage(m1.getId());

        List<ActionSuggestionDto> list = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).getActionType()).isEqualTo("MEETING");
        assertThat(list.get(0).getProposedStartTime()).isEqualTo(LocalDateTime.of(2026, 12, 6, 11, 0));

        // Time-only update preserves Sunday Dec 6, 2026
        ChannelMessage m2 = saveChannelMsg(alex, "Let's do 4 PM instead", dec3Ist.plusSeconds(60));
        insightService.processChannelMessage(m2.getId());
        List<ActionSuggestionDto> updated = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(updated).hasSize(1);
        assertThat(updated.get(0).getProposedStartTime()).isEqualTo(LocalDateTime.of(2026, 12, 6, 16, 0));
    }

    @Test
    @Order(9)
    @DisplayName("Classification, context isolation, multi-action messages, rescheduling, and participant ID deduplication")
    void classificationContextIsolationAndParticipantDeduplication() {
        Instant t0 = LocalDateTime.of(2026, 12, 3, 14, 0).atZone(IST).toInstant();

        // B: Open meeting in the channel
        ChannelMessage mMeet = saveChannelMsg(sarah, "Let's meet Sunday at 11 AM.", t0);
        insightService.processChannelMessage(mMeet.getId());

        // A: Explicit task assignment while an open meeting exists must create an independent TASK, never hijack the meeting
        ChannelMessage mTask = saveChannelMsg(sarah, "bob urs task is to make the frontend", t0.plusSeconds(30));
        insightService.processChannelMessage(mTask.getId());

        // Reprocess mTask -> no duplicate
        insightService.processChannelMessage(mTask.getId());

        List<ActionSuggestionDto> afterTask = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(afterTask).hasSize(2);

        ActionSuggestionDto taskDto = afterTask.stream().filter(s -> "TASK".equals(s.getActionType())).findFirst().orElseThrow();
        ActionSuggestionDto meetDto = afterTask.stream().filter(s -> "MEETING".equals(s.getActionType())).findFirst().orElseThrow();

        assertThat(taskDto.getTitle()).isEqualToIgnoringCase("Make the frontend");
        assertThat(taskDto.getSuggestedAssignee()).isNotNull();
        assertThat(taskDto.getSuggestedAssignee().getId()).isEqualTo(bob.getId());
        assertThat(taskDto.getDueDate()).isNull();
        assertThat(taskDto.getSourceMessageIds()).containsExactly(mTask.getId());

        assertThat(meetDto.getProposedStartTime()).isEqualTo(LocalDateTime.of(2026, 12, 6, 11, 0));
        assertThat(meetDto.getSourceMessageIds()).containsExactly(mMeet.getId());

        // D: Reschedule existing meeting to 1 PM
        ChannelMessage mReschedule = saveChannelMsg(alex, "Change the existing meeting to 1 PM.", t0.plusSeconds(60));
        insightService.processChannelMessage(mReschedule.getId());

        List<ActionSuggestionDto> afterReschedule = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(afterReschedule).hasSize(2);
        ActionSuggestionDto rescheduledMeet = afterReschedule.stream().filter(s -> s.getId().equals(meetDto.getId())).findFirst().orElseThrow();
        assertThat(rescheduledMeet.getProposedStartTime()).isEqualTo(LocalDateTime.of(2026, 12, 6, 13, 0));

        // C & G: Combined message creates separate task and meeting suggestions coexisting with existing ones
        ChannelMessage mCombo = saveChannelMsg(sarah, "Bob, finish the backend API by Friday. Let's schedule a backend review Monday at 2 PM.", t0.plusSeconds(90));
        insightService.processChannelMessage(mCombo.getId());
        List<ActionSuggestionDto> afterCombo = suggestionService.getChannelSuggestions(workspace.getId(), channel.getId(), sarah);
        assertThat(afterCombo.stream().filter(s -> "TASK".equals(s.getActionType())).count()).isGreaterThanOrEqualTo(2);
        assertThat(afterCombo.stream().filter(s -> "MEETING".equals(s.getActionType())).count()).isGreaterThanOrEqualTo(2);

        // F: Duplicate participant IDs in DB are deduplicated by unique database user ID in mapper
        ActionSuggestion raw = suggestionRepository.findById(meetDto.getId()).orElseThrow();
        raw.setParticipantIdsJson("[" + sarah.getId() + "," + bob.getId() + "," + charlie.getId() + "," + charlie.getId() + "]");
        ActionSuggestion savedRaw = suggestionRepository.save(raw);
        ActionSuggestionDto dedupedDto = actionSuggestionMapper.toDto(savedRaw);
        assertThat(dedupedDto.getParticipantIds()).containsExactly(sarah.getId(), bob.getId(), charlie.getId());
        assertThat(dedupedDto.getParticipants()).extracting(UserSummaryDto::getId)
                .containsExactly(sarah.getId(), bob.getId(), charlie.getId());
    }

    private ChannelMessage saveChannelMsg(User sender, String content, Instant createdAt) {
        ChannelMessage m = new ChannelMessage();
        m.setChannel(channel);
        m.setSender(sender);
        m.setContent(content);
        m.setIsAiProcessed(false);
        m.setCreatedAt(createdAt);
        m.setUpdatedAt(createdAt);
        return channelMessageRepository.save(m);
    }

    private User createUser(String email, String fullName) {
        User u = new User();
        u.setEmail(email);
        u.setFullName(fullName);
        u.setDisplayName(fullName);
        u.setPasswordHash("$2a$10$dummyhash");
        u.setRole("MEMBER");
        u.setStatus("ONLINE");
        return userRepository.save(u);
    }

    private void addWorkspaceMember(Workspace ws, User u, String role) {
        WorkspaceMembership wm = new WorkspaceMembership();
        wm.setWorkspace(ws);
        wm.setUser(u);
        wm.setRole(role);
        workspaceMembershipRepository.save(wm);
    }
}
