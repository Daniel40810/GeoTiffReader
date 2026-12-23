"""E04 „Ebenen und Projekt“ – das Drehbuch."""
from helfer import *
B=Buch('e04'); F=B.F
SKALA=(1290,560,1.35); LISTE=(549,340,1.4); BEIDE=(800,440,1.2)
t0=B.anfang('E04','Ebenen und Projekt','Kacheln  ·  Farbskala  ·  Deckkraft  ·  Reihenfolge  ·  Speichern')
F.platte(0,'leer'); F.mz=[(-2,-1,(1660,560))]
# ---- 1 Kacheln
t=t0-.1; F.kapitel(t0,'Ebenen'); e=F.sprich(t,'s10'); B.bringe(t+.3,1.9,(560,400),'4 Kacheln'); z=F.reihe(t+2.35,'oeffnen',8,danach='kacheln',fade=.3); F.heb(z+.35,max(e,z+1.2)+.2,'karte',0,.4)
t=max(e,z+1.4)+.9; e=F.sprich(t,'s11',x=760); F.kamera(t-.1,1.1,*MITTE); B.klicke(t+1.55,'getrennt',.8,.4); B.klicke(t+3.95,'gemeinsam',.1,.4)
# ---- 2 Auflage
t=max(e,t+5.0)+.6; F.kapitel(t,'Deckkraft'); F.platte(t-.1,'eins',fade=0); F.kamera(t-.2,1.1,*GANZ); e=F.sprich(t,'s20'); F.platte(t+2.35,'gletscher',fade=.5)
t=e+.75; F.kamera(t-.4,1.1,*LINKS); e=F.sprich(t,'s21',x=1240); z=B.zug('durch',t+.9,1.8); z=B.zug('wieder',z+.45,1.2,'gedeckt')
# ---- 3 Reihenfolge
t=max(e,z)+.6; F.kapitel(t,'Reihenfolge'); F.kamera(t-.2,1.0,*LISTE); e=F.sprich(t,'s30',x=1240); B.klicke(t+.75,'aus',.7); B.klicke(t+2.0,'an',.1); B.klicke(t+3.1,'tiefer',.6); B.klicke(t+4.75,'hoeher',.6)
# ---- 4 Projekt
t=max(e,t+5.4)+.6; F.kapitel(t+.1,'Projekt'); F.kamera(t-.2,1.1,*GANZ); z=B.zug('drehen',t+.5,1.8); z=B.rolle('naeher',z+.35,'blick'); t=z+.35
e=F.sprich(t,'s40'); F.taste(t+.1,t+1.6,'Strg','S'); F.platte(t+.5,'speichern',fade=.35); F.kamera(t+.5,1.0,*B.auf('speichern_feld',1.2,dy=40)); F.platte(e+.1,'gespeichert',fade=.35); F.kamera(e+.05,1.0,*GANZ)
t=e+1.5; e=F.sprich(t,'s41'); F.platte(t-.2,'geleert',fade=.4); B.bringe(t+.15,1.3,(560,400),'Spitzbergen.gtstudio'); z=F.reihe(t+1.6,'zurueck',8,danach='da',fade=.3)
p1=B.ende(max(e,z+1.5)+1.0,[(('Strg','S'),'Projekt speichern'),(('Strg','Umschalt','G'),'Farbskala gemeinsam oder einzeln'),(('Alt','↑'),'Ebene nach oben, mit ↓ nach unten')],'E05  ·  Auswertung')
ABSPANN=p1
BESCHREIBUNG=dict(titel='Ebenen und Projekt',staffel='2 - Arbeiten',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Ebenen','Kacheln','Farbskala','Deckkraft','Auflage','Gletscher','Reihenfolge','Sichtbarkeit','Projekt','Speichern','gtstudio'],
 kurz=['Das Video zeigt, wie mehrere Raster als Ebenen zusammenliegen: Kacheln schließen aneinander an,','Auflagen wie Gletscherflächen legen sich auf das Gelände, und ein Projekt hebt alles zusammen auf.'],
 schritte=['Mehrere Dateien gemeinsam ins Fenster ziehen, jede wird eine Ebene.','Rechts unter „Farbskala“ das Häkchen „Für alle Ebenen gemeinsam“ gesetzt lassen: Gleiche Höhen haben dann in allen Ebenen dieselbe Farbe.','Eine Auflage öffnen, etwa Gletscherflächen; sie legt sich auf das Gelände, das die Höhen formen.','Links unter „Ausgewählte Ebene“ den Regler „Deckkraft“ ziehen, bis die Ebenen darunter durchscheinen.','Mit dem Häkchen in der Liste eine Ebene ausblenden und wieder zeigen.','Mit den Pfeilen unter der Liste die ausgewählte Ebene nach oben oder unten schieben.','Mit Strg+S das Projekt speichern; es hält Dateien, Farben und Blick fest.','Das Projekt später öffnen oder ins Fenster ziehen: Alles liegt da, wo es war. Die Pfade sind auch relativ gespeichert, der ganze Ordner darf also umziehen.'],
 tasten=[('Strg+S','Projekt speichern'),('Strg+Umschalt+S','Projekt speichern unter'),('Strg+Umschalt+O','Projekt öffnen'),('Strg+H','ausgewählte Ebene ein- und ausblenden'),('Strg+Umschalt+H','nur diese Ebene zeigen'),('Alt+Pfeil auf','Ebene nach oben'),('Alt+Pfeil ab','Ebene nach unten'),('Strg+Umschalt+G','Farbskala gemeinsam oder einzeln')],
 siehe=['E03 Farben, Licht, Überhöhung','E05 Auswertung','E08 Zwei Zeiten vergleichen'],
 nachweise=hoehen('Stand 2009')+['Gletscherflächen: König, M., Kohler, J., Nuth, C. (2013), Glacier Area Outlines - Svalbard 1936-2010,','Norwegian Polar Institute, CC BY 4.0, https://doi.org/10.21334/NPOLAR.2013.89F430F8; für dieses Video in ein Raster gewandelt.']+SCHLUSS)
if __name__=='__main__': B.zeig(p1)
