@echo off
rem En Windows, usa este lanzador para preparar, arrancar el servidor o abrir un cliente.
setlocal
cd /d "%~dp0"
if /i "%~1"=="preparar" goto build
if /i "%~1"=="servidor" goto launch
if /i "%~1"=="cliente" goto launch
echo Uso: Tello.cmd preparar ^| servidor ^| cliente
exit /b 1

:build
call "%~dp0gradlew.bat" installDist
if errorlevel 1 exit /b 1

:launch
if not exist "build\install\TelloMissionControlHub\lib" (
    echo Primero ejecuta Tello.cmd preparar.
    exit /b 1
)
if defined JAVA_HOME (
    set "TELLO_JAVA=%JAVA_HOME%\bin\java.exe"
) else (
    set "TELLO_JAVA=java"
)
"%TELLO_JAVA%" -cp "build\install\TelloMissionControlHub\lib\*" tools.LocalDemoKt %~1
exit /b %errorlevel%
