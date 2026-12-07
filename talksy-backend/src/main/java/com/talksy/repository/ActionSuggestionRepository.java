package com.talksy.repository;

import com.talksy.entity.ActionSuggestion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ActionSuggestionRepository extends JpaRepository<ActionSuggestion, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM ActionSuggestion s WHERE s.id = :id")
    Optional<ActionSuggestion> findByIdForUpdate(@Param("id") Long id);

    Optional<ActionSuggestion> findByWorkspaceIdAndDedupFingerprint(Long workspaceId, String dedupFingerprint);

    boolean existsByWorkspaceIdAndDedupFingerprint(Long workspaceId, String dedupFingerprint);

    @Query("""
            SELECT s FROM ActionSuggestion s
            LEFT JOIN FETCH s.suggestedAssignee
            LEFT JOIN FETCH s.sourceAuthor
            LEFT JOIN FETCH s.reviewedBy
            LEFT JOIN FETCH s.createdTask
            LEFT JOIN FETCH s.createdMeeting
            WHERE s.channel.id = :channelId
              AND s.lifecycleStatus <> com.talksy.entity.ActionSuggestion$LifecycleStatus.REJECTED
              AND NOT EXISTS (
                  SELECT d.id FROM ActionSuggestionDismissal d
                  WHERE d.suggestion.id = s.id AND d.user.id = :userId
              )
            ORDER BY s.createdAt DESC, s.id DESC
            """)
    List<ActionSuggestion> findVisibleByChannelId(@Param("channelId") Long channelId, @Param("userId") Long userId);

    @Query("""
            SELECT s FROM ActionSuggestion s
            LEFT JOIN FETCH s.suggestedAssignee
            LEFT JOIN FETCH s.sourceAuthor
            LEFT JOIN FETCH s.reviewedBy
            LEFT JOIN FETCH s.createdTask
            LEFT JOIN FETCH s.createdMeeting
            WHERE s.directConversation.id = :conversationId
              AND s.lifecycleStatus <> com.talksy.entity.ActionSuggestion$LifecycleStatus.REJECTED
              AND NOT EXISTS (
                  SELECT d.id FROM ActionSuggestionDismissal d
                  WHERE d.suggestion.id = s.id AND d.user.id = :userId
              )
            ORDER BY s.createdAt DESC, s.id DESC
            """)
    List<ActionSuggestion> findVisibleByDirectConversationId(@Param("conversationId") Long conversationId, @Param("userId") Long userId);

    @Query("""
            SELECT s FROM ActionSuggestion s
            LEFT JOIN FETCH s.suggestedAssignee
            LEFT JOIN FETCH s.sourceAuthor
            LEFT JOIN FETCH s.reviewedBy
            LEFT JOIN FETCH s.createdTask
            LEFT JOIN FETCH s.createdMeeting
            LEFT JOIN FETCH s.channel
            LEFT JOIN FETCH s.directConversation
            WHERE s.workspace.id = :workspaceId
              AND s.lifecycleStatus <> com.talksy.entity.ActionSuggestion$LifecycleStatus.REJECTED
              AND NOT EXISTS (
                  SELECT d.id FROM ActionSuggestionDismissal d
                  WHERE d.suggestion.id = s.id AND d.user.id = :userId
              )
            ORDER BY s.createdAt DESC, s.id DESC
            """)
    List<ActionSuggestion> findVisibleByWorkspaceId(@Param("workspaceId") Long workspaceId, @Param("userId") Long userId);

    @Query("""
            SELECT s FROM ActionSuggestion s
            LEFT JOIN FETCH s.suggestedAssignee
            LEFT JOIN FETCH s.sourceAuthor
            WHERE s.channel.id = :channelId
              AND s.actionType = :actionType
              AND s.lifecycleStatus IN (
                  com.talksy.entity.ActionSuggestion$LifecycleStatus.PENDING,
                  com.talksy.entity.ActionSuggestion$LifecycleStatus.NEEDS_DETAILS
              )
            ORDER BY s.updatedAt DESC, s.id DESC
            """)
    List<ActionSuggestion> findOpenByChannelIdAndActionType(
            @Param("channelId") Long channelId,
            @Param("actionType") ActionSuggestion.ActionType actionType);

    @Query("""
            SELECT s FROM ActionSuggestion s
            LEFT JOIN FETCH s.suggestedAssignee
            LEFT JOIN FETCH s.sourceAuthor
            WHERE s.directConversation.id = :conversationId
              AND s.actionType = :actionType
              AND s.lifecycleStatus IN (
                  com.talksy.entity.ActionSuggestion$LifecycleStatus.PENDING,
                  com.talksy.entity.ActionSuggestion$LifecycleStatus.NEEDS_DETAILS
              )
            ORDER BY s.updatedAt DESC, s.id DESC
            """)
    List<ActionSuggestion> findOpenByDirectConversationIdAndActionType(
            @Param("conversationId") Long conversationId,
            @Param("actionType") ActionSuggestion.ActionType actionType);
}

