@echo off
setlocal
set "MAVEN_CMD=D:\Environment\Maven\bin\mvn.cmd"

if not exist "%MAVEN_CMD%" (
    echo Maven was not found: %MAVEN_CMD%
    pause
    exit /b 1
)

call "%MAVEN_CMD%" -f "%~dp0pom.xml" spring-boot:run
set "EXIT_CODE=%ERRORLEVEL%"
if not "%EXIT_CODE%"=="0" pause
endlocal & exit /b %EXIT_CODE%
