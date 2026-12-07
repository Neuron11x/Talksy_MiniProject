from typing import List, Optional
from pydantic import BaseModel, Field

from app.speaker_models import SpeakerTurn

class TranscribeRequest(BaseModel):
    media_path: str = Field(..., description="Absolute path to audio or video file on the server")
    language: Optional[str] = Field(None, description="Language code (e.g., 'en', 'es', 'fr') or None for auto-detection")
    vad_filter: bool = Field(True, description="Enable Voice Activity Detection to filter out silence")
    model_name: Optional[str] = Field("small", description="faster-whisper model name to use")
    enable_diarization: bool = Field(True, description="Enable speaker diarization via pyannote.audio")

class TranscriptSegmentResponse(BaseModel):
    sequence_order: int
    speaker_label: Optional[str] = None
    speaker_confidence: Optional[float] = None
    speaker_label_source: Optional[str] = None
    start_time: str
    end_time: str
    content: str

class TranscribeResponse(BaseModel):
    status: str
    model_name: str
    processing_device: Optional[str] = None
    compute_type: Optional[str] = None
    detected_language: Optional[str] = None
    language_probability: Optional[float] = None
    duration_seconds: Optional[float] = None
    segments: List[TranscriptSegmentResponse] = []
    raw_text: str = ""
    diarization_status: Optional[str] = "NOT_REQUESTED"
    speaker_count: Optional[int] = 0
    diarization_device: Optional[str] = None
    diarization_error_message: Optional[str] = None
    error_code: Optional[str] = None
    error_message: Optional[str] = None

class DiarizeRequest(BaseModel):
    media_path: str = Field(..., description="Absolute path to audio or video file on the server")
    model_name: Optional[str] = Field(None, description="Pyannote diarization model identifier")

class DiarizeResponse(BaseModel):
    status: str
    model_name: str
    device: Optional[str] = None
    speaker_count: int = 0
    speakers: List[SpeakerTurn] = []
    error_code: Optional[str] = None
    error_message: Optional[str] = None

class HealthResponse(BaseModel):
    status: str
    device: str
    compute_type: str
    model: str
    gpu_name: Optional[str] = None
    free_vram_mb: Optional[int] = None
    diarization_enabled: bool = True
    diarization_model: Optional[str] = None
