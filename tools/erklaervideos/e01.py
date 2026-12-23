"""E01 „Rundgang“ – das Drehbuch."""
from schnitt import *; from karten import *
F=Film('e01'); F.crf=22
GANZ=(768,432,1.); MITTE=(914,460,1.25)
def auf(n,z,dx=0,dy=0): x,y=F.ort(n); return (x+dx,y+dy,z)
sanft=[]
_app=F.app
def app(t):
    b,k=_app(t)
    for a,d,n in sanft:
        if a<=t<a+d: p=weich((t-a)/d); b=cv2.addWeighted(b,p,F._warp((n,1),k),1-p,0)
    return b,k
F.app=app
# ---- Vorspann
s00=1.5; e=F.sprich(s00,'s00'); titel_ende=e+.35; blende1=1.15; t0=titel_ende+blende1
vor=vorspann('E01','Rundgang','Ansehen  ·  Auswerten  ·  Messen  ·  Vergleichen  ·  Weitergeben')
F.szene(0,titel_ende,vor); F.szene(titel_ende,t0,blende(lambda s,a:vor(s,a,a,9),lambda s,a:s.ansicht(a),blende1))
F.platte(0,'offen'); F.kam=[(0,GANZ)]; F.mz=[(-2,-1,(700,640))]; F.zeigersicht=[(titel_ende,999)]
# ---- 1 Ansehen
t=t0-.1; F.kapitel(t0,'Ansehen'); e=F.sprich(t,'s10'); F.heb(t+.15,t+1.25,'karte',0,.4); F.maus(t+1.75,'dreh_von',.9); a=t+1.95; z=F.reihe(a,'drehen',danach='gedreht',fade=0); F.zieh(a,a+2.8,'dreh_bis')
t=max(e,z)+.4; e=F.sprich(t,'s11'); F.heb(t+.5,t+2.6,'links',0,.45); F.heb(t+2.9,e+.3,'rechts',0,.45)
t=e+.6; e=F.sprich(t,'s12'); F.platte(t+.15,'everest',fade=.5); F.kamera(t+.2,1.2,*MITTE)
# ---- 2 Auswerten
t=e+.8; F.kapitel(t,'Auswerten'); F.platte(t-.25,'wieder',fade=.45); F.kamera(t-.3,.9,*GANZ); e=F.sprich(t,'s20'); F.klick(t+.95,'menue',.8); F.platte(t+.8,'vor_menue'); F.platte(t+1.02,'menue',fade=.12); F.klick(t+1.75,'neigung',.5,.3); F.platte(t+1.6,'vor_neigung'); F.platte(t+1.85,'hang',fade=.35); F.kamera(t+1.95,1.0,*MITTE)
F.platte(t+3.25,'richtung',fade=.35); F.platte(t+4.45,'linien',fade=.35); F.maus(t+3.0,(1000,760,0,0),.8)
# ---- 3 Messen
t=max(e,t+5.3)+.6; F.kapitel(t,'Messen'); e=F.sprich(t,'s30'); F.platte(t-.2,'lineal',fade=.35); F.klick(t+.5,'mess_0',.7); a=t+.6; z=F.reihe(a,'strecke_1'); F.zieh(a,a+.9,'mess_1',taste=False); F.kl.append(z+.02); a=z+.12; z=F.reihe(a,'strecke_2',danach='gemessen',fade=.1); F.zieh(a,a+.9,'mess_2',taste=False); F.kl+=[z+.02,z+.17]
a=z+.75; F.platte(a,'profil',fade=.35); F.kamera(a+.1,1.0,*auf('profil_feld',1.35))
# ---- 4 Vergleichen
t=max(e,a+2.6)+.5; F.kapitel(t,'Vergleichen'); F.platte(t-.25,'beide',fade=.4); F.kamera(t-.3,1.0,*auf('rechner_feld',1.1,dy=60)); e=F.sprich(t,'s40'); F.platte(t+.45,'rechner',fade=.25); F.maus(t+.8,'formel',.7,.3); z=F.reihe(t+1.0,'formel',7); F.platte(z+.2,'vor_rechne'); F.klick(z+.65,'rechne',.45); a=z+.75; F.platte(a,'unterschied',fade=.45); F.kamera(a+.1,1.1,*MITTE)
F.maus(a+1.2,'eis',.8); a=a+1.35; z=F.reihe(a,'naeher',danach='gletscher',fade=0); sanft.append((a,.4,'naeher'))
# ---- 5 Weitergeben
t=max(e,z+.7)+.6; F.kapitel(t,'Weitergeben'); e=F.sprich(t,'s50'); F.platte(t-.1,'blatt',fade=.5); F.kamera(t-.2,1.1,*auf('blatt_feld',1.32)); F.maus(t+1.2,(1230,750,0,0),1.)
t=e+.55; e=F.sprich(t,'s51'); F.platte(t-.1,'oracle',fade=.45); F.kamera(t-.2,1.0,*auf('oracle_feld',1.45))
# ---- 6 Finden
t=e+.75; F.kapitel(t,'Finden'); e=F.sprich(t,'s60'); F.taste(t+.05,t+1.5,'Strg','K'); F.kamera(t-.3,.9,*auf('suche_feld',1.3)); F.platte(t+.2,'suche',fade=.35); z=F.reihe(t+.95,'gesucht',10); F.taste(t+2.15,t+3.6,'F1'); F.platte(t+2.35,'hilfe',fade=.4); F.kamera(t+2.2,.9,*auf('hilfe_feld',1.15))
# ---- Abspann
p1=max(e,t+4.4)+.7; ab=1.1
aus=abspann([(('Strg','O'),'Datei öffnen'),(('Strg','K'),'Befehl suchen'),(('F1',),'Hilfe, auch ohne Internet')],'E02  ·  Karte und Gelände')
s90=p1+ab+.3; e=F.sprich(s90,'s90'); schluss=e+3.9
F.szene(p1,p1+ab,blende(lambda s,a:s.ansicht(a),lambda s,a:aus(s,a-p1-ab*.55,a,99),ab)); F.szene(p1+ab,schluss,lambda s,t,a,d:aus(s,a-p1-ab*.55,a,schluss-p1-ab*.55))
F.fertig(math.ceil(schluss*FPS)/FPS)
ABSPANN=p1
BESCHREIBUNG=dict(titel='Rundgang',staffel='1 - Einstieg',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Rundgang','Überblick','Karte','Gelände','Satellitenbild','Hangneigung','Hangrichtung','Höhenlinien','Messen','Höhenprofil','Rasterrechner','Gletscher','Kartenblatt','PDF','GeoRaster','Befehlssuche','Hilfe'],
 kurz=['Das Video führt einmal durch das ganze Programm: ansehen, auswerten, messen, vergleichen, weitergeben und finden.','Die anderen Videos vertiefen die einzelnen Themen.'],
 schritte=['Ein Raster öffnen: Links erscheint die Karte, rechts dasselbe als Gelände.','Das Gelände mit gedrückter Maustaste drehen.','Links stehen die Ebenen mit ihren Farben, rechts Messen, Überhöhung und Licht.','Auch Luft- und Satellitenbilder öffnen; liegen sie weit entfernt, blendet das Programm die anderen Ebenen aus.','Im Menü „Auswertung“ Hangneigung, Hangrichtung oder Höhenlinien wählen; jede wird eine neue Ebene.','Mit dem Lineal Punkte auf der Karte anklicken, ein Doppelklick schließt die Strecke ab.','Mit „Höhenprofil“ den Schnitt durch das Gelände entlang der Strecke zeigen.','Mit zwei Rastern derselben Gegend den Rasterrechner öffnen und „b - a“ eintragen: Das Ergebnis zeigt den Unterschied.','Unter „Datei“ und „Exportieren“ die Karte als Kartenblatt im PDF, als Bild oder als GeoTIFF speichern.','Unter „Datei“ und „Oracle“ eine Ebene als GeoRaster in der Datenbank ablegen.','Mit Strg+K einen Befehl nach seinem Namen suchen, mit F1 die Hilfe öffnen.'],
 tasten=[('Strg+O','Datei öffnen'),('Alt+Umschalt+H','Hangneigung'),('Alt+Umschalt+R','Hangrichtung'),('Alt+Umschalt+C','Höhenlinien'),('Alt+Umschalt+D','Strecke messen'),('Alt+Umschalt+P','Höhenprofil'),('Alt+Umschalt+E','Rasterrechner'),('Strg+Umschalt+P','Kartenblatt als PDF'),('Strg+Umschalt+L','Ebene als GeoRaster speichern'),('Strg+K','Befehl suchen'),('F1','Hilfe')],
 siehe=['E02 Karte und Gelände','E03 Farben, Licht, Überhöhung'],
 nachweise=['Höhen: Norwegian Polar Institute (2014), Terrengmodell Svalbard (S0 Terrengmodell), Stand 1990 und 2009, CC BY 4.0,','https://doi.org/10.21334/NPOLAR.2014.DCE53A47; Ausschnitt aus den Beispieldaten von xDEM','(https://github.com/GlacioHack/xdem-data).','Satellitenbild: Landsat 7, 30.10.2000, U.S. Geological Survey; aus den Beispieldaten von GeoUtils','(https://github.com/GlacioHack/geoutils-data).','Bilder: GeoTIFF Studio 1.0.0, aufgenommen ohne Datenbank; Bewegungen Bild für Bild.','Musik: G. Verdi, La Traviata, Preludio. Noten: Mutopia Project (Mutopia-2008/01/13-1213, Satz Alberto Corella),','CC0 1.0; für diese Videos neu besetzt und mit FluidSynth und MuseScore_General eingespielt.','Stimme: Piper, deutsche Stimme „Thorsten“ (CC0). Computerstimme.'])
if __name__=='__main__': print('Dauer %.2f'%F.dauer,[(round(a,1),n) for a,n in F.kap],'Abspann %.1f'%p1)
