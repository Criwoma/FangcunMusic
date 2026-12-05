@echo off
rem ============================================================================
rem  FangcunMusic release build script (ASCII only, Windows cmd safe)
rem
rem  Why ASCII: cmd.exe parses .cmd files with the OEM code page. Saving this
rem  file as UTF-8 with Chinese comments makes cmd.exe misread lines and fail
rem  with errors like "'GRADLE_CMD' is not recognized".
rem
rem  Gradle location:
rem    1. JAVA_HOME / GRADLE_USER_HOME from the environment
rem    2. fixed local paths below
rem    3. java / gradle from PATH
rem
rem  Notes:
rem    - no "--stop" here: stopping the daemon every time makes R8 cold-start
rem      and the build look stuck for 5-11 minutes.
rem    - --build-cache reuses previous R8/resource outputs when possible.
rem ============================================================================

setlocal EnableExtensions
cd /d "%~dp0"

if not defined JAVA_HOME set "JAVA_HOME=D:\DevTools\jdk\jdk-21"
if not defined GRADLE_USER_HOME set "GRADLE_USER_HOME=D:\DevTools\caches\gradle-home"

set "GRADLE_CMD=gradle"
if exist "D:\DevTools\gradle\gradle-9.8.2\bin\gradle.bat" set GRADLE_CMD="D:\DevTools\gradle\gradle-9.8.2\bin\gradle.bat"

if /i "%GRADLE_CMD%"=="gradle" (
  where gradle >nul 2>&1
  if errorlevel 1 goto :no_gradle
)

echo [INFO] JAVA_HOME        = %JAVA_HOME%
echo [INFO] GRADLE_USER_HOME = %GRADLE_USER_HOME%
echo [INFO] GRADLE           = %GRADLE_CMD%
echo [INFO] Running assembleRelease ...

rem "%~dp0." avoids the trailing backslash escaping the closing quote
call %GRADLE_CMD% -p "%~dp0." assembleRelease --offline --console=plain --build-cache
if errorlevel 1 goto :build_failed

if not exist "app\build\outputs\apk\release\*release.apk" goto :apk_missing
for %%f in ("app\build\outputs\apk\release\*release.apk") do echo [OK] APK: %%~ff
exit /b 0

:no_gradle
echo [ERROR] gradle not found. Set GRADLE_HOME or add gradle to PATH.
exit /b 1

:build_failed
echo [ERROR] Gradle build failed.
echo [HINT] If you see lock/access errors, run: %GRADLE_CMD% --stop
exit /b 1

:apk_missing
echo [ERROR] assembleRelease finished but no release APK was found.
exit /b 1
