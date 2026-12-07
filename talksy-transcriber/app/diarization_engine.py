import logging
import os
import sys
import threading
from typing import Optional, List

from app.config import settings
from app.speaker_models import SpeakerTurn, DiarizationResult

logger = logging.getLogger("talksy_transcriber.diarization")

# ---------------------------------------------------------------------------
# Windows: register FFmpeg shared-build DLL directory so torchcodec can load
# avcodec/avformat/avutil DLLs that pyannote.audio 4.x requires.
# Primary source: FFMPEG_SHARED_BIN env var (set in .env).
# Fallback: auto-detected path from winget BtbN shared install.
# ---------------------------------------------------------------------------
_FFMPEG_SHARED_BIN_FALLBACK = (
    r"C:\Users\User''\AppData\Local\Microsoft\WinGet\Packages"
    r"\BtbN.FFmpeg.GPL.Shared.8.1_Microsoft.Winget.Source_8wekyb3d8bbwe"
    r"\ffmpeg-n8.1.3-9-g29e619e767-win64-gpl-shared-8.1\bin"
)

def _register_ffmpeg_dlls() -> None:
    """Register FFmpeg shared DLLs on Windows for torchcodec (pyannote 4.x)."""
    if sys.platform != "win32":
        return
    dll_dir = (
        os.environ.get("FFMPEG_SHARED_BIN")
        or _FFMPEG_SHARED_BIN_FALLBACK
    )
    if dll_dir and os.path.isdir(dll_dir):
        try:
            os.add_dll_directory(dll_dir)
            logger.info(f"Registered FFmpeg shared DLL directory: {dll_dir}")
        except Exception as exc:
            logger.warning(f"Could not register FFmpeg DLL directory '{dll_dir}': {exc}")

_register_ffmpeg_dlls()

_diarization_lock = threading.Lock()
_cached_pipeline = None
_cached_pipeline_name = None

def get_diarization_device(preferred_device: str = "auto") -> str:
    """
    Determines whether diarization should run on 'cuda' or 'cpu'.
    """
    import torch
    
    pref = (preferred_device or settings.DIARIZATION_DEVICE or "auto").lower()
    if pref == "cpu":
        return "cpu"
    if pref == "cuda":
        if torch.cuda.is_available():
            return "cuda"
        logger.warning("CUDA requested for diarization but torch.cuda.is_available() is False; falling back to cpu")
        return "cpu"
    
    # auto
    if torch.cuda.is_available():
        return "cuda"
    return "cpu"

def load_diarization_pipeline(
    model_name: Optional[str] = None,
    hf_token: Optional[str] = None,
    device: Optional[str] = None
):
    """
    Loads and caches the Pyannote speaker diarization pipeline.
    """
    global _cached_pipeline, _cached_pipeline_name
    from pyannote.audio import Pipeline
    import torch

    target_model = model_name or settings.DIARIZATION_MODEL
    token = hf_token or settings.HUGGINGFACE_TOKEN
    target_device = get_diarization_device(device)

    if _cached_pipeline is not None and _cached_pipeline_name == target_model:
        return _cached_pipeline, target_device

    logger.info(f"Loading diarization pipeline: {target_model} on device: {target_device}")
    
    kwargs = {}
    if token:
        kwargs["token"] = token
    
    try:
        pipeline = Pipeline.from_pretrained(target_model, **kwargs)
    except TypeError:
        # Fallback for older huggingface_hub parameter name
        kwargs.pop("token", None)
        if token:
            kwargs["use_auth_token"] = token
        pipeline = Pipeline.from_pretrained(target_model, **kwargs)

    if pipeline is None:
        raise RuntimeError(
            f"Failed to load diarization pipeline '{target_model}'. Check Hugging Face token permissions."
        )

    pipeline.to(torch.device(target_device))
    _cached_pipeline = pipeline
    _cached_pipeline_name = target_model
    logger.info(f"Successfully loaded diarization pipeline: {target_model} on {target_device}")
    return pipeline, target_device

