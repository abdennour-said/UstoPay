@echo off
rem Compile le projet dans out\ (Java 11 ou plus recent)
cd /d "%~dp0"
rem Premier lancement : certificats TLS propres a cette machine
if not exist data\server.p12 call tls\generer-certificats.bat
if exist out rmdir /s /q out
mkdir out
dir /s /b src\*.java > sources.txt
javac --release 11 -encoding UTF-8 -d out @sources.txt
del sources.txt
xcopy /s /y /q src\*.png out\ >nul
xcopy /s /y /q src\*.tsv out\ >nul
xcopy /s /y /q src\*.html out\ >nul
xcopy /s /y /q src\*.css out\ >nul
xcopy /s /y /q src\*.js out\ >nul
xcopy /s /y /q src\*.webmanifest out\ >nul
xcopy /s /y /q src\*.ttf out\ >nul
xcopy /s /y /q src\*.p12 out\ >nul
xcopy /s /y /q src\*.cer out\ >nul
echo Compilation terminee.
