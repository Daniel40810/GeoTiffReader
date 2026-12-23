"""Was die Drehbücher der Staffel 2 gemeinsam haben."""
from schnitt import *; from karten import *
GANZ=(768,432,1.); LINKS=(549,440,1.4); MITTE=(914,460,1.25); RECHTS=(987,420,1.4)
@functools.lru_cache(None)
def datei(name):
    """Die Datei am Mauszeiger, solange sie ins Fenster gezogen wird."""
    b=breite(name,24,True)+36; s,c=leinwand(b+8,176); m=(b+8)/2
    farbe(c,(0,0,0),.35); rund(c,m-41,9,92,116,10); c.fill()
    g=cairo.LinearGradient(0,4,0,120); g.add_color_stop_rgba(0,.13,.33,.44,1); g.add_color_stop_rgba(1,.05,.16,.24,1)
    c.new_path(); c.move_to(m-46,14); c.arc(m-36,14,10,math.pi,1.5*math.pi); c.line_to(m+20,4); c.line_to(m+46,30); c.line_to(m+46,110); c.arc(m+36,110,10,0,.5*math.pi); c.arc(m-36,110,10,.5*math.pi,math.pi); c.close_path()
    c.set_source(g); c.fill_preserve(); farbe(c,GOLD); c.set_line_width(2.4); c.stroke()
    c.move_to(m+20,4); c.line_to(m+20,30); c.line_to(m+46,30); farbe(c,GOLD,.9); c.stroke()
    for f,p in(((0x19,0xB5,0xA5),((-38,92),(-16,58),(0,76),(14,52),(38,92))),((0xE3,0xB3,0x4C),((-38,92),(-24,74),(-8,86),(8,70),(24,84),(38,76),(38,92)))):
        c.new_path(); [c.line_to(m+x,y) for x,y in p]; c.close_path(); farbe(c,f,.9); c.fill()
    art='Projekt' if name.endswith('.gtstudio') else 'TIF'; text(c,art,m-breite(art,19,True)/2,112,19,CREME,True)
    rund(c,4,130,b,38,19); farbe(c,(6,15,26),.93); c.fill_preserve(); farbe(c,GOLD,.7); c.set_line_width(1.6); c.stroke(); text(c,name,4+18,157,24,CREME,True); return Flicken(s)

