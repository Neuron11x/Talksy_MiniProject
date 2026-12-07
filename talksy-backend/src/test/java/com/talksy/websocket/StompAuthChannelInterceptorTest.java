package com.talksy.websocket;

import com.talksy.entity.*;
import com.talksy.repository.*;
import com.talksy.security.JwtService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;

import java.security.Principal;
import java.util.HashMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Unit tests for {@link StompAuthChannelInterceptor}.
 *
 * <h3>Message Mutability Note</h3>
 * In production, the Spring WebSocket transport creates STOMP messages with
 * {@code accessor.setLeaveMutable(true)} so that inbound channel interceptors can mutate
 * headers (e.g. set the user principal). In tests we must replicate that by calling
 * {@code accessor.setLeaveMutable(true)} before building each test message; otherwise
 * the headers are frozen and {@code accessor.setUser()} throws {@code IllegalStateException}.
 *
 * <h3>Coverage</h3>
 * <ol>
 *   <li>CONNECT with valid JWT → accepted, principal stored.</li>
 *   <li>CONNECT with missing token → rejected.</li>
 *   <li>CONNECT with invalid/tampered token → rejected.</li>
 *   <li>SUBSCRIBE to channel destination → authorized for workspace member.</li>
 *   <li>SUBSCRIBE to private channel by non-member → rejected.</li>
 *   <li>SUBSCRIBE to DM destination → authorized for participant.</li>
 *   <li>SUBSCRIBE to unsupported destination → rejected.</li>
 *   <li>SEND without authenticated session → rejected.</li>
 *   <li>User cannot impersonate another by supplying arbitrary userId headers.</li>
 * </ol>
 */
@SpringBootTest
class StompAuthChannelInterceptorTest {

    @Autowired private StompAuthChannelInterceptor interceptor;
    @Autowired private JwtService jwtService;
    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private ChannelRepository channelRepository;
    @Autowired private ChannelMembershipRepository channelMembershipRepository;
    @Autowired private DirectConversationRepository directConversationRepository;
    @Autowired private DirectConversationMembershipRepository directConversationMembershipRepository;

    private User testUser;
    private Workspace testWorkspace;
    private Channel publicChannel;
    private Channel privateChannel;
    private DirectConversation directConversation;
    private String validToken;

    private static final MessageChannel MOCK_CHANNEL = mock(MessageChannel.class);

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        testUser = new User();
        testUser.setEmail("stomp-test-" + suffix + "@talksy.local");
        testUser.setPasswordHash("$2a$10$dummyHashForStompTestOnly");
        testUser.setFullName("Stomp Test User");
        testUser.setDisplayName("StompUser");
        testUser.setInitials("SU");
        testUser.setAvatarColor("#3b82f6");
        testUser.setRole("MEMBER");
        testUser.setStatus("ONLINE");
        testUser = userRepository.save(testUser);

        testWorkspace = new Workspace();
        testWorkspace.setName("STOMP WS " + suffix);
        testWorkspace.setSlug("stomp-ws-" + suffix);
        testWorkspace.setOwner(testUser);
        testWorkspace = workspaceRepository.save(testWorkspace);

        WorkspaceMembership wm = new WorkspaceMembership();
        wm.setWorkspace(testWorkspace);
        wm.setUser(testUser);
        wm.setRole("OWNER");
        workspaceMembershipRepository.save(wm);

        publicChannel = new Channel();
        publicChannel.setWorkspace(testWorkspace);
        publicChannel.setName("public-" + suffix);
        publicChannel.setIsPrivate(false);
        publicChannel.setCreatedBy(testUser);
        publicChannel = channelRepository.save(publicChannel);

        privateChannel = new Channel();
        privateChannel.setWorkspace(testWorkspace);
        privateChannel.setName("private-" + suffix);
        privateChannel.setIsPrivate(true);
        privateChannel.setCreatedBy(testUser);
        privateChannel = channelRepository.save(privateChannel);

