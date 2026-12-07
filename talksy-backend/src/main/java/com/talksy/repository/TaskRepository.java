package com.talksy.repository;

import com.talksy.entity.Task;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TaskRepository extends JpaRepository<Task, Long> {

    List<Task> findByWorkspaceId(Long workspaceId);

    List<Task> findByAssigneeId(Long assigneeId);

    List<Task> findByWorkspaceIdAndStatus(Long workspaceId, String status);

    List<Task> findByWorkspaceIdAndSource(Long workspaceId, String source);

    Optional<Task> findByIdAndWorkspaceId(Long id, Long workspaceId);

    @Query("SELECT t FROM Task t " +
           "LEFT JOIN FETCH t.assignee " +
           "LEFT JOIN FETCH t.creator " +
           "WHERE t.id = :id AND t.workspace.id = :workspaceId")
    Optional<Task> findByIdAndWorkspaceIdWithDetails(@Param("id") Long id, @Param("workspaceId") Long workspaceId);

    @Query("SELECT t FROM Task t " +
           "LEFT JOIN FETCH t.assignee " +
           "LEFT JOIN FETCH t.creator " +
           "WHERE t.workspace.id = :workspaceId " +
           "AND (:status IS NULL OR LOWER(t.status) = LOWER(:status)) " +
           "AND (:assigneeId IS NULL OR (t.assignee IS NOT NULL AND t.assignee.id = :assigneeId)) " +
           "AND (:source IS NULL OR LOWER(t.source) = LOWER(:source)) " +
           "AND (:search IS NULL OR LOWER(t.title) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "     OR LOWER(t.description) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "     OR LOWER(t.channelTag) LIKE LOWER(CONCAT('%', :search, '%'))) " +
           "ORDER BY t.createdAt DESC")
    List<Task> searchTasks(@Param("workspaceId") Long workspaceId,
                           @Param("status") String status,
                           @Param("assigneeId") Long assigneeId,
                           @Param("source") String source,
                           @Param("search") String search);
}