class Buch:
    """Film mit Handgriffen: Auswahllisten, Regler, Ziehen von Dateien, weicher Maßstabssprung."""
    def __init__(self,nr):
        F=self.F=Film(nr); F.crf=22; self.sanft=[]; self.traegt=[]
        app,ansicht=F.app,F.ansicht
        def weicher(t):
            b,k=app(t)
            for a,d,n in self.sanft:
                if a<=t<a+d: p=weich((t-a)/d); b=cv2.addWeighted(b,p,F._warp((n,1),k),1-p,0)
            return b,k
        def mit_datei(t):
            b=ansicht(t)
            for a,e,n in self.traegt:
                if a<=t<e+.25:
                    x,y=F.schirm(F.kam_bei(t),*F.maus_bei(min(t,e))); v=min(1,max(0,(e+.25-t)/.25)); datei(n).auf(b,x+16,y+26,v*.96)
            return b
        F.app,F.ansicht=weicher,mit_datei
    def auf(self,n,z,dx=0,dy=0): x,y=self.F.ort(n); return (x+dx,y+dy,z)
    def bringe(self,a,d,nach,name):
        """Zieht eine Datei ins Fenster; losgelassen wird bei a+d."""
        F=self.F; F.mz.append((a,a+d-.2,nach)); self.traegt.append((a-.5,a+d,name)); F.halten.append((a-.5,a+d)); F.kl.append(a+d)
    def klicke(self,t,n,d=.6,fade=.35,vor=True):
        """Klick bei t mit den Bildern vor_NAME und NAME."""
        F=self.F; F.klick(t,n,d)
        if vor: F.platte(t-.15,'vor_'+n)
        F.platte(t+.1,n,fade=fade)
    def waehle(self,n,t,zeig,nimm,fade=.35):
        """Auswahlliste: aufklappen bei t, zeigen bei zeig, nehmen bei nimm."""
        F=self.F; F.klick(t,n+'_auf',.7,.6); F.platte(t-.15,'vor_'+n+'_auf'); F.platte(t+.08,n+'_auf',fade=.15); F.maus(zeig,n+'_eintrag',min(.6,zeig-t-.1),.6); F.platte(zeig-.1,n+'_zeig'); F.klick(nimm); F.platte(nimm+.1,n,fade=fade)
    def zug(self,n,t,d,danach=None,sprung=0):
        """Ziehen mit gedrückter Taste von NAME_von nach NAME_bis; liefert das Ende."""
        F=self.F; F.maus(t-.15,n+'_von',.6); z=F.reihe(t,n,danach=danach,fade=0); F.zieh(t,t+d,n+'_bis')
        if sprung: self.sanft.append((t,sprung,n))
        return z
    def rolle(self,n,t,danach=None,sprung=.4):
        """Mausrad an der Stelle NAME_hier; liefert das Ende."""
        F=self.F; F.maus(t-.15,n+'_hier',.7); z=F.reihe(t,n,danach=danach,fade=0)
        if sprung: self.sanft.append((t,sprung,n))
        return z
    def ecken(self,name,t,n,d):
        """Klickt auf der Karte die Ecken NAME_0 … nacheinander an, die letzte mit Doppelklick; liefert das Ende."""
        F=self.F; F.platte(t-.35,name+'_vor'); F.klick(t,name+'_0',.6); a=t+.1
        for i in range(1,n): z=F.reihe(a,name+'_%d'%i,fade=0); F.zieh(a,a+d,name+'_%d'%i,taste=False); F.kl.append(z+.02); a=z+.1
        F.kl.append(a+.08); return a+.1
    def anfang(self,nr,titel,zeile,luft=.5):
        """Vorspann mit dem ersten Satz; liefert den Beginn der Handlung."""
        F=self.F; e=F.sprich(1.5,'s00'); te=e+luft; b=1.15; vor=vorspann(nr,titel,zeile)
        F.szene(0,te,vor); F.szene(te,te+b,blende(lambda s,a:vor(s,a,a,9),lambda s,a:s.ansicht(a),b)); F.kam=[(0,GANZ)]; F.zeigersicht=[(te,999)]
        return te+b
    def ende(self,p1,tasten,weiter,ab=1.1):
        """Abspann ab p1."""
        F=self.F; aus=abspann(tasten,weiter); e=F.sprich(p1+ab+.3,'s90'); schluss=e+3.9
        F.szene(p1,p1+ab,blende(lambda s,a:s.ansicht(a),lambda s,a:aus(s,a-p1-ab*.55,a,99),ab)); F.szene(p1+ab,schluss,lambda s,t,a,d:aus(s,a-p1-ab*.55,a,schluss-p1-ab*.55))
        F.fertig(math.ceil(schluss*FPS)/FPS); return p1
    def zeig(self,p1): F=self.F; print('Dauer %.2f'%F.dauer,[(round(a,1),n) for a,n in F.kap],'Abspann %.1f'%p1)
HOEHEN=['Norwegian Polar Institute (2014), Terrengmodell Svalbard (S0 Terrengmodell), %s, CC BY 4.0,','https://doi.org/10.21334/NPOLAR.2014.DCE53A47; Ausschnitt aus den Beispieldaten von xDEM','(https://github.com/GlacioHack/xdem-data).']
SCHLUSS=['Bilder: GeoTIFF Studio 1.0.0; Bewegungen Bild für Bild aufgenommen.','Musik: G. Verdi, La Traviata, Preludio. Noten: Mutopia Project (Mutopia-2008/01/13-1213, Satz Alberto Corella),','CC0 1.0; für diese Videos neu besetzt und mit FluidSynth und MuseScore_General eingespielt.','Stimme: Piper, deutsche Stimme „Thorsten“ (CC0). Computerstimme.']
def hoehen(stand): return ['Höhen: '+HOEHEN[0]%stand]+HOEHEN[1:]
