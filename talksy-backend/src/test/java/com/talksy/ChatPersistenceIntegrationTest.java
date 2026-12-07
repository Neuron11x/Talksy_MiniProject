package com.talksy;

import com.talksy.entity.*;
import com.talksy.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
class ChatPersistenceIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Autowired private ChannelRepository channelRepository;
    @Autowired private ChannelMembershipRepository channelMembershipRepository;
    @Autowired private ChannelMessageRepository channelMessageRepository;
    @Autowired private DirectConversationRepository directConversationRepository;
    @Autowired private DirectConversationMembershipRepository directConversationMembershipRepository;
    @Autowired private DirectMessageRepository directMessageRepository;

    private User userA;
    private User userB;
    private Workspace testWorkspace;
    private WorkspaceMembership membershipA;
    private WorkspaceMembership membershipB;
    private Channel testChannel;
    private DirectConversation testConversation;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        userA = new User();
        userA.setEmail("chattest-a-" + suffix + "@talksy.local");
        userA.setPasswordHash("$2a$10$dummyHashForChatTestOnly");
        userA.setFullName("User Alpha " + suffix);
        userA.setDisplayName("Alpha");
        userA.setInitials("UA");
        userA.setAvatarColor("#3b82f6");
        userA.setRole("MEMBER");
        userA.setStatus("ONLINE");
        userA = userRepository.save(userA);

        userB = new User();
        userB.setEmail("chattest-b-" + suffix + "@talksy.local");
        userB.setPasswordHash("$2a$10$dummyHashForChatTestOnly");
        userB.setFullName("User Beta " + suffix);
        userB.setDisplayName("Beta");
        userB.setInitials("UB");
        userB.setAvatarColor("#10b981");
        userB.setRole("MEMBER");
        userB.setStatus("ONLINE");
        userB = userRepository.save(userB);

        testWorkspace = new Workspace();
        testWorkspace.setName("Chat Test WS " + suffix);
        testWorkspace.setSlug("chat-ws-" + suffix);
        testWorkspace.setOwner(userA);
        testWorkspace = workspaceRepository.save(testWorkspace);

        membershipA = new WorkspaceMembership();
        membershipA.setWorkspace(testWorkspace);
        membershipA.setUser(userA);
        membershipA.setRole("OWNER");
        membershipA = workspaceMembershipRepository.save(membershipA);

        membershipB = new WorkspaceMembership();
        membershipB.setWorkspace(testWorkspace);
        membershipB.setUser(userB);
        membershipB.setRole("MEMBER");
        membershipB = workspaceMembershipRepository.save(membershipB);
    }

    @AfterEach
    void tearDown() {
        if (testConversation != null && testConversation.getId() != null) {
            List<DirectMessage> dms = directMessageRepository.findByConversationIdOrderByCreatedAtAsc(testConversation.getId());
            directMessageRepository.deleteAll(dms);
            directConversationMembershipRepository.deleteAll(
                    directConversationMembershipRepository.findByConversationIdWithUser(testConversation.getId()));
            directConversationRepository.delete(testConversation);
        }

        if (testChannel != null && testChannel.getId() != null) {
            List<ChannelMessage> cms = channelMessageRepository.findByChannelIdOrderByCreatedAtAsc(testChannel.getId());
            channelMessageRepository.deleteAll(cms);
            channelMembershipRepository.deleteAll(
                    channelMembershipRepository.findByChannelId(testChannel.getId()));
            channelRepository.delete(testChannel);
        }

        if (membershipA != null) workspaceMembershipRepository.delete(membershipA);
        if (membershipB != null) workspaceMembershipRepository.delete(membershipB);
        if (testWorkspace != null) workspaceRepository.delete(testWorkspace);
        if (userA != null) userRepository.delete(userA);
        if (userB != null) userRepository.delete(userB);
    }

    @Test
    void verifyLiveMySQLPersistenceOfChannelsAndMessages() {
        // 1. Create and persist channel
        Channel channel = new Channel();
        channel.setWorkspace(testWorkspace);
        channel.setName("live-test-channel");
        channel.setTopic("Testing live channel persistence");
        channel.setIsPrivate(false);
        channel.setCreatedBy(userA);
        testChannel = channelRepository.save(channel);

        assertNotNull(testChannel.getId(), "Channel ID must be generated by MySQL");

        // 2. Add channel memberships
        ChannelMembership cmA = new ChannelMembership();
        cmA.setChannel(testChannel);
        cmA.setUser(userA);
        cmA.setRole("ADMIN");
        channelMembershipRepository.save(cmA);

        ChannelMembership cmB = new ChannelMembership();
        cmB.setChannel(testChannel);
        cmB.setUser(userB);
        cmB.setRole("MEMBER");
        channelMembershipRepository.save(cmB);

        assertEquals(2, channelMembershipRepository.findByChannelId(testChannel.getId()).size());

        // 3. Send channel messages
        ChannelMessage msg1 = new ChannelMessage();
        msg1.setChannel(testChannel);
        msg1.setSender(userA);
        msg1.setContent("Hello from User Alpha!");
        msg1.setIsAiProcessed(false);
        channelMessageRepository.save(msg1);

        ChannelMessage msg2 = new ChannelMessage();
        msg2.setChannel(testChannel);
        msg2.setSender(userB);
        msg2.setContent("Hi Alpha, Beta here.");
        msg2.setIsAiProcessed(false);
        channelMessageRepository.save(msg2);

        // 4. Retrieve paginated messages
        Page<ChannelMessage> messagePage = channelMessageRepository
                .findPageByChannelId(testChannel.getId(), PageRequest.of(0, 10));

        assertEquals(2, messagePage.getTotalElements());
        assertEquals("Hi Alpha, Beta here.", messagePage.getContent().get(0).getContent());
        assertEquals("Hello from User Alpha!", messagePage.getContent().get(1).getContent());
    }

    @Test
    void verifyLiveMySQLPersistenceOfDirectConversationsAndMessages() {
        // 1. Create Direct Conversation
        DirectConversation dc = new DirectConversation();
        dc.setWorkspace(testWorkspace);
        testConversation = directConversationRepository.save(dc);

        assertNotNull(testConversation.getId(), "DirectConversation ID must be generated");

        // 2. Add participants
        DirectConversationMembership dcmA = new DirectConversationMembership();
        dcmA.setConversation(testConversation);
        dcmA.setUser(userA);
        directConversationMembershipRepository.save(dcmA);

        DirectConversationMembership dcmB = new DirectConversationMembership();
        dcmB.setConversation(testConversation);
        dcmB.setUser(userB);
        directConversationMembershipRepository.save(dcmB);

        // 3. Verify deduplication / existence check
        Optional<DirectConversation> existing = directConversationRepository
                .findExistingOneToOne(userA.getId(), userB.getId());
        assertTrue(existing.isPresent());
        assertEquals(testConversation.getId(), existing.get().getId());

        // 4. Send Direct Message from User A to conversation
        DirectMessage dm = new DirectMessage();
        dm.setConversation(testConversation);
        dm.setSender(userA);
        dm.setContent("Secret direct message to Beta");
        dm.setIsRead(false);
        DirectMessage savedDm = directMessageRepository.save(dm);

        assertNotNull(savedDm.getId());
        assertFalse(savedDm.getIsRead());

        // 5. Verify unread count: User B has 1 unread; User A (sender) has 0 unread
        assertEquals(1, directMessageRepository.countUnreadForUser(testConversation.getId(), userB.getId()));
        assertEquals(0, directMessageRepository.countUnreadForUser(testConversation.getId(), userA.getId()));

        // 6. User B marks message as read
        savedDm.setIsRead(true);
        directMessageRepository.save(savedDm);

        assertEquals(0, directMessageRepository.countUnreadForUser(testConversation.getId(), userB.getId()));
    }
}
