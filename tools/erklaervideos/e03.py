"""E03 „Farben, Licht, Überhöhung“ – das Drehbuch."""
from schnitt import *; from karten import *
F=Film('e03'); F.crf=22
GANZ=(768,432,1.); LINKS=(549,440,1.4); MITTE=(914,460,1.25); RECHTS=(987,420,1.4)
def waehle(n,t,zeig,nimm):
    """Aufklappen bei t, auf den Eintrag zeigen bei zeig, nehmen bei nimm."""
    F.klick(t,n+'_auf',.7,.6); F.platte(t-.15,'vor_'+n+'_auf'); F.platte(t+.08,n+'_auf',fade=.15); F.maus(zeig,n+'_eintrag',min(.6,zeig-t-.1),.6); F.platte(zeig-.1,n+'_zeig'); F.klick(nimm); F.platte(nimm+.1,n,fade=.35)
def zug(n,t,d,danach=None):
    """Ein Regler wird gezogen; liefert das Ende."""
    F.maus(t-.15,n+'_von',.6); z=F.reihe(t,n,danach=danach,fade=0); F.zieh(t,t+d,n+'_bis'); return z
# ---- Vorspann
s00=1.5; e=F.sprich(s00,'s00'); titel_ende=e+.6; blende1=1.15; t0=titel_ende+blende1
vor=vorspann('E03','Farben, Licht, Überhöhung','Paletten  ·  Klassen  ·  Lichtrichtung  ·  Maßstäblich oder gestreckt')
F.szene(0,titel_ende,vor); F.szene(titel_ende,t0,blende(lambda s,a:vor(s,a,a,9),lambda s,a:s.ansicht(a),blende1))
F.platte(0,'offen'); F.kam=[(0,GANZ)]; F.mz=[(-2,-1,(560,560))]; F.zeigersicht=[(titel_ende,999)]
# ---- 1 Paletten
t=t0-.1; F.kapitel(t0,'Paletten'); e=F.sprich(t,'s10',x=1240); F.kamera(t+.35,1.2,*LINKS); waehle('palette',t+2.0,t+3.5,t+4.4)
t=max(e,t+5.3)+.45; e=F.sprich(t,'s11'); F.kamera(t-.2,1.0,*MITTE); F.maus(t+.6,(640,700,0,0),.9); F.taste(t+.05,t+1.35,'F8'); F.platte(t+.45,'blatt_glut',fade=.25); F.taste(t+1.75,t+4.35,'Umschalt','F8')
for i,n in enumerate(('viridis','meer','atlas','elevation')): F.platte(t+2.1+.62*i,'blatt_'+n,fade=.25)
# ---- 2 Klassen
t=max(e,t+4.5)+.45; F.kapitel(t,'Klassen'); e=F.sprich(t,'s20',x=1240); F.kamera(t-.2,1.0,*LINKS); waehle('klassen',t+.95,t+1.5,t+1.85); waehle('anzahl',t+3.1,t+3.65,t+4.15)
t=max(e,t+4.8)+.45; e=F.sprich(t,'s21',x=1240); z=zug('weniger',t+.9,1.2,'vier')
# ---- 3 Licht
t=max(e,z)+1.0; F.kapitel(t,'Licht'); F.platte(t-.15,'verlauf',fade=.45); F.kamera(t-.25,1.2,*RECHTS); e=F.sprich(t,'s30'); z=zug('licht_links',t+1.0,3.0); z=zug('licht_zurueck',z+.2,2.4)
t=max(e,z)+.35; e=F.sprich(t,'s31'); z=zug('licht_flach',t+.55,1.8,'flach'); z=zug('licht_hoch',max(e,z)+.75,1.0)
# ---- 4 Überhöhung
t=z+.5; F.kapitel(t,'Überhöhung'); F.platte(t-.15,'gross',fade=.5); F.kamera(t-.2,1.1,916,462,1.24); e=F.sprich(t,'s40'); F.maus(t+.95,'neig_von',.8); a=t+1.1; z=F.reihe(a,'neigen',danach='geneigt',fade=0); F.zieh(a,a+1.4,'neig_bis')
t=max(e,z)+.45; e=F.sprich(t,'s41'); z=zug('flacher',t+.7,2.6,'eins')
t=max(e,z)+.9; e=F.sprich(t,'s42'); F.klick(t+.9,'passend',.6); F.platte(t+.75,'vor_passend'); F.platte(t+1.0,'passend',fade=.45); F.platte(t+2.6,'ende',fade=.3); F.kamera(t+1.7,1.8,*GANZ)
# ---- Abspann
p1=e+1.2; ab=1.1
aus=abspann([(('F8',),'nächste Palette'),(('Strg','J'),'Schummerung ein und aus'),(('Strg','M'),'Höhen maßstäblich zeigen')],'E04  ·  Ebenen und Projekt')
s90=p1+ab+.3; e=F.sprich(s90,'s90'); schluss=e+3.9
F.szene(p1,p1+ab,blende(lambda s,a:s.ansicht(a),lambda s,a:aus(s,a-p1-ab*.55,a,99),ab)); F.szene(p1+ab,schluss,lambda s,t,a,d:aus(s,a-p1-ab*.55,a,schluss-p1-ab*.55))
F.fertig(math.ceil(schluss*FPS)/FPS)
ABSPANN=p1
BESCHREIBUNG=dict(titel='Farben, Licht, Überhöhung',staffel='1 - Einstieg',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Palette','Farbverlauf','Klassen','Einteilung','Schummerung','Licht','Lichtrichtung','Überhöhung','maßstäblich','Darstellung'],
 kurz=['Das Video zeigt, wie Palette, Klassen, Licht und Überhöhung das Bild eines Geländes verändern,','und wie die Einstellung zurück zum Vorschlag des Programms führt.'],
 schritte=['Die Ebene in der Liste auswählen; ihre Farben stehen links unter „Ausgewählte Ebene“.','Unter „Palette“ eine der neun eingebauten Paletten wählen, oder mit F8 und Umschalt+F8 durchblättern.','Unter „Darstellung“ von „Farbverlauf“ auf „Klassen“ wechseln.','Unter „Einteilung“ festlegen, wie die Grenzen entstehen: runde Grenzen, gleiche Abstände, gleich viele Zellen oder jeder Wert eine Klasse.','Mit dem Regler darunter die höchste Zahl der Klassen einstellen.','Rechts unter „Licht“ die Richtung des Lichts mit dem oberen Regler ändern; der Startwert ist Nordwest.','Mit dem unteren Regler das Licht tiefer stellen; flaches Licht zeigt feine Formen.','Unter „Überhöhung“ den Regler ziehen: 1-fach zeigt die Höhen maßstäblich.','Mit „Passend“ kehrt der Vorschlag für dieses Gelände zurück.'],
 tasten=[('F8','nächste Palette'),('Umschalt+F8','vorige Palette'),('Strg+U','Palette umkehren'),('Alt+Umschalt+1','Farbverlauf'),('Alt+Umschalt+2','Klassen'),('Strg+J','Schummerung ein und aus'),('Strg+M','Höhen maßstäblich'),('Strg+Umschalt+M','passende Überhöhung')],
 siehe=['E02 Karte und Gelände','E04 Ebenen und Projekt','E05 Auswertung'],
 nachweise=['Höhen: Norwegian Polar Institute (2014), Terrengmodell Svalbard (S0 Terrengmodell), Stand 2009, CC BY 4.0,','https://doi.org/10.21334/NPOLAR.2014.DCE53A47; Ausschnitt aus den Beispieldaten von xDEM','(https://github.com/GlacioHack/xdem-data).','Bilder: GeoTIFF Studio 1.0.0; Bewegungen Bild für Bild aufgenommen.','Musik: G. Verdi, La Traviata, Preludio. Noten: Mutopia Project (Mutopia-2008/01/13-1213, Satz Alberto Corella),','CC0 1.0; für diese Videos neu besetzt und mit FluidSynth und MuseScore_General eingespielt.','Stimme: Piper, deutsche Stimme „Thorsten“ (CC0). Computerstimme.'])
if __name__=='__main__': print('Dauer %.2f'%F.dauer,[(round(a,1),n) for a,n in F.kap],'Abspann %.1f'%p1)
