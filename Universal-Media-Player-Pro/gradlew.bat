@echo off
setlocal
set GRADLE_VERSION=9.6.0
if "%GRADLE_USER_HOME%"=="" set GRADLE_USER_HOME=%USERPROFILE%\.gradle
set GRADLE_HOME=%GRADLE_USER_HOME%\ump-pro-bootstrap\gradle-%GRADLE_VERSION%
set ZIP=%GRADLE_USER_HOME%\ump-pro-bootstrap\gradle-%GRADLE_VERSION%-bin.zip
if not exist "%GRADLE_HOME%\bin\gradle.bat" (
  if not exist "%GRADLE_USER_HOME%\ump-pro-bootstrap" mkdir "%GRADLE_USER_HOME%\ump-pro-bootstrap"
  if not exist "%ZIP%" powershell -NoProfile -Command "Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip' -OutFile '%ZIP%'"
  powershell -NoProfile -Command "Expand-Archive -Force '%ZIP%' '%GRADLE_USER_HOME%\ump-pro-bootstrap'"
)
call "%GRADLE_HOME%\bin\gradle.bat" %*
endlocal
