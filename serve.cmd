@echo off
REM Starts FinTrack at http://localhost:8383 (Ctrl+C to stop)
cd /d "%~dp0"
start "" http://localhost:8383
python tools\serve.py
