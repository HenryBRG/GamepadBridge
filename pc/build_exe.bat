@echo off
REM Gera dist\GamepadBridge.exe  (precisa de Python 3.9+ instalado)
pip install vgamepad pyinstaller
pyinstaller --onefile --noconsole --collect-all vgamepad --name GamepadBridge pc_receiver.py
echo.
echo Pronto: dist\GamepadBridge.exe
pause
