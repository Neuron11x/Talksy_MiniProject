package com.talksy.service.intelligence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses raw transcript text from pasted input or uploaded files (.txt, .vtt, .srt)
 * into ordered {@link ParsedSegment} records.
 *
 * <p>Preserves timestamps and speaker labels where available (VTT/SRT, or labeled plain text).
 * For untimed plain text, does not fabricate timestamps or speakers.
 */
@Service
public class TranscriptParserService {

    private static final Logger log = LoggerFactory.getLogger(TranscriptParserService.class);

    public static final int MAX_TRANSCRIPT_SIZE = 5 * 1024 * 1024; // 5 MB

    // VTT timing line: e.g. 00:01:20.000 --> 00:01:25.500 or 01:20.000 --> 01:25.500
    private static final Pattern VTT_TIMING_PATTERN = Pattern.compile(
            "^(\\d{1,2}:\\d{2}:\\d{2}\\.\\d{3}|\\d{2}:\\d{2}\\.\\d{3})\\s*-->\\s*(\\d{1,2}:\\d{2}:\\d{2}\\.\\d{3}|\\d{2}:\\d{2}\\.\\d{3})(?:\\s+.*)?$"
    );

    // SRT timing line: e.g. 00:01:20,000 --> 00:01:25,500
    private static final Pattern SRT_TIMING_PATTERN = Pattern.compile(
            "^(\\d{1,2}:\\d{2}:\\d{2}[,\\.]\\d{3})\\s*-->\\s*(\\d{1,2}:\\d{2}:\\d{2}[,\\.]\\d{3})(?:\\s+.*)?$"
    );

    // VTT voice tag: <v Speaker Name>Text or <v.class Speaker Name>Text
    private static final Pattern VTT_VOICE_TAG_PATTERN = Pattern.compile("<v(?:\\.[^>]+)?\\s+([^>]+)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");

    // Speaker prefix pattern: "Alice: " or "[Alice]: " or "Speaker 1: "
    private static final Pattern SPEAKER_PREFIX_PATTERN = Pattern.compile(
            "^(?:\\[([^\\]]+)\\]|([A-Za-z0-9_\\-\\s.]{2,40}))\\s*:\\s*(.*)$"
    );

    public record ParsedSegment(
            int sequenceOrder,
            String speakerLabel,
            String startTime,
            String endTime,
            String content,
            String speakerLabelSource,
            Double speakerConfidence
    ) {
        public ParsedSegment(int sequenceOrder, String speakerLabel, String startTime, String endTime, String content) {
            this(sequenceOrder, speakerLabel, startTime, endTime, content,
                    (speakerLabel != null && !speakerLabel.isBlank()) ? "SOURCE_TEXT" : null,
                    null);
        }
    }

    /**
     * Parses the given transcript text based on format type.
     *
     * @param rawContent raw text string
     * @param formatType "PASTED_TEXT", "TXT", "VTT", or "SRT"
     * @return ordered list of parsed segments
     */
    public List<ParsedSegment> parse(String rawContent, String formatType) {
        if (rawContent == null || rawContent.trim().isEmpty()) {
            throw new IllegalArgumentException("Transcript content cannot be empty");
        }

        if (rawContent.length() > MAX_TRANSCRIPT_SIZE) {
            throw new IllegalArgumentException("Transcript exceeds maximum allowed size of 5 MB");
        }

        String normalizedType = formatType != null ? formatType.trim().toUpperCase() : "TXT";

        // Auto-detect VTT if content begins with WEBVTT header even if passed as PASTED_TEXT or TXT
        if (rawContent.trim().startsWith("WEBVTT")) {
            normalizedType = "VTT";
        }

        return switch (normalizedType) {
            case "VTT" -> parseWebVtt(rawContent);
            case "SRT" -> parseSrt(rawContent);
            case "TXT", "PASTED_TEXT" -> parsePlainText(rawContent);
            default -> throw new IllegalArgumentException("Unsupported transcript format: " + formatType);
        };
    }

    /**
     * Parses WebVTT (.vtt) formatted subtitle/transcript text.
     */
    public List<ParsedSegment> parseWebVtt(String content) {
        String[] lines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n");
        List<ParsedSegment> segments = new ArrayList<>();

        int seq = 1;
        int i = 0;

        // Skip optional WEBVTT header and any header lines before first blank line
        if (i < lines.length && lines[i].trim().startsWith("WEBVTT")) {
            i++;
            while (i < lines.length && !lines[i].trim().isEmpty()) {
                i++;
            }
        }

        while (i < lines.length) {
            // Skip empty lines
            while (i < lines.length && lines[i].trim().isEmpty()) {
                i++;
            }
            if (i >= lines.length) break;

            // Check if this line is a cue identifier (non-timing line preceding timing)
            String line = lines[i].trim();
            Matcher timingMatcher = VTT_TIMING_PATTERN.matcher(line);

            if (!timingMatcher.matches() && (i + 1) < lines.length) {
                // Potential cue identifier, check next line for timing
                Matcher nextTimingMatcher = VTT_TIMING_PATTERN.matcher(lines[i + 1].trim());
                if (nextTimingMatcher.matches()) {
                    i++; // skip cue identifier
                    line = lines[i].trim();
                    timingMatcher = nextTimingMatcher;
                }
            }

            if (!timingMatcher.matches()) {
                // Not a valid cue timing, skip to next line
                i++;
                continue;
            }

            String startTime = timingMatcher.group(1);
            String endTime = timingMatcher.group(2);
            i++;

            // Collect cue text lines until blank line or end
            StringBuilder payloadBuilder = new StringBuilder();
            while (i < lines.length && !lines[i].trim().isEmpty()) {
                if (payloadBuilder.length() > 0) {
                    payloadBuilder.append(" ");
                }
                payloadBuilder.append(lines[i].trim());
                i++;
            }

            String rawPayload = payloadBuilder.toString();
            if (rawPayload.isBlank()) continue;

            // Extract voice tag if present: <v Alice>Hello</v>
            String speaker = null;
            Matcher voiceMatcher = VTT_VOICE_TAG_PATTERN.matcher(rawPayload);
            if (voiceMatcher.find()) {
                speaker = voiceMatcher.group(1).trim();
            }

            // Strip HTML/cue tags
            String cleanText = HTML_TAG_PATTERN.matcher(rawPayload).replaceAll("").trim();

            // If no voice tag, check "Speaker: Text" prefix
            if (speaker == null) {
                Matcher speakerMatcher = SPEAKER_PREFIX_PATTERN.matcher(cleanText);
                if (speakerMatcher.matches()) {
                    speaker = speakerMatcher.group(1) != null ? speakerMatcher.group(1).trim() : speakerMatcher.group(2).trim();
                    cleanText = speakerMatcher.group(3).trim();
                }
            }

            if (!cleanText.isBlank()) {
                segments.add(new ParsedSegment(seq++, speaker, startTime, endTime, cleanText));
            }
        }

        // If WebVTT had no timing cues parsed (e.g. malformed), fallback to plain text parsing
        if (segments.isEmpty()) {
            log.warn("No valid WebVTT cues found; falling back to plain text parsing");
            return parsePlainText(content);
        }

        return segments;
    }

