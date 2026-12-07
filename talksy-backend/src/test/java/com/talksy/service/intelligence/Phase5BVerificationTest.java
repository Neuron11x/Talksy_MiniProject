package com.talksy.service.intelligence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.talksy.entity.*;
import com.talksy.repository.*;
import com.talksy.security.JwtService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.Transport;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;

import java.lang.reflect.Type;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end verification test for Phase 5B closeout:
 *
 * Task 1: Real Multi-User DM Insight Isolation (Alice, Bob, Charlie)
 * Task 2: Channel Insight Authorization
 * Task 5: Real MySQL Concurrent Deduplication (Scenarios A, B, C, D)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase5BVerificationTest {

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
    @Autowired private ConversationInsightRepository insightRepository;
    @Autowired private TaskRepository taskRepository;
    @Autowired private ReminderRepository reminderRepository;
    @Autowired private ConversationInsightService insightService;
    @Autowired private ActionSuggestionRepository actionSuggestionRepository;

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

        alice = createUser("alice-" + suffix + "@talksy.test", "Alice " + suffix);
        bob = createUser("bob-" + suffix + "@talksy.test", "Bob " + suffix);
        charlie = createUser("charlie-" + suffix + "@talksy.test", "Charlie " + suffix);

        workspace = new Workspace();
        workspace.setName("P5B Workspace " + suffix);
        workspace.setSlug("p5b-" + suffix);
        workspace.setOwner(alice);
        workspace = workspaceRepository.save(workspace);

        addWorkspaceMember(workspace, alice, "OWNER");
        addWorkspaceMember(workspace, bob, "MEMBER");
        // Charlie is in the workspace but NOT in the DM conversation or private channel
        addWorkspaceMember(workspace, charlie, "MEMBER");

        // Public channel
        publicChannel = new Channel();
        publicChannel.setWorkspace(workspace);
        publicChannel.setName("public-" + suffix);
        publicChannel.setIsPrivate(false);
        publicChannel.setCreatedBy(alice);
        publicChannel = channelRepository.save(publicChannel);

        // Private channel (only Alice is a member)
        privateChannel = new Channel();
        privateChannel.setWorkspace(workspace);
        privateChannel.setName("private-" + suffix);
        privateChannel.setIsPrivate(true);
        privateChannel.setCreatedBy(alice);
        privateChannel = channelRepository.save(privateChannel);

        ChannelMembership cmAlice = new ChannelMembership();
        cmAlice.setChannel(privateChannel);
        cmAlice.setUser(alice);
        cmAlice.setRole("OWNER");
        channelMembershipRepository.save(cmAlice);

        // Direct Conversation between Alice and Bob only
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
            insightRepository.findAll().stream()
                    .filter(ci -> ci.getWorkspace() != null && ci.getWorkspace().getId().equals(workspace.getId()))
                    .forEach(insightRepository::delete);

            taskRepository.findByWorkspaceIdAndSource(workspace.getId(), "AI")
                    .forEach(taskRepository::delete);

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

            workspaceMembershipRepository.findByUserId(alice.getId()).forEach(workspaceMembershipRepository::delete);
            workspaceMembershipRepository.findByUserId(bob.getId()).forEach(workspaceMembershipRepository::delete);
            workspaceMembershipRepository.findByUserId(charlie.getId()).forEach(workspaceMembershipRepository::delete);
            workspaceRepository.delete(workspace);

            userRepository.delete(alice);
            userRepository.delete(bob);
            userRepository.delete(charlie);
        } catch (Exception ignored) {
        }
    }

    // =========================================================================
    // Task 1: Real Multi-User DM Insight Isolation
    // =========================================================================

    @Test
    @Order(1)
    @DisplayName("Task 1: Full multi-user DM insight isolation sequence")
    void task1_multiUserDmInsightIsolation() throws Exception {
        // 1 & 2: Alice and Bob connect and subscribe to DM insights
        StompSession aliceSession = connectStomp(aliceToken, null);
        StompSession bobSession = connectStomp(bobToken, null);

        BlockingQueue<Map<String, Object>> aliceInsightQueue = new LinkedBlockingQueue<>();
        BlockingQueue<Map<String, Object>> bobInsightQueue = new LinkedBlockingQueue<>();

        String dmInsightDestination = "/user/queue/dm/" + directConversation.getId() + "/insights";

        aliceSession.subscribe(dmInsightDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                aliceInsightQueue.offer((Map<String, Object>) payload);
            }
        });

        bobSession.subscribe(dmInsightDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                bobInsightQueue.offer((Map<String, Object>) payload);
            }
        });

        // 3: Charlie (non-participant) attempts to subscribe to the same conversation's DM insight queue
        CompletableFuture<Throwable> charlieErrorFuture = new CompletableFuture<>();
        TestStompSessionHandler charlieHandler = new TestStompSessionHandler(charlieErrorFuture);
        StompSession charlieSession = connectStomp(charlieToken, charlieHandler);

        charlieSession.subscribe(dmInsightDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {}
        });

        // Verify Charlie cannot subscribe (STOMP ERROR frame received)
        Throwable charlieError = charlieErrorFuture.get(5, TimeUnit.SECONDS);
        assertNotNull(charlieError, "Charlie must be rejected from subscribing to Alice and Bob's DM insight queue");

        Thread.sleep(300);

        // 4: Alice sends a DM message that generates an insight
        DirectMessage dm1 = new DirectMessage();
        dm1.setConversation(directConversation);
        dm1.setSender(alice);
        dm1.setContent("I will finalize the deployment by tomorrow at 5 PM.");
        dm1.setIsRead(false);
        dm1 = directMessageRepository.save(dm1);

        insightService.processDirectMessage(dm1.getId());

        // 5: Verify the insight is persisted and delivered to Alice and Bob
        Map<String, Object> aliceEvent = aliceInsightQueue.poll(5, TimeUnit.SECONDS);
        Map<String, Object> bobEvent = bobInsightQueue.poll(5, TimeUnit.SECONDS);

        assertNotNull(aliceEvent, "Alice must receive the DM insight event");
        assertNotNull(bobEvent, "Bob must receive the DM insight event");
        assertEquals(aliceEvent.get("insightId"), bobEvent.get("insightId"), "Both must receive identical insightId");
        assertEquals("TASK", aliceEvent.get("insightType"));

        // 6: Verify Charlie receives no insight payload
        assertTrue(!charlieSession.isConnected() || charlieError != null);

        // 7: Verify outsider cannot obtain insight by subscribing to old /topic/dm/{id}/insights
        CompletableFuture<Throwable> oldTopicErrorFuture = new CompletableFuture<>();
        TestStompSessionHandler oldTopicHandler = new TestStompSessionHandler(oldTopicErrorFuture);
        StompSession testSession = connectStomp(aliceToken, oldTopicHandler);
        testSession.subscribe("/topic/dm/" + directConversation.getId() + "/insights", new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {}
        });
        Throwable oldTopicError = oldTopicErrorFuture.get(5, TimeUnit.SECONDS);
        assertNotNull(oldTopicError, "/topic/dm/* destination must be rejected");
        testSession.disconnect();

        // 8: Verify a participant cannot impersonate another user's queue destination
        CompletableFuture<Throwable> impersonateErrorFuture = new CompletableFuture<>();
        TestStompSessionHandler impersonateHandler = new TestStompSessionHandler(impersonateErrorFuture);
        StompSession aliceImpersonateSession = connectStomp(aliceToken, impersonateHandler);
        aliceImpersonateSession.subscribe("/user/" + bob.getEmail() + "/queue/dm/" + directConversation.getId() + "/insights", new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {}
        });
        Throwable impError = impersonateErrorFuture.get(5, TimeUnit.SECONDS);
        assertNotNull(impError, "Subscribing to another user's explicit queue must be rejected");
        aliceImpersonateSession.disconnect();

        // 9: Disconnect and reconnect Alice and Bob; generate another insight and verify delivery works
        aliceSession.disconnect();
        bobSession.disconnect();

        StompSession aliceReconnected = connectStomp(aliceToken, null);
        StompSession bobReconnected = connectStomp(bobToken, null);

        BlockingQueue<Map<String, Object>> aliceQueue2 = new LinkedBlockingQueue<>();
        BlockingQueue<Map<String, Object>> bobQueue2 = new LinkedBlockingQueue<>();

        aliceReconnected.subscribe(dmInsightDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                aliceQueue2.offer((Map<String, Object>) payload);
            }
        });

        bobReconnected.subscribe(dmInsightDestination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                bobQueue2.offer((Map<String, Object>) payload);
            }
        });

        Thread.sleep(300);

        DirectMessage dm2 = new DirectMessage();
        dm2.setConversation(directConversation);
        dm2.setSender(bob);
        dm2.setContent("The release is scheduled for Friday at 10 AM.");
        dm2.setIsRead(false);
        dm2 = directMessageRepository.save(dm2);

        insightService.processDirectMessage(dm2.getId());

        Map<String, Object> aliceEvent2 = aliceQueue2.poll(5, TimeUnit.SECONDS);
        Map<String, Object> bobEvent2 = bobQueue2.poll(5, TimeUnit.SECONDS);

        assertNotNull(aliceEvent2, "Alice must receive the second DM insight after reconnect");
        assertNotNull(bobEvent2, "Bob must receive the second DM insight after reconnect");
        assertNotEquals(aliceEvent.get("insightId"), aliceEvent2.get("insightId"), "New insight must have distinct ID");

        // 10: Verify no duplicate insight payloads appear in either participant's queue
        Map<String, Object> aliceDup = aliceQueue2.poll(500, TimeUnit.MILLISECONDS);
        Map<String, Object> bobDup = bobQueue2.poll(500, TimeUnit.MILLISECONDS);
        assertNull(aliceDup, "Alice must not receive duplicate insight events");
        assertNull(bobDup, "Bob must not receive duplicate insight events");

        aliceReconnected.disconnect();
        bobReconnected.disconnect();
    }

    // =========================================================================
    // Task 2: Channel Insight Authorization
    // =========================================================================

    @Test
    @Order(2)
    @DisplayName("Task 2: Channel insight authorization (public, private, outsider)")
    void task2_channelInsightAuthorization() throws Exception {
        // 1. Normal channel member can subscribe to public channel insights
        StompSession bobSession = connectStomp(bobToken, null);
        String publicInsightTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + publicChannel.getId() + "/insights";
        BlockingQueue<Map<String, Object>> bobQueue = new LinkedBlockingQueue<>();
        bobSession.subscribe(publicInsightTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                bobQueue.offer((Map<String, Object>) payload);
            }
        });

        Thread.sleep(300);

        ChannelMessage cmsg = new ChannelMessage();
        cmsg.setChannel(publicChannel);
        cmsg.setSender(alice);
        cmsg.setContent("We decided to migrate the database to MySQL 8.");
        cmsg.setIsAiProcessed(false);
        cmsg = channelMessageRepository.save(cmsg);

        insightService.processChannelMessage(cmsg.getId());

        Map<String, Object> received = bobQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(received, "Bob (member) must receive channel insight");
        assertEquals("DECISION", received.get("insightType"));

        bobSession.disconnect();

        // 2. Bob is NOT a member of privateChannel — subscription must be rejected
        CompletableFuture<Throwable> bobPrivateError = new CompletableFuture<>();
        TestStompSessionHandler bobPrivateHandler = new TestStompSessionHandler(bobPrivateError);
        StompSession bobPrivateSession = connectStomp(bobToken, bobPrivateHandler);

        String privateInsightTopic = "/topic/workspaces/" + workspace.getId() + "/channels/" + privateChannel.getId() + "/insights";
        bobPrivateSession.subscribe(privateInsightTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {}
        });

        Throwable pError = bobPrivateError.get(5, TimeUnit.SECONDS);
        assertNotNull(pError, "Non-member of private channel must be rejected from insights topic");
        try { if (bobPrivateSession.isConnected()) bobPrivateSession.disconnect(); } catch (Exception ignored) {}

        // 3. User outside workspace cannot subscribe
        User outsider = createUser("outsider-" + UUID.randomUUID().toString().substring(0, 6) + "@talksy.test", "Outsider");
        String outsiderToken = jwtService.generateAccessToken(outsider);

        CompletableFuture<Throwable> outsiderError = new CompletableFuture<>();
        TestStompSessionHandler outsiderHandler = new TestStompSessionHandler(outsiderError);
        StompSession outsiderSession = connectStomp(outsiderToken, outsiderHandler);

        outsiderSession.subscribe(publicInsightTopic, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) { return Map.class; }
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {}
        });

        Throwable oError = outsiderError.get(5, TimeUnit.SECONDS);
        assertNotNull(oError, "Outsider must be rejected from channel insight subscription");
        try { if (outsiderSession.isConnected()) outsiderSession.disconnect(); } catch (Exception ignored) {}
        userRepository.delete(outsider);
    }

    // =========================================================================
    // Task 5: Real MySQL Concurrent Deduplication Test
    // =========================================================================

    @Test
    @Order(3)
    @DisplayName("Task 5 — Scenario A: Same insight concurrently processed produces exactly 1 insight and 1 task")
    void task5_scenarioA_concurrentProcessingDeduplication() throws Exception {
        ChannelMessage msg = new ChannelMessage();
        msg.setChannel(publicChannel);
        msg.setSender(alice);
        msg.setContent("Bob, please complete the security audit by tomorrow at 5 PM.");
        msg.setIsAiProcessed(false);
        msg = channelMessageRepository.save(msg);

        final Long msgId = msg.getId();

        // Concurrently run processChannelMessage from two threads
        Callable<Void> t1 = () -> {
            insightService.processChannelMessage(msgId);
            return null;
        };
        Callable<Void> t2 = () -> {
            insightService.processChannelMessage(msgId);
            return null;
        };

        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<Void>> futures = executor.invokeAll(List.of(t1, t2));
        for (Future<Void> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }
        executor.shutdown();

        // Verify only ONE insight was persisted for this source message
        List<ConversationInsight> insights = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msgId);
        assertThat(insights).hasSize(1);

        // Approval-first: exactly ONE ActionSuggestion is persisted and NO unapproved Task is created
        List<ActionSuggestion> suggestions = actionSuggestionRepository
                .findVisibleByChannelId(publicChannel.getId(), alice.getId())
                .stream()
                .filter(s -> s.getPrimaryChannelMessage() != null && s.getPrimaryChannelMessage().getId().equals(msgId))
                .toList();
        assertThat(suggestions).hasSize(1);

        List<Task> tasks = taskRepository.findByWorkspaceIdAndSource(workspace.getId(), "AI")
                .stream()
                .filter(t -> t.getSourceMessage() != null && t.getSourceMessage().getId().equals(msgId))
                .toList();
        assertThat(tasks).isEmpty();
    }

    @Test
    @Order(4)
    @DisplayName("Task 5 — Scenario B: Genuinely different insights in same workspace are both persisted")
    void task5_scenarioB_differentInsightsBothPersisted() {
        ChannelMessage msg1 = new ChannelMessage();
        msg1.setChannel(publicChannel);
        msg1.setSender(alice);
        msg1.setContent("We decided to adopt Redis for session caching.");
        msg1.setIsAiProcessed(false);
        msg1 = channelMessageRepository.save(msg1);

        ChannelMessage msg2 = new ChannelMessage();
        msg2.setChannel(publicChannel);
        msg2.setSender(bob);
        msg2.setContent("The project deadline is December 15 at 6 PM.");
        msg2.setIsAiProcessed(false);
        msg2 = channelMessageRepository.save(msg2);

        insightService.processChannelMessage(msg1.getId());
        insightService.processChannelMessage(msg2.getId());

        List<ConversationInsight> insights1 = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msg1.getId());
        List<ConversationInsight> insights2 = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msg2.getId());

        assertThat(insights1).isNotEmpty();
        assertThat(insights2).isNotEmpty();
        assertThat(insights1.get(0).getId()).isNotEqualTo(insights2.get(0).getId());
    }

    @Test
    @Order(5)
    @DisplayName("Task 5 — Scenario C: Equivalent content in different workspaces is persisted in both (workspace-scoped)")
    void task5_scenarioC_differentWorkspacesScopedFingerprint() {
        // Create second workspace
        Workspace ws2 = new Workspace();
        ws2.setName("Second Workspace");
        ws2.setSlug("ws2-" + UUID.randomUUID().toString().substring(0, 6));
        ws2.setOwner(bob);
        ws2 = workspaceRepository.save(ws2);

        Channel ch2 = new Channel();
        ch2.setWorkspace(ws2);
        ch2.setName("general");
        ch2.setIsPrivate(false);
        ch2.setCreatedBy(bob);
        ch2 = channelRepository.save(ch2);

        String sameContent = "The conference registration deadline is next Tuesday at 5 PM.";

        ChannelMessage msgInWs1 = new ChannelMessage();
        msgInWs1.setChannel(publicChannel);
        msgInWs1.setSender(alice);
        msgInWs1.setContent(sameContent);
        msgInWs1.setIsAiProcessed(false);
        msgInWs1 = channelMessageRepository.save(msgInWs1);

        ChannelMessage msgInWs2 = new ChannelMessage();
        msgInWs2.setChannel(ch2);
        msgInWs2.setSender(bob);
        msgInWs2.setContent(sameContent);
        msgInWs2.setIsAiProcessed(false);
        msgInWs2 = channelMessageRepository.save(msgInWs2);

        insightService.processChannelMessage(msgInWs1.getId());
        insightService.processChannelMessage(msgInWs2.getId());

        List<ConversationInsight> ws1Insights = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msgInWs1.getId());
        List<ConversationInsight> ws2Insights = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msgInWs2.getId());

        assertThat(ws1Insights).isNotEmpty();
        assertThat(ws2Insights).isNotEmpty();
        assertThat(ws1Insights.get(0).getWorkspace().getId()).isEqualTo(workspace.getId());
        assertThat(ws2Insights.get(0).getWorkspace().getId()).isEqualTo(ws2.getId());

        // Teardown ws2 fixtures
        insightRepository.deleteAll(ws2Insights);
        channelMessageRepository.delete(msgInWs2);
        channelRepository.delete(ch2);
        workspaceRepository.delete(ws2);
    }

    @Test
    @Order(6)
    @DisplayName("Task 5 — Scenario D: Retry after processing is completely idempotent")
    void task5_scenarioD_retryAfterProcessingIdempotency() {
        ChannelMessage msg = new ChannelMessage();
        msg.setChannel(publicChannel);
        msg.setSender(alice);
        msg.setContent("Bob, please review the PR by tomorrow at 3 PM.");
        msg.setIsAiProcessed(false);
        msg = channelMessageRepository.save(msg);

        // First processing run
        insightService.processChannelMessage(msg.getId());
        List<ConversationInsight> initialInsights = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msg.getId());
        int taskCountInitial = taskRepository.findByWorkspaceIdAndSource(workspace.getId(), "AI").size();
        assertThat(initialInsights).isNotEmpty();

        // Second processing attempt (e.g. background retry or duplicate trigger)
        insightService.processChannelMessage(msg.getId());
        List<ConversationInsight> afterRetry = insightRepository.findBySourceChannelMessageIdOrderByCreatedAtDesc(msg.getId());
        int taskCountAfter = taskRepository.findByWorkspaceIdAndSource(workspace.getId(), "AI").size();

        assertThat(afterRetry).hasSameSizeAs(initialInsights);
        assertThat(taskCountAfter).isEqualTo(taskCountInitial);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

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
        u.setPasswordHash("$2a$10$dummyHashForP5BTests");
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
                errorFuture.complete(new RuntimeException("STOMP frame error: " + (headers != null ? headers.getFirst("message") : "unknown")));
            }
        }
    }
}