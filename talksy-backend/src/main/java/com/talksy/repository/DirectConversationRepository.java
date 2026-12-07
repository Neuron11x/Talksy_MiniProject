package com.talksy.repository;

import com.talksy.entity.DirectConversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DirectConversationRepository extends JpaRepository<DirectConversation, Long> {

    List<DirectConversation> findByWorkspaceId(Long workspaceId);

    /** All conversations the user participates in, ordered by newest created. */
    @Query("""
            SELECT dc FROM DirectConversation dc
            WHERE EXISTS (
                SELECT m FROM DirectConversationMembership m
                WHERE m.conversation.id = dc.id AND m.user.id = :userId
            )
            ORDER BY dc.createdAt DESC
            """)
    List<DirectConversation> findConversationsForUser(@Param("userId") Long userId);

    /**
     * Find an existing 1-to-1 conversation between two users in any workspace.
     * Returns a conversation that has exactly two members and both users are among them.
     */
    @Query("""
            SELECT dc FROM DirectConversation dc
            WHERE (
                SELECT COUNT(m) FROM DirectConversationMembership m
                WHERE m.conversation.id = dc.id
            ) = 2
              AND EXISTS (
                SELECT m1 FROM DirectConversationMembership m1
                WHERE m1.conversation.id = dc.id AND m1.user.id = :userId1
              )
              AND EXISTS (
                SELECT m2 FROM DirectConversationMembership m2
                WHERE m2.conversation.id = dc.id AND m2.user.id = :userId2
              )
            """)
    Optional<DirectConversation> findExistingOneToOne(@Param("userId1") Long userId1, @Param("userId2") Long userId2);
}
