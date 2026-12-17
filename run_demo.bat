@echo off
cd /d "%~dp0"
java -cp "build/classes;lib/*" com.dan.fdal.raster.RasterTerrainDAODemo
pause
