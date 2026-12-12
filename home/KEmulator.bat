@echo off
setlocal
set "APP_DIR=%~dp0"
set "PROJECT_DIR=%APP_DIR%.."
set "JAVA_EXE=javaw.exe"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javaw.exe" set "JAVA_EXE=%JAVA_HOME%\bin\javaw.exe"

if not exist "%APP_DIR%KEmulator.jar" (
    echo KEmulator.jar was not found in "%APP_DIR%".
    echo Build the KEmulator_x64 artifact before launching.
    pause
    exit /b 1
)

pushd "%APP_DIR%"
if exist "%~1" (
    start "KEmulator" "%JAVA_EXE%" "-Djava.library.path=%APP_DIR%." -Xmx512M -Dfile.encoding=UTF-8 "-javaagent:%APP_DIR%KEmulator.jar" --add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.lang.reflect=ALL-UNNAMED --add-opens=java.base/java.lang.ref=ALL-UNNAMED --add-opens=java.base/java.io=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED -cp "%APP_DIR%KEmulator.jar;%PROJECT_DIR%\lib\*" emulator.Emulator -jar "%~1" -s
) else (
    start "KEmulator" "%JAVA_EXE%" "-Djava.library.path=%APP_DIR%." -Xmx512M -Dfile.encoding=UTF-8 "-javaagent:%APP_DIR%KEmulator.jar" --add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.lang.reflect=ALL-UNNAMED --add-opens=java.base/java.lang.ref=ALL-UNNAMED --add-opens=java.base/java.io=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED -cp "%APP_DIR%KEmulator.jar;%PROJECT_DIR%\lib\*" emulator.Emulator -s
)
popd
