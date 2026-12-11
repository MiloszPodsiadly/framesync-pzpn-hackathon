@echo off
setlocal
set "FRAMESYNC_ROOT=%~dp0"
set "FRAMESYNC_RUNNER=%FRAMESYNC_ROOT%backend\offline-runner\build\install\framesync-offline\bin\framesync-offline.bat"
if not exist "%FRAMESYNC_RUNNER%" (
  >&2 echo FrameSync runtime is missing. Build it once with: .\gradlew.bat --no-daemon :backend:offline-runner:installDist
  endlocal & exit /b 127
)
call "%FRAMESYNC_RUNNER%" %*
set "FRAMESYNC_EXIT=%ERRORLEVEL%"
endlocal & exit /b %FRAMESYNC_EXIT%