def diarize_audio_file(
    wav_path: str,
    model_name: Optional[str] = None,
    hf_token: Optional[str] = None,
    device: Optional[str] = None
) -> DiarizationResult:
    """
    Runs speaker diarization on a 16kHz mono WAV file.
    Enforces serialized execution via threading lock to protect GPU/CPU memory.
    """
    target_model = model_name or settings.DIARIZATION_MODEL
    token = hf_token or settings.HUGGINGFACE_TOKEN
    
    if not os.path.isfile(wav_path):
        return DiarizationResult(
            status="FAILED",
            model_name=target_model,
            device="unknown",
            speaker_count=0,
            speakers=[],
            error_code="FILE_NOT_FOUND",
            error_message=f"Audio file not found at: {wav_path}"
        )

    with _diarization_lock:
        try:
            # Check for Hugging Face token if not locally cached
            if not token:
                # Check if model might already be cached
                from huggingface_hub import try_to_load_from_cache
                # Check config.yaml in cache for the repo
                cached_file = try_to_load_from_cache(target_model, "config.yaml")
                if cached_file is None:
                    logger.warning(
                        "Hugging Face token not provided and diarization model is not in local cache."
                    )
                    return DiarizationResult(
                        status="SKIPPED",
                        model_name=target_model,
                        device="unknown",
                        speaker_count=0,
                        speakers=[],
                        error_code="BLOCKED_NO_TOKEN",
                        error_message=(
                            "Hugging Face access token is required to download pyannote/speaker-diarization-community-1. "
                            "Please set HUGGINGFACE_TOKEN in the environment or configuration."
                        )
                    )

            pipeline, execution_device = load_diarization_pipeline(
                model_name=target_model,
                hf_token=token,
                device=device
            )

            logger.info(f"Running speaker diarization on: {wav_path}")
            raw_output = pipeline(wav_path)

            # pyannote 4.x Community-1 returns a DiarizeOutput dataclass.
            # The standard Annotation (with itertracks) is in .exclusive_speaker_diarization.
            # Older pipelines (3.x) return the Annotation directly — handle both.
            if hasattr(raw_output, "exclusive_speaker_diarization"):
                diarization = raw_output.exclusive_speaker_diarization
                logger.debug("Using DiarizeOutput.exclusive_speaker_diarization")
            elif hasattr(raw_output, "itertracks"):
                diarization = raw_output
            else:
                raise RuntimeError(
                    f"Unexpected diarization output type: {type(raw_output)}. "
                    f"Available attributes: {[a for a in dir(raw_output) if not a.startswith('_')]}"
                )

            speaker_turns: List[SpeakerTurn] = []
            distinct_speakers = set()

            for turn, _, speaker in diarization.itertracks(yield_label=True):
                s_label = str(speaker)
                distinct_speakers.add(s_label)
                speaker_turns.append(SpeakerTurn(
                    speaker_label=s_label,
                    start_time=round(float(turn.start), 3),
                    end_time=round(float(turn.end), 3)
                ))

            logger.info(
                f"Diarization completed: {len(distinct_speakers)} distinct speakers, "
                f"{len(speaker_turns)} turns identified."
            )

            return DiarizationResult(
                status="COMPLETED",
                model_name=target_model,
                device=execution_device,
                speaker_count=len(distinct_speakers),
                speakers=speaker_turns
            )

        except Exception as e:
            logger.error(f"Diarization error during processing: {e}", exc_info=True)
            err_msg = str(e)
            err_code = "DIARIZATION_INFERENCE_ERROR"
            is_auth_error = (
                "gated repo" in err_msg.lower()
                or "401" in err_msg
                or "unauthorized" in err_msg.lower()
                or "access token" in err_msg.lower()
            )
            if is_auth_error:
                err_code = "BLOCKED_NO_TOKEN"

            # Configuration gaps (no token / repo access) are not processing errors — use SKIPPED
            final_status = "SKIPPED" if err_code == "BLOCKED_NO_TOKEN" else "FAILED"

            return DiarizationResult(
                status=final_status,
                model_name=target_model,
                device="unknown",
                speaker_count=0,
                speakers=[],
                error_code=err_code,
                error_message=f"Diarization processing error: {err_msg}"
            )

