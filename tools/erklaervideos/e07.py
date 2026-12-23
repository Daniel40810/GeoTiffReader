"""E07 „Export“ – das Drehbuch."""
from helfer import *
B=Buch('e07'); F=B.F
t0=B.anfang('E07','Export','GeoTIFF  ·  Bild mit World-Datei  ·  Kartenblatt  ·  GeoJSON')
F.platte(0,'offen'); F.mz=[(-2,-1,(1000,620))]
# ---- die fertige Seite aus dem PDF, über dem Programm
seite=Blatt('e07/seite.png'); stand=[]
_ansicht=F.ansicht
def ansicht(t):
    b=_ansicht(t)
    if stand and stand[0][0]<=t<stand[-1][0]+.5:
        a=min(weich((t-stand[0][0])/.6),1-weich((t-stand[-1][0])/.5)); i=max(j for j,s in enumerate(stand) if s[0]<=t); p=stand[i][2]
        if i: v=weich((t-stand[i][0])/stand[i][1]); p=[u+(w-u)*v for u,w in zip(stand[i-1][2],p)]
        x,y,w=p; h=w*seite.h/seite.w; b=cv2.convertScaleAbs(b,alpha=1-.72*a); seite.auf(b,W/2-x*w,H/2-y*h+(1-a)*50,w,a)
    return b
F.ansicht=ansicht
def schreiben(t,n,meldung=True):
    """Klick auf „Exportieren“, danach die Meldung unten."""
    F.klick(t,n+'_knopf',.7); F.platte(t+.12,n+'_fertig',fade=.35); s=F.orte.get('status',[0,844,1536,20])
    if meldung: F.heb(t+.95,t+2.3,[s[0],s[1],560,s[3]],0,.4)
# ---- 1 GeoTIFF
t=t0-.1; F.kapitel(t0,'GeoTIFF'); e=F.sprich(t,'s10'); F.taste(t+.05,t+1.4,'Strg','T'); F.platte(t+.4,'tif',fade=.35); F.kamera(t+.4,1.1,*B.auf('tif_feld',1.4,dy=40)); B.waehle('cog',t+2.4,t+3.3,t+3.9); t=max(e,t+4.6)+.3; schreiben(t+.5,'tif'); F.kamera(t+.5,1.0,*GANZ)
# ---- 2 Bild
t+=3.0; F.kapitel(t,'Bild'); F.platte(t-.2,'nur_karte',fade=.4); e=F.sprich(t,'s20'); F.platte(t+.7,'png',fade=.35); F.kamera(t+.6,1.1,*B.auf('png_feld',1.4,dy=40)); t=e+.2; schreiben(t+.45,'png'); F.kamera(t+.5,1.0,*GANZ)
# ---- 3 Kartenblatt
t+=3.0; F.kapitel(t,'Kartenblatt'); F.platte(t-.3,'linien',fade=.4); e=F.sprich(t,'s30'); F.platte(t+.35,'blatt',fade=.4); F.kamera(t+.3,1.1,*B.auf('blatt_feld',1.32,dy=20)); F.klick(t+3.1,'gitter_klick',.8,.08); F.platte(t+2.9,'vor_gitter_klick'); F.platte(t+3.3,'gitter',fade=.35)
t=max(e,t+4.0)+.25; schreiben(t+.4,'pdf',False); a=t+.9; e=F.sprich(a+.3,'s31',x=600)
stand[:]=[(a,.6,(.5,.5,1290)),(a+1.3,1.3,(.74,.33,2300)),(a+3.4,1.3,(.74,.74,2300)),(a+5.6,1.2,(.5,.5,1290)),(max(e+.7,a+7.8),.5,(.5,.5,1290))]; e=stand[-1][0]-.7
F.zeigersicht=[(F.zeigersicht[0][0],a),(e+1.0,999)]
# ---- 4 GeoJSON
t=e+1.3; F.kapitel(t,'GeoJSON'); F.kamera(t-.9,.8,*B.auf('json_feld',1.4,dy=40)); F.platte(t-.2,'json',fade=.35); e=F.sprich(t,'s40'); t=e+.2; schreiben(t+.4,'json'); F.kamera(t+.45,1.0,*GANZ)
t+=2.6; F.platte(t,'gemessen',fade=.4); F.platte(t+1.3,'messung',fade=.35); F.kamera(t+1.2,1.0,*B.auf('messung_feld',1.25)); F.maus(t+3.5,'messung_knopf',.9); F.kl.append(t+3.6); F.platte(t+3.7,'ende',fade=.35); F.kamera(t+3.6,.9,*GANZ)
p1=B.ende(t+5.0,[(('Strg','T'),'Ebene als GeoTIFF'),(('Strg','Umschalt','W'),'Karte als Bild'),(('Strg','Umschalt','P'),'Kartenblatt als PDF')],'E08  ·  Zwei Zeiten vergleichen')
ABSPANN=p1
BESCHREIBUNG=dict(titel='Export',staffel='2 - Arbeiten',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Export','GeoTIFF','COG','Cloud Optimized GeoTIFF','PNG','JPEG','World-Datei','Kartenblatt','PDF','Gitterlinien','Maßstab','GeoJSON','Höhenlinien','Messung'],
 kurz=['Das Video zeigt, wie Ergebnisse das Programm verlassen: als GeoTIFF oder COG, als Bild mit World-Datei,','als Kartenblatt im PDF und als GeoJSON.'],
 schritte=['Mit Strg+T die ausgewählte Ebene als GeoTIFF speichern; „Cloud Optimized GeoTIFF (COG)“ eignet sich für Dateien, die im Netz liegen.','Mit Strg+Umschalt+W die Karte als PNG oder JPEG speichern; die World-Datei daneben trägt ihre Lage.','Mit Strg+Umschalt+P das Kartenblatt öffnen, Titel, Papier und Maßstab festlegen und bei Bedarf „Gitterlinien über der Karte“ anhaken.','„Exportieren“ schreibt das PDF mit Legende, Maßstab, Nordpfeil und Koordinaten am Rand.','Mit Strg+Umschalt+J Höhenlinien im gewünschten Abstand als GeoJSON speichern.','Eine Messung mit Strg+Umschalt+Y ebenso als GeoJSON speichern.'],
 tasten=[('Strg+T','Ebene als GeoTIFF'),('Strg+Umschalt+W','Karte als Bild'),('Strg+Umschalt+P','Kartenblatt als PDF'),('Strg+Umschalt+J','Höhenlinien als GeoJSON'),('Strg+Umschalt+Y','Messung als GeoJSON')],
 siehe=['E04 Ebenen und Projekt','E06 Messen und Profil','E10 Oracle GeoRaster'],
 nachweise=hoehen('Stand 2009')+SCHLUSS)
if __name__=='__main__': B.zeig(p1)
