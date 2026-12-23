#!/usr/bin/env python3
"""Spricht die Sätze einer Folge (eNN_text.json) mit der deutschen Stimme „Thorsten“ (Piper, CC0).

Jeder Satz wird mehrmals gesprochen; eine Spracherkennung (Whisper) hört zu, und genommen wird die Fassung, die sie am
besten versteht.   Aufruf: stimme.py e03 [Anzahl] [Satz ...]
Ausgabe je Satz: Kennung, Übereinstimmung 0..1, Länge, Gehörtes. Unter 0,97 den Satz umformulieren."""
import os,json,sys,wave,re,warnings,difflib; warnings.filterwarnings('ignore')
import numpy as np, sherpa_onnx
try: from piper_tts import PiperVoice; from piper_tts.config import SynthesisConfig
except ImportError: from piper import PiperVoice, SynthesisConfig
HIER=os.path.dirname(os.path.abspath(__file__)); NETZ=os.environ.get('FILM_MODELLE',HIER+'/modelle').rstrip('/')+'/'
REIHE=json.load(open(HIER+'/reihe.json',encoding='utf-8'))
os.chdir(HIER); ep=sys.argv[1]; n=int(sys.argv[2]) if len(sys.argv)>2 else 5; nur=sys.argv[3:]
v=PiperVoice.load(NETZ+'vits-piper-de_DE-thorsten-high/de_DE-thorsten-high.onnx'); sr=v.config.sample_rate
b=NETZ+'sherpa-onnx-whisper-small/small-'
ohr=sherpa_onnx.OfflineRecognizer.from_whisper(encoder=b+'encoder.int8.onnx',decoder=b+'decoder.int8.onnx',tokens=b+'tokens.txt',language='de',task='transcribe',num_threads=2)
def norm(s):
    s=s.lower().replace('strg+','steuerung ').replace('esc-','escape ')
    for a,z in REIHE.get('hoeren',{}).items(): s=s.replace(a,z)
    return re.sub(r'[^a-zäöüß]','',s)
os.makedirs(f'{ep}/ton',exist_ok=True)
for k,t,u in json.load(open(f'{ep}_text.json',encoding='utf-8')):
    if nur and k not in nur: continue
    best=None
    for i in range(n):
        a=np.concatenate([c.audio_float_array for c in v.synthesize(t,SynthesisConfig(length_scale=1.08,noise_scale=0.55,noise_w_scale=0.6))])
        j=np.where(np.abs(a)>0.012)[0]; a=a[max(0,j[0]-900):j[-1]+2600]; a=a/np.abs(a).max()*0.85
        s=ohr.create_stream(); s.accept_waveform(sr,a.astype('float32')); ohr.decode_stream(s)
        q=difflib.SequenceMatcher(None,norm(u),norm(s.result.text),autojunk=False).ratio()
        if best is None or q>best[0]: best=(q,a,s.result.text)
        if q>0.995: break
    q,a,h=best
    w=wave.open(f'{ep}/ton/{k}.wav','wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr); w.writeframes((a*32767).astype('<i2').tobytes()); w.close()
    print(k,'%.3f'%q,'%.2f s'%(len(a)/sr),h,flush=True)
