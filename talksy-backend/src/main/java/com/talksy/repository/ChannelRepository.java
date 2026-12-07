package com.talksy.repository;

import com.talksy.entity.Channel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ChannelRepository extends JpaRepository<Channel, Long> {

    List<Channel> findByWorkspaceId(Long workspaceId);

    List<Channel> findByWorkspaceIdAndIsPrivateFalse(Long workspaceId);

    Optional<Channel> findByWorkspaceIdAndName(Long workspaceId, String name);

    boolean existsByWorkspaceIdAndName(Long workspaceId, String name);

    /** All public channels in a workspace, plus private channels where the user is a member. */
    @Query("""
            SELECT DISTINCT c FROM Channel c
            WHERE c.workspace.id = :workspaceId
              AND (c.isPrivate = false
                   OR EXISTS (
                       SELECT cm FROM ChannelMembership cm
                       WHERE cm.channel.id = c.id AND cm.user.id = :userId
                   ))
            ORDER BY c.name ASC
            """)
    List<Channel> findAccessibleChannels(@Param("workspaceId") Long workspaceId, @Param("userId") Long userId);

    @Query("SELECT c FROM Channel c JOIN FETCH c.workspace JOIN FETCH c.createdBy WHERE c.id = :channelId")
    Optional<Channel> findByIdWithDetails(@Param("channelId") Long channelId);
}
