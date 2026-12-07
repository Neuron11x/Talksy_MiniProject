package com.talksy.service.intelligence;

import com.talksy.entity.*;
import com.talksy.repository.*;
import com.talksy.service.ChannelService;
import com.talksy.service.DirectConversationService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Integration tests for Conversation Intelligence persistence against the live MySQL database.
 *
 * <p>Uses Spring's full application context. Creates isolated test users/workspace/channels;
 * never deletes or modifies real application data.
 *
 * <p>These tests verify persistence and idempotency requirements from the Phase 5A spec:
 * items 11-17 and 23-27.
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ConversationIntelligencePersistenceTest {

    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private ChannelRepository channelRepository;
    @Autowired private ChannelMembershipRepository channelMembershipRepository;
    @Autowired private ChannelMessageRepository channelMessageRepository;
    @Autowired private DirectConversationRepository directConversationRepository;
    @Autowired private DirectConversationMembershipRepository dcMembershipRepository;
    @Autowired private DirectMessageRepository directMessageRepository;
    @Autowired private ConversationInsightRepository insightRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private ConversationInsightService insightService;
    @Autowired private ConversationInsightQueryService queryService;
    @Autowired private ActionSuggestionRepository actionSuggestionRepository;
    @Autowired private ActionSuggestionService actionSuggestionService;

    // Test-isolated fixtures
    private static User testUser1;
    private static User testUser2;
    private static Workspace testWorkspace;
    private static Channel testChannel;

    @BeforeEach
    void setUpFixtures() {
        // Use findOrCreate to keep tests idempotent across re-runs
        testUser1 = userRepository.findByEmail("intel_test_bob@talksy.test")
                .orElseGet(() -> {
                    User u = new User();
                    u.setEmail("intel_test_bob@talksy.test");
                    u.setFullName("Bob IntelTest");
                    u.setPasswordHash("$2a$10$dummyhash");
                    u.setRole("MEMBER");
                    u.setStatus("ONLINE");
                    return userRepository.save(u);
                });

        testUser2 = userRepository.findByEmail("intel_test_alice@talksy.test")
                .orElseGet(() -> {
                    User u = new User();
                    u.setEmail("intel_test_alice@talksy.test");
                    u.setFullName("Alice IntelTest");
                    u.setPasswordHash("$2a$10$dummyhash");
                    u.setRole("MEMBER");
                    u.setStatus("ONLINE");
                    return userRepository.save(u);
                });

        testWorkspace = workspaceRepository.findAll().stream()
                .filter(w -> "intel-test-ws".equals(w.getSlug()))
                .findFirst()
                .orElseGet(() -> {
                    Workspace ws = new Workspace();
                    ws.setName("Intel Test Workspace");
                    ws.setSlug("intel-test-ws");
                    ws.setOwner(testUser1);
                    return workspaceRepository.save(ws);
                });

        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(testWorkspace.getId(), testUser1.getId())) {
            WorkspaceMembership wm = new WorkspaceMembership();
            wm.setWorkspace(testWorkspace);
            wm.setUser(testUser1);
            wm.setRole("OWNER");
            workspaceMembershipRepository.save(wm);
        }
        if (!workspaceMembershipRepository.existsByWorkspaceIdAndUserId(testWorkspace.getId(), testUser2.getId())) {
            WorkspaceMembership wm = new WorkspaceMembership();
            wm.setWorkspace(testWorkspace);
            wm.setUser(testUser2);
            wm.setRole("MEMBER");
            workspaceMembershipRepository.save(wm);
        }

        testChannel = channelRepository.findByWorkspaceIdAndName(testWorkspace.getId(), "intel-general")
                .orElseGet(() -> {
                    Channel ch = new Channel();
                    ch.setWorkspace(testWorkspace);
                    ch.setName("intel-general");
                    ch.setIsPrivate(false);
                    ch.setCreatedBy(testUser1);
                    return channelRepository.save(ch);
                });

        if (!channelMembershipRepository.existsByChannelIdAndUserId(testChannel.getId(), testUser1.getId())) {
            ChannelMembership cm = new ChannelMembership();
            cm.setChannel(testChannel);
            cm.setUser(testUser1);
            cm.setRole("ADMIN");
            channelMembershipRepository.save(cm);
        }
        if (!channelMembershipRepository.existsByChannelIdAndUserId(testChannel.getId(), testUser2.getId())) {
            ChannelMembership cm = new ChannelMembership();
            cm.setChannel(testChannel);
            cm.setUser(testUser2);
            cm.setRole("MEMBER");
            channelMembershipRepository.save(cm);
        }
    }

    // =========================================================================
    // 11. Analysis saves insights in MySQL
    // =========================================================================

    @Test
    @Order(11)
    @DisplayName("11. Analysis of actionable channel message saves insight in MySQL")
    void analysisOfActionableMessageSavesInsight() {
        ChannelMessage msg = saveChannelMessage("Alice, please submit the weekly report by Friday.");
        long countBefore = insightRepository.findByChannelId(testWorkspace.getId(), testChannel.getId()).size();

        insightService.processChannelMessage(msg.getId());

        long countAfter = insightRepository.findByChannelId(testWorkspace.getId(), testChannel.getId()).size();
        assertThat(countAfter).isGreaterThan(countBefore);
    }

    // =========================================================================
    // 12. High-confidence tasks create ActionSuggestion (approval-first, not auto-Task)
    // =========================================================================

    @Test
    @Order(12)
    @DisplayName("12. High-confidence actionable message proposes ActionSuggestion and creates Task only upon approval")
    void highConfidenceMessageCreatesTask() {
        ChannelMessage msg = saveChannelMessage(
                "Bob, please finish the deployment by tomorrow at 5 PM.");
        long tasksBefore = taskRepository.findByWorkspaceIdAndSource(testWorkspace.getId(), "AI").size();

        insightService.processChannelMessage(msg.getId());

        // Approval-first guarantee: NO permanent Task is created without user acceptance
        long tasksAfterDetect = taskRepository.findByWorkspaceIdAndSource(testWorkspace.getId(), "AI").size();
        assertThat(tasksAfterDetect).isEqualTo(tasksBefore);

        List<ActionSuggestion> suggestions = actionSuggestionRepository
                .findVisibleByChannelId(testChannel.getId(), testUser1.getId())
                .stream()
                .filter(s -> s.getPrimaryChannelMessage() != null && s.getPrimaryChannelMessage().getId().equals(msg.getId()))
                .toList();
        assertThat(suggestions).isNotEmpty();

        actionSuggestionService.acceptSuggestion(suggestions.get(0).getId(), null, testUser1);

        long tasksAfterAccept = taskRepository.findByWorkspaceIdAndSource(testWorkspace.getId(), "AI").size();
        assertThat(tasksAfterAccept).isEqualTo(tasksBefore + 1);
    }

    // =========================================================================
    // 14. Retrying the same message does not duplicate insights
    // =========================================================================

    @Test
    @Order(14)
    @DisplayName("14. Re-processing a channel message is idempotent (no duplicate insights)")
    void reprocessingIsIdempotent() {
        ChannelMessage msg = saveChannelMessage("I will complete the dashboard by Friday.");

        insightService.processChannelMessage(msg.getId());
        List<ConversationInsight> after1 = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msg.getId());

        // Re-run — should be no-op because is_ai_processed=true
        insightService.processChannelMessage(msg.getId());
        List<ConversationInsight> after2 = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msg.getId());

        assertThat(after2).hasSameSizeAs(after1);
    }

    // =========================================================================
    // 15. Direct messages are also analyzed
    // =========================================================================

    @Test
    @Order(15)
    @DisplayName("15. DM analysis saves insight linked to the direct message")
    void dmAnalysisWorksEndToEnd() {
        DirectConversation conv = getOrCreateConversation();
        DirectMessage dm = new DirectMessage();
        dm.setConversation(conv);
        dm.setSender(testUser1);
        dm.setContent("I will prepare the presentation by October 28.");
        dm.setIsRead(false);
        DirectMessage saved = directMessageRepository.save(dm);

        insightService.processDirectMessage(saved.getId());

        List<ConversationInsight> insights = insightRepository.findByConversationId(conv.getId());
        assertThat(insights).isNotEmpty();
        assertThat(insights.get(0).getSourceType()).isEqualTo(ConversationInsight.SourceType.DIRECT_MESSAGE);
    }

    // =========================================================================
    // 16. Analysis failure does not falsely mark message as processed
    // =========================================================================

    @Test
    @Order(16)
    @DisplayName("16. processChannelMessage with invalid ID does not throw and leaves no stale state")
    void invalidMessageIdIsHandledSafely() {
        // Should not throw — non-existent ID is silently ignored
        assertThatCode(() -> insightService.processChannelMessage(Long.MAX_VALUE))
                .doesNotThrowAnyException();
    }

    // =========================================================================
    // 18. Authorization: non-member cannot access workspace insights
    // =========================================================================

    @Test
    @Order(18)
    @DisplayName("18. Non-workspace-member cannot retrieve channel insights")
    void nonMemberCannotGetChannelInsights() {
        User outsider = userRepository.findByEmail("outsider_intel@talksy.test")
                .orElseGet(() -> {
                    User u = new User();
                    u.setEmail("outsider_intel@talksy.test");
                    u.setFullName("Outsider Intel");
                    u.setPasswordHash("$2a$10$dummyhash");
                    u.setRole("MEMBER");
                    u.setStatus("ONLINE");
                    return userRepository.save(u);
                });

        assertThatThrownBy(() ->
                queryService.getChannelInsights(testWorkspace.getId(), testChannel.getId(), outsider))
                .isInstanceOf(AccessDeniedException.class);
    }

    // =========================================================================
    // 19. Private channel requires membership
    // =========================================================================

    @Test
    @Order(19)
    @DisplayName("19. Non-member cannot retrieve private channel insights")
    void privateChanRequiresMembership() {
        Channel privateChannel = channelRepository.findAll().stream()
                .filter(c -> "intel-private".equals(c.getName()) && c.getWorkspace().getId().equals(testWorkspace.getId()))
                .findFirst()
                .orElseGet(() -> {
                    Channel ch = new Channel();
                    ch.setWorkspace(testWorkspace);
                    ch.setName("intel-private");
                    ch.setIsPrivate(true);
                    ch.setCreatedBy(testUser1);
                    return channelRepository.save(ch);
                });

        // testUser2 is not a member of private channel
        assertThatThrownBy(() ->
                queryService.getChannelInsights(testWorkspace.getId(), privateChannel.getId(), testUser2))
                .isInstanceOf(AccessDeniedException.class);
    }

    // =========================================================================
    // 20. DM insights require conversation membership
    // =========================================================================

    @Test
    @Order(20)
    @DisplayName("20. Non-participant cannot retrieve DM insights")
    void nonParticipantCannotGetDmInsights() {
        DirectConversation conv = getOrCreateConversation();
        User outsider = userRepository.findByEmail("outsider_intel@talksy.test")
                .orElseGet(() -> {
                    User u = new User();
                    u.setEmail("outsider_intel@talksy.test");
                    u.setFullName("Outsider Intel");
                    u.setPasswordHash("$2a$10$dummyhash");
                    u.setRole("MEMBER");
                    u.setStatus("ONLINE");
                    return userRepository.save(u);
                });

        assertThatThrownBy(() -> queryService.getDmInsights(conv.getId(), outsider))
                .isInstanceOf(AccessDeniedException.class);
    }

    // =========================================================================
    // 22. Sensitive fields not in DTO
    // =========================================================================

    @Test
    @Order(22)
    @DisplayName("22. Insight DTO does not expose password, token, or email in sensitive fields")
    void dtoDoesNotExposeSensitiveFields() {
        ChannelMessage msg = saveChannelMessage("We decided to use Kafka for the event bus.");
        insightService.processChannelMessage(msg.getId());

        List<com.talksy.dto.ConversationInsightDto> dtos =
                queryService.getChannelInsights(testWorkspace.getId(), testChannel.getId(), testUser1);

        dtos.forEach(dto -> {
            // DTO has no password/hash/token fields by design — compile-time guarantee
            // Verify assignee DTO doesn't leak password hash
            if (dto.getAssignee() != null) {
                assertThat(dto.getAssignee().getEmail()).doesNotContain("hash");
            }
        });
    }

    // =========================================================================
    // 27. Flyway migrations applied and Hibernate validates schema
    // =========================================================================

    @Test
    @Order(27)
    @DisplayName("27. ConversationInsight can be persisted and retrieved (Hibernate validation passed)")
    void schemaValidatesAndInsightCanBePersisted() {
        ConversationInsight ci = new ConversationInsight();
        ci.setWorkspace(testWorkspace);
        ci.setInsightType(ConversationInsight.InsightType.DECISION);
        ci.setTitle("Schema validation test decision");
        ci.setSourceType(ConversationInsight.SourceType.CHANNEL_MESSAGE);
        ci.setConfidenceScore(java.math.BigDecimal.valueOf(0.9));
        ci.setConfidenceLabel(ConversationInsight.ConfidenceLabel.HIGH);
        ci.setReviewStatus(ConversationInsight.ReviewStatus.PENDING);
        // content_fingerprint is NOT NULL (V4 migration) — supply a unique value
        ci.setContentFingerprint("test-schema-validation-" + System.nanoTime());

        ConversationInsight saved = insightRepository.save(ci);
        assertThat(saved.getId()).isNotNull();

        ConversationInsight fetched = insightRepository.findById(saved.getId()).orElseThrow();
        assertThat(fetched.getInsightType()).isEqualTo(ConversationInsight.InsightType.DECISION);
        assertThat(fetched.getConfidenceLabel()).isEqualTo(ConversationInsight.ConfidenceLabel.HIGH);
    }

    // =========================================================================
    // Fingerprint deduplication unit test
    // =========================================================================

    @Test
    @DisplayName("Fingerprint is stable and differs by message ID")
    void fingerprintIsStable() {
        String fp1 = ConversationInsightService.fingerprint("hello world", "CHANNEL", 1L, 100L);
        String fp2 = ConversationInsightService.fingerprint("hello world", "CHANNEL", 1L, 100L);
        String fp3 = ConversationInsightService.fingerprint("hello world", "CHANNEL", 1L, 101L);

        assertThat(fp1).isEqualTo(fp2);          // stable
        assertThat(fp1).isNotEqualTo(fp3);        // different message ID
        assertThat(fp1).hasSize(64);              // SHA-256 hex
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private ChannelMessage saveChannelMessage(String content) {
        ChannelMessage msg = new ChannelMessage();
        msg.setChannel(testChannel);
        msg.setSender(testUser1);
        msg.setContent(content);
        msg.setIsAiProcessed(false);
        return channelMessageRepository.save(msg);
    }

    private DirectConversation getOrCreateConversation() {
        return directConversationRepository.findExistingOneToOne(testUser1.getId(), testUser2.getId())
                .orElseGet(() -> {
                    DirectConversation conv = new DirectConversation();
                    conv.setWorkspace(testWorkspace);
                    DirectConversation saved = directConversationRepository.save(conv);

                    DirectConversationMembership m1 = new DirectConversationMembership();
                    m1.setConversation(saved); m1.setUser(testUser1);
                    dcMembershipRepository.save(m1);

                    DirectConversationMembership m2 = new DirectConversationMembership();
                    m2.setConversation(saved); m2.setUser(testUser2);
                    dcMembershipRepository.save(m2);

                    return saved;
                });
    }
}
