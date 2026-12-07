import os
import subprocess
import pytest
from app.media_processor import format_timestamp, extract_audio_to_wav, get_media_duration, cleanup_file

def test_format_timestamp():
    assert format_timestamp(0.0) == "00:00:00.000"
    assert format_timestamp(0.5) == "00:00:00.500"
    assert format_timestamp(65.123) == "00:01:05.123"
    assert format_timestamp(3665.456) == "01:01:05.456"
    assert format_timestamp(None) == "00:00:00.000"
    assert format_timestamp(-5.0) == "00:00:00.000"

def test_extract_audio_missing_file():
    with pytest.raises(FileNotFoundError):
        extract_audio_to_wav("non_existent_file_path_12345.mp4", "./tmp")

def test_extract_audio_synthetic_wav(tmp_path):
    # Generate 1-second synthetic sine wave using FFmpeg
    raw_audio = os.path.join(tmp_path, "synthetic.wav")
    cmd = [
        "ffmpeg", "-y",
        "-f", "lavfi",
        "-i", "sine=frequency=1000:duration=1.5",
        raw_audio
    ]
    subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)
    assert os.path.exists(raw_audio)

    # Test extraction
    extracted_wav, duration = extract_audio_to_wav(raw_audio, str(tmp_path))
    assert os.path.exists(extracted_wav)
    assert duration is not None
    assert 1.4 <= duration <= 1.6

    # Test cleanup
    cleanup_file(extracted_wav)
    assert not os.path.exists(extracted_wav)

