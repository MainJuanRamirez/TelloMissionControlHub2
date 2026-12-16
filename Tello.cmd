@echo off
rem Desde Windows elijo si preparo la aplicacion, arranco el servidor o abro el cliente.
setlocal
cd /d "%~dp0"
if /i "%~1"=="preparar" goto build
if /i "%~1"=="servidor" goto launch
if /i "%~1"=="servidor-auto" goto launch
if /i "%~1"=="cliente" goto launch
echo Uso: Tello.cmd preparar ^| servidor ^| servidor-auto ^| cliente
exit /b 1

:build
rem Compilo antes de preparar las cuentas y los certificados.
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
