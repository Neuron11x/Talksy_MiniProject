"""
Unit tests for speaker_alignment.py

Terminology used in assertions:
- 'speaker_confidence' stored in the segment is the *Alignment ratio*
  (best_overlap / segment_duration), NOT speaker identity confidence.
  The frontend must label this value "Alignment", not speaker confidence.
"""
import pytest
from app.speaker_models import SpeakerTurn
from app.speaker_alignment import align_segments_with_speakers, parse_time_to_seconds


# ---------------------------------------------------------------------------
# parse_time_to_seconds
# ---------------------------------------------------------------------------

def test_parse_time_to_seconds():
    assert parse_time_to_seconds(10.5) == 10.5
    assert parse_time_to_seconds("00:00:10.500") == 10.5
    assert parse_time_to_seconds("01:02:03.456") == 3723.456
    assert parse_time_to_seconds("02:15.5") == 135.5
    assert parse_time_to_seconds("") == 0.0
    assert parse_time_to_seconds("invalid") == 0.0


# ---------------------------------------------------------------------------
# Full-overlap (ratio = 1.0)
# A 2-second segment fully contained within a speaker turn.
# ---------------------------------------------------------------------------

def test_full_overlap():
    """2-second segment fully within a 4-second turn → ratio = 2/2 = 1.00."""
    segments = [
        {"sequence_order": 1, "start_time": "00:00:01.000", "end_time": "00:00:03.000", "content": "Full overlap."}
    ]
    turns = [SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=5.0)]
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] == "SPEAKER_00"
    assert aligned[0]["speaker_confidence"] == 1.0        # Alignment ratio = 2.0/2.0
    assert aligned[0]["speaker_label_source"] == "DIARIZATION"


# ---------------------------------------------------------------------------
# 55% overlap (ratio = 0.55, above threshold)
# ---------------------------------------------------------------------------

def test_55_percent_overlap():
    """2-second segment; winning speaker covers 1.1 s → ratio = 1.1/2.0 = 0.55."""
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:02.000", "content": "Mostly speaker 0."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=1.1),
        SpeakerTurn(speaker_label="SPEAKER_01", start_time=1.1, end_time=2.0),
    ]
    # SPEAKER_00 overlap = 1.1 s, ratio = 1.1/2.0 = 0.55
    # SPEAKER_01 overlap = 0.9 s, ratio = 0.9/2.0 = 0.45
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] == "SPEAKER_00"
    assert abs(aligned[0]["speaker_confidence"] - 0.55) < 1e-4   # Alignment = 0.55


# ---------------------------------------------------------------------------
# Exactly 50% overlap (boundary — meets threshold, assigned)
# ---------------------------------------------------------------------------

def test_exactly_50_percent_overlap_assigned():
    """2-second segment; winning speaker covers exactly 1.0 s → ratio = 0.50 ≥ threshold."""
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:02.000", "content": "50/50 boundary."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=1.0),
        # SPEAKER_01 covers 0.5 s only
        SpeakerTurn(speaker_label="SPEAKER_01", start_time=1.5, end_time=2.0),
    ]
    # SPEAKER_00 = 1.0 s, ratio = 0.50 — meets threshold exactly → assigned
    # SPEAKER_01 = 0.5 s, ratio = 0.25 — below threshold
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] == "SPEAKER_00"
    assert abs(aligned[0]["speaker_confidence"] - 0.50) < 1e-4


# ---------------------------------------------------------------------------
# 50/50 tie — both speakers have identical overlap → must remain unassigned
# ---------------------------------------------------------------------------

def test_50_50_tie_unassigned():
    """
    2-second segment split exactly 50/50 between two speakers.
    No single speaker is uniquely dominant → speaker_label must be None.
    """
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:02.000", "content": "Perfect tie."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=1.0),
        SpeakerTurn(speaker_label="SPEAKER_01", start_time=1.0, end_time=2.0),
    ]
    # Both speakers have exactly 1.0 s overlap → neither is uniquely dominant
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] is None, (
        "Tied speakers must leave the segment unassigned"
    )
    assert aligned[0]["speaker_confidence"] is None
    assert aligned[0]["speaker_label_source"] is None


# ---------------------------------------------------------------------------
# No overlap at all (segment outside all speaker turns)
# ---------------------------------------------------------------------------

