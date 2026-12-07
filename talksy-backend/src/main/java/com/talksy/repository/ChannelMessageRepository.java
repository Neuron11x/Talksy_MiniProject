package com.talksy.repository;

import com.talksy.entity.ChannelMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ChannelMessageRepository extends JpaRepository<ChannelMessage, Long> {

    List<ChannelMessage> findByChannelIdOrderByCreatedAtAsc(Long channelId);

    List<ChannelMessage> findBySenderId(Long senderId);

    /** Paginated messages for a channel, newest-first for cursor-based pagination, eagerly fetching sender. */
    @Query("""
            SELECT m FROM ChannelMessage m
            JOIN FETCH m.sender
            WHERE m.channel.id = :channelId
            ORDER BY m.createdAt DESC, m.id DESC
            """)
    Page<ChannelMessage> findPageByChannelId(@Param("channelId") Long channelId, Pageable pageable);
}
