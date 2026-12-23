"""E06 „Messen und Profil“ – das Drehbuch."""
from helfer import *
B=Buch('e06'); F=B.F
KARTE=(640,472,1.2)
t0=B.anfang('E06','Messen und Profil','Strecke  ·  Höhenprofil  ·  Vergleich  ·  Fläche  ·  Ausschnitt')
F.platte(0,'offen'); F.mz=[(-2,-1,(1000,620))]
def ecken(name,t,n,d):
    """Klickt die Ecken nacheinander an; die letzte mit Doppelklick."""
    F.platte(t-.35,name+'_vor'); F.klick(t,name+'_0',.6); a=t+.1
    for i in range(1,n): z=F.reihe(a,name+'_%d'%i,fade=0); F.zieh(a,a+d,name+'_%d'%i,taste=False); F.kl.append(z+.02); a=z+.1
    F.kl.append(a+.08); return a+.1
# ---- 1 Strecke
t=t0-.1; F.kapitel(t0,'Strecke'); z=B.rolle('karte_nah',t+.45,'nah'); t=z+1.2
e=F.sprich(t,'s10'); B.klicke(t+.35,'lineal',.8,.15); F.kamera(t+.5,1.1,*KARTE); z=ecken('strecke',t+1.3,4,.8); F.platte(z,'gemessen',fade=.2); F.kamera(z-.1,1.0,*GANZ); F.heb(z+.7,max(e,z+1.9),'gelaende',0,.35)
t=max(e,z+2.3)+.5; e=F.sprich(t,'s11'); F.kamera(t-.2,1.1,*RECHTS); F.heb(t+.4,e+.2,'masse',0,.45)
# ---- 2 Profil
t=e+1.0; F.kapitel(t,'Höhenprofil'); F.platte(t-.1,'profil',fade=.45); F.kamera(t-.3,1.1,*GANZ); e=F.sprich(t,'s20',oben=True); F.maus(t+1.6,'lauf_von',.9); a=t+1.75; z=F.reihe(a,'lauf',fade=0); F.zieh(a,a+3.4,'lauf_bis',taste=False)
t=max(e,z)+.9; e=F.sprich(t,'s21',x=440,oben=True); F.kamera(t-.2,1.1,*B.auf('profil_feld',1.3)); B.waehle('vergleich',t+.8,t+1.5,t+2.0); F.platte(t+2.6,'verglichen',fade=.3); F.maus(t+3.2,'lauf2_von',.7); a=t+3.35; z=F.reihe(a,'lauf2',fade=0); F.zieh(a,a+2.6,'lauf2_bis',taste=False)
# ---- 3 Fläche
t=max(e,z)+1.2; F.kapitel(t,'Fläche'); F.platte(t-.1,'leer',fade=.45); F.kamera(t-.3,1.1,*KARTE); e=F.sprich(t,'s30'); B.klicke(t+.55,'vieleck',.8,.15); z=ecken('flaeche',t+1.2,7,.45); F.platte(z,'umrandet',fade=.2)
t=max(e,z)+.7; F.kamera(t-.3,1.1,*GANZ); m=F.orte['masse']; F.heb(t+.55,t+1.9,[m[0],m[1],m[2],m[3]-45],0,.4); t+=1.6; e=F.sprich(t,'s31'); B.klicke(t+.8,'schnitt',.8,.2); F.platte(t+1.3,'ausschnitt',fade=.4); F.platte(t+3.0,'eingepasst',fade=.5); F.maus(t+2.6,(1190,690,0,0),.8)
p1=B.ende(max(e,t+5.4)+1.2,[(('Alt','Umschalt','D'),'Strecke messen'),(('Alt','Umschalt','P'),'Höhenprofil'),(('Alt','Umschalt','X'),'Zuschneiden')],'E07  ·  Export')
ABSPANN=p1
BESCHREIBUNG=dict(titel='Messen und Profil',staffel='2 - Arbeiten',stand='GeoTIFF Studio 1.0.0',erstellt='2026-12-23',
 schlagworte=['Messen','Lineal','Strecke','Länge','Fläche','Umfang','Vieleck','Höhenprofil','Vergleich','Gletscher','Zuschneiden','Ausschnitt','Erdellipsoid'],
 kurz=['Das Video misst einen Gletscher auf Spitzbergen: seine Länge, seinen Höhenverlauf 2009 und 1990','und die Fläche in seinem Umriss. Am Ende wird daraus ein Ausschnitt.'],
 schritte=['In der Werkzeugleiste das Lineal wählen und Punkte auf der Karte oder im Gelände anklicken; ein Doppelklick schließt die Strecke ab.','Rechts unter „Messen“ die Maße ablesen; sie sind auf dem Erdellipsoid gerechnet.','„Höhenprofil“ öffnen und den Zeiger über die Kurve führen: Die Stelle erscheint auch auf der Karte.','Unter „Vergleich mit“ eine zweite Ebene derselben Gegend wählen; sie legt sich als Linie darüber.','Mit dem Vieleck einen Umriss anklicken, um Fläche und Umfang zu messen.','Mit „Zuschneiden“ die ausgewählte Ebene auf den Umriss begrenzen; der Ausschnitt ist eine eigene Ebene.','Ecken einer Messung lassen sich auch danach noch ziehen; das Profil folgt.'],
 tasten=[('Alt+Umschalt+D','Strecke messen'),('Alt+Umschalt+G','Fläche messen'),('Alt+Umschalt+Q','Rechteck messen'),('Eingabe','Messung abschließen'),('Rücktaste','letzten Punkt zurücknehmen'),('Esc','Messung entfernen'),('Alt+Umschalt+Y','Messung kopieren'),('Alt+Umschalt+P','Höhenprofil'),('Alt+Umschalt+X','Zuschneiden')],
 siehe=['E05 Auswertung','E07 Export','E08 Zwei Zeiten vergleichen'],
 nachweise=hoehen('Stand 1990 und 2009')+['Umriss des Gletschers nach: König, M., Kohler, J., Nuth, C. (2013), Glacier Area Outlines - Svalbard 1936-2010,','Norwegian Polar Institute, CC BY 4.0, https://doi.org/10.21334/NPOLAR.2013.89F430F8; für dieses Video vereinfacht.']+SCHLUSS)
if __name__=='__main__': B.zeig(p1)
