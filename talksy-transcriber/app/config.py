import os
import sys
from typing import Optional
from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    HOST: str = "127.0.0.1"
    PORT: int = 8085
    SECRET_TOKEN: str = "talksy-internal-transcription-secret"
    
    # ASR settings
    MODEL_NAME: str = "small"
    DEVICE: str = Field(
        default_factory=lambda: os.environ.get("TRANSCRIBER_DEVICE", os.environ.get("DEVICE", "auto")).lower()
    )          # "auto", "cuda", "cpu"
    COMPUTE_TYPE: str = Field(
        default_factory=lambda: os.environ.get("TRANSCRIBER_COMPUTE_TYPE", os.environ.get("COMPUTE_TYPE", "auto")).lower()
    )    # "auto", "float16", "int8_float16", "int8"
    VAD_FILTER: bool = True
    BEAM_SIZE: int = 5

    # Speaker Diarization settings
    ENABLE_DIARIZATION: bool = True
    DIARIZATION_MODEL: str = "pyannote/speaker-diarization-community-1"
    DIARIZATION_DEVICE: str = Field(
        default_factory=lambda: os.environ.get("DIARIZATION_DEVICE", "auto").lower()
    )          # "auto", "cuda", "cpu"
    HUGGINGFACE_TOKEN: Optional[str] = Field(
        default_factory=lambda: os.environ.get("HUGGINGFACE_TOKEN", os.environ.get("HF_TOKEN", None))
    )
    # Windows: path to FFmpeg shared-build bin/ directory containing avcodec/avformat DLLs
    # Required by pyannote.audio 4.x (torchcodec dependency) on Windows.
    # Leave blank on Linux/macOS (torchcodec finds system FFmpeg automatically).
    FFMPEG_SHARED_BIN: Optional[str] = Field(
        default_factory=lambda: os.environ.get("FFMPEG_SHARED_BIN", None)
    )

    TEMP_DIR: str = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "tmp")

    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

settings = Settings()

# Ensure temp directory exists
os.makedirs(settings.TEMP_DIR, exist_ok=True)
os.environ["MPLCONFIGDIR"] = os.path.join(settings.TEMP_DIR, "matplotlib")
os.makedirs(os.environ["MPLCONFIGDIR"], exist_ok=True)
