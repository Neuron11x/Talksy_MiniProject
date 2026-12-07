package com.talksy.repository;

import com.talksy.entity.ChannelMembership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ChannelMembershipRepository extends JpaRepository<ChannelMembership, Long> {

    List<ChannelMembership> findByChannelId(Long channelId);

    List<ChannelMembership> findByUserId(Long userId);

    Optional<ChannelMembership> findByChannelIdAndUserId(Long channelId, Long userId);

    boolean existsByChannelIdAndUserId(Long channelId, Long userId);

    @Query("SELECT cm FROM ChannelMembership cm JOIN FETCH cm.user WHERE cm.channel.id = :channelId")
    List<ChannelMembership> findByChannelIdWithUser(@Param("channelId") Long channelId);
}
