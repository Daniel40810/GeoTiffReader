"""E09 „Koordinaten“ – das Drehbuch."""
from helfer import *
B=Buch('e09'); F=B.F
UNTEN=(1010,610,1.5)
t0=B.anfang('E09','Koordinaten','Statuszeile  ·  Ecken  ·  Eigener Punkt  ·  Umprojizieren')
F.platte(0,'offen'); F.mz=[(-2,-1,(1000,620))]
# ---- 1 Statuszeile
t=t0-.1; F.kapitel(t0,'Statuszeile'); e=F.sprich(t,'s10',oben=True); F.maus(t+.8,'zeig_von',.8); F.kamera(t+.5,1.2,*UNTEN); a=t+.95; z=F.reihe(a,'zeigen',danach='gezeigt',fade=0); F.zieh(a,a+2.6,'zeig_bis',taste=False); F.heb(t+1.5,max(e,z)+.2,'angaben',2,.35)
t=max(e,z)+.6; e=F.sprich(t,'s11',oben=True); F.taste(t+.3,t+2.6,'Strg','Umschalt','K'); F.platte(t+1.1,'grad',fade=.25); F.platte(t+2.1,'minuten',fade=.25); F.taste(t+3.2,t+4.9,'Strg','C'); F.platte(t+3.7,'kopiert',fade=.25); F.kamera(t-.2,1.1,1202,676,2.3); F.kamera(t+3.0,.9,334,676,2.3)
# ---- 2 Fenster
t=max(e,t+5.0)+.7; F.kapitel(t+.1,'Umrechnen'); F.kamera(t-.3,1.0,*B.auf('fenster_feld',1.12,dy=36)); e=F.sprich(t,'s20'); F.taste(t+.05,t+1.4,'Strg','G'); F.platte(t+.45,'fenster',fade=.4); F.maus(t+1.6,(1180,560,0,0),.9); F.heb(t+2.6,e+.3,'tabelle',4,.45)
t=e+.7; e=F.sprich(t,'s21',oben=True); F.klick(t+1.0,'breite',.8,.4); z=F.reihe(t+1.2,'breite',7); F.klick(z+.35,'laenge',.5,.4); z=F.reihe(z+.5,'laenge',7); F.platte(z+.25,'getippt',fade=.2)
t=max(e,z+.8)+.35; F.platte(t+.1,'vor_finden'); F.klick(t+.55,'finden',.6); F.platte(t+.7,'markiert',fade=.5); F.kamera(t+.7,1.1,*MITTE); F.maus(t+1.6,(1190,690,0,0),.8); t+=1.2; e=F.sprich(t,'s22'); F.heb(t+.4,t+1.5,'marke_karte',0,.35); F.heb(t+1.55,t+2.9,'marke_land',0,.35)
# ---- 3 Umprojizieren
t=max(e,t+2.9)+.7; F.kapitel(t,'Umprojizieren'); e=F.sprich(t,'s30'); F.platte(t-.1,'um',fade=.45); F.kamera(t-.2,1.1,*B.auf('um_feld',1.35,dy=40)); F.klick(t+2.4,'suche',.8,.5); z=F.reihe(t+2.7,'nummer',4); F.platte(z+.2,'gefunden',fade=.2)
t=max(e,z)+.4; e=F.sprich(t,'s31'); x,y=F.ort('um_feld'); F.heb(t+.2,e+.1,[x-366,y+76,560,70],0,.45); t=e+.3; F.platte(t+.1,'vor_umrechnen'); F.klick(t+.55,'umrechnen',.7); F.platte(t+.7,'gedreht',fade=.6); F.kamera(t+.7,1.1,*MITTE); F.platte(t+2.0,'eingepasst',fade=.5)
# ---- 4 Zusammen
t+=3.6; F.kapitel(t,'Zusammen'); e=F.sprich(t,'s40'); F.platte(t+.9,'zusammen',fade=.5); z=B.zug('drehen',t+2.4,2.0,'ende')
p1=B.ende(max(e,z)+1.0,[(('Strg','G'),'Koordinaten'),(('Strg','Umschalt','K'),'Schreibweise wechseln'),(('Alt','Umschalt','Z'),'Umprojizieren')],'E10  ·  Oracle GeoRaster')
ABSPANN=p1
BESCHREIBUNG=dict(titel='Koordinaten',staffel='3 - Vertiefen',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Koordinaten','Koordinatensystem','EPSG','Statuszeile','Länge','Breite','WGS 84','UTM','Umrechnen','Punkt','Umprojizieren','Auflösung','Zellgröße'],
 kurz=['Das Video zeigt, wo die Koordinaten stehen, wie sie sich umrechnen lassen, wie ein eigener Punkt','ins Bild kommt und wie eine Ebene in ein anderes Koordinatensystem wechselt.'],
 schritte=['Den Zeiger über Karte oder Gelände führen: Die Statuszeile nennt Koordinate, Wert und Zelle.','Mit Strg+Umschalt+K die Schreibweise wechseln: System der Datei, Grad oder Grad, Minuten und Sekunden.','Mit Strg+C die Koordinate unter der Maus kopieren.','Mit Strg+G das Fenster „Koordinaten“ öffnen: Ecken und Mitte stehen im System der Datei und umgerechnet da.','Unter „Eigener Punkt“ zuerst die Breite, dann die Länge eintragen, hier 78,1297 und 15,6942, den höchsten Punkt des Ausschnitts.','„Im Bild zeigen“ markiert die Stelle in Karte und Gelände; Strg+Umschalt+D entfernt die Markierung.','„Umprojizieren und Auflösung ändern“ öffnen und ein System suchen, nach Nummer oder Name, hier 3035, das europäische LAEA.','Größe und Genauigkeit prüfen, dann „Als neue Ebene“ anklicken.','Weitere Ebenen öffnen: Das Programm rechnet jede auf das System der Ansicht um.'],
 tasten=[('Strg+G','Koordinaten'),('Strg+Umschalt+K','Schreibweise wechseln'),('Strg+C','Koordinate kopieren'),('Strg+Umschalt+D','Markierung entfernen'),('Alt+Umschalt+Z','Umprojizieren und Auflösung ändern')],
 siehe=['E02 Karte und Gelände','E04 Ebenen und Projekt','E10 Oracle GeoRaster'],
 nachweise=hoehen('Stand 2009')+['Gletscherflächen: König, M., Kohler, J., Nuth, C. (2013), Glacier Area Outlines - Svalbard 1936-2010,','Norwegian Polar Institute, CC BY 4.0, https://doi.org/10.21334/NPOLAR.2013.89F430F8; für dieses Video in ein Raster gewandelt.']+SCHLUSS)
if __name__=='__main__': B.zeig(p1)
