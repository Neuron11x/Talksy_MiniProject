import logging
import os
import sys
from contextlib import asynccontextmanager
from typing import Optional

from fastapi import FastAPI, Header, HTTPException, Depends, status

from app.config import settings
from app.schemas import (
    TranscribeRequest,
    TranscribeResponse,
    TranscriptSegmentResponse,
    DiarizeRequest,
    DiarizeResponse,
    HealthResponse
)
from app.media_processor import extract_audio_to_wav, cleanup_file
from app.transcription_engine import get_engine_status, transcribe_audio_file
from app.diarization_engine import diarize_audio_file
from app.speaker_alignment import align_segments_with_speakers

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    handlers=[logging.StreamHandler(sys.stdout)]
)
logger = logging.getLogger("talksy_transcriber")

@asynccontextmanager
async def lifespan(app: FastAPI):
    logger.info(f"Starting Talksy Transcription Worker on {settings.HOST}:{settings.PORT}")
    yield
    logger.info("Shutting down Talksy Transcription Worker...")

app = FastAPI(
    title="Talksy Internal Transcription Worker",
    version="1.0.0",
    lifespan=lifespan
)

def verify_internal_secret(x_internal_secret: Optional[str] = Header(None, alias="X-Internal-Secret")):
    if not x_internal_secret or x_internal_secret != settings.SECRET_TOKEN:
        logger.warning("Rejected unauthorized internal worker request: invalid or missing X-Internal-Secret")
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing internal secret header"
        )

@app.get("/internal/health", response_model=HealthResponse)
def health_check(auth: None = Depends(verify_internal_secret)):
    status_info = get_engine_status()
    status_info["diarization_enabled"] = settings.ENABLE_DIARIZATION
    status_info["diarization_model"] = settings.DIARIZATION_MODEL
    return HealthResponse(**status_info)

@app.post("/internal/transcribe", response_model=TranscribeResponse)
def transcribe(
    request: TranscribeRequest,
    auth: None = Depends(verify_internal_secret)
):
    media_path = request.media_path
    if not os.path.isfile(media_path):
        logger.error(f"Media file not found at: {media_path}")
        return TranscribeResponse(
            status="FAILED",
            model_name=request.model_name or settings.MODEL_NAME,
            error_code="FILE_NOT_FOUND",
            error_message=f"Media file not found at path: {media_path}"
        )

    wav_path = None
    try:
        # Extract audio to 16kHz mono WAV
        wav_path, extracted_duration = extract_audio_to_wav(media_path, settings.TEMP_DIR)

        # Transcribe audio
        result = transcribe_audio_file(
            wav_path=wav_path,
            model_name=request.model_name or settings.MODEL_NAME,
            language=request.language,
            vad_filter=request.vad_filter
        )

        # Fallback to ffprobe duration if whisper didn't supply it
        if result.get("duration_seconds") is None and extracted_duration is not None:
            result["duration_seconds"] = round(extracted_duration, 3)

        # Run speaker diarization if requested and ASR succeeded
        if result.get("status") == "COMPLETED":
            if request.enable_diarization and settings.ENABLE_DIARIZATION:
                diar_res = diarize_audio_file(wav_path=wav_path)
                result["diarization_status"] = diar_res.status
                result["speaker_count"] = diar_res.speaker_count
                result["diarization_device"] = diar_res.device
                result["diarization_error_message"] = diar_res.error_message or diar_res.error_code
                if diar_res.status == "COMPLETED" and diar_res.speakers:
                    # Convert segments to plain dicts for alignment (supports both
                    # Pydantic TranscriptSegmentResponse objects and plain dicts)
                    raw_segs = result.get("segments", [])
                    seg_dicts = [
                        s.model_dump() if hasattr(s, "model_dump") else dict(s)
                        for s in raw_segs
                    ]
                    aligned = align_segments_with_speakers(seg_dicts, diar_res.speakers)
                    # Rebuild Pydantic objects from aligned dicts
                    result["segments"] = [TranscriptSegmentResponse(**d) for d in aligned]
            else:
                result["diarization_status"] = "NOT_REQUESTED"
                result["speaker_count"] = 0

        return TranscribeResponse(**result)

    except RuntimeError as re:
        logger.error(f"Audio processing or transcription runtime error: {re}")
        return TranscribeResponse(
            status="FAILED",
            model_name=request.model_name or settings.MODEL_NAME,
            error_code="EXTRACTION_OR_INFERENCE_ERROR",
            error_message=str(re)
        )
    except Exception as e:
        logger.error(f"Unexpected transcription error: {e}", exc_info=True)
        return TranscribeResponse(
            status="FAILED",
            model_name=request.model_name or settings.MODEL_NAME,
            error_code="INTERNAL_ERROR",
            error_message=f"Transcription worker error: {str(e)}"
        )
    finally:
        if wav_path:
            cleanup_file(wav_path)

@app.post("/internal/diarize", response_model=DiarizeResponse)
def diarize(
    request: DiarizeRequest,
    auth: None = Depends(verify_internal_secret)
):
    media_path = request.media_path
    if not os.path.isfile(media_path):
        logger.error(f"Media file not found at: {media_path}")
        return DiarizeResponse(
            status="FAILED",
            model_name=request.model_name or settings.DIARIZATION_MODEL,
            error_code="FILE_NOT_FOUND",
            error_message=f"Media file not found at path: {media_path}"
        )

    wav_path = None
    try:
        wav_path, _ = extract_audio_to_wav(media_path, settings.TEMP_DIR)
        result = diarize_audio_file(
            wav_path=wav_path,
            model_name=request.model_name or settings.DIARIZATION_MODEL
        )
        return DiarizeResponse(
            status=result.status,
            model_name=result.model_name,
            device=result.device,
            speaker_count=result.speaker_count,
            speakers=result.speakers,
            error_code=result.error_code,
            error_message=result.error_message
        )
    except Exception as e:
        logger.error(f"Diarization worker error: {e}", exc_info=True)
        return DiarizeResponse(
            status="FAILED",
            model_name=request.model_name or settings.DIARIZATION_MODEL,
            error_code="INTERNAL_ERROR",
            error_message=f"Diarization worker error: {str(e)}"
        )
    finally:
        if wav_path:
            cleanup_file(wav_path)
