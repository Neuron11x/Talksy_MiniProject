# Talksy Internal Transcription & Speaker Diarization Worker

A standalone, local, private speech-to-text and speaker-diarization service powered by **faster-whisper**, **CTranslate2**, and **pyannote.audio**.

## Capabilities

- **Automatic Speech Recognition**: Uses `faster-whisper` with the multilingual `small` model.
- **Speaker Diarization**: Uses `pyannote.audio` (community model `pyannote/speaker-diarization-community-1`, CC BY 4.0; pyannote.audio MIT license) for local multi-speaker turn detection (`SPEAKER_00`, `SPEAKER_01`, etc.).
- **Temporal Alignment**: Aligns Whisper transcription segments with Pyannote speaker turns using temporal overlap with a dominant speaker $\ge 50\%$ threshold, assigning `speaker_confidence` scores.
- **Hardware Acceleration**: Optimized for NVIDIA RTX 4050 Laptop GPU (6 GB VRAM) running CUDA 12 (`int8_float16` compute type for Whisper, CUDA PyTorch for Pyannote).
- **Graceful Degradation**:
  - Automatically falls back to CPU if GPU acceleration or CUDA memory is unavailable.
  - If `HUGGINGFACE_TOKEN` is not configured and the diarization model is not cached, the worker reports `BLOCKED_NO_TOKEN` without failing the underlying transcription.
  - Transcription text and extracted intelligence are always safely preserved even if diarization fails.
- **Strict GPU Verification Mode**: Set `TRANSCRIBER_DEVICE=cuda` to strictly require CUDA and fail-fast without silent fallback.
- **Media Preprocessing**: Extracts and standardizes audio from audio (`.mp3`, `.wav`, `.m4a`, etc.) and video (`.mp4`, `.mov`, etc.) to 16kHz mono 16-bit PCM WAV using FFmpeg.
- **Millisecond Timestamping**: Emits discrete segments with millisecond timestamps (`HH:MM:SS.mmm`).
- **Voice Activity Detection**: Built-in Silero VAD filtering to strip silence and noise.
- **Private Loopback API**: Bound strictly to `127.0.0.1:8085` and protected by `X-Internal-Secret`.

## Hardware & Environment Specifications

- **OS**: Windows 11 (x64)
- **Python**: 3.12.10
- **PyTorch**: 2.6.0+cu124
- **Pyannote.audio**: 4.0.7
- **NVIDIA GPU**: NVIDIA GeForce RTX 4050 Laptop GPU (6,141 MiB VRAM)
- **Driver Version**: 581.86 (CUDA 13.0 / 12.x driver runtime)
- **CUDA 12 Runtime**: Isolated inside virtual environment via official packages:
  - `nvidia-cublas-cu12` (12.9.2.10)
  - `nvidia-cudnn-cu12` (9.28.1.4)
  - `nvidia-cuda-nvrtc-cu12` (12.9.86)
- **CTranslate2**: 4.8.5
- **PyAV**: 14.2.0
- **FFmpeg / FFprobe**: 8.1.1

## Speaker Diarization Setup

Pyannote models are hosted on Hugging Face. The community model `pyannote/speaker-diarization-community-1` is governed by the CC BY 4.0 license.

To enable diarization:
1. Accept the model conditions on Hugging Face:
   - https://huggingface.co/pyannote/speaker-diarization-community-1
2. Create a Hugging Face user access token (Read permissions) at https://huggingface.co/settings/tokens.
3. Add the token to `talksy-transcriber/.env` or system environment:
   ```env
   HUGGINGFACE_TOKEN=hf_your_personal_token_here
   ENABLE_DIARIZATION=true
   ```
4. If `HUGGINGFACE_TOKEN` is unset and the model is not already downloaded in local Hugging Face cache, the worker cleanly returns status `SKIPPED` with code `BLOCKED_NO_TOKEN` without disrupting transcription.

## Endpoints

### 1. Health Check
`GET /internal/health`
- **Header**: `X-Internal-Secret: <token>`
- **Response**:
  ```json
  {
    "status": "UP",
    "device": "cuda",
    "compute_type": "int8_float16",
    "model": "small",
    "gpu_name": "NVIDIA GeForce RTX 4050 Laptop GPU",
    "free_vram_mb": 5521,
    "diarization_enabled": true,
    "diarization_device": "cuda"
  }
  ```

### 2. Transcribe Media (with Optional Diarization)
`POST /internal/transcribe`
- **Header**: `X-Internal-Secret: <token>`
- **Body**:
  ```json
  {
    "media_path": "C:\\path\\to\\recording.mp4",
    "language": "en",
    "vad_filter": true,
    "model_name": "small",
    "enable_diarization": true
  }
  ```
- **Response**: Includes `segments` with `speaker_label`, `speaker_confidence`, `speaker_label_source`, plus `diarization_status`, `speaker_count`, and `diarization_error`.

### 3. Diarize Audio File (Standalone / Retry)
`POST /internal/diarize`
- **Header**: `X-Internal-Secret: <token>`
- **Body**:
  ```json
  {
    "audio_path": "C:\\path\\to\\recording.wav",
    "num_speakers": null,
    "min_speakers": null,
    "max_speakers": null
  }
  ```
- **Response**:
  ```json
  {
    "status": "COMPLETED",
    "speaker_count": 2,
    "turns": [
      { "speaker": "SPEAKER_00", "start": 0.0, "end": 4.5 },
      { "speaker": "SPEAKER_01", "start": 4.8, "end": 9.2 }
    ]
  }
  ```

## Running the Worker

```powershell
# 1. Setup isolated venv and install dependencies
.\setup.ps1

# 2. Run unit and integration tests (23 tests)
.\venv\Scripts\python.exe -m pytest tests -v

# 3. Start worker on 127.0.0.1:8085
.\run.ps1
```
