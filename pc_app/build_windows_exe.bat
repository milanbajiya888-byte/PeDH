@echo off
setlocal
cd /d "%~dp0"
if not exist ".venv" (
    python -m venv .venv
)
call .venv\Scripts\activate.bat
pip install --quiet -r requirements.txt pyinstaller
echo Building standalone Windows EXE (PDFPrivacyProtector.exe)...
pyinstaller --noconfirm --onefile --windowed --name PDFPrivacyProtector app_gui.py
echo Done! Your EXE is ready at: dist\PDFPrivacyProtector.exe
pause
