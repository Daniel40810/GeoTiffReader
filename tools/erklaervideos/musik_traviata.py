#!/usr/bin/env python3
"""Verdi, La Traviata, Preludio (1853) – das Liebesthema, leise eingespielt. Für GeoTIFF Studio.

Noten: Mutopia Project (Mutopia-2008/01/13-1213, Klavierfassung N. Toledo, 1857-1869, Satz Alberto Corella), CC0 1.0.
Klang: FluidSynth mit MuseScore_General.sf3 (MIT). Aufruf: musik_traviata.py traviata_preludio.midi ziel.wav LÄNGE_IN_S

Takte der Vorlage: 17 Begleitung, 18-24 Thema, 25-28 Überleitung, 29-35 Thema in den Celli, 36-43 Coda (2 x 4 Takte),
44-49 Schluss. FORMEN sind Folgen daraus; genommen wird die, deren Tempo dem Adagio (66) am nächsten kommt."""
import mido,sys,random,subprocess
roh,ziel,T=sys.argv[1],sys.argv[2],float(sys.argv[3]); random.seed(1853)
m=mido.MidiFile(roh); tpb=m.ticks_per_beat
def noten(tr):
    t=0; an={}; l=[]
    for x in tr:
        t+=x.time
        if x.type=='note_on' and x.velocity>0: an[x.note]=t
        elif x.type in('note_on','note_off') and x.note in an: a=an.pop(x.note); l.append((a/tpb,t/tpb-a/tpb,x.note))
    return l
oben,unten=[noten(t) for t in m.tracks if any(x.type=='note_on' for x in t)]
def takt(l,b): return [(a-4*(b-1),d,n) for a,d,n in l if 4*(b-1)-.02<=a<4*b-.02]
R=lambda a,e:list(range(a,e+1))
FORMEN=[R(17,24)+R(44,49),R(17,24)+R(36,39)+R(44,49),R(17,24)+R(36,49),R(17,35)+R(44,49),R(17,35)+R(36,39)+R(44,49),R(17,49)]
NACHHALL=2.6                                            # der Schlussakkord klingt so lange aus
def schlaege(f): return (len(f)-1)*4+2
def tempo(f): return schlaege(f)*60/(T-NACHHALL)
form=min(FORMEN,key=lambda f:abs(tempo(f)/66-1)); bpm=tempo(form)
print('Takte',len(form),'Tempo %.1f'%bpm)
if not 52<=bpm<=82: print('Achtung: Für diese Länge passt keine Form gut.')
# Melodie der Celli in 29-35 (Takt 30 der Vorlage ist rhythmisch verschrieben, hier wie der gleiche Takt 32)
E4,DIS,CIS,H3,A3,FIS3,GIS,A4,FIS=64,63,61,59,57,54,68,69,66
CELLO={29:[(0,2,E4),(2,1,DIS),(3,1,CIS)],30:[(0,1.5,H3),(1.5,.5,A3),(2,1,FIS3)],33:[(0,2,GIS),(2,1.5,A4),(3.5,.5,GIS)],
       34:[(0,.75,FIS),(.75,.25,E4),(1,.75,FIS),(1.75,.25,E4),(2,.75,DIS),(2.75,.25,CIS),(3,.75,DIS),(3.75,.25,CIS)],35:[(0,1,CIS),(1,.6,H3),(2,1.5,GIS),(3.5,.5,FIS)]}
