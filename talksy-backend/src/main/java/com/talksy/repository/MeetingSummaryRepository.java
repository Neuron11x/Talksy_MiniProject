package com.talksy.repository;

import com.talksy.entity.MeetingSummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface MeetingSummaryRepository extends JpaRepository<MeetingSummary, Long> {
    Optional<MeetingSummary> findByMeetingId(Long meetingId);
    boolean existsByMeetingId(Long meetingId);
}

