import os
import subprocess
import pytest
from app.transcription_engine import get_engine_status, transcribe_audio_file, load_model

def create_synthetic_wav(path: str, duration: float = 2.0):
    cmd = [
        "ffmpeg", "-y",
        "-f", "lavfi",
        "-i", f"sine=frequency=440:duration={duration}",
        "-ar", "16000",
        "-ac", "1",
        path
    ]
    subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True)

def test_engine_status():
    status = get_engine_status()
    assert status["status"] == "UP"
    assert status["device"] in ("cuda", "cpu")
    assert status["model"] == "small"

def test_load_model_cpu():
    model_cpu = load_model(model_name="small", target_device="cpu")
    assert model_cpu is not None
    status = get_engine_status()
    assert status["device"] == "cpu"
    assert status["compute_type"] == "int8"

def test_load_model_cuda():
    model_cuda = load_model(model_name="small", target_device="cuda", target_compute_type="int8_float16")
    assert model_cuda is not None
    status = get_engine_status()
    assert status["device"] == "cuda"
    assert status["compute_type"] == "int8_float16"

def test_device_switching_state_preservation(tmp_path):
    wav_path = os.path.join(tmp_path, "switch_test.wav")
    create_synthetic_wav(wav_path, duration=1.0)

    # 1. Transcribe on CPU
    cpu_res = transcribe_audio_file(wav_path, target_device="cpu")
    assert cpu_res["status"] == "COMPLETED"
    assert cpu_res["processing_device"] == "cpu"
    assert cpu_res["compute_type"] == "int8"

    # 2. Transcribe on CUDA
    cuda_res = transcribe_audio_file(wav_path, target_device="cuda", target_compute_type="int8_float16")
    assert cuda_res["status"] == "COMPLETED"
    assert cuda_res["processing_device"] == "cuda"
    assert cuda_res["compute_type"] == "int8_float16"

    # 3. Transcribe again on CPU - state not corrupted
    cpu_res_2 = transcribe_audio_file(wav_path, target_device="cpu")
    assert cpu_res_2["status"] == "COMPLETED"
    assert cpu_res_2["processing_device"] == "cpu"
    assert cpu_res_2["compute_type"] == "int8"

def test_transcribe_audio_synthetic(tmp_path):
    test_wav = os.path.join(tmp_path, "sample.wav")
    create_synthetic_wav(test_wav, duration=2.0)

    result = transcribe_audio_file(test_wav, model_name="small", target_device="auto")
    assert result["status"] == "COMPLETED"
    assert result["processing_device"] in ("cuda", "cpu")
    assert "segments" in result
    assert "raw_text" in result
