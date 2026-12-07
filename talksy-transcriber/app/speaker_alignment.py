import re
from typing import List, Optional, Union, Any
from collections import defaultdict

from app.speaker_models import SpeakerTurn


def _seg_get(seg: Any, key: str, default=None):
    """
    Attribute-safe getter that works on both plain dicts and Pydantic model objects.
    Pydantic v2 models don't support `.get()`, so we fall back to `getattr`.
    """
    if isinstance(seg, dict):
        return seg.get(key, default)
    return getattr(seg, key, default)


def _seg_set(seg: Any, key: str, value) -> None:
    """
    Attribute-safe setter that works on both plain dicts and Pydantic model objects.
    """
    if isinstance(seg, dict):
        seg[key] = value
    else:
        object.__setattr__(seg, key, value)


def parse_time_to_seconds(time_val: Union[str, float, int]) -> float:
    """
    Parses a time value (string timestamp like '00:01:23.456' or numeric seconds) to float seconds.
    """
    if isinstance(time_val, (int, float)):
        return max(0.0, float(time_val))
    
    val_str = str(time_val).strip()
    if not val_str:
        return 0.0
    
    # Try parsing HH:MM:SS.mmm or MM:SS.mmm
    match = re.match(r"^(?:(\d+):)?(\d{1,2}):(\d{1,2}(?:\.\d+)?)$", val_str)
    if match:
        h = float(match.group(1)) if match.group(1) is not None else 0.0
        m = float(match.group(2))
        s = float(match.group(3))
        return round(h * 3600.0 + m * 60.0 + s, 3)
    
    # Try parsing direct float string
    try:
        return max(0.0, float(val_str))
    except ValueError:
        return 0.0

def align_segments_with_speakers(
    segments: List,
    speaker_turns: List[SpeakerTurn],
    min_overlap_ratio: float = 0.5
) -> List:
    """
    Aligns Whisper transcript segments with Pyannote speaker turns using temporal overlap.

    Accepts both plain dicts and Pydantic model objects (TranscriptSegmentResponse) as segments.

    For each segment:
    - Computes `overlap_duration` between the segment's time range and each speaker turn.
    - Aggregates total overlap per speaker label.
    - Computes `alignment_ratio = best_overlap / segment_duration`.
    - If a *single* speaker has the highest overlap AND alignment_ratio >= min_overlap_ratio,
      assigns that speaker label and stores alignment_ratio as `speaker_confidence`.
      NOTE: `speaker_confidence` here is the *Alignment ratio*, not speaker identity confidence.
            The frontend MUST label this value "Alignment", not "Speaker confidence".
    - If two or more speakers share the same maximum overlap (tie), or if no speaker exceeds
      the threshold, leaves speaker_label=None so the segment stays unassigned.
    - Preserves original transcript text and timestamps unchanged.
    """
    if not segments:
        return []

    if not speaker_turns:
        for seg in segments:
            if not _seg_get(seg, "speaker_label"):
                _seg_set(seg, "speaker_label", None)
                _seg_set(seg, "speaker_label_source", None)
                _seg_set(seg, "speaker_confidence", None)
        return segments

    for seg in segments:
        start_sec = parse_time_to_seconds(_seg_get(seg, "start_time", 0.0))
        end_sec = parse_time_to_seconds(_seg_get(seg, "end_time", 0.0))
        duration = end_sec - start_sec

        if duration <= 0:
            # Zero or negative duration cannot have valid temporal overlap ratio
            _seg_set(seg, "speaker_label", None)
            _seg_set(seg, "speaker_label_source", None)
            _seg_set(seg, "speaker_confidence", None)
            continue

        speaker_overlaps = defaultdict(float)

        for turn in speaker_turns:
            turn_start = turn.start_time
            turn_end = turn.end_time

            # Intersection between [start_sec, end_sec] and [turn_start, turn_end]
            overlap = max(0.0, min(end_sec, turn_end) - max(start_sec, turn_start))
            if overlap > 0.0:
                speaker_overlaps[turn.speaker_label] += overlap

        if speaker_overlaps:
            best_overlap = max(speaker_overlaps.values())
            # Collect all speakers that share the maximum overlap (tie detection)
            winners = [spk for spk, ov in speaker_overlaps.items() if ov == best_overlap]
            ratio = best_overlap / duration

            if len(winners) == 1 and ratio >= min_overlap_ratio:
                # Single dominant speaker above threshold → assign
                _seg_set(seg, "speaker_label", winners[0])
                _seg_set(seg, "speaker_label_source", "DIARIZATION")
                # speaker_confidence stores the *Alignment ratio* (overlap / segment_duration)
                _seg_set(seg, "speaker_confidence", round(min(1.0, ratio), 4))
            else:
                # Either a tie between speakers, or below the minimum threshold → unassigned
                _seg_set(seg, "speaker_label", None)
                _seg_set(seg, "speaker_label_source", None)
                _seg_set(seg, "speaker_confidence", None)
        else:
            _seg_set(seg, "speaker_label", None)
            _seg_set(seg, "speaker_label_source", None)
            _seg_set(seg, "speaker_confidence", None)

    return segments

