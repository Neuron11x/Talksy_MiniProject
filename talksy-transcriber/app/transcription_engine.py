import logging
import os
import subprocess
import sys
from typing import Optional, Tuple, Dict, Any, List

# Register isolated NVIDIA CUDA/cuDNN DLL directories on Windows
if sys.platform == "win32":
    site_packages = os.path.join(sys.prefix, "Lib", "site-packages")
    nvidia_dir = os.path.join(site_packages, "nvidia")
    if os.path.isdir(nvidia_dir):
        for sub in os.listdir(nvidia_dir):
            bin_dir = os.path.join(nvidia_dir, sub, "bin")
            if os.path.isdir(bin_dir):
                try:
                    os.add_dll_directory(bin_dir)
                except Exception:
                    pass
                if bin_dir not in os.environ.get("PATH", ""):
                    os.environ["PATH"] = bin_dir + os.pathsep + os.environ.get("PATH", "")

from app.config import settings
from app.media_processor import format_timestamp
from app.schemas import TranscriptSegmentResponse

logger = logging.getLogger("transcription_engine")

# Global singleton cache for loaded models: key = (model_name, device, compute_type)
_MODEL_CACHE: Dict[str, Any] = {}
_ACTIVE_DEVICE: str = "cpu"
_ACTIVE_COMPUTE_TYPE: str = "int8"
_ACTIVE_MODEL_NAME: str = "small"

def get_gpu_info() -> Tuple[Optional[str], Optional[int]]:
    """Queries nvidia-smi for GPU name and available VRAM in MiB."""
    try:
        cmd = [
            "nvidia-smi",
            "--query-gpu=name,memory.free",
            "--format=csv,noheader,nounits"
        ]
        result = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, check=True)
        line = result.stdout.strip().split("\n")[0]
        parts = [p.strip() for p in line.split(",")]
        gpu_name = parts[0] if len(parts) > 0 else None
        free_vram = int(parts[1]) if len(parts) > 1 else None
        return gpu_name, free_vram
    except Exception as e:
        logger.debug(f"GPU info query unavailable: {e}")
        return None, None

def load_model(
    model_name: str = "small",
    target_device: Optional[str] = None,
    target_compute_type: Optional[str] = None
) -> Any:
    """
    Loads faster-whisper WhisperModel with automatic CUDA detection and graceful CPU fallback.
    - When target_device or settings.DEVICE is 'cuda': strictly loads on CUDA, raising RuntimeError on failure.
    - When target_device or settings.DEVICE is 'auto': attempts CUDA (int8_float16), falling back to CPU (int8) if unavailable.
    - When target_device or settings.DEVICE is 'cpu': loads on CPU (int8).
    Caches loaded models by (model_name, device, compute_type).
    """
    global _ACTIVE_DEVICE, _ACTIVE_COMPUTE_TYPE, _ACTIVE_MODEL_NAME

    from faster_whisper import WhisperModel

    requested_device = (target_device or settings.DEVICE or "auto").lower()
    requested_compute = (target_compute_type or settings.COMPUTE_TYPE or "auto").lower()

    # Determine default compute types
    cuda_compute = "int8_float16" if requested_compute == "auto" else requested_compute
    cpu_compute = "int8" if requested_compute == "auto" else requested_compute

    # 1. Explicit CUDA requested
    if requested_device == "cuda":
        cache_key = f"{model_name}_cuda_{cuda_compute}"
        if cache_key in _MODEL_CACHE:
            _ACTIVE_DEVICE = "cuda"
            _ACTIVE_COMPUTE_TYPE = cuda_compute
            _ACTIVE_MODEL_NAME = model_name
            return _MODEL_CACHE[cache_key]

        try:
            logger.info(f"Loading model '{model_name}' on CUDA (device=cuda, compute_type={cuda_compute})...")
            model = WhisperModel(model_name, device="cuda", compute_type=cuda_compute)

            # Runtime validation check
            import numpy as np
            import ctranslate2
            dummy = np.zeros((1, 80, 3000), dtype=np.float32)
            storage = ctranslate2.StorageView.from_array(dummy)
            model.model.encode(storage)

            _ACTIVE_DEVICE = "cuda"
            _ACTIVE_COMPUTE_TYPE = cuda_compute
            _ACTIVE_MODEL_NAME = model_name
            _MODEL_CACHE[cache_key] = model
            logger.info(f"Successfully verified and loaded '{model_name}' on CUDA ({cuda_compute}).")
            return model
        except Exception as e:
            logger.error(f"Explicit CUDA initialization failed: {e}")
            raise RuntimeError(f"Explicit CUDA initialization failed on device 'cuda': {e}") from e

    # 2. Auto device requested (Try CUDA first, fallback to CPU)
    if requested_device == "auto":
        cuda_cache_key = f"{model_name}_cuda_{cuda_compute}"
        if cuda_cache_key in _MODEL_CACHE:
            _ACTIVE_DEVICE = "cuda"
            _ACTIVE_COMPUTE_TYPE = cuda_compute
            _ACTIVE_MODEL_NAME = model_name
            return _MODEL_CACHE[cuda_cache_key]

        try:
            logger.info(f"Attempting CUDA initialization for '{model_name}' (compute_type={cuda_compute})...")
            model = WhisperModel(model_name, device="cuda", compute_type=cuda_compute)

            import numpy as np
            import ctranslate2
            dummy = np.zeros((1, 80, 3000), dtype=np.float32)
            storage = ctranslate2.StorageView.from_array(dummy)
            model.model.encode(storage)

            _ACTIVE_DEVICE = "cuda"
            _ACTIVE_COMPUTE_TYPE = cuda_compute
            _ACTIVE_MODEL_NAME = model_name
            _MODEL_CACHE[cuda_cache_key] = model
            logger.info(f"Successfully verified and loaded '{model_name}' on CUDA ({cuda_compute}).")
            return model
        except Exception as e:
            logger.warning(f"CUDA initialization failed ({e}). Falling back to CPU mode ({cpu_compute}).")

    # 3. CPU execution (explicit or fallback)
    cpu_cache_key = f"{model_name}_cpu_{cpu_compute}"
    if cpu_cache_key in _MODEL_CACHE:
        _ACTIVE_DEVICE = "cpu"
        _ACTIVE_COMPUTE_TYPE = cpu_compute
        _ACTIVE_MODEL_NAME = model_name
        return _MODEL_CACHE[cpu_cache_key]

    logger.info(f"Loading model '{model_name}' on CPU (device=cpu, compute_type={cpu_compute})...")
    model = WhisperModel(model_name, device="cpu", compute_type=cpu_compute)
    _ACTIVE_DEVICE = "cpu"
    _ACTIVE_COMPUTE_TYPE = cpu_compute
    _ACTIVE_MODEL_NAME = model_name
    _MODEL_CACHE[cpu_cache_key] = model
    logger.info(f"Successfully loaded '{model_name}' on CPU ({cpu_compute}).")
    return model

