@echo off
setlocal
cd /d "%~dp0"
py -3 tools\update_sources.py %*
if errorlevel 1 python tools\update_sources.py %*
if errorlevel 1 goto :failed
copy /Y data\channels.json app\src\main\assets\channels.json >nul
echo.
echo Update completed.
pause
exit /b 0

:failed
echo.
echo Update failed. Python 3 and network access are required.
pause
exit /b 1
