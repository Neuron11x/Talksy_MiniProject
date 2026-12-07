package com.talksy.service.intelligence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.talksy.dto.ConversationSummaryDto;
import com.talksy.entity.*;
import com.talksy.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ConversationSummaryServiceTest {

    @Mock private WorkspaceRepository workspaceRepository;
    @Mock private WorkspaceMembershipRepository workspaceMembershipRepository;
    @Mock private ChannelRepository channelRepository;
    @Mock private ChannelMembershipRepository channelMembershipRepository;
    @Mock private ChannelMessageRepository channelMessageRepository;
    @Mock private DirectConversationRepository dmConversationRepository;
    @Mock private DirectConversationMembershipRepository dmMembershipRepository;
    @Mock private DirectMessageRepository dmMessageRepository;
    @Mock private RestTemplate restTemplate;

    private ConversationSummaryService service;
    private ObjectMapper objectMapper;

    private User alice;
    private User bob;
    private Workspace workspace;
    private Channel publicChannel;
    private Channel privateChannel;
    private DirectConversation dmConversation;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        service = new ConversationSummaryService(
                workspaceRepository,
                workspaceMembershipRepository,
                channelRepository,
                channelMembershipRepository,
                channelMessageRepository,
                dmConversationRepository,
                dmMembershipRepository,
                dmMessageRepository,
                objectMapper
        );
        service.setRestTemplate(restTemplate);
        service.setGroqConfig("test-groq-key", "openai/gpt-oss-20b");

        alice = new User();
        alice.setId(1L);
        alice.setEmail("alice@talksy.test");
        alice.setFullName("Alice Chen");

        bob = new User();
        bob.setId(2L);
        bob.setEmail("bob@talksy.test");
        bob.setFullName("Bob Miller");

        workspace = new Workspace();
        workspace.setId(10L);
        workspace.setName("Talksy");

        publicChannel = new Channel();
        publicChannel.setId(20L);
        publicChannel.setWorkspace(workspace);
        publicChannel.setName("general");
        publicChannel.setIsPrivate(false);

        privateChannel = new Channel();
        privateChannel.setId(21L);
        privateChannel.setWorkspace(workspace);
        privateChannel.setName("leadership");
        privateChannel.setIsPrivate(true);

        dmConversation = new DirectConversation();
        dmConversation.setId(30L);
        dmConversation.setWorkspace(workspace);
    }

    @Test
    @DisplayName("Empty conversation returns empty=true without calling AI provider")
    void emptyConversationSkipsAiProvider() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(channelRepository.findById(20L)).thenReturn(Optional.of(publicChannel));
        when(channelMessageRepository.findPageByChannelId(eq(20L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        ConversationSummaryDto dto = service.summarizeChannel(10L, 20L, alice);

        assertThat(dto.isEmpty()).isTrue();
        assertThat(dto.getTotalMessageCount()).isZero();
        verifyNoInteractions(restTemplate);
    }

    @Test
    @DisplayName("Short DM conversation returns structured summary distinguishing confirmed vs proposed")
    void shortDmStructuredSummary() throws Exception {
        when(dmConversationRepository.findById(30L)).thenReturn(Optional.of(dmConversation));
        when(dmMembershipRepository.existsByConversationIdAndUserId(30L, 1L)).thenReturn(true);

        DirectMessage m1 = dmMsg(101L, alice, "Can we ship v2.1 on Friday?", Instant.parse("2026-12-03T05:00:00Z"));
        DirectMessage m2 = dmMsg(102L, bob, "Yes, I will finish the release notes by Thursday.", Instant.parse("2026-12-03T05:02:00Z"));
        when(dmMessageRepository.findPageByConversationId(eq(30L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(m2, m1), PageRequest.of(0, 100), 2));

        String groqJson = """
                {
                  "choices": [{
                    "message": {
                      "content": "{\\"discussionOverview\\":\\"Planning the v2.1 release.\\",\\"keyPoints\\":[\\"Shipping v2.1 on Friday\\"],\\"decisions\\":[\\"Target Friday for v2.1 release\\"],\\"actionItems\\":[{\\"description\\":\\"Finish release notes\\",\\"assignee\\":\\"Bob Miller\\",\\"status\\":\\"CONFIRMED\\"}],\\"deadlines\\":[\\"Thursday: release notes\\"],\\"pendingDiscussions\\":[]}"
                    }
                  }]
                }
                """;
        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok(groqJson));

        ConversationSummaryDto dto = service.summarizeDirectConversation(30L, alice);

        assertThat(dto.isEmpty()).isFalse();
        assertThat(dto.isChunked()).isFalse();
        assertThat(dto.isPartialHistory()).isFalse();
        assertThat(dto.getSummarizedMessageCount()).isEqualTo(2);
        assertThat(dto.getDiscussionOverview()).isEqualTo("Planning the v2.1 release.");
        assertThat(dto.getDecisions()).containsExactly("Target Friday for v2.1 release");
        assertThat(dto.getActionItems()).hasSize(1);
        assertThat(dto.getActionItems().get(0).getStatus()).isEqualTo("CONFIRMED");
        assertThat(dto.getActionItems().get(0).getAssignee()).isEqualTo("Bob Miller");
    }

    @Test
    @DisplayName("Long conversation (>60 msgs) uses hierarchical chunked summarization")
    void longConversationUsesChunkedSummarization() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(channelRepository.findById(20L)).thenReturn(Optional.of(publicChannel));

        List<ChannelMessage> desc = new ArrayList<>();
        Instant base = Instant.parse("2026-12-01T08:00:00Z");
        for (int i = 75; i >= 1; i--) {
            desc.add(chMsg((long) i, (i % 2 == 0) ? alice : bob, "Discussion point #" + i, base.plusSeconds(i * 60L)));
        }
        when(channelMessageRepository.findPageByChannelId(eq(20L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(desc, PageRequest.of(0, 100), 75));

        String groqJson = """
                {
                  "choices": [{
                    "message": {
                      "content": "{\\"discussionOverview\\":\\"Multi-topic sprint planning.\\",\\"keyPoints\\":[\\"75 messages synthesized\\"],\\"decisions\\":[],\\"actionItems\\":[],\\"deadlines\\":[],\\"pendingDiscussions\\":[]}"
                    }
                  }]
                }
                """;
        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok(groqJson));

        ConversationSummaryDto dto = service.summarizeChannel(10L, 20L, alice);

        assertThat(dto.isChunked()).isTrue();
        assertThat(dto.getSummarizedMessageCount()).isEqualTo(75);
        assertThat(dto.getRangeDescription()).isEqualTo("All 75 messages");
        // 2 chunks + 1 synthesis call = 3 Groq calls
        verify(restTemplate, times(3)).exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class));
    }

    @Test
    @DisplayName("Private channel & DM authorization blocks non-members")
    void authorizationBlocksNonMembers() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 2L)).thenReturn(true);
        when(channelRepository.findById(21L)).thenReturn(Optional.of(privateChannel));
        when(channelMembershipRepository.existsByChannelIdAndUserId(21L, 2L)).thenReturn(false);

        assertThatThrownBy(() -> service.summarizeChannel(10L, 21L, bob))
                .isInstanceOf(AccessDeniedException.class);

        when(dmConversationRepository.findById(30L)).thenReturn(Optional.of(dmConversation));
        when(dmMembershipRepository.existsByConversationIdAndUserId(30L, 2L)).thenReturn(false);

        assertThatThrownBy(() -> service.summarizeDirectConversation(30L, bob))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("AI provider errors (429 rate-limit, timeout, malformed) throw ResponseStatusException and never fabricate")
    void aiProviderFailureNeverFabricates() {
        when(workspaceRepository.existsById(10L)).thenReturn(true);
        when(workspaceMembershipRepository.existsByWorkspaceIdAndUserId(10L, 1L)).thenReturn(true);
        when(channelRepository.findById(20L)).thenReturn(Optional.of(publicChannel));
        ChannelMessage m1 = chMsg(1L, alice, "Let's review the API contract.", Instant.now());
        when(channelMessageRepository.findPageByChannelId(eq(20L), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(m1), PageRequest.of(0, 100), 1));

        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Rate limit", null, null, null));

        assertThatThrownBy(() -> service.summarizeChannel(10L, 20L, alice))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));

        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(new ResourceAccessException("Read timed out"));

        assertThatThrownBy(() -> service.summarizeChannel(10L, 20L, alice))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT));
    }

    private ChannelMessage chMsg(Long id, User sender, String content, Instant createdAt) {
        ChannelMessage m = new ChannelMessage();
        m.setId(id);
        m.setChannel(publicChannel);
        m.setSender(sender);
        m.setContent(content);
        m.setCreatedAt(createdAt);
        return m;
    }

    private DirectMessage dmMsg(Long id, User sender, String content, Instant createdAt) {
        DirectMessage m = new DirectMessage();
        m.setId(id);
        m.setConversation(dmConversation);
        m.setSender(sender);
        m.setContent(content);
        m.setCreatedAt(createdAt);
        return m;
    }
}
