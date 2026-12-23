#!/usr/bin/env python3
"""bauen.py e03 NAME [Abschnitt ...] – rendert eine Folge abschnittsweise, mischt den Ton und fügt alles zusammen."""
import sys,importlib,subprocess,os,time
from multiprocessing import Pool
from schnitt import *
ep,name=sys.argv[1],sys.argv[2]; nur=[int(x) for x in sys.argv[3:]]
F=importlib.import_module(ep).F
grenzen=[0]+[int(round(t*FPS)) for t,_ in F.kap]+[int(round(F.dauer*FPS))]
teile=[(i,a,e) for i,(a,e) in enumerate(zip(grenzen,grenzen[1:]))]
def r(x): i,a,e=x; t=time.time(); F.rendern(a,e,f'{F.ord}/teil{i:02d}.mp4'); print('Teil',i,e-a,'Bilder %.0f s'%(time.time()-t),flush=True)
if __name__=='__main__':
    w=[x for x in teile if not nur or x[0] in nur]
    with Pool(2) as p: p.map(r,sorted(w,key=lambda x:x[1]-x[2]),chunksize=1)
    open(F.ord+'/teile.txt','w').write(''.join(f"file 'teil{i:02d}.mp4'\n" for i,_,_ in teile))
    subprocess.run(['ffmpeg','-v','error','-y','-f','concat','-safe','0','-i',F.ord+'/teile.txt','-c','copy',F.ord+'/bild.mp4'],check=True)
    subprocess.run([sys.executable,os.path.join(HIER,REIHE['musik']['skript']),os.path.join(HIER,REIHE['musik']['noten']),F.ord+'/musik.wav',str(F.dauer)],check=True)
    for st,n in((True,name),(False,name+'_ohne_stimme')):
        F.ton(F.ord+'/musik.wav',F.ord+'/ton.wav',st)
        subprocess.run(['ffmpeg','-v','error','-y','-i',F.ord+'/bild.mp4','-i',F.ord+'/ton.wav','-map','0:v','-map','1:a','-c:v','copy','-c:a','aac','-b:a','160k','-t',str(F.dauer),'-movflags','+faststart','-metadata','title='+REIHE['app']+' '+ep.upper(),'-metadata','language=ger',F.ord+f'/{n}.mp4'],check=True)
    print('fertig')
