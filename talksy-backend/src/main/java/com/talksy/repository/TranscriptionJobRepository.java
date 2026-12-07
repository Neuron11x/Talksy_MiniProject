package com.talksy.repository;

import com.talksy.entity.TranscriptionJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TranscriptionJobRepository extends JpaRepository<TranscriptionJob, Long> {

    List<TranscriptionJob> findByMediaIdOrderByCreatedAtDesc(Long mediaId);

    Optional<TranscriptionJob> findFirstByMediaIdOrderByCreatedAtDesc(Long mediaId);

    List<TranscriptionJob> findByStatusIn(List<TranscriptionJob.Status> statuses);

    @Query("SELECT j FROM TranscriptionJob j JOIN FETCH j.media m JOIN FETCH m.meeting meet JOIN FETCH meet.workspace WHERE j.id = :id")
    Optional<TranscriptionJob> findByIdWithDetails(@Param("id") Long id);
}
