package com.talksy.repository;

import com.talksy.entity.DirectConversationMembership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DirectConversationMembershipRepository extends JpaRepository<DirectConversationMembership, Long> {

    List<DirectConversationMembership> findByConversationId(Long conversationId);

    List<DirectConversationMembership> findByUserId(Long userId);

    Optional<DirectConversationMembership> findByConversationIdAndUserId(Long conversationId, Long userId);

    boolean existsByConversationIdAndUserId(Long conversationId, Long userId);

    @Query("SELECT m FROM DirectConversationMembership m JOIN FETCH m.user WHERE m.conversation.id = :conversationId")
    List<DirectConversationMembership> findByConversationIdWithUser(@Param("conversationId") Long conversationId);
}
