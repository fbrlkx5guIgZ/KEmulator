@echo off
setlocal
cd /d "%~dp0"
java -Dfile.encoding=UTF-8 -Djava.library.path="%CD%" -cp "KEmulator.jar" emulator.ConfigureEightWay
echo.
pause
