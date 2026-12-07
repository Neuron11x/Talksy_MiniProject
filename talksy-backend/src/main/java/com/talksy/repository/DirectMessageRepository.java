package com.talksy.repository;

import com.talksy.entity.DirectMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DirectMessageRepository extends JpaRepository<DirectMessage, Long> {

    List<DirectMessage> findByConversationIdOrderByCreatedAtAsc(Long conversationId);

    List<DirectMessage> findBySenderId(Long senderId);

    /** Paginated messages for a conversation, newest-first, eagerly fetching sender. */
    @Query("""
            SELECT m FROM DirectMessage m
            JOIN FETCH m.sender
            WHERE m.conversation.id = :conversationId
            ORDER BY m.createdAt DESC, m.id DESC
            """)
    Page<DirectMessage> findPageByConversationId(@Param("conversationId") Long conversationId, Pageable pageable);

    /** Count of unread messages received by a specific user in a conversation. */
    @Query("""
            SELECT COUNT(m) FROM DirectMessage m
            WHERE m.conversation.id = :conversationId
              AND m.sender.id <> :userId
              AND m.isRead = false
            """)
    long countUnreadForUser(@Param("conversationId") Long conversationId, @Param("userId") Long userId);

    /** Latest message in a conversation (for conversation list preview). */
    @Query("""
            SELECT m FROM DirectMessage m
            JOIN FETCH m.sender
            WHERE m.conversation.id = :conversationId
            ORDER BY m.createdAt DESC, m.id DESC
            """)
    Page<DirectMessage> findLatestMessage(@Param("conversationId") Long conversationId, Pageable pageable);

    Optional<DirectMessage> findByIdAndConversationId(Long id, Long conversationId);
}
