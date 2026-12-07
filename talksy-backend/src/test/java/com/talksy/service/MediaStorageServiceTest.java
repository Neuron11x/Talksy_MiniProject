package com.talksy.service;

import com.talksy.entity.MeetingMedia;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaStorageServiceTest {

    @TempDir
    Path tempDir;

    private MediaStorageService mediaStorageService;

    @BeforeEach
    void setUp() {
        mediaStorageService = new MediaStorageService(tempDir.toString(), 100);
    }

    @Test
    @DisplayName("Should successfully store audio file and compute SHA-256")
    void testStoreAudioFile() {
        byte[] content = "test audio stream content".getBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "recording.mp3", "audio/mpeg", content
        );

        MediaStorageService.StoredMediaInfo info = mediaStorageService.storeMediaFile(1L, 2L, file);

        assertThat(info).isNotNull();
        assertThat(info.originalFilename()).isEqualTo("recording.mp3");
        assertThat(info.mediaType()).isEqualTo(MeetingMedia.MediaType.AUDIO);
        assertThat(info.fileSize()).isEqualTo(content.length);
        assertThat(info.checksumSha256()).isNotBlank();
        assertThat(Files.exists(Path.of(info.storagePath()))).isTrue();
    }

    @Test
    @DisplayName("Should successfully store video file and detect VIDEO media type")
    void testStoreVideoFile() {
        byte[] content = "test video stream content".getBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "presentation.mp4", "video/mp4", content
        );

        MediaStorageService.StoredMediaInfo info = mediaStorageService.storeMediaFile(1L, 2L, file);

        assertThat(info).isNotNull();
        assertThat(info.originalFilename()).isEqualTo("presentation.mp4");
        assertThat(info.mediaType()).isEqualTo(MeetingMedia.MediaType.VIDEO);
        assertThat(Files.exists(Path.of(info.storagePath()))).isTrue();
    }

    @Test
    @DisplayName("Should reject unsupported file formats")
    void testRejectUnsupportedFormat() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "document.pdf", "application/pdf", "pdf bytes".getBytes()
        );

        assertThatThrownBy(() -> mediaStorageService.storeMediaFile(1L, 2L, file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported media format");
    }

    @Test
    @DisplayName("Should reject empty file")
    void testRejectEmptyFile() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "empty.wav", "audio/wav", new byte[0]
        );

        assertThatThrownBy(() -> mediaStorageService.storeMediaFile(1L, 2L, file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Uploaded media file cannot be empty");
    }

    @Test
    @DisplayName("Should sanitize dangerous filenames preventing directory traversal")
    void testSanitizeFilename() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "../../evil.wav", "audio/wav", "valid bytes".getBytes()
        );

        MediaStorageService.StoredMediaInfo info = mediaStorageService.storeMediaFile(1L, 2L, file);
        assertThat(info.storagePath()).doesNotContain("..");
        assertThat(Path.of(info.storagePath()).startsWith(tempDir)).isTrue();
    }
}

