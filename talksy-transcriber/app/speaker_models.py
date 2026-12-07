from typing import List, Optional
from pydantic import BaseModel, Field

class SpeakerTurn(BaseModel):
    speaker_label: str = Field(..., description="Anonymous speaker identifier, e.g. SPEAKER_00")
    start_time: float = Field(..., description="Turn start time in seconds")
    end_time: float = Field(..., description="Turn end time in seconds")

class DiarizationResult(BaseModel):
    status: str = Field(..., description="Diarization status: COMPLETED, FAILED, or NOT_REQUESTED")
    model_name: str = Field(..., description="Pyannote diarization model identifier")
    device: str = Field("cpu", description="Execution device: cuda or cpu")
    speaker_count: int = Field(0, description="Total unique speakers detected")
    speakers: List[SpeakerTurn] = Field(default_factory=list, description="Chronological speaker turns")
    error_code: Optional[str] = None
    error_message: Optional[str] = None

