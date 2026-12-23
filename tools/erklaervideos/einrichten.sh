#!/bin/bash
# einrichten.sh [MODELLORDNER] – holt, was der Baukasten braucht (Ubuntu/Debian, als root). Vorhandenes bleibt.
# Danach: export FILM_MODELLE=MODELLORDNER; Bildschirme mit  Xvfb :8 -screen 0 3072x1728x24 &
set -e
M=${1:-$HOME/film-modelle}; mkdir -p "$M"
command -v Xvfb >/dev/null && command -v fluidsynth >/dev/null && command -v ffmpeg >/dev/null && fc-list | grep -qi 'Inter' && [ -f /usr/share/sounds/sf3/MuseScore_General_Full.sf3 ] ||
  { apt-get update -q; apt-get install -y -q xvfb ffmpeg fluidsynth musescore-general-soundfont fonts-inter poppler-utils openjdk-21-jdk; }
python3 -c "import cv2,cairocffi,soundfile,mido,sherpa_onnx,numpy" 2>/dev/null || pip install --break-system-packages -q opencv-python-headless cairocffi soundfile mido sherpa-onnx numpy
python3 -c "import piper_tts" 2>/dev/null || python3 -c "import piper" 2>/dev/null || pip install --break-system-packages -q piper-tts
S=https://github.com/k2-fsa/sherpa-onnx/releases/download
[ -d "$M/vits-piper-de_DE-thorsten-high" ] || curl -sSL $S/tts-models/vits-piper-de_DE-thorsten-high.tar.bz2 | tar xj -C "$M"
[ -d "$M/sherpa-onnx-whisper-small" ] || curl -sSL $S/asr-models/sherpa-onnx-whisper-small.tar.bz2 | tar xj -C "$M"
fc-list | grep -qi selawik || { curl -sSL -o "$M/selawik.zip" https://github.com/microsoft/Selawik/releases/download/1.01/Selawik_Release.zip
  mkdir -p /usr/share/fonts/truetype/selawik; python3 -m zipfile -e "$M/selawik.zip" "$M/selawik"; find "$M/selawik" -name '*.ttf' -exec cp {} /usr/share/fonts/truetype/selawik/ \;; fc-cache -f; }
echo "bereit; FILM_MODELLE=$M"
