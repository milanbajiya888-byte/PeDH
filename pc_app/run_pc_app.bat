@echo off
setlocal
cd /d "%~dp0"
echo === PDF Privacy Protector (100%% Offline PC Edition) ===

if not exist ".venv" (
    echo Creating local virtual environment...
    python -m venv .venv
)

call .venv\Scripts\activate.bat
echo Installing offline PDF dependencies (only needed once)...
pip install --quiet -r requirements.txt

echo Launching PDF Privacy Protector Desktop...
python app_gui.py
pause
