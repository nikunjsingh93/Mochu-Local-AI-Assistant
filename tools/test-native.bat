@echo off
rem Builds and runs the C++ tests in app\src\test\cpp on this computer (needs Visual Studio Build Tools with C++).
rem Usage: tools\test-native.bat
setlocal
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
for /f "usebackq delims=" %%i in (`"%VSWHERE%" -products * -latest -property installationPath`) do set "VSDIR=%%i"
if not defined VSDIR (echo Visual Studio Build Tools with C++ not found & exit /b 1)
set "VCARCH=x64"
if /i "%PROCESSOR_ARCHITECTURE%"=="ARM64" set "VCARCH=arm64"
call "%VSDIR%\VC\Auxiliary\Build\vcvarsall.bat" %VCARCH% >nul || exit /b 1
cd /d "%~dp0.."
if not exist app\build\native-tests mkdir app\build\native-tests
cd app\build\native-tests
cl /nologo /std:c++17 /EHsc /W4 /utf-8 /I..\..\src\main\cpp ..\..\src\test\cpp\prompt_prefix_test.cpp /Fe:prompt_prefix_test.exe || exit /b 1
.\prompt_prefix_test.exe
