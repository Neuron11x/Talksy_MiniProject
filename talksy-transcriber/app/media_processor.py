import os
import subprocess
import json
import uuid
import logging
from typing import Tuple, Optional

logger = logging.getLogger("media_processor")

def format_timestamp(seconds: float) -> str:
    """Formats seconds into HH:MM:SS.mmm format."""
    if seconds is None or seconds < 0:
        return "00:00:00.000"
    
    total_millis = int(round(seconds * 1000))
    millis = total_millis % 1000
    total_seconds = total_millis // 1000
    secs = total_seconds % 60
    total_minutes = total_seconds // 60
    mins = total_minutes % 60
    hours = total_minutes // 60
    
    return f"{hours:02d}:{mins:02d}:{secs:02d}.{millis:03d}"

def get_media_duration(media_path: str) -> Optional[float]:
    """Uses ffprobe to extract duration in seconds."""
    cmd = [
        "ffprobe",
        "-v", "error",
        "-show_entries", "format=duration",
        "-of", "default=noprint_wrappers=1:nokey=1",
        media_path
    ]
    try:
        result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, check=True)
        dur_str = result.stdout.strip()
        if dur_str:
            return float(dur_str)
    except Exception as e:
        logger.warning(f"Could not retrieve duration via ffprobe for {media_path}: {e}")
    return None

def extract_audio_to_wav(media_path: str, temp_dir: str) -> Tuple[str, Optional[float]]:
    """
    Extracts and standardizes audio from any media format to 16kHz mono 16-bit PCM WAV.
    Returns (wav_path, duration_seconds).
    """
    if not os.path.isfile(media_path):
        raise FileNotFoundError(f"Media file not found: {media_path}")

    os.makedirs(temp_dir, exist_ok=True)
    out_wav_path = os.path.join(temp_dir, f"audio_{uuid.uuid4().hex}.wav")

    cmd = [
        "ffmpeg",
        "-y",
        "-i", media_path,
        "-vn",
        "-acodec", "pcm_s16le",
        "-ar", "16000",
        "-ac", "1",
        out_wav_path
    ]

    logger.info(f"Extracting audio using FFmpeg: {' '.join(cmd)}")
    result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    if result.returncode != 0:
        error_msg = result.stderr.strip() or "Unknown FFmpeg error"
        logger.error(f"FFmpeg extraction failed (code {result.returncode}): {error_msg}")
        raise RuntimeError(f"FFmpeg audio extraction failed: {error_msg}")

    duration = get_media_duration(out_wav_path)
    return out_wav_path, duration

def cleanup_file(file_path: Optional[str]) -> None:
    """Safely deletes temporary file."""
    if file_path and os.path.exists(file_path):
        try:
            os.remove(file_path)
            logger.debug(f"Cleaned up temporary file: {file_path}")
        except Exception as e:
            logger.warning(f"Failed to delete temporary file {file_path}: {e}")

