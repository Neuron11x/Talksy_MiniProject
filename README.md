# Talksy

**Talksy** is an intelligent real-time chat and collaboration platform that transforms conversations into actionable insights — automatically detecting tasks, deadlines, meetings, decisions, and important messages from both live chat and uploaded meeting recordings.

---

## Architecture

Talksy is a three-tier application:

```
┌─────────────────────┐     HTTP/WS     ┌─────────────────────────┐     JDBC      ┌───────────────┐
│  React 19 + Vite 8  │◄───────────────►│ Java 21 + Spring Boot   │◄─────────────►│   MySQL 8     │
│  (port 5173/5174)   │                 │ 3.5.16   (port 8080)    │               │  (port 3306)  │
└─────────────────────┘                 └────────────┬────────────┘               └───────────────┘
                                                     │ HTTP/1.1 (internal)
                                                     ▼
                                        ┌────────────────────────┐
                                        │ Python 3.12 + FastAPI  │
                                        │  Transcription Worker  │
                                        │      (port 8085)       │
                                        │  faster-whisper CUDA   │
                                        │  pyannote CPU          │
                                        └────────────────────────┘
```

**Data ownership:** Spring Boot is the sole owner of durable application data. MySQL is the source of truth. The Python worker is a stateless inference service — it never persists data directly.

---

## Technology Stack

| Layer | Technology |
|---|---|
| Frontend | React 19, Vite 8, React Router v7, JavaScript |
| Backend | Java 21, Spring Boot 3.5.16, Spring Security, Spring WebSocket (STOMP) |
| Database | MySQL 8, Spring Data JPA / Hibernate, Flyway migrations |
| Auth | JWT access tokens + rotating refresh tokens, CSRF (SameSite cookie) |
| AI Worker | Python 3.12, FastAPI, faster-whisper 1.2.1, CTranslate2 4.8.5 |
| Speech-to-Text | faster-whisper (Whisper `small` model, CUDA `int8_float16`) |
| Diarization | pyannote.audio 4.0.7, Community-1 model, CPU inference |
| Real-time | WebSocket with STOMP protocol |
| Build tools | Maven (backend), npm / Vite (frontend), pip / venv (worker) |
| Testing | JUnit 5 + Mockito (Java), pytest (Python) |

---

## Core Features

1. **Secure authentication** — Registration, login, JWT access tokens, rotating refresh tokens, CSRF protection.
2. **Workspaces** — Multi-user workspaces with role-based membership (OWNER, MEMBER).
3. **Real-time messaging** — Channel (group) and direct messages over WebSocket/STOMP. Typing indicators, read receipts, online presence.
4. **Groups** — Named groups within workspaces for sub-team messaging.
5. **Tasks & Reminders** — Task tracking with PENDING/COMPLETED states; reminder scheduling.
6. **Notifications** — In-app notification centre for mentions, assignments, and system events.
7. **Meeting transcription** — Upload audio/video; automatic speech-to-text via faster-whisper on RTX 4050 GPU (CUDA).
8. **Speaker diarization** — Multi-speaker attribution using pyannote Community-1; participant mapping UI.
9. **Conversation insights** — AI-extracted tasks, deadlines, meetings, decisions, and important messages from chat history and transcripts.
10. **Source traceability** — Every insight links back to the exact transcript segment or chat message that produced it.

---

## Prerequisites

| Requirement | Version | Notes |
|---|---|---|
| Java JDK | 21 | Set `JAVA_HOME` |
| MySQL | 8.0 | Running on port 3306 |
| Node.js | 18+ | For frontend |
| Python | 3.12 | For AI worker |
| FFmpeg + FFprobe | Any recent | Must be on `PATH` |
| NVIDIA GPU (optional) | RTX 4050 or better | CUDA for Whisper; pyannote always uses CPU |

---

## Configuration

### Backend (`talksy-backend/`)

The backend reads from environment variables. **Never commit real secrets.**

```bash
# Required
DB_PASSWORD=<mysql-root-password>
JWT_SECRET=<64-byte-base64-encoded-secret>

# Optional (have defaults in application.yml)
DB_URL=jdbc:mysql://localhost:3306/talksy_db
DB_USERNAME=root
TRANSCRIPTION_WORKER_URL=http://127.0.0.1:8085
TRANSCRIPTION_WORKER_SECRET=<shared-secret-matching-worker-env>
```

