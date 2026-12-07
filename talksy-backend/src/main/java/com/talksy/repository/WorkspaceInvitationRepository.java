package com.talksy.repository;

import com.talksy.entity.WorkspaceInvitation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WorkspaceInvitationRepository extends JpaRepository<WorkspaceInvitation, Long> {

    Optional<WorkspaceInvitation> findByInvitationCode(String invitationCode);

    @Query("SELECT wi FROM WorkspaceInvitation wi JOIN FETCH wi.workspace WHERE wi.invitationCode = :invitationCode")
    Optional<WorkspaceInvitation> findByInvitationCodeWithWorkspace(@Param("invitationCode") String invitationCode);

    List<WorkspaceInvitation> findByWorkspaceIdOrderByCreatedAtDesc(Long workspaceId);
}

