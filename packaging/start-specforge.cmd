@echo off
rem Starts SpecForge with the Java 21 on this computer (Windows), then opens it in the browser.
rem Projects are saved in %USERPROFILE%\.specforge. Add options after the name, e.g. --server.port=8090
cd /d "%~dp0"
set "JAVA=java"
if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java"
"%JAVA%" -version >nul 2>&1
if errorlevel 1 (
  echo SpecForge needs Java 21 or later: install it ^(e.g. from https://adoptium.net^), or download the
  echo SpecForge package for Windows, which brings its own Java.
  pause
  exit /b 1
)
"%JAVA%" -Dspring.profiles.active=desktop -Dfile.encoding=UTF-8 -jar specforge.jar %*
pause
