"""E08 „Zwei Zeiten vergleichen“ – das Drehbuch."""
from helfer import *
B=Buch('e08'); F=B.F
KARTE=(640,472,1.2)
t0=B.anfang('E08','Zwei Zeiten vergleichen','Rasterrechner  ·  Unterschied  ·  Statistik  ·  Volumen')
F.platte(0,'offen'); F.mz=[(-2,-1,(1000,620))]
# ---- 1 Unterschied
t=t0-.1; F.kapitel(t0+.1,'Unterschied'); e=F.sprich(t,'s10'); F.platte(t+.35,'rechner',fade=.35); F.kamera(t+.3,1.1,*B.auf('rechner_feld',1.1,dy=60)); F.maus(t+2.3,'formel',.8,.3); z=F.reihe(t+2.9,'formel',6); t=max(e,z)+.2; F.platte(t+.2,'vor_rechne'); F.klick(t+.6,'rechne',.6); F.platte(t+.72,'unterschied',fade=.5); F.kamera(t+.8,1.1,*MITTE)
t+=1.7; e=F.sprich(t,'s11'); F.maus(t+1.6,'naeher_hier',.8); z=B.rolle('naeher',t+2.6,'nah')
# ---- 2 Bedingung
t=max(e,z)+.7; F.kapitel(t,'Bedingung'); e=F.sprich(t,'s20'); F.platte(t-.1,'aendern',fade=.4); F.kamera(t-.2,1.0,*B.auf('aendern_feld',1.1,dy=60)); F.maus(t+.7,'wenn_feld',.6,.3); z=F.reihe(t+1.0,'wenn',11); t=max(e,z)+.3; F.platte(t+.3,'vor_uebernehmen'); F.klick(t+.7,'uebernehmen',.6); F.platte(t+.82,'eingegrenzt',fade=.5); F.kamera(t+.8,1.0,*MITTE)
t+=2.6; F.platte(t,'alle',fade=.5)
# ---- 3 Statistik
t+=1.3; F.kapitel(t,'Statistik'); F.platte(t-.1,'statistik',fade=.45); F.kamera(t-.2,1.1,*B.auf('statistik_feld',1.15,dy=50)); e=F.sprich(t,'s30'); m=F.orte['mittelwert']; F.heb(t+2.2,e+.6,[m[0]-8,m[1]-6,250,m[3]+12],0,.45)
# ---- 4 Volumen
t=e+1.0; F.kapitel(t,'Volumen'); F.platte(t-.1,'alle',fade=.45); F.kamera(t-.3,1.1,*KARTE); e=F.sprich(t,'s40'); z=B.rolle('wieder_nah',t+.3); B.klicke(z+.6,'vieleck',.5,.15); z=B.ecken('flaeche',z+1.3,7,.4); F.platte(z,'umrandet',fade=.2)
t=max(e,z)+.5; F.platte(t,'volumen',fade=.4); F.kamera(t-.1,1.0,*GANZ); B.waehle('bezug',t+1.1,t+1.8,t+2.3); F.platte(t+2.7,'bezug_da',fade=.2); B.waehle('mit',t+3.4,t+4.0,t+4.4); F.platte(t+4.9,'abtrag',fade=.35)
t+=3.0; e=F.sprich(t,'s41',x=560); F.kamera(t+1.6,1.1,*B.auf('volumen_feld',1.4,dx=-60)); F.heb(t+3.9,e+.7,[842,429,340,21],2,.45)
p1=B.ende(e+1.8,[(('Alt','Umschalt','E'),'Rasterrechner'),(('Alt','Umschalt','T'),'Statistik und Histogramm'),(('Alt','Umschalt','O'),'Volumen')],'E09  ·  Koordinaten')
ABSPANN=p1
BESCHREIBUNG=dict(titel='Zwei Zeiten vergleichen',staffel='3 - Vertiefen',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Vergleich','Veränderung','Rasterrechner','Formel','wenn','Unterschied','Gletscher','Statistik','Mittelwert','Volumen','Abtrag','Auftrag','Bezugsfläche'],
 kurz=['Das Video vergleicht das Gelände von 1990 und 2009 auf Spitzbergen: Der Rasterrechner zeigt den Unterschied,','eine Bedingung grenzt ihn auf die Gletscher ein, Statistik und Volumen nennen die Zahlen dazu.'],
 schritte=['Beide Raster öffnen, hier Spitzbergen 1990 und 2009; dazu die Flächen der Gletscher.','Den Rasterrechner öffnen. Jede Ebene hat dort einen Buchstaben.','Als Formel „b - a“ eintragen und „Als neue Ebene“ anklicken. Die Palette „Abweichung“ zeigt Verluste blau und Zuwachs rot.','Bei ausgewählter Formel-Ebene den Rasterrechner noch einmal öffnen: Die Formel lässt sich ändern.','„wenn(c > 0; b - a; leer)“ eintragen und „Ebene ändern“ anklicken: Nur noch Zellen auf den Gletschern zählen.','Mit „Statistik und Histogramm“ den Mittelwert ablesen, hier rund −11 Meter.','Mit dem Vieleck einen Gletscher umfahren und die Ebene von 2009 auswählen.','„Volumen“ öffnen, als Bezugsfläche „Andere Ebene“ und als Vergleich die Ebene von 1990 wählen.','„Abtrag“ nennt, was seitdem fehlt, „Auftrag“, was dazugekommen ist, „Bilanz“ den Unterschied.'],
 tasten=[('Alt+Umschalt+E','Rasterrechner'),('Alt+Umschalt+T','Statistik und Histogramm'),('Alt+Umschalt+G','Fläche messen'),('Alt+Umschalt+O','Volumen')],
 siehe=['E05 Auswertung','E06 Messen und Profil','E09 Koordinaten'],
 nachweise=hoehen('Stand 1990 und 2009')+['Gletscherflächen und Umriss nach: König, M., Kohler, J., Nuth, C. (2013), Glacier Area Outlines - Svalbard 1936-2010,','Norwegian Polar Institute, CC BY 4.0, https://doi.org/10.21334/NPOLAR.2013.89F430F8; Umriss für dieses Video vereinfacht.','Der Mittelwert gilt für die Flächen, die 2010 vergletschert waren, im gezeigten Ausschnitt.']+SCHLUSS)
if __name__=='__main__': B.zeig(p1)
