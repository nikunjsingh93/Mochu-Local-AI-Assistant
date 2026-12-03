@echo off
rem Runs Gradle inside the Visual Studio environment, so the native build can include Vulkan.
rem Usage: tools\gradle-vulkan.bat testReleaseUnitTest assembleRelease
setlocal
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
for /f "usebackq delims=" %%i in (`"%VSWHERE%" -products * -latest -property installationPath`) do set "VSDIR=%%i"
if not defined VSDIR (echo Visual Studio Build Tools with C++ not found & exit /b 1)
set "VCARCH=x64"
if /i "%PROCESSOR_ARCHITECTURE%"=="ARM64" set "VCARCH=arm64"
call "%VSDIR%\VC\Auxiliary\Build\vcvarsall.bat" %VCARCH% || exit /b 1
cd /d "%~dp0.."
gradle --no-daemon -Pmochu.cxxDir=C:/b/cxx %*
