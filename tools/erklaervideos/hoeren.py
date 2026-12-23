#!/usr/bin/env python3
"""hoeren.py e03 NAME – Gegenprobe am fertigen Video: Was versteht die Spracherkennung, mit Musik darunter?"""
import importlib,subprocess,sys,os,tempfile,sherpa_onnx,soundfile as sf
from schnitt import HIER
ep,name=sys.argv[1:3]; F=importlib.import_module(ep).F; b=os.environ.get('FILM_MODELLE',HIER+'/modelle').rstrip('/')+'/sherpa-onnx-whisper-small/small-'
r=sherpa_onnx.OfflineRecognizer.from_whisper(encoder=b+'encoder.int8.onnx',decoder=b+'decoder.int8.onnx',tokens=b+'tokens.txt',language='de',task='transcribe',num_threads=2)
f=os.path.join(tempfile.mkdtemp(),'satz.wav')
for a,k,d in F.sprache:
    subprocess.run(['ffmpeg','-nostdin','-v','error','-y','-ss',str(max(0,a-.15)),'-t',str(d+.3),'-i',f'{F.ord}/{name}.mp4','-ac','1','-ar','16000',f],check=True)
    x,sr=sf.read(f,dtype='float32'); s=r.create_stream(); s.accept_waveform(sr,x); r.decode_stream(s); print(k,'|',F.saetze[k],'\n     >',s.result.text)
