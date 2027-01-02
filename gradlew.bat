@echo off
setlocal
set "WRAPPER_JAR=%~dp0gradle\wrapper\gradle-wrapper.jar"
powershell.exe -NoProfile -NonInteractive -Command "if ((Get-FileHash -LiteralPath $env:WRAPPER_JAR -Algorithm SHA256 -ErrorAction Stop).Hash -ne '621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8') { exit 1 }"
if errorlevel 1 exit /b 1
set "JAVA_EXE=java.exe"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -classpath "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
