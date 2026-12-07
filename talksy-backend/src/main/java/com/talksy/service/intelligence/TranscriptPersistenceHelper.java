package com.talksy.service.intelligence;

import com.talksy.entity.Transcript;
import com.talksy.entity.TranscriptSegment;
import com.talksy.repository.TranscriptRepository;
import com.talksy.repository.TranscriptSegmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Handles transactional persistence of Transcript and its TranscriptSegments,
 * ensuring they are committed before intelligence extraction and sub-transactions run.
 */
@Service
public class TranscriptPersistenceHelper {

    private final TranscriptRepository transcriptRepository;
    private final TranscriptSegmentRepository segmentRepository;

    public TranscriptPersistenceHelper(TranscriptRepository transcriptRepository,
                                       TranscriptSegmentRepository segmentRepository) {
        this.transcriptRepository = transcriptRepository;
        this.segmentRepository = segmentRepository;
    }

    @Transactional
    public void deleteExistingMediaTranscript(Long mediaId) {
        if (mediaId == null) return;
        transcriptRepository.findBySourceMediaId(mediaId).ifPresent(existing -> {
            segmentRepository.deleteByTranscriptId(existing.getId());
            transcriptRepository.delete(existing);
            transcriptRepository.flush();
        });
    }

    @Transactional
    public Transcript saveTranscriptAndSegments(Transcript transcript, List<TranscriptSegment> segments) {
        Transcript savedTranscript = transcriptRepository.save(transcript);
        for (TranscriptSegment s : segments) {
            s.setTranscript(savedTranscript);
        }
        List<TranscriptSegment> savedSegments = segmentRepository.saveAll(segments);
        savedTranscript.setSegments(savedSegments);
        return savedTranscript;
    }

    @Transactional
    public void updateProcessingStatus(Long transcriptId, Transcript.ProcessingStatus status, String errorMessage) {
        Transcript t = transcriptRepository.findById(transcriptId).orElse(null);
        if (t != null) {
            t.setProcessingStatus(status);
            t.setErrorMessage(errorMessage);
            transcriptRepository.save(t);
        }
    }
}
