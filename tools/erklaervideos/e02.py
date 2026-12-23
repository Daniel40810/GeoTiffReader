"""E02 „Karte und Gelände“ – das Drehbuch."""
from schnitt import *; from karten import *
F=Film('e02'); F.crf=22; _s=F.orte['status']; F.orte['angaben']=[_s[0]+_s[2]-618,_s[1],618,_s[3]]
# ---- die Datei am Mauszeiger, solange sie ins Fenster gezogen wird
@functools.lru_cache(None)
def datei(name='Spitzbergen_2009.tif'):
    b=breite(name,24,True)+36; s,c=leinwand(b+8,176); m=(b+8)/2
    farbe(c,(0,0,0),.35); rund(c,m-41,9,92,116,10); c.fill()
    g=cairo.LinearGradient(0,4,0,120); g.add_color_stop_rgba(0,.13,.33,.44,1); g.add_color_stop_rgba(1,.05,.16,.24,1)
    c.new_path(); c.move_to(m-46,14); c.arc(m-36,14,10,math.pi,1.5*math.pi); c.line_to(m+20,4); c.line_to(m+46,30); c.line_to(m+46,110); c.arc(m+36,110,10,0,.5*math.pi); c.arc(m-36,110,10,.5*math.pi,math.pi); c.close_path()
    c.set_source(g); c.fill_preserve(); farbe(c,GOLD); c.set_line_width(2.4); c.stroke()
    c.move_to(m+20,4); c.line_to(m+20,30); c.line_to(m+46,30); farbe(c,GOLD,.9); c.stroke()
    for f,p in(((0x19,0xB5,0xA5),((-38,92),(-16,58),(0,76),(14,52),(38,92))),((0xE3,0xB3,0x4C),((-38,92),(-24,74),(-8,86),(8,70),(24,84),(38,76),(38,92)))):
        c.new_path(); [c.line_to(m+x,y) for x,y in p]; c.close_path(); farbe(c,f,.9); c.fill()
    text(c,'TIF',m-breite('TIF',19,True)/2,112,19,CREME,True)
    rund(c,4,130,b,38,19); farbe(c,(6,15,26),.93); c.fill_preserve(); farbe(c,GOLD,.7); c.set_line_width(1.6); c.stroke(); text(c,name,4+18,157,24,CREME,True); return Flicken(s)
zug=[]
_ansicht=F.ansicht
def ansicht(t):
    b=_ansicht(t)
    for a,e in zug:
        if a<=t<e+.25:
            x,y=F.schirm(F.kam_bei(t),*F.maus_bei(min(t,e))); v=min(1,max(0,(e+.25-t)/.25)); d=datei(); d.auf(b,x+16,y+26,v*.96)
    return b
F.ansicht=ansicht
# ---- der Übergang, wenn eine Ansicht den Maßstab der anderen übernimmt: im Programm ein Sprung, hier kurz überblendet
sanft=[]
_app=F.app
def app(t):
    b,k=_app(t)
    for a,d,n in sanft:
        if a<=t<a+d: p=weich((t-a)/d); b=cv2.addWeighted(b,p,F._warp((n,1),k),1-p,0)
    return b,k
