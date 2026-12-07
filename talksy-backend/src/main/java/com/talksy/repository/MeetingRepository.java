package com.talksy.repository;

import com.talksy.entity.Meeting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MeetingRepository extends JpaRepository<Meeting, Long> {

    List<Meeting> findByWorkspaceIdOrderByScheduledStartTimeDesc(Long workspaceId);

    List<Meeting> findByWorkspaceIdAndStatusOrderByScheduledStartTimeDesc(Long workspaceId, Meeting.MeetingStatus status);

    Optional<Meeting> findByIdAndWorkspaceId(Long id, Long workspaceId);

    @Query("""
            SELECT m FROM Meeting m
            WHERE m.workspace.id = :workspaceId
              AND (:status IS NULL OR m.status = :status)
              AND (:search IS NULL OR LOWER(m.title) LIKE LOWER(CONCAT('%', :search, '%'))
                   OR LOWER(m.description) LIKE LOWER(CONCAT('%', :search, '%')))
            ORDER BY m.scheduledStartTime DESC
            """)
    List<Meeting> searchMeetings(@Param("workspaceId") Long workspaceId,
                                 @Param("status") Meeting.MeetingStatus status,
                                 @Param("search") String search);
}

