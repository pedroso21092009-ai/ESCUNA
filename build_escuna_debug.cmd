@echo off
setlocal EnableDelayedExpansion
cd /d "%~dp0"

echo ==========================================
echo  ESCUNA - Etapa 1 - Build do APK de teste
echo ==========================================
echo.

rem --- 1) Java (JDK 17 ou superior). Usa o JBR do Android Studio se JAVA_HOME nao existir
if not defined JAVA_HOME (
    if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
)
if not defined JAVA_HOME (
    echo [ERRO] JAVA_HOME nao definido e o JBR do Android Studio nao foi encontrado.
    echo        Instale o Android Studio ou defina JAVA_HOME para um JDK 17+.
    goto :falha
)
set "PATH=%JAVA_HOME%\bin;%PATH%"
echo Java: %JAVA_HOME%
java -version 2>&1

rem --- 2) Android SDK
if not defined ANDROID_HOME set "ANDROID_HOME=%LOCALAPPDATA%\Android\Sdk"
set "ANDROID_SDK_ROOT=%ANDROID_HOME%"
echo SDK : %ANDROID_HOME%
if not exist "%ANDROID_HOME%\platforms\android-33" (
    echo [ERRO] Android SDK Platform 33 nao encontrada em "%ANDROID_HOME%\platforms".
    echo        Abra o Android Studio ^> SDK Manager ^> instale "Android 13.0 (API 33)" e Build-Tools.
    goto :falha
)
if not exist "%ANDROID_HOME%\build-tools" (
    echo [ERRO] Build-Tools nao encontradas. Instale pelo SDK Manager do Android Studio.
    goto :falha
)

rem --- 3) Build (log completo em build_log.txt; o console tambem mostra a saida)
echo.
echo Compilando... (a primeira vez baixa dependencias e pode demorar bastante)
echo.
powershell -NoProfile -Command "& .\gradlew.bat :app:assembleDebug --no-daemon --stacktrace 2>&1 | Tee-Object -FilePath build_log.txt; exit $LASTEXITCODE"
set "RESULTADO=%ERRORLEVEL%"

rem --- 4) Resultado
set "APK=%~dp0app\build\outputs\apk\debug\app-debug.apk"
echo.
if "%RESULTADO%"=="0" if exist "%APK%" (
    echo ==========================================
    echo  BUILD OK
    echo  APK: %APK%
    echo ==========================================
    for %%A in ("%APK%") do echo  Tamanho: %%~zA bytes
    echo.
    echo Para instalar via ADB:
    echo   adb install -r -d -g "%APK%"
    goto :fim
)

:falha
echo ==========================================
echo  BUILD FALHOU
echo  Envie o arquivo build_log.txt (pasta do projeto) para analise.
echo ==========================================
endlocal
pause
exit /b 1

:fim
endlocal
pause
exit /b 0
