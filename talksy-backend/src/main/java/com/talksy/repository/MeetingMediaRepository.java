package com.talksy.repository;

import com.talksy.entity.MeetingMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MeetingMediaRepository extends JpaRepository<MeetingMedia, Long> {

    List<MeetingMedia> findByMeetingIdOrderByCreatedAtDesc(Long meetingId);

    Optional<MeetingMedia> findByIdAndMeetingId(Long id, Long meetingId);

    Optional<MeetingMedia> findByIdAndWorkspaceId(Long id, Long workspaceId);

    Optional<MeetingMedia> findByChecksumSha256AndMeetingId(String checksumSha256, Long meetingId);

    List<MeetingMedia> findByMeetingIdAndSourceUrlSha256OrderByCreatedAtDesc(Long meetingId, String sourceUrlSha256);
}

