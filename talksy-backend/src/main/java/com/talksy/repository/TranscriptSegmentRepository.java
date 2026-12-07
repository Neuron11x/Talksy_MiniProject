package com.talksy.repository;

import com.talksy.entity.TranscriptSegment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TranscriptSegmentRepository extends JpaRepository<TranscriptSegment, Long> {

    List<TranscriptSegment> findByTranscriptIdOrderBySequenceOrderAsc(Long transcriptId);

    void deleteByTranscriptId(Long transcriptId);
}

