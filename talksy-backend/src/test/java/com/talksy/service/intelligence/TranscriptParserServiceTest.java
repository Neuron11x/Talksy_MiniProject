package com.talksy.service.intelligence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TranscriptParserServiceTest {

    private TranscriptParserService parserService;

    @BeforeEach
    void setUp() {
        parserService = new TranscriptParserService();
    }

    @Test
    @DisplayName("parsePlainText splits on blank lines and preserves untimed content without fabricating timestamps")
    void testParsePlainText_Untimed() {
        String text = """
                Welcome to the sprint planning meeting.

                Today we need to review the Q4 roadmap and assign the frontend bugs.

                Let's make sure everyone has access to the repository.
                """;

        List<TranscriptParserService.ParsedSegment> segments = parserService.parse(text, "TXT");

        assertThat(segments).hasSize(3);
        assertThat(segments.get(0).sequenceOrder()).isEqualTo(1);
        assertThat(segments.get(0).content()).isEqualTo("Welcome to the sprint planning meeting.");
        assertThat(segments.get(0).startTime()).isNull();
        assertThat(segments.get(0).endTime()).isNull();
        assertThat(segments.get(0).speakerLabel()).isNull();

        assertThat(segments.get(1).sequenceOrder()).isEqualTo(2);
        assertThat(segments.get(1).content()).isEqualTo("Today we need to review the Q4 roadmap and assign the frontend bugs.");

        assertThat(segments.get(2).sequenceOrder()).isEqualTo(3);
        assertThat(segments.get(2).content()).isEqualTo("Let's make sure everyone has access to the repository.");
    }

    @Test
    @DisplayName("parsePlainText detects speaker prefixes like 'Alice: ' or '[Bob]: '")
    void testParsePlainText_WithSpeakers() {
        String text = """
                Alice: Good morning team, let's start the sync.
                Bob: Morning Alice! I finished the API integration.
                [Charlie]: I will complete the deployment by Friday.
                """;

        List<TranscriptParserService.ParsedSegment> segments = parserService.parse(text, "PASTED_TEXT");

        assertThat(segments).hasSize(3);
        assertThat(segments.get(0).speakerLabel()).isEqualTo("Alice");
        assertThat(segments.get(0).content()).isEqualTo("Good morning team, let's start the sync.");
        assertThat(segments.get(0).startTime()).isNull();

        assertThat(segments.get(1).speakerLabel()).isEqualTo("Bob");
        assertThat(segments.get(1).content()).isEqualTo("Morning Alice! I finished the API integration.");

        assertThat(segments.get(2).speakerLabel()).isEqualTo("Charlie");
        assertThat(segments.get(2).content()).isEqualTo("I will complete the deployment by Friday.");
    }

    @Test
    @DisplayName("parseWebVtt parses WEBVTT cues with timestamps and voice tags")
    void testParseWebVtt_WithVoiceTagsAndTimestamps() {
        String vtt = """
                WEBVTT - Sprint Planning

                00:00:01.000 --> 00:00:05.500
                <v Alice>Welcome everyone to our sync.</v>

                00:00:06.000 --> 00:00:12.000
                <v Bob>I will finish the database schema migration by tomorrow at 5 PM.</v>

                00:00:13.000 --> 00:00:18.000
                Charlie: We decided to use MySQL for persistent data.
                """;

        List<TranscriptParserService.ParsedSegment> segments = parserService.parse(vtt, "VTT");

        assertThat(segments).hasSize(3);

        assertThat(segments.get(0).sequenceOrder()).isEqualTo(1);
        assertThat(segments.get(0).startTime()).isEqualTo("00:00:01.000");
        assertThat(segments.get(0).endTime()).isEqualTo("00:00:05.500");
        assertThat(segments.get(0).speakerLabel()).isEqualTo("Alice");
        assertThat(segments.get(0).content()).isEqualTo("Welcome everyone to our sync.");

        assertThat(segments.get(1).sequenceOrder()).isEqualTo(2);
        assertThat(segments.get(1).startTime()).isEqualTo("00:00:06.000");
        assertThat(segments.get(1).endTime()).isEqualTo("00:00:12.000");
        assertThat(segments.get(1).speakerLabel()).isEqualTo("Bob");
        assertThat(segments.get(1).content()).isEqualTo("I will finish the database schema migration by tomorrow at 5 PM.");

        assertThat(segments.get(2).sequenceOrder()).isEqualTo(3);
        assertThat(segments.get(2).startTime()).isEqualTo("00:00:13.000");
        assertThat(segments.get(2).endTime()).isEqualTo("00:00:18.000");
        assertThat(segments.get(2).speakerLabel()).isEqualTo("Charlie");
        assertThat(segments.get(2).content()).isEqualTo("We decided to use MySQL for persistent data.");
    }

    @Test
    @DisplayName("parseSrt parses SRT cues with timestamps and speaker prefixes")
    void testParseSrt() {
        String srt = """
                1
                00:01:05,000 --> 00:01:10,500
                Alice: Let's review the pending items.

                2
                00:01:11,000 --> 00:01:16,000
                Bob: We should release the candidate version next Monday.
                """;

        List<TranscriptParserService.ParsedSegment> segments = parserService.parse(srt, "SRT");

        assertThat(segments).hasSize(2);

        assertThat(segments.get(0).sequenceOrder()).isEqualTo(1);
        assertThat(segments.get(0).startTime()).isEqualTo("00:01:05,000");
        assertThat(segments.get(0).endTime()).isEqualTo("00:01:10,500");
        assertThat(segments.get(0).speakerLabel()).isEqualTo("Alice");
        assertThat(segments.get(0).content()).isEqualTo("Let's review the pending items.");

        assertThat(segments.get(1).sequenceOrder()).isEqualTo(2);
        assertThat(segments.get(1).startTime()).isEqualTo("00:01:11,000");
        assertThat(segments.get(1).endTime()).isEqualTo("00:01:16,000");
        assertThat(segments.get(1).speakerLabel()).isEqualTo("Bob");
        assertThat(segments.get(1).content()).isEqualTo("We should release the candidate version next Monday.");
    }

    @Test
    @DisplayName("Empty or whitespace-only transcript throws IllegalArgumentException")
    void testEmptyTranscriptThrows() {
        assertThatThrownBy(() -> parserService.parse("", "TXT"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");

        assertThatThrownBy(() -> parserService.parse("   \n\t  ", "VTT"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty");
    }

    @Test
    @DisplayName("Unsupported transcript format throws IllegalArgumentException")
    void testUnsupportedFormatThrows() {
        assertThatThrownBy(() -> parserService.parse("Some content", "MP3"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported");
    }
}

