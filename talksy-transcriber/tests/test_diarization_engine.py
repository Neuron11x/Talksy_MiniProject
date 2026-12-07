import os
from unittest.mock import patch, MagicMock
import pytest

from app.diarization_engine import (
    get_diarization_device,
    diarize_audio_file,
    load_diarization_pipeline
)
from app.speaker_models import DiarizationResult

def test_get_diarization_device():
    assert get_diarization_device("cpu") == "cpu"
    with patch("torch.cuda.is_available", return_value=False):
        assert get_diarization_device("cuda") == "cpu"
        assert get_diarization_device("auto") == "cpu"
    with patch("torch.cuda.is_available", return_value=True):
        assert get_diarization_device("cuda") == "cuda"
        assert get_diarization_device("auto") == "cuda"

def test_diarize_missing_file():
    res = diarize_audio_file("/non/existent/file.wav")
    assert res.status == "FAILED"
    assert res.error_code == "FILE_NOT_FOUND"

def test_diarize_blocked_no_token(tmp_path):
    fake_wav = tmp_path / "test.wav"
    fake_wav.write_bytes(b"RIFFdummydata")

    with patch("app.config.settings.HUGGINGFACE_TOKEN", None):
        with patch("huggingface_hub.try_to_load_from_cache", return_value=None):
            res = diarize_audio_file(str(fake_wav), hf_token=None)
            assert res.status == "SKIPPED", f"Expected SKIPPED, got {res.status}"
            assert res.error_code == "BLOCKED_NO_TOKEN"

def test_diarize_successful_mock(tmp_path):
    fake_wav = tmp_path / "test.wav"
    fake_wav.write_bytes(b"RIFFdummydata")

    mock_track1 = MagicMock(start=0.5, end=3.2)
    mock_track2 = MagicMock(start=3.5, end=6.8)

    # Mock the pyannote 4.x DiarizeOutput structure:
    # pipeline() -> DiarizeOutput with .exclusive_speaker_diarization (Annotation)
    mock_annotation = MagicMock()
    mock_annotation.itertracks.return_value = [
        (mock_track1, None, "SPEAKER_00"),
        (mock_track2, None, "SPEAKER_01")
    ]

    mock_diar_output = MagicMock(spec=["exclusive_speaker_diarization"])
    mock_diar_output.exclusive_speaker_diarization = mock_annotation

    mock_pipeline = MagicMock(return_value=mock_diar_output)

    with patch("app.diarization_engine.load_diarization_pipeline", return_value=(mock_pipeline, "cpu")):
        res = diarize_audio_file(str(fake_wav), hf_token="hf_mock_token")
        assert res.status == "COMPLETED"
        assert res.speaker_count == 2
        assert len(res.speakers) == 2
        assert res.speakers[0].speaker_label == "SPEAKER_00"
        assert res.speakers[0].start_time == 0.5
        assert res.speakers[0].end_time == 3.2
        assert res.speakers[1].speaker_label == "SPEAKER_01"