CELLO[31],CELLO[32]=CELLO[29],CELLO[30]
# Kanal: (Programm, Lautstärke, Lage, Hall)
STIMMEN={0:(48,84,58,70),1:(45,86,70,60),2:(42,70,76,64),3:(49,60,64,80),4:(73,62,50,76),5:(71,44,60,70)}
l=[]                                                    # (Schlag, Dauer, Kanal, Ton, Anschlag)
def dazu(p,d,k,n,v): l.append((max(0,p+random.uniform(-.012,.012)),d,k,n,max(1,min(110,int(v+random.uniform(-3,3))))))
for i,b in enumerate(form):
    z=4*i; o=takt(oben,b); u=takt(unten,b)
    if b==49:                                           # Schlussakkord
        for n in {n for _,_,n in o+u}|{76}: dazu(z,2.6,0,n,46)
        for _,_,n in u: dazu(z,1,1,n,54)
        continue
    if b<=24:                                           # Thema in Oktaven: Geigen, die obere Oktave leiser
        bogen={18:62,19:58,20:64,21:60,22:72,23:68,24:62}.get(b,60)
        for a,d,n in o: dazu(z+a,d*1.02,0,n,bogen-(16 if n>=71 and (a,n-12) in {(x,y) for x,_,y in o} else 0))
    elif b<=28:
        for a,d,n in o: dazu(z+a,d,0,n,56 if b>25 or a<1 else 52)
    elif b in(38,42):                                   # Überleitung ohne Begleitung: Geigen, kräftiger
        for a,d,n in o: dazu(z+a,d,0,n,64); dazu(z+a,d,2,n,44)
    else:                                               # Verzierung: gezupft, dazu leise die Flöte
        for a,d,n in o: dazu(z+a,d*.8,1,n,50); dazu(z+a,d*.8,4,n,44)
    if b in CELLO:
        for a,d,n in CELLO[b]: dazu(z+a,d*1.03,2,n,64); dazu(z+a,d,5,n,48)
    if b in(25,26,27):                                  # Tremolo der Vorlage: hier gehalten
        for n in {n for _,_,n in u}: dazu(z,2.5,3,n,56)
        for n in(47,35): dazu(z,.5,1,n,60)
        continue
    cello={(round(a,2),n) for a,_,n in CELLO.get(b,[])}
    for a,d,n in u:
        if (round(a,2),n) in cello or (b==30 and n in(57,54) and a in(1.,1.5) and n==57): continue
        dazu(z+a,min(d,.5),1,n,(62 if n<=52 else 48)-(6 if a%2 else 0))
    for h in(0,2):                                      # Harmonie leise liegen lassen, je Halbtakt
        lage=[]
        for a,_,n in sorted(u):
            if h<=a<h+2 and 45<=n<=66 and all(abs(n-x)!=1 for x in lage) and n not in lage: lage.append(n)
        for n in lage: dazu(z+h,min([2]+[a-h for a,_,x in u+o if h<a<h+2 and abs(x-n)==1]),3,n,40)   # weicht einem Halbton aus
    if b>=36:
        for a,d,n in u: dazu(z+a,max(d,.5),0,n,38)
# Tempo: der Schluss wird etwas breiter, das Stück davor gleicht es aus
ende=4*(len(form)-1); weg=lambda s:s+max(0,s-(ende-6))*.10
f=(T-NACHHALL)/weg(ende+2); sek=lambda s:weg(s)*f
er=[]
for a,d,k,n,v in l: er+=[(sek(a),1,k,n,v),(sek(a+d)-.01,0,k,n,0)]
er.sort(key=lambda e:(e[0],e[1])); mid=mido.MidiFile(ticks_per_beat=480); trk=mido.MidiTrack(); mid.tracks.append(trk); trk.append(mido.MetaMessage('set_tempo',tempo=500000))
for k,(p,laut,seite,hall) in STIMMEN.items():
    trk.append(mido.Message('program_change',channel=k,program=p))
    for c,w in((7,laut),(10,seite),(91,hall)): trk.append(mido.Message('control_change',channel=k,control=c,value=w))
offen={}; t=0
for s,an,k,n,v in er:
    if an: offen[k,n]=offen.get((k,n),0)+1
    else:
        offen[k,n]-=1
        if offen[k,n]>0: continue
    d=max(0,int(round(s*960))-t); t+=d; trk.append(mido.Message('note_on' if an else 'note_off',channel=k,note=n,velocity=v,time=d))
mid.save(ziel+'.mid')
sf='/usr/share/sounds/sf3/MuseScore_General_Full.sf3'
subprocess.run(['fluidsynth','-ni','-q','-g','0.7','-r','48000','-R','1','-C','0','-o','synth.reverb.room-size=0.8','-o','synth.reverb.level=0.6','-o','synth.reverb.width=0.9','-F',ziel+'.roh.wav',sf,ziel+'.mid'],check=True)
# Höhen zurück, damit die Stimme Platz hat; auf Länge schneiden und ausblenden
subprocess.run(['ffmpeg','-v','error','-y','-i',ziel+'.roh.wav','-af',f'highpass=f=45,equalizer=f=2600:t=q:w=1.1:g=-3,treble=g=-2:f=7000,apad,atrim=0:{T},afade=t=out:st={T-1.6}:d=1.6,loudnorm=I=-20:TP=-3:LRA=7','-ar','48000',ziel],check=True)
