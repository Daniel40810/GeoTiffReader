#!/usr/bin/env python3
"""beschreibung.py e03 NAME ZIELORDNER – schreibt NAME.txt zum Video und trägt beides in videos.json ein.

Die Textdatei hat bei jeder Folge denselben Aufbau: oben Zeilen „FELD: Wert“, dann Abschnitte „== NAME ==“. UTF-8 ohne BOM,
Zeilenende LF – so lässt sie sich später über ein Directory als BFILE lesen, mit DBMS_LOB.LOADCLOBFROMFILE (AL32UTF8) laden
und mit Oracle Text durchsuchen."""
import sys,importlib,json,os,hashlib,subprocess,datetime,re
ep,name,ziel=sys.argv[1:4]
from schnitt import REIHE
m=importlib.import_module(ep); F,B=m.F,m.BESCHREIBUNG
def zeit(t): t=int(t); return f'{t//60}:{t%60:02d}'
def sha(p): return hashlib.sha256(open(p,'rb').read()).hexdigest()
o=os.path.join(ziel,name+'_ohne_stimme.mp4'); mp4=os.path.join(ziel,name+'.mp4'); txt=os.path.join(ziel,name+'.txt')
pr=json.loads(subprocess.run(['ffprobe','-v','error','-show_entries','format=duration,size:stream=codec_type,codec_name,width,height,r_frame_rate','-of','json',mp4],capture_output=True,check=True).stdout)
v=[s for s in pr['streams'] if s['codec_type']=='video'][0]; dauer=float(pr['format']['duration']); heute=B.get('erstellt') or datetime.date.today().isoformat()
kap=[(0.,'Vorspann')]+F.kap+[(m.ABSPANN,'Kurz gemerkt')]
z=[]
for k,w in (('KENNUNG',ep.upper()),('TITEL',B['titel']),('REIHE',REIHE['app']+' - Erklärvideos'),('STAFFEL',B['staffel']),('DATEI',name+'.mp4'),('DATEI_OHNE_STIMME',name+'_ohne_stimme.mp4' if os.path.exists(o) else None),('DAUER',zeit(round(dauer))),('DAUER_S',str(round(dauer,1))),('FORMAT',f"MP4, H.264 und AAC, {v['width']} x {v['height']}, {v['r_frame_rate'].split('/')[0]} Bilder/s"),('SPRACHE','de'),('STAND',B['stand']),('ERSTELLT',heute),('SCHLAGWORTE',', '.join(B['schlagworte']))): w and z.append(f'{k}: {w}')
def ab(t,l): z.extend(['',f'== {t} ==']+l)
ab('KURZBESCHREIBUNG',B['kurz']); ab('KAPITEL',[f'{zeit(t)}  {n}' for t,n in kap]); ab('SCHRITTE',[f'{i}. {s}' for i,s in enumerate(B['schritte'],1)])
br=max(len(k) for k,_ in B['tasten']); ab('TASTEN',[f'{k.ljust(br)}  {t}' for k,t in B['tasten']])
ab('GESPROCHENER TEXT',[f'{zeit(t)}  {F.saetze[k]}' for t,k,_ in sorted(F.sprache)]); ab('SIEHE AUCH',B['siehe']); ab('NACHWEISE',B['nachweise'])
open(txt,'wb').write(('\n'.join(z)+'\n').encode('utf-8'))
def eintrag(p,**k): return dict(datei=os.path.basename(p),**k,bytes=os.path.getsize(p),sha256=sha(p))
j=os.path.join(ziel,'videos.json'); d=json.load(open(j,encoding='utf-8')) if os.path.exists(j) else {'reihe':REIHE['app']+' - Erklärvideos','version':1,'hinweis':'Je Video eine MP4 und eine Textdatei gleichen Namens (UTF-8 ohne BOM, LF).','videos':[]}
e=dict(id=ep.upper(),titel=B['titel'],staffel=B['staffel'],dauer_ms=round(dauer*1000),breite=v['width'],hoehe=v['height'],bildrate=int(v['r_frame_rate'].split('/')[0]),sprache='de',stand=B['stand'],erstellt=heute,schlagworte=B['schlagworte'],kapitel=[dict(ab_ms=int(round(t*1000)),titel=n) for t,n in kap],video=eintrag(mp4,mime='video/mp4'),beschreibung=eintrag(txt,mime='text/plain',zeichensatz='UTF-8'))
if os.path.exists(o): e['ohne_stimme']=eintrag(o,mime='video/mp4')
d['videos']=sorted([x for x in d['videos'] if x['id']!=e['id']]+[e],key=lambda x:x['id'])
open(j,'wb').write((json.dumps(d,ensure_ascii=False,indent=2)+'\n').encode('utf-8'))
