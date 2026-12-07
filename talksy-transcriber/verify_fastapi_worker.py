import urllib.request
import urllib.error
import json
import time

URL_HEALTH = 'http://127.0.0.1:8085/internal/health'
URL_TRANSCRIBE = 'http://127.0.0.1:8085/internal/transcribe'
URL_DIARIZE = 'http://127.0.0.1:8085/internal/diarize'
SECRET = 'talksy-internal-transcription-secret'
WAV = r'E:\MiniProject 2026\talksy-transcriber\tmp\real_speech_two_speakers.wav'

print('=== 1. Test Internal Auth ===')
# Test 401 without header
try:
    urllib.request.urlopen(urllib.request.Request(URL_HEALTH))
    print('FAIL: Expected 401 without secret')
except urllib.error.HTTPError as e:
    print(f'Auth rejection: HTTP {e.code} (Expected 401)')

# Test 200 with header
req = urllib.request.Request(URL_HEALTH, headers={'X-Internal-Secret': SECRET})
with urllib.request.urlopen(req) as resp:
    health = json.loads(resp.read().decode())
    print(f"Health 200 OK: status={health['status']}, device={health['device']}, compute={health['compute_type']}, diarization_enabled={health['diarization_enabled']}")

print('\n=== 2. Real POST /internal/transcribe (Whisper CUDA + pyannote CPU) ===')
t0 = time.time()
req_data = json.dumps({'media_path': WAV, 'enable_diarization': True}).encode()
req = urllib.request.Request(URL_TRANSCRIBE, data=req_data, headers={'Content-Type': 'application/json', 'X-Internal-Secret': SECRET})
with urllib.request.urlopen(req) as resp:
    res = json.loads(resp.read().decode())
elapsed = time.time() - t0

print(f"Transcribe wall time: {elapsed:.2f}s")
print(f"Status: {res.get('status')}")
print(f"Processing device (Whisper): {res.get('processing_device')}")
print(f"Compute type: {res.get('compute_type')}")
print(f"Diarization status: {res.get('diarization_status')}")
print(f"Diarization device (pyannote): {res.get('diarization_device')}")
print(f"Speaker count: {res.get('speaker_count')}")
print(f"Audio duration: {res.get('duration_seconds')}s")
print(f"Total segments: {len(res.get('segments', []))}")

for seg in res.get('segments', []):
    print(f"  Seg {seg['sequence_order']}: [{seg['speaker_label']} | Align: {seg.get('speaker_confidence')}] {seg['start_time']} -> {seg['end_time']}: {seg['content']}")

# Security checks
res_str = json.dumps(res)
assert 'hf_' not in res_str, 'CRITICAL: HuggingFace token leaked in response!'
assert 'HUGGINGFACE' not in res_str, 'CRITICAL: HF token keyword in response!'
print('Security check: No HF tokens in response.')

print('\n=== 3. Real POST /internal/diarize standalone ===')
t0 = time.time()
req_data = json.dumps({'media_path': WAV}).encode()
req = urllib.request.Request(URL_DIARIZE, data=req_data, headers={'Content-Type': 'application/json', 'X-Internal-Secret': SECRET})
with urllib.request.urlopen(req) as resp:
    diar_res = json.loads(resp.read().decode())
elapsed_diar = time.time() - t0

print(f"Diarize standalone wall time: {elapsed_diar:.2f}s")
print(f"Diarize status: {diar_res.get('status')}")
print(f"Diarize device: {diar_res.get('device')}")
print(f"Speaker count: {diar_res.get('speaker_count')}")
print(f"Turns detected: {len(diar_res.get('speakers', []))}")
for t in diar_res.get('speakers', []):
    print(f"  Turn: {t['speaker_label']} ({t['start_time']}s - {t['end_time']}s)")

