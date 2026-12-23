"""E10 „Oracle GeoRaster“ – das Drehbuch."""
from helfer import *
B=Buch('e10'); F=B.F
t0=B.anfang('E10','Oracle GeoRaster','Verbinden  ·  Laden  ·  Auswerten  ·  Speichern')
F.platte(0,'leer'); F.mz=[(-2,-1,(1000,620))]
# ---- die Tafel mit SQL, über dem Programm
SQL=[('SELECT',' t.id, t.name, SDO_GEOR.getModelSRID(t.raster) ','AS',' srid'),('FROM','   gts_raster t'),('ORDER BY',' t.id;')]
ZEILEN=[('ID','NAME','SRID'),('1','Everest_Landsat','32645'),('2','Spitzbergen_1990','25833'),('3','Spitzbergen_2009','25833'),('4','Hangneigung_2009','25833')]
@functools.lru_cache(None)
def tafel():
    w,h=1180,560; s,c=leinwand(w+8,h+8); rund(c,4,4,w,h,22); farbe(c,(6,15,26),.97); c.fill_preserve(); farbe(c,GOLD,.8); c.set_line_width(1.8); c.stroke()
    text(c,'SQL · BEISPIEL',44,58,24,GOLD,True,sperr=4)
    def fest(t,x,y,f,fett=False): schrift(c,29,fett,familie='DejaVu Sans Mono'); farbe(c,f); c.move_to(x,y); c.show_text(t); return x+c.text_extents(t)[4]
    for i,z in enumerate(SQL):
        x=44
        for t in z: x=fest(t,x,112+i*44,(0x4F,0xC9,0xC0) if t.strip().isupper() and t.strip() in('SELECT','AS','FROM','ORDER BY') else CREME,t.strip() in('SELECT','AS','FROM','ORDER BY'))
    farbe(c,GOLD,.35); c.set_line_width(1.2); c.move_to(44,232); c.line_to(w-36,232); c.stroke()
    for i,z in enumerate(ZEILEN):
        y=282+i*56
        if i==4: rund(c,30,y-36,w-52,52,10); farbe(c,GOLD,.18); c.fill()
        for t,x in zip(z,(44,150,760)): fest(t,x,y,GOLD if i==0 else CREME,i==0)
    return Flicken(s)
zeit=[]
_ansicht=F.ansicht
def ansicht(t):
    b=_ansicht(t)
    for a,e in zeit:
        v=rampe(t,a,e,.45)
        if v>0: p=tafel(); b=cv2.convertScaleAbs(b,alpha=1-.62*v); p.auf(b,(W-p.w)/2,(H-p.h)/2-70+(1-v)*40,v)
    return b
