import pytest
from unittest.mock import patch, MagicMock
from fastapi.testclient import TestClient
from app.main import app
from app.config import settings
from app.speaker_models import DiarizationResult, SpeakerTurn

@pytest.fixture(scope="module")
def client():
    with TestClient(app) as c:
        yield c

def test_health_check_unauthorized(client):
    # No header
    response = client.get("/internal/health")
    assert response.status_code == 401

    # Bad header
    response = client.get("/internal/health", headers={"X-Internal-Secret": "invalid-token"})
    assert response.status_code == 401

def test_health_check_authorized(client):
    response = client.get(
        "/internal/health",
        headers={"X-Internal-Secret": settings.SECRET_TOKEN}
    )
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "UP"
    assert "device" in data
    assert "model" in data
    assert data["diarization_enabled"] is True

def test_transcribe_missing_file(client):
    payload = {
        "media_path": "non_existent_file_9876.mp4",
        "vad_filter": True
    }
    response = client.post(
        "/internal/transcribe",
        json=payload,
        headers={"X-Internal-Secret": settings.SECRET_TOKEN}
    )
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "FAILED"
    assert data["error_code"] == "FILE_NOT_FOUND"

def test_diarize_missing_file(client):
    payload = {
        "media_path": "non_existent_file_5432.mp4"
    }
    response = client.post(
        "/internal/diarize",
        json=payload,
        headers={"X-Internal-Secret": settings.SECRET_TOKEN}
    )
    assert response.status_code == 200
    data = response.json()
    assert data["status"] == "FAILED"
    assert data["error_code"] == "FILE_NOT_FOUND"

def test_diarize_unauthorized(client):
    payload = {
        "media_path": "test.mp4"
    }
    response = client.post(
        "/internal/diarize",
        json=payload,
        headers={"X-Internal-Secret": "bad-secret"}
    )
    assert response.status_code == 401

def test_transcribe_with_diarization_mock(client, tmp_path):
    fake_audio = tmp_path / "meeting.wav"
    fake_audio.write_bytes(b"RIFFmockwav")

    mock_asr_result = {
        "status": "COMPLETED",
        "model_name": "small",
        "processing_device": "cuda",
        "compute_type": "int8_float16",
        "detected_language": "en",
        "language_probability": 0.99,
        "duration_seconds": 6.0,
        "segments": [
            {
                "sequence_order": 1,
                "start_time": "00:00:00.000",
                "end_time": "00:00:05.000",
                "content": "Hello team, let's begin the review."
            }
        ],
        "raw_text": "Hello team, let's begin the review."
    }

    mock_diar_res = DiarizationResult(
        status="COMPLETED",
        model_name="pyannote/speaker-diarization-community-1",
        device="cpu",
        speaker_count=1,
        speakers=[
            SpeakerTurn(speaker_label="SPEAKER_00", start_time=0.0, end_time=4.8)
        ]
    )

    with patch("app.main.extract_audio_to_wav", return_value=(str(fake_audio), 6.0)):
        with patch("app.main.transcribe_audio_file", return_value=mock_asr_result):
            with patch("app.main.diarize_audio_file", return_value=mock_diar_res):
                response = client.post(
                    "/internal/transcribe",
                    json={"media_path": str(fake_audio), "enable_diarization": True},
                    headers={"X-Internal-Secret": settings.SECRET_TOKEN}
                )
                assert response.status_code == 200
                data = response.json()
                assert data["status"] == "COMPLETED"
                assert data["diarization_status"] == "COMPLETED"
                assert data["speaker_count"] == 1
                assert len(data["segments"]) == 1
                assert data["segments"][0]["speaker_label"] == "SPEAKER_00"
                assert data["segments"][0]["speaker_label_source"] == "DIARIZATION"
                assert data["segments"][0]["speaker_confidence"] is not None

def test_transcribe_diarization_failure_preserves_transcription(client, tmp_path):
    """
    Scenario B: Whisper succeeds, diarization fails.
    Transcription segments and status COMPLETED must be preserved,
    while diarization_status is FAILED.
    """
    fake_audio = tmp_path / "meeting_fail_diar.wav"
    fake_audio.write_bytes(b"RIFFmockwav")

    mock_asr_result = {
        "status": "COMPLETED",
        "model_name": "small",
        "processing_device": "cuda",
        "compute_type": "int8_float16",
        "detected_language": "en",
        "language_probability": 0.99,
        "duration_seconds": 5.0,
        "segments": [
            {
                "sequence_order": 1,
                "start_time": "00:00:00.000",
                "end_time": "00:00:05.000",
                "content": "Speech content preserved despite diarization failure."
            }
        ],
        "raw_text": "Speech content preserved despite diarization failure."
    }

    mock_diar_fail = DiarizationResult(
        status="FAILED",
        model_name="pyannote/speaker-diarization-community-1",
        device="cpu",
        speaker_count=0,
        speakers=[],
        error_code="DIARIZATION_INFERENCE_ERROR",
        error_message="Simulated out of memory or pipeline error"
    )

    with patch("app.main.extract_audio_to_wav", return_value=(str(fake_audio), 5.0)):
        with patch("app.main.transcribe_audio_file", return_value=mock_asr_result):
            with patch("app.main.diarize_audio_file", return_value=mock_diar_fail):
                response = client.post(
                    "/internal/transcribe",
                    json={"media_path": str(fake_audio), "enable_diarization": True},
                    headers={"X-Internal-Secret": settings.SECRET_TOKEN}
                )
                assert response.status_code == 200
                data = response.json()
                # ASR succeeded and preserved
                assert data["status"] == "COMPLETED"
                assert len(data["segments"]) == 1
                assert data["segments"][0]["content"] == "Speech content preserved despite diarization failure."
                # Diarization failed
                assert data["diarization_status"] == "FAILED"
                assert data["diarization_error_message"] == "Simulated out of memory or pipeline error"
                # Speaker label remains None
                assert data["segments"][0]["speaker_label"] is None

def test_transcribe_diarization_disabled(client, tmp_path):
    """
    Scenario C: enable_diarization is False.
    Diarization is NOT_REQUESTED and not run.
    """
    fake_audio = tmp_path / "meeting_no_diar.wav"
    fake_audio.write_bytes(b"RIFFmockwav")

    mock_asr_result = {
        "status": "COMPLETED",
        "model_name": "small",
        "processing_device": "cuda",
        "compute_type": "int8_float16",
        "detected_language": "en",
        "language_probability": 0.99,
        "duration_seconds": 4.0,
        "segments": [
            {
                "sequence_order": 1,
                "start_time": "00:00:00.000",
                "end_time": "00:00:04.000",
                "content": "Transcription without diarization."
            }
        ],
        "raw_text": "Transcription without diarization."
    }

    with patch("app.main.extract_audio_to_wav", return_value=(str(fake_audio), 4.0)):
        with patch("app.main.transcribe_audio_file", return_value=mock_asr_result):
            with patch("app.main.diarize_audio_file") as mock_diar:
                response = client.post(
                    "/internal/transcribe",
                    json={"media_path": str(fake_audio), "enable_diarization": False},
                    headers={"X-Internal-Secret": settings.SECRET_TOKEN}
                )
                assert response.status_code == 200
                data = response.json()
                assert data["status"] == "COMPLETED"
                assert data["diarization_status"] == "NOT_REQUESTED"
                assert data["speaker_count"] == 0
                mock_diar.assert_not_called()