def get_engine_status() -> Dict[str, Any]:
    gpu_name, free_vram = get_gpu_info()
    return {
        "status": "UP",
        "device": _ACTIVE_DEVICE,
        "compute_type": _ACTIVE_COMPUTE_TYPE,
        "model": _ACTIVE_MODEL_NAME,
        "gpu_name": gpu_name,
        "free_vram_mb": free_vram
    }

def transcribe_audio_file(
    wav_path: str,
    model_name: str = "small",
    language: Optional[str] = None,
    vad_filter: bool = True,
    target_device: Optional[str] = None,
    target_compute_type: Optional[str] = None
) -> Dict[str, Any]:
    """
    Runs faster-whisper transcription on the prepared 16kHz WAV file.
    Consumes the generator to produce discrete segments with millisecond timestamps.
    """
    model = load_model(
        model_name=model_name,
        target_device=target_device,
        target_compute_type=target_compute_type
    )

    logger.info(
        f"Starting transcription on {wav_path} (model: {model_name}, device: {_ACTIVE_DEVICE}, "
        f"compute: {_ACTIVE_COMPUTE_TYPE}, language: {language}, vad: {vad_filter})"
    )

    transcribe_kwargs = {
        "vad_filter": vad_filter,
        "beam_size": settings.BEAM_SIZE,
    }
    if language and language.strip():
        transcribe_kwargs["language"] = language.strip()

    segments_generator, info = model.transcribe(wav_path, **transcribe_kwargs)

    segments: List[TranscriptSegmentResponse] = []
    text_parts: List[str] = []

    seq = 1
    for seg in segments_generator:
        content = seg.text.strip()
        if content:
            start_str = format_timestamp(seg.start)
            end_str = format_timestamp(seg.end)
            segments.append(TranscriptSegmentResponse(
                sequence_order=seq,
                speaker_label=None,
                start_time=start_str,
                end_time=end_str,
                content=content
            ))
            text_parts.append(content)
            seq += 1

    raw_text = " ".join(text_parts)

    return {
        "status": "COMPLETED",
        "model_name": model_name,
        "processing_device": _ACTIVE_DEVICE,
        "compute_type": _ACTIVE_COMPUTE_TYPE,
        "detected_language": info.language if info else "en",
        "language_probability": round(float(info.language_probability), 4) if info and info.language_probability is not None else 1.0,
        "duration_seconds": round(float(info.duration), 3) if info and info.duration is not None else None,
        "segments": segments,
        "raw_text": raw_text
    }
