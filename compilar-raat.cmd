@echo off
setlocal
pushd "%~dp0" || exit /b 1
if exist "%ProgramFiles%\Java\jdk-17\bin\javac.exe" set "JAVA_HOME=%ProgramFiles%\Java\jdk-17"
if not defined ANDROID_HOME set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"

if not exist "%ANDROID_HOME%\platforms\android-35\android.jar" (
    powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0preparar-sdk.ps1" -Sdk "%ANDROID_HOME%"
    if errorlevel 1 exit /b 1
)
call "%~dp0gradlew.bat" -Pandroid.builder.sdkDownload=true :app:testDebugUnitTest :app:assembleDebug
set "resultado=%errorlevel%"
if "%resultado%"=="0" echo APK: "%~dp0app\build\outputs\apk\debug\app-debug.apk"
popd
exit /b %resultado%
