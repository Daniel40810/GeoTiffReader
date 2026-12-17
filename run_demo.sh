#!/bin/bash
cd "$(dirname "$0")"
java -cp "build/classes:lib/*" com.dan.raster.FileReport "$@"
