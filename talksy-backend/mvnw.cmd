@REM ----------------------------------------------------------------------------
@REM Maven Wrapper script for Windows
@REM ----------------------------------------------------------------------------

@echo off
setlocal

set "DIRNAME=%~dp0"
if "%DIRNAME%" == "" set "DIRNAME=.\"
set "BASE_DIR=%DIRNAME%"

if not "%JAVA_HOME%" == "" (
    set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
) else (
    set "JAVA_EXE=java"
)

set "WRAPPER_JAR=%BASE_DIR%.mvn\wrapper\maven-wrapper.jar"

"%JAVA_EXE%" "-Dmaven.multiModuleProjectDirectory=%BASE_DIR:~0,-1%" -cp "%WRAPPER_JAR%" org.apache.maven.wrapper.MavenWrapperMain %*

exit /b %ERRORLEVEL%
