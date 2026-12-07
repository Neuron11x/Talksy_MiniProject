# Talksy — Demo Guide

**Academic Submission — November 2026**

This guide walks through the complete demonstration of the Talksy application, covering startup, authentication, real-time messaging, task management, meeting transcription, and speaker-attributed AI insights.

---

## Pre-Demo Checklist

- [ ] MySQL 8 service is running
- [ ] Spring Boot backend started and healthy (`GET /api/health` returns `{"status":"UP","database":"UP"}`)
- [ ] Python AI worker started and healthy
- [ ] React frontend running (port 5173 or 5174)
- [ ] Browser open at `http://localhost:5173` (or 5174)
- [ ] A test audio/video file is available for upload (optional — existing Meeting 65 already has a transcript)

---

## Startup Order

> Always start in this exact order.

### Step 1 — MySQL

```powershell
# Windows — verify or start the MySQL service
Start-Service MySQL80
```

### Step 2 — Spring Boot Backend

```powershell
$env:JAVA_HOME = "D:\Java Jdk"
$env:DB_PASSWORD = "MYSQL"
$env:JWT_SECRET = "<your-jwt-secret>"
cd "e:\MiniProject 2026\talksy-backend"
.\mvnw.cmd spring-boot:run
```

Wait for: `Started TalksyApplication in X seconds`  
Verify: `http://localhost:8080/api/health` → `{"status":"UP","database":"UP"}`

### Step 3 — Python AI Worker

```powershell
cd "e:\MiniProject 2026\talksy-transcriber"
.\venv\Scripts\python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8085
```

Wait for: `Application startup complete`  
Worker will log: `Whisper model loaded on cuda` and `Diarization pipeline loaded`

### Step 4 — React Frontend

```powershell
cd "e:\MiniProject 2026\talksy-app"
npm run dev
```

Open browser: `http://localhost:5173`

---

## Demo Sequence

### Scene 1 — Registration & Login (2 minutes)

1. Navigate to `http://localhost:5173`
2. Click **Register** → create a new account (e.g., `demo@example.com`)
3. The app auto-creates a workspace and logs you in
4. **Show:** JWT-secured session, workspace dashboard

**Talking points:**
- Secure registration with BCrypt password hashing
- JWT access tokens (15-minute expiry) + rotating HttpOnly refresh tokens
- CSRF protection via SameSite cookies + X-XSRF-TOKEN header

---

### Scene 2 — Real-Time Messaging (3 minutes)

1. Open a second browser window (or incognito) and log in as a second user in the same workspace
2. Navigate to a channel → send messages from both windows simultaneously
3. **Show:** Messages appear in real-time without page refresh
4. Start typing in one window → **show** typing indicator in the other
5. **Show:** Online presence indicator (green dot)

**Talking points:**
- WebSocket with STOMP protocol over SockJS
- Spring WebSocket broker for message routing
- Typing indicators and read receipts
- Real-time online/offline presence

---

### Scene 3 — Task & Reminder Management (2 minutes)

1. Navigate to **Tasks** page
2. Create a new task: "Finalize the Q4 presentation by Friday"
3. Assign it to a workspace member
4. Mark it as **Completed**
5. Navigate to **Reminders** → show scheduled reminders

**Talking points:**
- Task assignment with due dates
- PENDING → COMPLETED state transitions
- Reminder notifications

---

### Scene 4 — AI Conversation Insights (2 minutes)

1. Navigate to a channel with messages
2. Click **Insights** (or the AI icon) for that channel
3. **Show:** Automatically extracted tasks, deadlines, meetings, decisions
4. Click an insight → **show** source link back to the original message

**Talking points:**
- Extractive AI pipeline runs server-side (Spring Boot service)
- Identifies: TASK, DEADLINE, MEETING, DECISION, IMPORTANT
- Every insight traces back to its source message
- No external AI API required — fully on-device logic

---

### Scene 5 — Meeting Transcription & Speaker Diarization (5 minutes)