        // testUser is a member of publicChannel but NOT privateChannel
        ChannelMembership cm = new ChannelMembership();
        cm.setChannel(publicChannel);
        cm.setUser(testUser);
        cm.setRole("MEMBER");
        channelMembershipRepository.save(cm);

        directConversation = new DirectConversation();
        directConversation.setWorkspace(testWorkspace);
        directConversation = directConversationRepository.save(directConversation);

        DirectConversationMembership dcm = new DirectConversationMembership();
        dcm.setConversation(directConversation);
        dcm.setUser(testUser);
        directConversationMembershipRepository.save(dcm);

        validToken = jwtService.generateAccessToken(testUser);
    }

    @AfterEach
    void tearDown() {
        directConversationMembershipRepository.findByConversationId(directConversation.getId())
                .forEach(directConversationMembershipRepository::delete);
        directConversationRepository.delete(directConversation);

        channelMembershipRepository.findByChannelId(publicChannel.getId())
                .forEach(channelMembershipRepository::delete);
        channelMembershipRepository.findByChannelId(privateChannel.getId())
                .forEach(channelMembershipRepository::delete);
        channelRepository.delete(publicChannel);
        channelRepository.delete(privateChannel);

        workspaceMembershipRepository.findByUserId(testUser.getId())
                .forEach(workspaceMembershipRepository::delete);
        workspaceRepository.delete(testWorkspace);
        userRepository.delete(testUser);
    }

    // ─── CONNECT tests ───────────────────────────────────────────────────────

    @Test
    void connect_withValidJwt_accepted_andPrincipalSet() {
        Message<?> connectMsg = buildConnect("Bearer " + validToken);
        Message<?> result = interceptor.preSend(connectMsg, MOCK_CHANNEL);

        // The interceptor mutates the mutable accessor in-place. Read it back from the result.
        StompHeaderAccessor resultAccessor = MessageHeaderAccessor.getAccessor(result, StompHeaderAccessor.class);
        assertNotNull(resultAccessor, "Accessor must be available on returned message");
        assertNotNull(resultAccessor.getUser(), "Principal must be set after successful CONNECT");
        assertEquals(testUser.getEmail(), resultAccessor.getUser().getName());
    }

    @Test
    void connect_withMissingToken_rejected() {
        Message<?> connectMsg = buildConnect(null);
        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(connectMsg, MOCK_CHANNEL),
                "CONNECT without token must throw StompAuthException");
    }

    @Test
    void connect_withInvalidToken_rejected() {
        Message<?> connectMsg = buildConnect("Bearer totally.invalid.token");
        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(connectMsg, MOCK_CHANNEL),
                "CONNECT with invalid token must throw StompAuthException");
    }

    @Test
    void connect_withTamperedToken_rejected() {
        String tampered = validToken.substring(0, validToken.lastIndexOf('.') + 1) + "tampered_signature";
        Message<?> connectMsg = buildConnect("Bearer " + tampered);
        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(connectMsg, MOCK_CHANNEL),
                "CONNECT with tampered token must throw StompAuthException");
    }

    @Test
    void connect_arbitraryUserId_header_cannotImpersonateAnotherUser() {
        // A client might add a custom "userId" header hoping it overrides the JWT.
        // The interceptor must derive the principal only from JWT claims.
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.addNativeHeader("Authorization", "Bearer " + validToken);
        accessor.addNativeHeader("userId", "999999");   // attacker-controlled — must be ignored
        accessor.setSessionId("session-impersonate-test");
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setLeaveMutable(true);  // allow interceptor to set user
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(msg, MOCK_CHANNEL);

        StompHeaderAccessor resultAccessor = MessageHeaderAccessor.getAccessor(result, StompHeaderAccessor.class);
        assertNotNull(resultAccessor);
        // Principal name must be the JWT subject (testUser email), not the attacker-supplied userId
        assertEquals(testUser.getEmail(), resultAccessor.getUser().getName(),
                "Principal must be derived from JWT, not from client-supplied userId header");
    }

    @Test
    void subscribe_toChannelActionSuggestions_byMember_accepted() {
        Principal principal = authenticatedPrincipal();
        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + publicChannel.getId() + "/action-suggestions";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);
        assertDoesNotThrow(() -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toPrivateChannelActionSuggestions_byNonMember_rejected() {
        Principal principal = authenticatedPrincipal();
        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + privateChannel.getId() + "/action-suggestions";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);
        assertThrows(StompAuthException.class, () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toDmActionSuggestions_byParticipant_accepted() {
        Principal principal = authenticatedPrincipal();
        String dest = "/user/queue/dm/" + directConversation.getId() + "/action-suggestions";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);
        assertDoesNotThrow(() -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toDmActionSuggestions_byNonParticipant_rejected() {
        Principal principal = authenticatedPrincipal();
        DirectConversation otherConv = new DirectConversation();
        otherConv.setWorkspace(testWorkspace);
        otherConv = directConversationRepository.save(otherConv);
        try {
            String dest = "/user/queue/dm/" + otherConv.getId() + "/action-suggestions";
            Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);
            assertThrows(StompAuthException.class, () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
        } finally {
            directConversationRepository.delete(otherConv);
        }
    }

    @Test
    void subscribe_toPersonalNotifications_accepted_andOtherUserNotificationsRejected() {
        Principal principal = authenticatedPrincipal();
        Message<?> ownQueue = buildSubscribeWithPrincipal("/user/queue/notifications", principal);
        assertDoesNotThrow(() -> interceptor.preSend(ownQueue, MOCK_CHANNEL));

        Message<?> otherQueue = buildSubscribeWithPrincipal("/user/other@talksy.local/queue/notifications", principal);
        assertThrows(StompAuthException.class, () -> interceptor.preSend(otherQueue, MOCK_CHANNEL));
    }

    // ─── SUBSCRIBE tests ─────────────────────────────────────────────────────

    @Test
    void subscribe_toPublicChannel_byWorkspaceMember_accepted() {
        // Authenticate first to get a principal
        Principal principal = authenticatedPrincipal();

        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + publicChannel.getId() + "/messages";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertDoesNotThrow(() -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toPrivateChannel_byNonMember_rejected() {
        // testUser is NOT a member of privateChannel
        Principal principal = authenticatedPrincipal();

        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + privateChannel.getId() + "/messages";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL),
                "Non-member of private channel must not be able to subscribe");
    }

    @Test
    void subscribe_toDmQueue_byParticipant_accepted() {
        Principal principal = authenticatedPrincipal();

        String dest = "/user/queue/dm/" + directConversation.getId();
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertDoesNotThrow(() -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toWorkspacePresence_byWorkspaceMember_accepted() {
        Principal principal = authenticatedPrincipal();

        String dest = "/topic/workspaces/" + testWorkspace.getId() + "/presence";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertDoesNotThrow(() -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toWorkspacePresence_byNonMember_rejected() {
        Principal principal = authenticatedPrincipal();

        // Workspace ID 99999 where testUser is not a member
        String dest = "/topic/workspaces/99999/presence";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL),
                "Non-member of workspace must not be able to subscribe to presence");
    }

    @Test
    void subscribe_toChannelTyping_byMember_accepted() {
        Principal principal = authenticatedPrincipal();

        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + publicChannel.getId() + "/typing";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertDoesNotThrow(() -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toChannelTyping_byPrivateChannelNonMember_rejected() {
        Principal principal = authenticatedPrincipal();

        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + privateChannel.getId() + "/typing";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL),
                "Non-member of private channel must not be able to subscribe to typing");
    }

    @Test
    void subscribe_toDmTyping_byParticipant_accepted() {
        Principal principal = authenticatedPrincipal();

        String dest = "/user/queue/dm/" + directConversation.getId() + "/typing";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertDoesNotThrow(() -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toDmTyping_byNonParticipant_rejected() {
        Principal principal = authenticatedPrincipal();

        // Create another direct conversation without testUser
        DirectConversation otherConv = new DirectConversation();
        otherConv.setWorkspace(testWorkspace);
        otherConv = directConversationRepository.save(otherConv);

        try {
            String dest = "/user/queue/dm/" + otherConv.getId() + "/typing";
            Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

            assertThrows(StompAuthException.class,
                    () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL),
                    "Non-participant must not be able to subscribe to DM typing");
        } finally {
            directConversationRepository.delete(otherConv);
        }
    }

    @Test
    void subscribe_toUnsupportedDestination_rejected() {
        Principal principal = authenticatedPrincipal();

        String dest = "/topic/admin/everything";
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL));
    }

    // ─── SEND tests ──────────────────────────────────────────────────────────

    @Test
    void send_withoutAuthenticatedSession_rejected() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/app/workspaces/1/channels/1/messages");
        accessor.setSessionId("unauthenticated-session");
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setLeaveMutable(true);
        // No principal set — simulates a client that skipped CONNECT
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(StompAuthException.class, () -> interceptor.preSend(msg, MOCK_CHANNEL));
    }

    @Test
    void send_toDirectBrokerTopic_rejected() {
        Principal principal = authenticatedPrincipal();
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/topic/workspaces/1/channels/1/messages");
        accessor.setSessionId("test-send-topic");
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(StompAuthException.class, () -> interceptor.preSend(msg, MOCK_CHANNEL),
                "Client cannot directly publish to /topic/** broker destinations");
    }

    @Test
    void send_toAppDestination_withValidSession_accepted() {
        Principal principal = authenticatedPrincipal();
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/app/workspaces/" + testWorkspace.getId()
                + "/channels/" + publicChannel.getId() + "/messages");
        accessor.setSessionId("test-send-app");
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertDoesNotThrow(() -> interceptor.preSend(msg, MOCK_CHANNEL));
    }

    @Test
    void send_toPrivateChannel_byNonMember_rejected() {
        Principal principal = authenticatedPrincipal();
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        // testUser is NOT a member of privateChannel
        accessor.setDestination("/app/workspaces/" + testWorkspace.getId()
                + "/channels/" + privateChannel.getId() + "/messages");
        accessor.setSessionId("test-send-private");
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(StompAuthException.class, () -> interceptor.preSend(msg, MOCK_CHANNEL),
                "Non-member sending to private channel must be rejected");
    }

    @Test
    void send_toOtherWorkspaceChannel_byNonMember_rejected() {
        Principal principal = authenticatedPrincipal();
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        // 99999 is another workspace where testUser is not a member
        accessor.setDestination("/app/workspaces/99999/channels/" + publicChannel.getId() + "/messages");
        accessor.setSessionId("test-send-other-ws");
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(StompAuthException.class, () -> interceptor.preSend(msg, MOCK_CHANNEL),
                "Non-member sending to another workspace channel must be rejected");
    }

    @Test
    void subscribe_toWorkspaceTopic_byMember_accepted() {
        Principal principal = authenticatedPrincipal();

        // Slash format
        String destSlash = "/topic/workspaces/" + testWorkspace.getId();
        Message<?> msgSlash = buildSubscribeWithPrincipal(destSlash, principal);
        assertDoesNotThrow(() -> interceptor.preSend(msgSlash, MOCK_CHANNEL));

        // Dot format
        String destDot = "/topic/workspace." + testWorkspace.getId();
        Message<?> msgDot = buildSubscribeWithPrincipal(destDot, principal);
        assertDoesNotThrow(() -> interceptor.preSend(msgDot, MOCK_CHANNEL));
    }

    @Test
    void subscribe_toWorkspaceTopic_byNonMember_rejected() {
        Principal principal = authenticatedPrincipal();

        // Slash format for non-member workspace
        String destSlash = "/topic/workspaces/99999";
        Message<?> msgSlash = buildSubscribeWithPrincipal(destSlash, principal);
        assertThrows(StompAuthException.class, () -> interceptor.preSend(msgSlash, MOCK_CHANNEL));

        // Dot format for non-member workspace
        String destDot = "/topic/workspace.99999";
        Message<?> msgDot = buildSubscribeWithPrincipal(destDot, principal);
        assertThrows(StompAuthException.class, () -> interceptor.preSend(msgDot, MOCK_CHANNEL));
    }

    @Test
    void send_withExpiredSession_rejected() {
        Principal principal = authenticatedPrincipal();
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setDestination("/app/workspaces/1/channels/1/messages");
        accessor.setSessionId("test-send-expired");
        HashMap<String, Object> attrs = new HashMap<>();
        attrs.put("tokenExpiresAt", System.currentTimeMillis() - 1000);
        accessor.setSessionAttributes(attrs);
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(StompAuthException.class, () -> interceptor.preSend(msg, MOCK_CHANNEL),
                "SEND on expired session must throw StompAuthException");
    }

    @Test
    void subscribe_withExpiredSession_rejected() {
        Principal principal = authenticatedPrincipal();
        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + publicChannel.getId() + "/messages";
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(dest);
        accessor.setSessionId("test-sub-expired");
        HashMap<String, Object> attrs = new HashMap<>();
        attrs.put("tokenExpiresAt", System.currentTimeMillis() - 1000);
        accessor.setSessionAttributes(attrs);
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThrows(StompAuthException.class, () -> interceptor.preSend(msg, MOCK_CHANNEL),
                "SUBSCRIBE on expired session must throw StompAuthException");
    }

    @Test
    void subscribe_toAnotherUsersDmQueue_rejected() {
        Principal principal = authenticatedPrincipal();
        String dest = "/user/attacker@talksy.local/queue/dm/" + directConversation.getId();
        Message<?> subscribeMsg = buildSubscribeWithPrincipal(dest, principal);

        assertThrows(StompAuthException.class, () -> interceptor.preSend(subscribeMsg, MOCK_CHANNEL),
                "Cannot subscribe to another user's queue destination");
    }

    // ─── Phase 5B Step 2: DM insight isolation (3-user scenario) ─────────────

    /**
     * Scenario: Alice and Bob share a DM conversation.
     * Charlie is a workspace member but is NOT a participant.
     *
     * Alice → authorised to subscribe to /user/queue/dm/{id}/insights.
     * Bob   → authorised to subscribe to /user/queue/dm/{id}/insights.
     * Charlie → MUST be rejected.
     */
    @Test
    void dmInsight_alice_participant_canSubscribe() {
        String suffix = "alice-" + UUID.randomUUID().toString().substring(0, 6);

        // Alice — participant
        User alice = makeUser("alice-" + suffix + "@talksy.test");
        userRepository.save(alice);
        addToWorkspace(alice);
        String aliceToken = jwtService.generateAccessToken(alice);

        // Bob — participant
        User bob = makeUser("bob-" + suffix + "@talksy.test");
        userRepository.save(bob);
        addToWorkspace(bob);

        // Create DM conversation: Alice ↔ Bob
        DirectConversation conv = new DirectConversation();
        conv.setWorkspace(testWorkspace);
        conv = directConversationRepository.save(conv);
        addDmParticipant(conv, alice);
        addDmParticipant(conv, bob);

        try {
            Principal alicePrincipal = authenticatedPrincipal(aliceToken);
            String dest = "/user/queue/dm/" + conv.getId() + "/insights";
            Message<?> sub = buildSubscribeWithPrincipal(dest, alicePrincipal);
            assertDoesNotThrow(() -> interceptor.preSend(sub, MOCK_CHANNEL),
                    "Alice (participant) must be authorised for DM insight subscription");
        } finally {
            cleanupDmConversation(conv, alice, bob);
        }
    }

    @Test
    void dmInsight_bob_participant_canSubscribe() {
        String suffix = "bob-" + UUID.randomUUID().toString().substring(0, 6);

        User alice = makeUser("alice-" + suffix + "@talksy.test");
        userRepository.save(alice);
        addToWorkspace(alice);

        User bob = makeUser("bob-" + suffix + "@talksy.test");
        userRepository.save(bob);
        addToWorkspace(bob);
        String bobToken = jwtService.generateAccessToken(bob);

        DirectConversation conv = new DirectConversation();
        conv.setWorkspace(testWorkspace);
        conv = directConversationRepository.save(conv);
        addDmParticipant(conv, alice);
        addDmParticipant(conv, bob);

        try {
            Principal bobPrincipal = authenticatedPrincipal(bobToken);
            String dest = "/user/queue/dm/" + conv.getId() + "/insights";
            Message<?> sub = buildSubscribeWithPrincipal(dest, bobPrincipal);
            assertDoesNotThrow(() -> interceptor.preSend(sub, MOCK_CHANNEL),
                    "Bob (participant) must be authorised for DM insight subscription");
        } finally {
            cleanupDmConversation(conv, alice, bob);
        }
    }

    @Test
    void dmInsight_charlie_outsider_isRejected() {
        String suffix = "charlie-" + UUID.randomUUID().toString().substring(0, 6);

        User alice = makeUser("alice-" + suffix + "@talksy.test");
        userRepository.save(alice);
        addToWorkspace(alice);

        User bob = makeUser("bob-" + suffix + "@talksy.test");
        userRepository.save(bob);
        addToWorkspace(bob);

        // Charlie — workspace member but NOT a DM participant
        User charlie = makeUser("charlie-" + suffix + "@talksy.test");
        userRepository.save(charlie);
        addToWorkspace(charlie);
        String charlieToken = jwtService.generateAccessToken(charlie);

        DirectConversation conv = new DirectConversation();
        conv.setWorkspace(testWorkspace);
        conv = directConversationRepository.save(conv);
        addDmParticipant(conv, alice);
        addDmParticipant(conv, bob);
        // Charlie is intentionally NOT added

        try {
            Principal charliePrincipal = authenticatedPrincipal(charlieToken);
            String dest = "/user/queue/dm/" + conv.getId() + "/insights";
            Message<?> sub = buildSubscribeWithPrincipal(dest, charliePrincipal);
            assertThrows(StompAuthException.class,
                    () -> interceptor.preSend(sub, MOCK_CHANNEL),
                    "Charlie (outsider) must NOT be authorised for Alice-Bob DM insight subscription");
        } finally {
            cleanupDmConversation(conv, alice, bob);
            workspaceMembershipRepository.findByUserId(charlie.getId())
                    .forEach(workspaceMembershipRepository::delete);
            userRepository.delete(charlie);
        }
    }

    /**
     * Phase 5B Step 2: Channel insights subscription requires workspace + channel membership.
     */
    @Test
    void subscribe_toChannelInsights_byMember_accepted() {
        Principal principal = authenticatedPrincipal();
        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + publicChannel.getId() + "/insights";
        Message<?> sub = buildSubscribeWithPrincipal(dest, principal);
        assertDoesNotThrow(() -> interceptor.preSend(sub, MOCK_CHANNEL),
                "Workspace member must be authorised for public channel insights");
    }

    @Test
    void subscribe_toChannelInsights_byPrivateChannelNonMember_rejected() {
        Principal principal = authenticatedPrincipal();
        String dest = "/topic/workspaces/" + testWorkspace.getId()
                + "/channels/" + privateChannel.getId() + "/insights";
        Message<?> sub = buildSubscribeWithPrincipal(dest, principal);
        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(sub, MOCK_CHANNEL),
                "Non-member of private channel must NOT access its insights topic");
    }

    /**
     * Phase 5B Step 2: /topic/dm/* must be explicitly rejected (old insecure shared topic).
     */
    @Test
    void subscribe_toOldSharedDmTopic_isRejected() {
        Principal principal = authenticatedPrincipal();
        // Old insecure destination that was replaced by /user/queue/dm/{id}/insights
        String dest = "/topic/dm/" + directConversation.getId() + "/insights";
        Message<?> sub = buildSubscribeWithPrincipal(dest, principal);
        assertThrows(StompAuthException.class,
                () -> interceptor.preSend(sub, MOCK_CHANNEL),
                "/topic/dm/** must be explicitly rejected — replaced by /user/queue/dm/** user-specific routing");
    }

    // ─── Phase 5B Step 2 helpers ─────────────────────────────────────────────

    private User makeUser(String email) {
        User u = new User();
        u.setEmail(email);
        u.setPasswordHash("$2a$10$dummyHashForTestOnly");
        u.setFullName("Test " + email.split("@")[0]);
        u.setDisplayName(email.split("@")[0]);
        u.setInitials("T");
        u.setAvatarColor("#3b82f6");
        u.setRole("MEMBER");
        u.setStatus("OFFLINE");
        return u;
    }

    private void addToWorkspace(User u) {
        WorkspaceMembership wm = new WorkspaceMembership();
        wm.setWorkspace(testWorkspace);
        wm.setUser(u);
        wm.setRole("MEMBER");
        workspaceMembershipRepository.save(wm);
    }

    private void addDmParticipant(DirectConversation conv, User u) {
        DirectConversationMembership m = new DirectConversationMembership();
        m.setConversation(conv);
        m.setUser(u);
        directConversationMembershipRepository.save(m);
    }

    private Principal authenticatedPrincipal(String token) {
        Message<?> connectMsg = buildConnect("Bearer " + token);
        Message<?> result = interceptor.preSend(connectMsg, MOCK_CHANNEL);
        StompHeaderAccessor ra = MessageHeaderAccessor.getAccessor(result, StompHeaderAccessor.class);
        assertNotNull(ra, "CONNECT must succeed to produce a principal");
        return ra.getUser();
    }

    private void cleanupDmConversation(DirectConversation conv, User... users) {
        directConversationMembershipRepository.findByConversationId(conv.getId())
                .forEach(directConversationMembershipRepository::delete);
        directConversationRepository.delete(conv);
        for (User u : users) {
            workspaceMembershipRepository.findByUserId(u.getId())
                    .forEach(workspaceMembershipRepository::delete);
            userRepository.delete(u);
        }
    }

    // ─── helpers ─────────────────────────────────────────────────────────────

    /**
     * Builds a CONNECT message with the given Authorization header.
     * Uses {@code setLeaveMutable(true)} so the interceptor can set the user principal.
     */
    private Message<?> buildConnect(String authHeader) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        if (authHeader != null) {
            accessor.addNativeHeader("Authorization", authHeader);
        }
        accessor.setSessionId("test-session-" + UUID.randomUUID());
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setLeaveMutable(true);  // critical: keeps headers mutable for interceptor
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    /**
     * Runs a CONNECT through the interceptor and returns the resulting principal.
     * This replicates what Spring's STOMP transport does when it wires sessions together.
     */
    private Principal authenticatedPrincipal() {
        Message<?> connectMsg = buildConnect("Bearer " + validToken);
        Message<?> result = interceptor.preSend(connectMsg, MOCK_CHANNEL);
        StompHeaderAccessor resultAccessor = MessageHeaderAccessor.getAccessor(result, StompHeaderAccessor.class);
        assertNotNull(resultAccessor, "CONNECT must succeed to produce a principal for subscribe tests");
        return resultAccessor.getUser();
    }

    /**
     * Builds a SUBSCRIBE message with the given principal already set.
     * Uses {@code setLeaveMutable(true)} so the interceptor can validate and optionally modify it.
     */
    private Message<?> buildSubscribeWithPrincipal(String destination, Principal principal) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setSessionId("test-session-subscribe-" + UUID.randomUUID());
        accessor.setSessionAttributes(new HashMap<>());
        accessor.setUser(principal);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
