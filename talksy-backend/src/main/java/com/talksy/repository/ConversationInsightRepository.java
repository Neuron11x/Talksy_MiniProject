package com.talksy.repository;

import com.talksy.entity.ConversationInsight;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ConversationInsightRepository extends JpaRepository<ConversationInsight, Long> {

    /** All insights for a workspace, newest first. */
    List<ConversationInsight> findByWorkspaceIdOrderByCreatedAtDesc(Long workspaceId);

    /** Insights originating from a specific channel message. */
    List<ConversationInsight> findBySourceChannelMessageIdOrderByCreatedAtDesc(Long channelMessageId);

    /** Insights originating from a specific DM. */
    List<ConversationInsight> findBySourceDmMessageIdOrderByCreatedAtDesc(Long dmMessageId);

    /** Insights originating from a specific meeting transcript. */
    List<ConversationInsight> findBySourceMeetingIdOrderByCreatedAtDesc(Long meetingId);

    /** Deduplication guard: check whether this fingerprint already exists in the workspace. */
    boolean existsByWorkspaceIdAndContentFingerprint(Long workspaceId, String contentFingerprint);

    /** Find by fingerprint for idempotency (returns first match). */
    Optional<ConversationInsight> findFirstByWorkspaceIdAndContentFingerprint(Long workspaceId, String fingerprint);

    /**
     * All insights linked to messages in a given channel (joined through the channel_messages table).
     */
    @Query("""
            SELECT ci FROM ConversationInsight ci
            JOIN ci.sourceChannelMessage msg
            WHERE msg.channel.id = :channelId
              AND msg.channel.workspace.id = :workspaceId
            ORDER BY ci.createdAt DESC
            """)
    List<ConversationInsight> findByChannelId(@Param("workspaceId") Long workspaceId,
                                              @Param("channelId") Long channelId);

    /**
     * All insights linked to messages in a direct conversation.
     */
    @Query("""
            SELECT ci FROM ConversationInsight ci
            JOIN ci.sourceDmMessage msg
            WHERE msg.conversation.id = :conversationId
            ORDER BY ci.createdAt DESC
            """)
    List<ConversationInsight> findByConversationId(@Param("conversationId") Long conversationId);

    /**
     * SUMMARY-type insights for a channel, ordered newest first.
     */
    @Query("""
            SELECT ci FROM ConversationInsight ci
            JOIN ci.sourceChannelMessage msg
            WHERE msg.channel.id = :channelId
              AND ci.insightType = com.talksy.entity.ConversationInsight.InsightType.SUMMARY
            ORDER BY ci.createdAt DESC
            """)
    List<ConversationInsight> findSummariesByChannelId(@Param("channelId") Long channelId);

    /**
     * SUMMARY-type insights for a direct conversation, ordered newest first.
     */
    @Query("""
            SELECT ci FROM ConversationInsight ci
            JOIN ci.sourceDmMessage msg
            WHERE msg.conversation.id = :conversationId
              AND ci.insightType = com.talksy.entity.ConversationInsight.InsightType.SUMMARY
            ORDER BY ci.createdAt DESC
            """)
    List<ConversationInsight> findSummariesByConversationId(@Param("conversationId") Long conversationId);
}
