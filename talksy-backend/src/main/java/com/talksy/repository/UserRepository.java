package com.talksy.repository;

import com.talksy.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);

    @Query("SELECT u FROM User u WHERE (LOWER(u.email) LIKE LOWER(CONCAT('%', :query, '%')) OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :query, '%'))) AND u.id NOT IN (SELECT wm.user.id FROM WorkspaceMembership wm WHERE wm.workspace.id = :workspaceId)")
    List<User> searchUsersNotInWorkspace(@Param("query") String query, @Param("workspaceId") Long workspaceId);
}
