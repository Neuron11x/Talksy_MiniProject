# Run Talksy Transcription Worker
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$PythonExe = Join-Path $ScriptDir "venv\Scripts\python.exe"

if (-not (Test-Path $PythonExe)) {
    Write-Error "Virtual environment not found at $PythonExe. Please run setup.ps1 first."
    exit 1
}

Write-Host "Starting Talksy Transcription Worker on 127.0.0.1:8085..." -ForegroundColor Cyan
Set-Location $ScriptDir
& $PythonExe -m uvicorn app.main:app --host 127.0.0.1 --port 8085 --log-level info