### AI Worker (`talksy-transcriber/`)

Copy `.env.example` to `.env` and fill in:

```
INTERNAL_SECRET=<shared-secret-matching-backend-config>
HF_HOME=<path-to-huggingface-cache>   # optional; defaults to ~/.cache/huggingface
```

The pyannote Community-1 model must be cached locally (no Hugging Face token required after initial download).

---

## Startup Order

> Always start services in this order: MySQL → Spring Boot → Python Worker → Frontend

### 1. MySQL

```bash
# Windows — start the service
Start-Service MySQL80
```

### 2. Spring Boot Backend

```powershell
$env:JAVA_HOME = "D:\Java Jdk"
$env:DB_PASSWORD = "MYSQL"
$env:JWT_SECRET = "<your-jwt-secret>"
cd talksy-backend
.\mvnw.cmd spring-boot:run
# Starts on http://localhost:8080
```

Verify: `GET http://localhost:8080/api/health` → `{"status":"UP","database":"UP"}`

### 3. Python AI Worker

```powershell
cd talksy-transcriber
.\venv\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8085
```

Verify: `GET http://localhost:8085/internal/health` (requires `X-Internal-Secret` header) → `{"status":"UP","device":"cuda",...}`

### 4. React Frontend

```bash
cd talksy-app
npm run dev
# Starts on http://localhost:5173 (or 5174 if port is busy)
```

---

## Running Tests

### Java (backend)

```powershell
$env:JAVA_HOME = "D:\Java Jdk"
$env:DB_PASSWORD = "MYSQL"
$env:JWT_SECRET = "<your-jwt-secret>"
cd talksy-backend
.\mvnw.cmd test
# Result: 329 passed, 0 failed, 4 skipped
```

### Python (AI worker)

```powershell
cd talksy-transcriber
.\venv\Scripts\python.exe -m pytest tests/ -v
# Result: 32 passed, 0 failed
```

### Frontend lint + build

```bash
cd talksy-app
npm run lint    # 0 errors
npm run build   # Production build success
```

---

## Project Structure

```
MiniProject 2026/
├── talksy-app/              # React 19 + Vite 8 frontend
│   ├── src/
│   │   ├── pages/           # Route-level page components
│   │   ├── components/      # Shared UI components
│   │   ├── context/         # Auth, workspace, socket contexts
│   │   └── services/        # API client utilities
│   └── package.json
├── talksy-backend/          # Java 21 + Spring Boot 3.5.16 backend
│   ├── src/main/java/com/talksy/
│   │   ├── controller/      # REST controllers
│   │   ├── service/         # Business logic (incl. intelligence/)
│   │   ├── entity/          # JPA entities
│   │   ├── repository/      # Spring Data repositories
│   │   └── security/        # JWT, CSRF, SecurityConfig
│   ├── src/main/resources/db/migration/   # Flyway SQL migrations (V1–V8)
│   └── pom.xml
└── talksy-transcriber/      # Python 3.12 + FastAPI AI worker
    ├── app/
    │   ├── main.py          # FastAPI app, /internal/transcribe, /internal/diarize
    │   ├── transcription.py # faster-whisper inference
    │   ├── diarization.py   # pyannote inference
    │   └── speaker_alignment.py  # Whisper↔pyannote segment alignment
    ├── tests/               # pytest suite (32 tests)
    └── requirements.txt
```

---

## Known Limitations

- **GPU diarization not verified.** pyannote runs on CPU only in the current setup. Whisper runs on CUDA (GPU).
- **pyannote cache validation.** On first launch, pyannote performs HF cache validation HEAD requests (~8 s overhead on cold start). Subsequent runs are faster.
- **`speaker_confidence` field.** The value stored per transcript segment is the *temporal alignment ratio* (overlap between the Whisper segment and the winning pyannote speaker turn). It is **not** a speaker identity probability score.
- **Single-workspace demo.** The application is tested with a single-workspace, two-user setup. Multi-workspace flows have not been fully tested.