def test_no_overlap():
    """Segment from 10–12 s; all turns end before 10 s → no overlap → unassigned."""
    segments = [
        {"sequence_order": 1, "start_time": "00:00:10.000", "end_time": "00:00:12.000", "content": "No speaker here."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=5.0),
        SpeakerTurn(speaker_label="SPEAKER_01", start_time=5.0, end_time=9.0),
    ]
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] is None
    assert aligned[0]["speaker_confidence"] is None


# ---------------------------------------------------------------------------
# Zero-duration segment (edge case — duration <= 0 -> unassigned)
# ---------------------------------------------------------------------------

def test_zero_duration_segment():
    """
    start_time == end_time → duration <= 0.
    Cannot have valid temporal overlap ratio → leaves speaker_label=None.
    """
    segments = [
        {"sequence_order": 1, "start_time": "00:00:02.000", "end_time": "00:00:02.000", "content": "Instant."}
    ]
    turns = [SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=5.0)]
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] is None
    assert aligned[0]["speaker_confidence"] is None
    assert aligned[0]["speaker_label_source"] is None


# ---------------------------------------------------------------------------
# Multiple competing speaker turns — dominant one wins
# ---------------------------------------------------------------------------

def test_multiple_competing_turns_dominant_wins():
    """
    5-second segment; three speakers compete.
    SPEAKER_00: 2.5 s → ratio 0.50
    SPEAKER_01: 1.5 s → ratio 0.30
    SPEAKER_02: 1.0 s → ratio 0.20
    SPEAKER_00 wins with ratio 0.50 (≥ threshold).
    """
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:05.000", "content": "Many speakers."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=2.5),
        SpeakerTurn(speaker_label="SPEAKER_01", start_time=2.5, end_time=4.0),
        SpeakerTurn(speaker_label="SPEAKER_02", start_time=4.0, end_time=5.0),
    ]
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] == "SPEAKER_00"
    assert abs(aligned[0]["speaker_confidence"] - 0.5) < 1e-4


# ---------------------------------------------------------------------------
# Legacy tests (preserved from Phase 5C Step 3.1)
# ---------------------------------------------------------------------------

def test_align_segments_single_dominant_speaker():
    """5-second segment; SPEAKER_00 covers 4.5 s → Alignment = 4.5/5.0 = 0.90."""
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:05.000", "content": "Hello team."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=4.5)
    ]
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert len(aligned) == 1
    assert aligned[0]["speaker_label"] == "SPEAKER_00"
    assert aligned[0]["speaker_label_source"] == "DIARIZATION"
    assert aligned[0]["speaker_confidence"] == 0.9    # Alignment = 4.5/5.0 = 0.90


def test_align_segments_multiple_speakers():
    """Two non-overlapping segments, each perfectly matching one speaker."""
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:04.000", "content": "Alice speaking."},
        {"sequence_order": 2, "start_time": "00:00:04.500", "end_time": "00:00:09.000", "content": "Bob replying."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=4.0),
        SpeakerTurn(speaker_label="SPEAKER_01", start_time=4.5, end_time=9.0)
    ]
    aligned = align_segments_with_speakers(segments, turns)
    assert aligned[0]["speaker_label"] == "SPEAKER_00"
    assert aligned[1]["speaker_label"] == "SPEAKER_01"
    # 4.0/4.0 = 1.0 and 4.5/4.5 = 1.0
    assert aligned[0]["speaker_confidence"] == 1.0
    assert aligned[1]["speaker_confidence"] == 1.0


def test_align_segments_ambiguous_overlap():
    """10-second segment; each speaker covers only 3 s (30%) — below threshold."""
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:10.000", "content": "Both speaking at once."}
    ]
    turns = [
        SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=3.0),
        SpeakerTurn(speaker_label="SPEAKER_01", start_time=3.0, end_time=6.0)
    ]
    # Total duration 10s. SPEAKER_00 = 3s (30%), SPEAKER_01 = 3s (30%). Max ratio 30% < 50%
    aligned = align_segments_with_speakers(segments, turns, min_overlap_ratio=0.5)
    assert aligned[0]["speaker_label"] is None
    assert aligned[0]["speaker_confidence"] is None
    assert aligned[0]["speaker_label_source"] is None


def test_align_segments_no_turns():
    segments = [
        {"sequence_order": 1, "start_time": "00:00:00.000", "end_time": "00:00:05.000", "content": "No diarization turns."}
    ]
    aligned = align_segments_with_speakers(segments, [])
    assert aligned[0]["speaker_label"] is None
