@echo off
rem Dateiauskunft: ohne Angabe zum mitgelieferten Raster, sonst zu den Dateien, die auf diese Datei gezogen werden
cd /d "%~dp0"
java -cp "build/classes;lib/*" com.dan.raster.FileReport %*
pause
