"""E05 „Auswertung“ – das Drehbuch."""
from helfer import *
B=Buch('e05'); F=B.F
t0=B.anfang('E05','Auswertung','Hangneigung  ·  Schummerung  ·  Höhenlinien  ·  Statistik')
F.platte(0,'offen'); F.mz=[(-2,-1,(1000,620))]
# ---- 1 Hangneigung
t=t0-.1; F.kapitel(t0,'Hangneigung'); e=F.sprich(t,'s10'); B.klicke(t+.95,'neigung',.8); F.platte(t+1.6,'hang'); F.kamera(t+1.7,1.1,*MITTE); z=B.zug('drehen',t+2.6,2.4,'gedreht')
t=max(e,z)+.9; e=F.sprich(t,'s11',x=1240); F.kamera(t-.2,1.1,549,412,1.4); B.waehle('prozent',t+1.1,t+1.9,t+2.4); F.heb(t+3.0,t+4.4,'legende',0,.4)
# ---- 2 Weitere
t=max(e,t+4.6)+.7; F.kapitel(t,'Weitere'); F.platte(t-.2,'blank',fade=.4); F.kamera(t-.3,1.0,*GANZ); e=F.sprich(t,'s20'); B.klicke(t+.55,'menue',.7,.12); B.klicke(t+1.35,'richtung_klick',.5); F.platte(t+1.75,'richtung'); F.kamera(t+1.5,1.0,*MITTE); F.maus(t+2.5,(1190,690,0,0),.8)
d=1.4
for i,n in enumerate(('hillshade','roughness','position','curvature')): F.platte(t+2.35+d*i,n,fade=.3)
# ---- 3 Höhenlinien
t=max(e,t+2.35+4*d)+.8; F.kapitel(t,'Höhenlinien'); F.platte(t-.2,'linien',fade=.45); F.kamera(t-.2,1.1,640,472,1.2); e=F.sprich(t,'s30'); z=B.rolle('naeher',t+2.2,'nah')
t=max(e,z)+1.2; e=F.sprich(t,'s31',x=1240); F.kamera(t-.2,1.1,549,523,1.4); F.klick(t+.65,'abstand',.6,.4); z=F.reihe(t+.8,'getippt',7); F.platte(z+.15,'weiter',fade=.3); B.waehle('farbe',t+2.15,t+2.75,t+3.15); z=B.zug('strich',t+3.9,1.0,'kraeftig')
# ---- 4 Statistik
t=max(e,z)+1.3; F.kapitel(t,'Statistik'); F.platte(t-.1,'statistik',fade=.45); F.kamera(t-.2,1.1,*B.auf('statistik_feld',1.15,dy=50)); e=F.sprich(t,'s40'); F.maus(t+1.4,'zeig_von',.9); a=t+1.6; z=F.reihe(a,'zeigen',fade=0); F.zieh(a,a+2.6,'zeig_bis',taste=False)
t=max(e,z)+.8; e=F.sprich(t,'s41'); B.klicke(t+.7,'kopieren',.7)
p1=B.ende(e+1.7,[(('Alt','Umschalt','H'),'Hangneigung'),(('Alt','Umschalt','C'),'Höhenlinien'),(('Alt','Umschalt','T'),'Statistik und Histogramm')],'E06  ·  Messen und Profil')
ABSPANN=p1
BESCHREIBUNG=dict(titel='Auswertung',staffel='2 - Arbeiten',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Auswertung','Hangneigung','Hangrichtung','Schummerung','Rauheit','Lageindex','Krümmung','Höhenlinien','Statistik','Histogramm','Grad','Prozent'],
 kurz=['Das Video zeigt, was sich aus Höhen berechnen lässt: Neigung, Richtung und Form der Hänge,','Höhenlinien in passendem Abstand und die Verteilung der Werte als Histogramm.'],
 schritte=['Die Ebene mit den Höhen auswählen.','In der Werkzeugleiste das Dreieck anklicken: Die Hangneigung entsteht als neue Ebene.','Links unter „Ausgewählte Ebene“ das Maß von „In Grad“ auf „In Prozent“ stellen.','Im Menü „Auswertung“ Hangrichtung, Schummerung, Rauheit, Lageindex oder Krümmung wählen; die Ebene mit den Höhen muss dafür ausgewählt sein.','Mit „Höhenlinien“ eine Ebene aus Linien anlegen; ihr Abstand passt sich dem Raster an, feinere Linien erscheinen beim Heranzoomen.','Links den Abstand eintragen und Farbe und Strichstärke wählen.','Mit „Statistik und Histogramm“ sehen, wie sich die Werte verteilen; der Zeiger im Histogramm nennt Bereich und Anteil.','Mit „Kopieren“ die Werte als Tabelle in die Zwischenablage legen und in Excel einfügen.'],
 tasten=[('Alt+Umschalt+H','Hangneigung'),('Alt+Umschalt+R','Hangrichtung'),('Alt+Umschalt+S','Schummerung'),('Alt+Umschalt+U','Rauheit'),('Alt+Umschalt+I','Lageindex'),('Alt+Umschalt+K','Krümmung'),('Alt+Umschalt+V','nächstes Maß'),('Alt+Umschalt+C','Höhenlinien'),('Alt+Umschalt+Komma','Höhenlinien dichter'),('Alt+Umschalt+Punkt','Höhenlinien weiter auseinander'),('Alt+Umschalt+T','Statistik und Histogramm')],
 siehe=['E03 Farben, Licht, Überhöhung','E06 Messen und Profil','E08 Zwei Zeiten vergleichen'],
 nachweise=hoehen('Stand 2009')+SCHLUSS)
if __name__=='__main__': B.zeig(p1)
