package com.talksy.repository;

import com.talksy.entity.Transcript;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TranscriptRepository extends JpaRepository<Transcript, Long> {

    List<Transcript> findByMeetingIdOrderByCreatedAtDesc(Long meetingId);

    Optional<Transcript> findFirstByMeetingIdOrderByCreatedAtDesc(Long meetingId);

    Optional<Transcript> findByIdAndMeetingId(Long id, Long meetingId);

    Optional<Transcript> findBySourceMediaId(Long sourceMediaId);
}
