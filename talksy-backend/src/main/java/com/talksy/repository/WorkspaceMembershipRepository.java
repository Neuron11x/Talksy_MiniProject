package com.talksy.repository;

import com.talksy.entity.WorkspaceMembership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WorkspaceMembershipRepository extends JpaRepository<WorkspaceMembership, Long> {

    List<WorkspaceMembership> findByWorkspaceId(Long workspaceId);

    List<WorkspaceMembership> findByUserId(Long userId);

    Optional<WorkspaceMembership> findByWorkspaceIdAndUserId(Long workspaceId, Long userId);

    boolean existsByWorkspaceIdAndUserId(Long workspaceId, Long userId);

    @Query("SELECT wm FROM WorkspaceMembership wm JOIN FETCH wm.workspace WHERE wm.user.id = :userId ORDER BY wm.joinedAt ASC")
    List<WorkspaceMembership> findByUserIdWithWorkspace(@Param("userId") Long userId);

    @Query("SELECT wm FROM WorkspaceMembership wm JOIN FETCH wm.user WHERE wm.workspace.id = :workspaceId")
    List<WorkspaceMembership> findByWorkspaceIdWithUser(@Param("workspaceId") Long workspaceId);
}
