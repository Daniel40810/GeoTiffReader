@echo off
cd /d "%~dp0"
java -cp "build/classes;lib/*" com.dan.fdal.raster.RasterTerrainDAODemo "C:\Users\Dan40810\Downloads\SH_Topo_Slope.tif"
pause