    /**
     * Parses SubRip (.srt) formatted subtitle/transcript text.
     */
    public List<ParsedSegment> parseSrt(String content) {
        String[] lines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n");
        List<ParsedSegment> segments = new ArrayList<>();

        int seq = 1;
        int i = 0;

        while (i < lines.length) {
            // Skip empty lines
            while (i < lines.length && lines[i].trim().isEmpty()) {
                i++;
            }
            if (i >= lines.length) break;

            // Check if current line is cue counter
            String line = lines[i].trim();
            Matcher timingMatcher = SRT_TIMING_PATTERN.matcher(line);

            if (!timingMatcher.matches() && (i + 1) < lines.length) {
                Matcher nextTimingMatcher = SRT_TIMING_PATTERN.matcher(lines[i + 1].trim());
                if (nextTimingMatcher.matches()) {
                    i++; // skip counter
                    line = lines[i].trim();
                    timingMatcher = nextTimingMatcher;
                }
            }

            if (!timingMatcher.matches()) {
                i++;
                continue;
            }

            String startTime = timingMatcher.group(1);
            String endTime = timingMatcher.group(2);
            i++;

            // Collect text lines until blank line or next cue
            StringBuilder payloadBuilder = new StringBuilder();
            while (i < lines.length && !lines[i].trim().isEmpty()) {
                if (payloadBuilder.length() > 0) {
                    payloadBuilder.append(" ");
                }
                payloadBuilder.append(lines[i].trim());
                i++;
            }

            String rawPayload = payloadBuilder.toString();
            if (rawPayload.isBlank()) continue;

            // Strip any HTML formatting tags like <i>, <b>
            String cleanText = HTML_TAG_PATTERN.matcher(rawPayload).replaceAll("").trim();

            String speaker = null;
            Matcher speakerMatcher = SPEAKER_PREFIX_PATTERN.matcher(cleanText);
            if (speakerMatcher.matches()) {
                speaker = speakerMatcher.group(1) != null ? speakerMatcher.group(1).trim() : speakerMatcher.group(2).trim();
                cleanText = speakerMatcher.group(3).trim();
            }

            if (!cleanText.isBlank()) {
                segments.add(new ParsedSegment(seq++, speaker, startTime, endTime, cleanText));
            }
        }

        if (segments.isEmpty()) {
            log.warn("No valid SRT cues found; falling back to plain text parsing");
            return parsePlainText(content);
        }

        return segments;
    }

    /**
     * Parses plain text transcript (e.g. pasted text or .txt file).
     * Splits into paragraphs or line blocks. Does not fabricate timestamps or speakers,
     * but recognizes "Speaker: Message" prefixes if clearly present.
     */
    public List<ParsedSegment> parsePlainText(String content) {
        String[] blocks = content.replace("\r\n", "\n").replace("\r", "\n").split("\n");
        List<ParsedSegment> segments = new ArrayList<>();

        int seq = 1;
        StringBuilder currentBlock = new StringBuilder();
        String currentSpeaker = null;

        for (String rawLine : blocks) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                if (currentBlock.length() > 0) {
                    segments.add(new ParsedSegment(seq++, currentSpeaker, null, null, currentBlock.toString().trim()));
                    currentBlock.setLength(0);
                    currentSpeaker = null;
                }
                continue;
            }

            // Check if this line starts a new speaker turn
            Matcher speakerMatcher = SPEAKER_PREFIX_PATTERN.matcher(line);
            if (speakerMatcher.matches()) {
                // If we already have accumulated text from a previous speaker, flush it
                if (currentBlock.length() > 0) {
                    segments.add(new ParsedSegment(seq++, currentSpeaker, null, null, currentBlock.toString().trim()));
                    currentBlock.setLength(0);
                }
                currentSpeaker = speakerMatcher.group(1) != null ? speakerMatcher.group(1).trim() : speakerMatcher.group(2).trim();
                currentBlock.append(speakerMatcher.group(3).trim());
            } else {
                if (currentBlock.length() > 0) {
                    currentBlock.append(" ");
                }
                currentBlock.append(line);
            }
        }

        if (currentBlock.length() > 0) {
            segments.add(new ParsedSegment(seq++, currentSpeaker, null, null, currentBlock.toString().trim()));
        }

        return segments;
    }
}