F.app=app
KARTE=(640,472,1.2); LAND=(896,472,1.2); GANZ=(768,432,1.)
# ---- Vorspann
s00=1.5; e=F.sprich(s00,'s00'); titel_ende=e+.35; blende1=1.15; t0=titel_ende+blende1
vor=vorspann('E02','Karte und Gelände','Öffnen  ·  Verschieben  ·  Drehen  ·  Zoomen  ·  Ganzes Fenster')
F.szene(0,titel_ende,vor); F.szene(titel_ende,t0,blende(lambda s,a:vor(s,a,a,9),lambda s,a:s.ansicht(a),blende1))
F.platte(0,'leer'); F.kam=[(0,GANZ)]; F.mz=[(-2,-1,(1660,560))]; F.zeigersicht=[(titel_ende,999)]
# ---- 1 Öffnen
t=t0-.1; F.kapitel(t0,'Öffnen'); e=F.sprich(t,'s10'); a=t+.35; F.mz.append((a,a+1.75,(560,400))); zug.append((a-.5,a+1.95)); F.halten.append((a-.5,a+1.95)); F.kl.append(a+1.95); z=F.reihe(a+2.1,'oeffnen',8,danach='offen',fade=.3)
t=max(e,z)+.5; e=F.sprich(t,'s11'); F.taste(t+.15,t+1.0,'F4'); F.platte(t+.55,'links_zu',fade=.3); F.taste(t+1.15,t+2.1,'F2'); F.platte(t+1.5,'beide_zu',fade=.3)
# ---- 2 Zwei Ansichten
t=e+.55; F.kapitel(t,'Zwei Ansichten'); e=F.sprich(t,'s20'); F.heb(t+.1,t+1.25,'karte',0,.45); F.heb(t+1.3,t+2.75,'gelaende',0,.45); F.maus(t+2.95,'schieb_von',.9)
a=t+3.1; z=F.reihe(a,'schieben'); sanft.append((a,.5,'schieben')); F.zieh(a,a+2.4,'schieb_bis')
t=max(e,z)+.45; e=F.sprich(t,'s21',oben=True); a=t+.15; z=F.reihe(a,'zeigen',danach='gezeigt',fade=0); F.zieh(a,a+2.6,'zeig_bis',taste=False); F.heb(z-.2,z+1.0,'kreuz',0,.35); F.kamera(z+.75,.9,1230,740,1.75); F.heb(z+1.5,max(e,z+2.9)+.3,'angaben',0,.45)
# ---- 3 Drehen
t=max(e,z+2.9)+.65; F.kapitel(t+.3,'Drehen und neigen'); F.kamera(t-.3,1.1,*LAND); F.platte(t-.1,'ganz',fade=.5); t+=.3; e=F.sprich(t,'s30'); F.maus(t+.55,'dreh_von',.8)
a=t+.75; z=F.reihe(a,'drehen'); a2=z+.12; z2=F.reihe(a2,'zurueck',danach='gedreht',fade=0); F.zieh(a,a+3.4,'dreh_mitte',taste=False); F.zieh(a2,a2+2.4,'dreh_bis',taste=False); F.halten.append((a-.12,a2+2.48)); F.kl.append(a-.12)
t=max(e,z2)+.3; e=F.sprich(t,'s31'); a=t+.45; z=F.reihe(a,'schwenk',danach='verschoben',fade=0); sanft.append((a,.5,'schwenk')); F.zieh(a,a+1.6,'rechts_bis'); F.taste(t+.1,z+.2,'rechte Maustaste',x=1400)
# ---- 4 Zoomen
t=max(e,z)+.6; F.kapitel(t,'Zoomen'); e=F.sprich(t,'s40'); F.maus(t+.5,'zoom_hier',.6); a=t+.65; z=F.reihe(a,'naeher',danach='nah',fade=0); F.taste(t+.4,t+2.3,'Mausrad',x=1400)
t=max(e,z)+.55; e=F.sprich(t,'s41'); F.kamera(t-.2,1.1,*KARTE); F.maus(t+.75,'zelle_hier',.9); F.platte(t+.6,'nah_karte',fade=0); a=t+.95; z=F.reihe(a,'zellen',danach='zelle',fade=0); sanft.append((a,.4,'zellen'))
zx,zy=F.ort('zelle_hier'); F.kamera(z-1.0,1.3,zx+40,zy+10,1.9); ruhe=z+2.1
t=ruhe; F.kamera(t,1.0,*GANZ); e=F.sprich(t+.1,'s42'); F.klick(t+1.0,None); F.klick(t+1.17,None); F.platte(t+1.25,'wieder_ganz',fade=.35)
# ---- 5 Ganzes Fenster
t=max(e,t+1.9)+.55; F.kapitel(t,'Ganzes Fenster'); e=F.sprich(t,'s50'); F.taste(t+.1,t+1.5,'F9'); F.platte(t+.45,'nur_karte',fade=.35); F.taste(t+2.2,t+3.9,'Umschalt','F9'); F.platte(t+2.75,'nur_gelaende',fade=.35); F.maus(t+1.6,(1330,560,0,0),1.2)
t=e+.6; e=F.sprich(t,'s51'); F.taste(t+.1,t+1.6,'F6'); F.platte(t+.45,'oben',fade=.45); F.taste(t+1.95,t+3.3,'F7'); F.platte(t+2.25,'schraeg',fade=.45); F.kamera(t+2.6,2.6,790,440,1.12)
# ---- Abspann
p1=e+1.2; ab=1.1
aus=abspann([(('Strg','F9'),'Karte und Gelände nebeneinander'),(('Pos1',),'alles wieder ins Bild holen'),(('Strg','O'),'Datei öffnen')],'E03  ·  Farben, Licht, Überhöhung')
s90=p1+ab+.3; e=F.sprich(s90,'s90'); schluss=e+4.2
F.szene(p1,p1+ab,blende(lambda s,a:s.ansicht(a),lambda s,a:aus(s,a-p1-ab*.55,a,99),ab)); F.szene(p1+ab,schluss,lambda s,t,a,d:aus(s,a-p1-ab*.55,a,schluss-p1-ab*.55))
F.fertig(math.ceil(schluss*FPS)/FPS)
ABSPANN=p1
BESCHREIBUNG=dict(titel='Karte und Gelände',staffel='1 - Einstieg',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Karte','Gelände','3D','Öffnen','Ziehen und Ablegen','Verschieben','Drehen','Neigen','Zoomen','Zelle','Koordinate','Ansicht'],
 kurz=['Das Video zeigt, wie sich ein Raster öffnen und von allen Seiten ansehen lässt: als Karte und als Gelände,','vom Überblick bis zur einzelnen Zelle.'],
 schritte=['Die Datei in das Fenster ziehen oder mit Strg+O öffnen; Karte und Gelände erscheinen nebeneinander.','Mit F4 und F2 die Leisten am Rand einklappen; dieselben Tasten holen sie zurück.','Die Karte mit gedrückter Maustaste verschieben; das Gelände geht mit.','Den Mauszeiger über die Karte bewegen: Im Gelände zeigt ein Kreuz dieselbe Stelle, unten rechts stehen Koordinate, Höhe und Zelle.','Im Gelände mit gedrückter linker Maustaste drehen und neigen.','Mit der rechten Maustaste oder mit Umschalt das Gelände verschieben.','Mit dem Mausrad auf die Stelle unter dem Mauszeiger zoomen; das Netz des Geländes wird dabei feiner.','Auf der Karte weiter zoomen, bis Gitterlinien und die Werte der Zellen erscheinen.','Ein Doppelklick passt alles wieder in das Fenster ein.','Mit F9 füllt die Karte das Fenster, mit Umschalt+F9 das Gelände, mit Strg+F9 stehen beide nebeneinander.','F6 zeigt das Gelände senkrecht von oben, F7 schräg von Südwesten.'],
 tasten=[('Strg+O','Datei öffnen'),('F4, F2','Leisten links und rechts ein- und ausklappen'),('F9','nur die Karte'),('Umschalt+F9','nur das Gelände'),('Strg+F9','Karte und Gelände nebeneinander'),('F6, F7','Gelände von oben, Schrägansicht'),('Pos1','alles wieder ins Bild, wie der Doppelklick')],
 siehe=['E01 Rundgang','E03 Farben, Licht, Überhöhung'],
 nachweise=['Höhen: Norwegian Polar Institute (2014), Terrengmodell Svalbard (S0 Terrengmodell), Stand 2009, CC BY 4.0,','https://doi.org/10.21334/NPOLAR.2014.DCE53A47; Ausschnitt aus den Beispieldaten von xDEM','(https://github.com/GlacioHack/xdem-data).','Bilder: GeoTIFF Studio 1.0.0; Bewegungen Bild für Bild aufgenommen, das Gelände ist überall fertig geladen.','Musik: G. Verdi, La Traviata, Preludio. Noten: Mutopia Project (Mutopia-2008/01/13-1213, Satz Alberto Corella),','CC0 1.0; für diese Videos neu besetzt und mit FluidSynth und MuseScore_General eingespielt.','Stimme: Piper, deutsche Stimme „Thorsten“ (CC0). Computerstimme.'])
if __name__=='__main__': print('Dauer %.2f'%F.dauer,[(round(a,1),n) for a,n in F.kap],'Abspann %.1f'%p1)