F.ansicht=ansicht
# ---- 1 Verbinden
t=t0-.1; F.kapitel(t0,'Verbinden'); e=F.sprich(t,'s10'); F.taste(t+.05,t+1.5,'Strg','Alt','L'); F.platte(t+.45,'profil',fade=.4); F.kamera(t+.4,1.1,*B.auf('profil_feld',1.25,dy=40))
t=max(e,t+2.6)+.4; e=F.sprich(t,'s11'); F.klick(t+.5,'pruefen',.8); F.platte(t+.65,'passwort',fade=.3); z=F.reihe(t+1.7,'punkte',8); F.klick(z+.7,'verbinden',.6); F.platte(z+1.5,'verbunden',fade=.3); F.heb(z+1.9,max(e,z+4.2),'verbunden_text',5,.4)
# ---- 2 Laden
t=max(e,z+4.2)+.8; F.kapitel(t,'Laden'); e=F.sprich(t,'s20'); F.taste(t+.05,t+1.4,'Strg','L'); F.platte(t-.1,'liste',fade=.45); F.kamera(t-.2,1.1,*B.auf('laden_feld',1.25,dy=40)); B.klicke(t+2.6,'eintrag',.9,.12)
t=max(e,t+3.3)+.2; F.klick(t+.4,'oeffnen',.6); F.platte(t+.55,'geladen',fade=.5); F.kamera(t+.6,1.1,*MITTE); t+=1.3; e=F.sprich(t,'s21'); z=B.zug('drehen',t+1.2,2.2,'gedreht'); F.platte(max(z+.2,t+3.9),'hang',fade=.45)
# ---- 3 Speichern
t=max(e,z+2.0)+1.0; F.kapitel(t,'Speichern'); e=F.sprich(t,'s30'); F.taste(t+.05,t+1.7,'Strg','Umschalt','L'); F.platte(t+.5,'speichern',fade=.4); F.kamera(t+.4,1.1,*B.auf('speichern_feld',1.35,dy=40))
t=max(e,t+3.0)+.4; e=F.sprich(t,'s31'); F.klick(t+2.6,'sichern',.9); F.platte(t+2.75,'gespeichert',fade=.4); F.kamera(t+2.9,1.0,*GANZ); s=F.orte['status']; F.heb(t+3.8,e+.6,[s[0],s[1],620,s[3]],0,.4)
t=e+.9; e=F.sprich(t,'s40'); F.platte(t-.1,'liste_neu',fade=.4); F.kamera(t-.2,1.0,*B.auf('laden_feld',1.25,dy=40)); F.heb(t+.7,t+2.0,'neu',2,.4); zeit.append((t+2.5,e+4.6)); F.zeigersicht=[(F.zeigersicht[0][0],t+2.4),(e+4.7,999)]; F.platte(e+3.6,'ende'); F.kamera(e+2.8,.8,*GANZ)
p1=e+5.2; ab=1.1
aus=abspann([(('Strg','L'),'GeoRaster laden'),(('Strg','Umschalt','L'),'Ebene als GeoRaster speichern'),(('Strg','Alt','L'),'Verbindungen')],'E01 bis E10  ·  docs/videos','DIE GANZE REIHE')
e=F.sprich(p1+ab+.3,'s90'); schluss=e+3.9
F.szene(p1,p1+ab,blende(lambda s,a:s.ansicht(a),lambda s,a:aus(s,a-p1-ab*.55,a,99),ab)); F.szene(p1+ab,schluss,lambda s,t,a,d:aus(s,a-p1-ab*.55,a,schluss-p1-ab*.55)); F.fertig(math.ceil(schluss*FPS)/FPS)
ABSPANN=p1
BESCHREIBUNG=dict(titel='Oracle GeoRaster',staffel='3 - Vertiefen',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Oracle','GeoRaster','Oracle Spatial','Datenbank','Verbindung','Profil','Passwort','Laden','Speichern','GTS_RASTER','Pyramide','SRID','SQL'],
 kurz=['Das Video verbindet GeoTIFF Studio mit Oracle, lädt ein GeoRaster, wertet es aus und speichert','das Ergebnis zurück in die Datenbank.'],
 schritte=['Mit Strg+Alt+L die Verbindungen öffnen; ein Profil nennt Rechner, Port, Dienst und Benutzer.','„Verbindung prüfen“ fragt nach dem Passwort und nennt dann Version, Spatial und die Zahl der GeoRaster. Das Passwort gilt bis zum Ende des Programmlaufs und wird nie gespeichert.','Mit Strg+L die GeoRaster anzeigen, die der Benutzer lesen darf; mehrere lassen sich mit Strg oder Umschalt wählen.','„Öffnen“ anklicken. Die Ebene verhält sich danach wie eine aus einer Datei.','Auswerten wie gewohnt, hier die Hangneigung.','Mit Strg+Umschalt+L die ausgewählte Ebene speichern; Name, Kompression, Blöcke und Pyramide stehen im Fenster.','Ziel ist die Tabelle GTS_RASTER, die beim ersten Mal angelegt wird. Oracle rechnet die Pyramide und muss das Raster für gültig erklären, sonst bleibt nichts zurück.','In SQL steht es danach zum Beispiel so bereit: SELECT t.id, t.name, SDO_GEOR.getModelSRID(t.raster) AS srid FROM gts_raster t ORDER BY t.id;'],
 tasten=[('Strg+Alt+L','Verbindungen'),('Strg+L','GeoRaster laden'),('Strg+Umschalt+L','Ebene als GeoRaster speichern')],
 siehe=['E04 Ebenen und Projekt','E05 Auswertung','E07 Export'],
 nachweise=hoehen('Stand 1990 und 2009')+['Bilder: GeoTIFF Studio 1.0.0, aufgenommen mit einer nachgestellten Datenbank, keiner echten; Zeiten, Version und','Inhalt der Tabelle sind Beispiele. Bewegungen Bild für Bild aufgenommen.']+SCHLUSS[1:])
if __name__=='__main__': B.zeig(p1)