#### Option A: Use Pre-Verified Meeting (recommended for demo stability)

1. Navigate to **Meetings** (Workspace: Verification Corp, ID 1067)
2. Log in as `verifier_test_1@talksy.local` / `ValidStrongPassword123!`
3. Open meeting **"Speaker Diarization E2E Test"** (Meeting 65)
4. **Show:** Transcript tab with 10 speaker-attributed segments

#### Option B: Upload New Audio File (live demo — takes ~40 seconds)

1. Navigate to **Meetings** → **New Meeting**
2. Upload an audio/video file (MP3, MP4, WAV — up to 500 MB)
3. Click **Transcribe**
4. Wait ~40 seconds (Whisper CUDA + pyannote CPU)
5. Transcript appears automatically

#### Speaker Mapping

1. On the transcript, click **Speaker Mapping**
2. Map "SPEAKER_00" and "SPEAKER_01" to meeting participants
3. **Show:** Transcript segments update with participant display names

**Talking points:**
- faster-whisper on RTX 4050 GPU (`int8_float16`) for speech-to-text
- pyannote Community-1 for speaker diarization (CPU)
- Speaker alignment: temporal overlap of Whisper segments with pyannote turns
- `speaker_confidence` = alignment ratio (temporal overlap), not speaker identity probability
- Two-speaker detection verified: 12 speaker turns in test audio

---

### Scene 6 — Speaker-Attributed Insights (2 minutes)

1. Still on Meeting 65 → click **Insights** tab
2. **Show:** AI-extracted insights from the transcript, each attributed to a named speaker
3. Click an insight → navigate to the exact transcript segment
4. **Show:** `speakerDisplayName` on each insight source

**Talking points:**
- Same extraction pipeline as chat, applied to transcripts
- Speaker attribution propagated through the entire insight chain
- MySQL persistence: `transcript_segments`, `transcripts`, `transcript_speaker_mappings`
- Spring Boot owns all persistence; Python worker is stateless

---

## Expected Results at Each Step

| Check | Expected Result |
|---|---|
| `GET /api/health` | `{"status":"UP","database":"UP"}` |
| `GET /internal/health` | `{"status":"UP","device":"cuda","diarization_enabled":true}` |
| Login | JWT token issued; refresh cookie set |
| Channel message | Appears in <100 ms in second browser |
| Transcript upload | Completes in ~38 seconds (wall time) |
| Speaker segments | Each segment has `speakerLabel` and `speakerDisplayName` |
| Speaker summary | 2 speakers with turn counts |

---

## Troubleshooting

| Symptom | Likely Cause | Fix |
|---|---|---|
| Backend fails to start | MySQL not running | `Start-Service MySQL80` |
| Backend fails to start | Port 8080 in use | Kill existing Java process: `Stop-Process -Name java -Force` |
| Worker fails to start | Port 8085 in use | Kill: `netstat -ano \| findstr :8085` then `taskkill /PID <pid> /F` |
| Login gives 403 Forbidden | CSRF token mismatch | Clear browser cookies and reload |
| Transcription takes >60 s | Model cold-start (HF cache validation) | Wait; subsequent runs are faster |
| Speaker mapping not visible | No transcript yet | Upload and transcribe first |
| `speaker_confidence` shown as 0 | Zero-duration segment (< threshold) | These are `null`-label segments; expected behavior |

---

## Test Accounts

> Do not delete these accounts — they have verified transcript data.

| Email | Password | Role | Notes |
|---|---|---|---|
| `verifier_test_1@talksy.local` | `ValidStrongPassword123!` | Meeting Host | Alice Verifier — Workspace 1067 |
| `bob_deployer@talksy.local` | `ValidStrongPassword123!` | Attendee | Bob Deployer — Workspace 1067 |

**Pre-verified meetings:**
- Meeting 52 — original verified meeting (Workspace 1067)
- Meeting 65 — clean E2E test meeting (Workspace 1067), 10 segments, 2 speakers fully mapped

