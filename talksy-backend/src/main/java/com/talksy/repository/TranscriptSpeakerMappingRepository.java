package com.talksy.repository;

import com.talksy.entity.TranscriptSpeakerMapping;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TranscriptSpeakerMappingRepository extends JpaRepository<TranscriptSpeakerMapping, Long> {

    List<TranscriptSpeakerMapping> findByTranscriptId(Long transcriptId);

    Optional<TranscriptSpeakerMapping> findByTranscriptIdAndSpeakerLabel(Long transcriptId, String speakerLabel);

    void deleteByTranscriptIdAndSpeakerLabel(Long transcriptId, String speakerLabel);

    void deleteByTranscriptId(Long transcriptId);
}

