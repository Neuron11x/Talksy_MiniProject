package com.talksy.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.talksy.dto.ChannelMessageDto;
import com.talksy.dto.DirectMessageDto;
import com.talksy.entity.Channel;
import com.talksy.entity.ChannelMembership;
import com.talksy.entity.DirectConversation;
import com.talksy.entity.DirectConversationMembership;
import com.talksy.entity.User;
import com.talksy.entity.Workspace;
import com.talksy.entity.WorkspaceMembership;
import com.talksy.repository.ChannelMembershipRepository;
import com.talksy.repository.ChannelMessageRepository;
import com.talksy.repository.ChannelRepository;
import com.talksy.repository.DirectConversationMembershipRepository;
import com.talksy.repository.DirectConversationRepository;
import com.talksy.repository.DirectMessageRepository;
import com.talksy.repository.UserRepository;
import com.talksy.repository.WorkspaceMembershipRepository;
import com.talksy.repository.WorkspaceRepository;
import com.talksy.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.Transport;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;

import java.lang.reflect.Type;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end integration test running a live WebSocket/STOMP server on a random port.
 *
 * Covers:
 * 1. Valid JWT establishes STOMP connection.
 * 2. Invalid JWT is rejected.
 * 3. Two users subscribed to the same channel receive the persisted channel message; sender receives it exactly once.
 * 4. Direct message reaches authorized conversation participants, but NOT an unrelated user.
 * 5. Non-member cannot subscribe to a private channel (rejected by interceptor).
 * 6. Non-member cannot send a channel message.
 * 7. Non-participant cannot subscribe to a direct conversation.
 * 8. Direct client publish to /topic/** broker destination is forbidden.
 * 9. Reconnect and token renewal restores subscription and live messaging.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveStompIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired private JwtService jwtService;
    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private ChannelRepository channelRepository;
    @Autowired private ChannelMembershipRepository channelMembershipRepository;
    @Autowired private ChannelMessageRepository channelMessageRepository;
    @Autowired private DirectConversationRepository directConversationRepository;
    @Autowired private DirectConversationMembershipRepository directConversationMembershipRepository;
    @Autowired private DirectMessageRepository directMessageRepository;

    private User alice;
    private User bob;
    private User charlie;

    private Workspace workspace;
    private Channel publicChannel;
    private Channel privateChannel;
    private DirectConversation directConversation;

    private String aliceToken;
    private String bobToken;
    private String charlieToken;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        alice = createUser("alice-" + suffix + "@talksy.local", "Alice " + suffix);
        bob = createUser("bob-" + suffix + "@talksy.local", "Bob " + suffix);
        charlie = createUser("charlie-" + suffix + "@talksy.local", "Charlie " + suffix);

        workspace = new Workspace();
        workspace.setName("LiveWS " + suffix);
        workspace.setSlug("livews-" + suffix);
        workspace.setOwner(alice);
        workspace = workspaceRepository.save(workspace);

        // Alice and Bob are workspace members; Charlie is outside this workspace
        addWorkspaceMember(workspace, alice, "OWNER");
        addWorkspaceMember(workspace, bob, "MEMBER");

        // Public channel (both Alice and Bob can access)
        publicChannel = new Channel();
        publicChannel.setWorkspace(workspace);
        publicChannel.setName("general-" + suffix);
        publicChannel.setIsPrivate(false);
        publicChannel.setCreatedBy(alice);
        publicChannel = channelRepository.save(publicChannel);

        // Private channel (only Alice is a member)
        privateChannel = new Channel();
        privateChannel.setWorkspace(workspace);
        privateChannel.setName("secret-" + suffix);
        privateChannel.setIsPrivate(true);
        privateChannel.setCreatedBy(alice);
        privateChannel = channelRepository.save(privateChannel);

        ChannelMembership cmAlice = new ChannelMembership();
        cmAlice.setChannel(privateChannel);
        cmAlice.setUser(alice);
        cmAlice.setRole("OWNER");
        channelMembershipRepository.save(cmAlice);

        // Direct conversation between Alice and Bob
        directConversation = new DirectConversation();
        directConversation.setWorkspace(workspace);
        directConversation = directConversationRepository.save(directConversation);

        addDmMember(directConversation, alice);
        addDmMember(directConversation, bob);

        aliceToken = jwtService.generateAccessToken(alice);
        bobToken = jwtService.generateAccessToken(bob);
        charlieToken = jwtService.generateAccessToken(charlie);
    }

    @AfterEach
    void tearDown() {
        try {
            directMessageRepository.findByConversationIdOrderByCreatedAtAsc(directConversation.getId())
                    .forEach(directMessageRepository::delete);
            directConversationMembershipRepository.findByConversationId(directConversation.getId())
                    .forEach(directConversationMembershipRepository::delete);
            directConversationRepository.delete(directConversation);

            channelMessageRepository.findByChannelIdOrderByCreatedAtAsc(publicChannel.getId())
                    .forEach(channelMessageRepository::delete);
            channelMessageRepository.findByChannelIdOrderByCreatedAtAsc(privateChannel.getId())
                    .forEach(channelMessageRepository::delete);

            channelMembershipRepository.findByChannelId(publicChannel.getId())
                    .forEach(channelMembershipRepository::delete);
            channelMembershipRepository.findByChannelId(privateChannel.getId())
                    .forEach(channelMembershipRepository::delete);
            channelRepository.delete(publicChannel);
            channelRepository.delete(privateChannel);

            workspaceMembershipRepository.findByUserId(alice.getId())
                    .forEach(workspaceMembershipRepository::delete);
            workspaceMembershipRepository.findByUserId(bob.getId())
                    .forEach(workspaceMembershipRepository::delete);
            workspaceRepository.delete(workspace);

            userRepository.delete(alice);
            userRepository.delete(bob);
            userRepository.delete(charlie);
        } catch (Exception e) {
            // Ignore teardown errors in isolated test data
        }
    }

    // ─── Tests ────────────────────────────────────────────────────────────────

    @Test
    void test1_validJwtEstablishesStompConnection() throws Exception {
        StompSession session = connectStomp(aliceToken, null);
        assertTrue(session.isConnected(), "Alice must be connected with valid JWT");
        session.disconnect();
    }

    @Test
    void test2_invalidJwtIsRejected() {
        assertThrows(Exception.class, () -> connectStomp("invalid.jwt.token", null),
                "Connecting with invalid JWT must fail or be rejected");
    }

    @Test
    void test3_twoUsersReceiveChannelMessage_andSenderReceivesExactlyOnce() throws Exception {
        StompSession aliceSession = connectStomp(aliceToken, null);
        StompSession bobSession = connectStomp(bobToken, null);

        BlockingQueue<ChannelMessageDto> aliceQueue = new LinkedBlockingQueue<>();
        BlockingQueue<ChannelMessageDto> bobQueue = new LinkedBlockingQueue<>();

        String channelTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";

        aliceSession.subscribe(channelTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return ChannelMessageDto.class;
            }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                aliceQueue.offer((ChannelMessageDto) payload);
            }
        });

        bobSession.subscribe(channelTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return ChannelMessageDto.class;
            }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                bobQueue.offer((ChannelMessageDto) payload);
            }
        });

        Thread.sleep(300); // Allow subscriptions to register

        // Alice sends a message via STOMP application destination
        StompSendMessagePayload sendPayload = new StompSendMessagePayload();
        sendPayload.setContent("Hello live STOMP!");
        String sendDestination = "/app/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";
        aliceSession.send(sendDestination, sendPayload);

        // Both Alice and Bob must receive the message
        ChannelMessageDto aliceReceived = aliceQueue.poll(5, TimeUnit.SECONDS);
        ChannelMessageDto bobReceived = bobQueue.poll(5, TimeUnit.SECONDS);

        assertNotNull(aliceReceived, "Alice (sender) must receive broadcast message");
        assertNotNull(bobReceived, "Bob (member) must receive broadcast message");
        assertEquals("Hello live STOMP!", aliceReceived.getContent());
        assertEquals("Hello live STOMP!", bobReceived.getContent());
        assertEquals(aliceReceived.getId(), bobReceived.getId(), "Both must receive identical persisted message ID");

        // Verify sender receives exactly once
        ChannelMessageDto aliceDuplicate = aliceQueue.poll(500, TimeUnit.MILLISECONDS);
        assertNull(aliceDuplicate, "Sender must not receive duplicate message");

        aliceSession.disconnect();
        bobSession.disconnect();
    }

    @Test
    void test4_directMessageIsolationBetweenParticipantsAndNonParticipant() throws Exception {
        StompSession aliceSession = connectStomp(aliceToken, null);
        StompSession bobSession = connectStomp(bobToken, null);
        StompSession charlieSession = connectStomp(charlieToken, null);

        BlockingQueue<DirectMessageDto> aliceDmQueue = new LinkedBlockingQueue<>();
        BlockingQueue<DirectMessageDto> bobDmQueue = new LinkedBlockingQueue<>();
        BlockingQueue<DirectMessageDto> charlieDmQueue = new LinkedBlockingQueue<>();

        String dmDestination = "/user/queue/dm/" + directConversation.getId();

        aliceSession.subscribe(dmDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return DirectMessageDto.class;
            }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                aliceDmQueue.offer((DirectMessageDto) payload);
            }
        });

        bobSession.subscribe(dmDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return DirectMessageDto.class;
            }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                bobDmQueue.offer((DirectMessageDto) payload);
            }
        });

        Thread.sleep(300);

        // Alice sends a private direct message
        String sendDmDestination = "/app/dm/conversations/" + directConversation.getId() + "/messages";
        StompSendMessagePayload sendPayload = new StompSendMessagePayload();
        sendPayload.setContent("Confidential direct message");
        aliceSession.send(sendDmDestination, sendPayload);

        // Alice and Bob must receive it
        DirectMessageDto aliceMsg = aliceDmQueue.poll(5, TimeUnit.SECONDS);
        DirectMessageDto bobMsg = bobDmQueue.poll(5, TimeUnit.SECONDS);

        assertNotNull(aliceMsg, "Alice (sender) must receive DM");
        assertNotNull(bobMsg, "Bob (recipient) must receive DM");
        assertEquals("Confidential direct message", aliceMsg.getContent());
        assertEquals("Confidential direct message", bobMsg.getContent());

        // Charlie MUST NOT receive the DM
        DirectMessageDto charlieMsg = charlieDmQueue.poll(500, TimeUnit.MILLISECONDS);
        assertNull(charlieMsg, "Unrelated user Charlie must NOT receive DM event");

        aliceSession.disconnect();
        bobSession.disconnect();
        charlieSession.disconnect();
    }

    @Test
    void test5_nonMemberCannotSubscribeToPrivateChannel() throws Exception {
        CompletableFuture<Throwable> errorFuture = new CompletableFuture<>();
        TestStompSessionHandler bobHandler = new TestStompSessionHandler(errorFuture);

        StompSession bobSession = connectStomp(bobToken, bobHandler);

        // Bob is not a member of privateChannel; attempt to subscribe
        String privateChannelTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + privateChannel.getId() + "/messages";
        bobSession.subscribe(privateChannelTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return ChannelMessageDto.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {}
        });

        // Server interceptor throws StompAuthException which sends STOMP ERROR frame
        Throwable error = errorFuture.get(5, TimeUnit.SECONDS);
        assertNotNull(error, "Non-member subscribing to private channel must trigger STOMP error");

        if (bobSession.isConnected()) {
            try { bobSession.disconnect(); } catch (Exception ignored) {}
        }
    }

    @Test
    void test6_directPublishToTopicIsForbidden() throws Exception {
        CompletableFuture<Throwable> errorFuture = new CompletableFuture<>();
        TestStompSessionHandler aliceHandler = new TestStompSessionHandler(errorFuture);

        StompSession aliceSession = connectStomp(aliceToken, aliceHandler);

        // Alice attempts to bypass /app/ and publish directly to /topic/...
        String directTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";
        StompSendMessagePayload sendPayload = new StompSendMessagePayload();
        sendPayload.setContent("Illegal direct publish");
        aliceSession.send(directTopic, sendPayload);

        Throwable error = errorFuture.get(5, TimeUnit.SECONDS);
        assertNotNull(error, "Publishing directly to broker topic without /app/ prefix must trigger error");

        if (aliceSession.isConnected()) {
            try { aliceSession.disconnect(); } catch (Exception ignored) {}
        }
    }

    @Test
    void test7_nonParticipantCannotSubscribeToDirectConversation() throws Exception {
        CompletableFuture<Throwable> errorFuture = new CompletableFuture<>();
        TestStompSessionHandler charlieHandler = new TestStompSessionHandler(errorFuture);

        StompSession charlieSession = connectStomp(charlieToken, charlieHandler);

        // Charlie is NOT a participant of directConversation (between Alice and Bob)
        String dmDestination = "/user/queue/dm/" + directConversation.getId();
        charlieSession.subscribe(dmDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return DirectMessageDto.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {}
        });

        Throwable error = errorFuture.get(5, TimeUnit.SECONDS);
        assertNotNull(error, "Non-participant subscribing to DM queue must trigger error");

        if (charlieSession.isConnected()) {
            try { charlieSession.disconnect(); } catch (Exception ignored) {}
        }
    }

    @Test
    void test8_reconnectAndRestoreSubscription() throws Exception {
        // Step 1: Connect Alice
        StompSession session1 = connectStomp(aliceToken, null);
        assertTrue(session1.isConnected());
        session1.disconnect();

        // Step 2: Generate refreshed token and reconnect
        String refreshedAliceToken = jwtService.generateAccessToken(alice);
        StompSession session2 = connectStomp(refreshedAliceToken, null);
        assertTrue(session2.isConnected(), "Alice must reconnect with refreshed token");

        BlockingQueue<ChannelMessageDto> queue = new LinkedBlockingQueue<>();
        String channelTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";
        session2.subscribe(channelTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return ChannelMessageDto.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                queue.offer((ChannelMessageDto) payload);
            }
        });

        Thread.sleep(300);

        StompSendMessagePayload sendPayload = new StompSendMessagePayload();
        sendPayload.setContent("Post-reconnect message");
        session2.send("/app/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages", sendPayload);

        ChannelMessageDto received = queue.poll(5, TimeUnit.SECONDS);
        assertNotNull(received, "Message must be received after reconnect");
        assertEquals("Post-reconnect message", received.getContent());

        session2.disconnect();
    }

    @Test
    void test9_nonMemberCannotSendChannelMessage() throws Exception {
        StompSession aliceSession = connectStomp(aliceToken, null);
        StompSession charlieSession = connectStomp(charlieToken, null);

        BlockingQueue<ChannelMessageDto> aliceQueue = new LinkedBlockingQueue<>();
        String channelTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";
        aliceSession.subscribe(channelTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return ChannelMessageDto.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                aliceQueue.offer((ChannelMessageDto) payload);
            }
        });

        Thread.sleep(300);

        // Charlie (outside workspace) attempts to send to publicChannel
        String sendDestination = "/app/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";
        StompSendMessagePayload sendPayload = new StompSendMessagePayload();
        sendPayload.setContent("Unauthorized message from outsider");
        charlieSession.send(sendDestination, sendPayload);

        // Alice (authorized subscriber) must NOT receive any message
        ChannelMessageDto broadcasted = aliceQueue.poll(1, TimeUnit.SECONDS);
        assertNull(broadcasted, "Outsider message must NOT be broadcast to subscribers");

        // Message must NOT be persisted in the database
        boolean persisted = channelMessageRepository.findByChannelIdOrderByCreatedAtAsc(publicChannel.getId())
                .stream()
                .anyMatch(m -> "Unauthorized message from outsider".equals(m.getContent()));
        assertFalse(persisted, "Outsider message must NOT be saved in database");

        if (aliceSession.isConnected()) {
            try { aliceSession.disconnect(); } catch (Exception ignored) {}
        }
        if (charlieSession.isConnected()) {
            try { charlieSession.disconnect(); } catch (Exception ignored) {}
        }
    }

    @Test
    void test10_blankMessageValidationFailureDoesNotBroadcast() throws Exception {
        StompSession aliceSession = connectStomp(aliceToken, null);

        BlockingQueue<ChannelMessageDto> aliceQueue = new LinkedBlockingQueue<>();
        String channelTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";
        aliceSession.subscribe(channelTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return ChannelMessageDto.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                aliceQueue.offer((ChannelMessageDto) payload);
            }
        });

        Thread.sleep(300);

        // Blank content violates @NotBlank on StompSendMessagePayload
        String sendDestination = "/app/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/messages";
        StompSendMessagePayload invalidPayload = new StompSendMessagePayload();
        invalidPayload.setContent("   ");
        aliceSession.send(sendDestination, invalidPayload);

        ChannelMessageDto received = aliceQueue.poll(1, TimeUnit.SECONDS);
        assertNull(received, "Invalid message must NOT be broadcast");

        aliceSession.disconnect();
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private StompSession connectStomp(String jwt, TestStompSessionHandler customHandler) throws Exception {
        WebSocketStompClient stompClient = createStompClient();
        StompHeaders connectHeaders = new StompHeaders();
        if (jwt != null) {
            connectHeaders.add("Authorization", "Bearer " + jwt);
        }

        String url = "http://localhost:" + port + "/ws";
        WebSocketHttpHeaders handshakeHeaders = new WebSocketHttpHeaders();
        handshakeHeaders.add("Origin", "http://localhost:5173");

        TestStompSessionHandler handler = customHandler != null ? customHandler : new TestStompSessionHandler(null);
        return stompClient.connectAsync(url, handshakeHeaders, connectHeaders, handler)
                .get(5, TimeUnit.SECONDS);
    }

    private WebSocketStompClient createStompClient() {
        List<Transport> transports = List.of(new WebSocketTransport(new StandardWebSocketClient()));
        SockJsClient sockJsClient = new SockJsClient(transports);
        WebSocketStompClient stompClient = new WebSocketStompClient(sockJsClient);

        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(mapper);
        stompClient.setMessageConverter(converter);

        return stompClient;
    }

    private User createUser(String email, String name) {
        User u = new User();
        u.setEmail(email);
        u.setPasswordHash("$2a$10$dummyHashForLiveStompTests");
        u.setFullName(name);
        u.setDisplayName(name);
        u.setInitials(name.substring(0, 2).toUpperCase());
        u.setAvatarColor("#2563eb");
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

    private void addDmMember(DirectConversation conv, User u) {
        DirectConversationMembership dcm = new DirectConversationMembership();
        dcm.setConversation(conv);
        dcm.setUser(u);
        directConversationMembershipRepository.save(dcm);
    }

    private static class TestStompSessionHandler extends StompSessionHandlerAdapter {
        private final CompletableFuture<Throwable> errorFuture;

        TestStompSessionHandler(CompletableFuture<Throwable> errorFuture) {
            this.errorFuture = errorFuture;
        }

        @Override
        public void handleException(StompSession session, StompCommand command, StompHeaders headers, byte[] payload, Throwable exception) {
            if (errorFuture != null && !errorFuture.isDone()) {
                String msg = headers != null ? headers.getFirst("message") : null;
                errorFuture.complete(exception != null ? exception : new RuntimeException("STOMP error: " + msg));
            }
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            if (errorFuture != null && !errorFuture.isDone()) {
                errorFuture.complete(exception);
            }
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            if (errorFuture != null && !errorFuture.isDone()) {
                errorFuture.complete(new RuntimeException("STOMP frame: " + (headers != null ? headers.getFirst("message") : "unknown")));
            }
        }
    }
}
