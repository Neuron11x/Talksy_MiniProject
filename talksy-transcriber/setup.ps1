# Setup Python Virtual Environment and Install Dependencies
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path

# Locate base Python executable
$BasePython = (Get-Command python -ErrorAction SilentlyContinue).Source
if (-not $BasePython -or -not (Test-Path $BasePython)) {
    if (Test-Path "D:\Python\python.exe") {
        $BasePython = "D:\Python\python.exe"
    } elseif ($env:PYTHON_HOME -and (Test-Path (Join-Path $env:PYTHON_HOME "python.exe"))) {
        $BasePython = Join-Path $env:PYTHON_HOME "python.exe"
    }
}

if (-not $BasePython) {
    Write-Error "Python 3.12+ was not found on PATH or in standard locations. Please install Python."
    exit 1
}

Write-Host "Creating virtual environment using $BasePython..." -ForegroundColor Cyan
if (-not (Test-Path (Join-Path $ScriptDir "venv\Scripts\python.exe"))) {
    & $BasePython -m venv (Join-Path $ScriptDir "venv")
}

$VenvPython = Join-Path $ScriptDir "venv\Scripts\python.exe"
Write-Host "Installing requirements from requirements.txt..." -ForegroundColor Cyan
& $VenvPython -m pip install -r (Join-Path $ScriptDir "requirements.txt")

Write-Host "Setup completed successfully." -ForegroundColor Green
