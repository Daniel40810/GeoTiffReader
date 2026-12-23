"""Vorspann, Abspann und PDF-Szene – für alle Folgen gleich."""
from schnitt import *
@functools.lru_cache(None)
def symbol(px):
    b=cairo.ImageSurface.create_from_png(HIER+'/symbol.png'); s,c=leinwand(px,px); c.scale(px/b.get_width(),px/b.get_height()); c.set_source_surface(b); c.get_source().set_filter(cairo.FILTER_BEST); c.paint(); return Flicken(s)
@functools.lru_cache(None)
def zeile(t,px,f=CREME,fett=False,sperr=0.):
    s,c=leinwand(breite(t,px,fett,sperr)+8,px*1.5); text(c,t,2,px*1.1,px,f,fett,1.,sperr); return Flicken(s)
@functools.lru_cache(None)
def strich(w):
    s,c=leinwand(w,4); g=cairo.LinearGradient(0,0,w,0); g.add_color_stop_rgba(0,*[x/255 for x in ROT],1); g.add_color_stop_rgba(1,*[x/255 for x in GOLD],1); c.set_source(g); rund(c,0,0,w,4,2); c.fill(); return Flicken(s)
def vorspann(nr,titel,unter):
    def f(s,t,abs_,d):
        b=himmel().copy(); meer(b,abs_,830)
        def el(p,x,y,a,weg=30): v=raus((t-a)/.8); p.auf(b,x,y+weg*(1-v),v)
        m=symbol(190); el(m,(W-190)/2,176,.05,18)
        z=zeile(REIHE['kopf']+'  ·  ERKLÄRVIDEO '+nr,30,GOLD,True,6.); el(z,(W-z.w)/2,412,.3)
        z=zeile(titel,104,CREME,True); el(z,(W-z.w)/2,466,.5)
        v=raus((t-.9)/.9); l=strich(520); q=int(520*v)
        if q>4: k=Flicken.__new__(Flicken); k.bgr,k.inv=l.bgr[:,260-q//2:260+q//2].copy(),l.inv[:,260-q//2:260+q//2].copy(); k.h,k.w=k.bgr.shape[:2]; k.auf(b,(W-k.w)/2,638)
        z=zeile(unter,36,GRAU); el(z,(W-z.w)/2,668,.95)
        return b
    return f
def blende(f1,f2,dauer):
    """Wellenblende von Szene f1 (läuft weiter) zu f2(abs)."""
    def f(s,t,abs_,d): return wellenblende(f1(s,abs_),f2(s,abs_),t/d,abs_)
    return f
def abspann(merke,naechstes,kopf='NÄCHSTES VIDEO'):
    def f(s,t,abs_,d):
        b=himmel().copy(); meer(b,abs_,880)
        def el(p,x,y,a,weg=26): v=raus((t-a)/.7); p.auf(b,x,y+weg*(1-v),v)
        z=zeile('Kurz gemerkt',64,CREME,True); el(z,(W-z.w)/2,118,.1); el(strich(300),(W-300)/2,214,.25)
        for i,(k,x) in enumerate(merke):
            y=262+i*98; m=tasten(k,.92); a=.45+i*.28; el(m,860-m.w,y,a); el(zeile(x,38),900,y+22,a)
        a=.6+len(merke)*.28; z=zeile(kopf,26,GOLD,True,5.); el(z,(W-z.w)/2,720,a); z=zeile(naechstes,44,CREME,True); el(z,(W-z.w)/2,758,a+.12)
        v=max(0,(t-(d-.9))/.9)
        return b if v<=0 else cv2.convertScaleAbs(b,alpha=1-weich(v))
    return f
class Blatt:
    """Eine Seite als Bildpyramide mit Schatten."""
    def __init__(s,datei):
        b=cv2.imread(datei); s.st=[b]
        while s.st[-1].shape[1]>500: s.st.append(cv2.resize(s.st[-1],None,fx=.5,fy=.5,interpolation=cv2.INTER_AREA))
        s.w,s.h=b.shape[1],b.shape[0]
    def auf(s,b,x,y,w,a=1.):
        f=w/s.w; h=s.h*f; i=0
        while i+1<len(s.st) and s.st[i+1].shape[1]>=w: i+=1
        q=s.st[i]; g=w/q.shape[1]; _sch(int(w/8)*8,int(h/8)*8).auf(b,x-52,y-52+14,a)
        x0,y0,x1,y1=max(0,int(x)),max(0,int(y)),min(W,int(x+w)),min(H,int(y+h))
        if x1<=x0 or y1<=y0: return
        M=np.float32([[1/g,0,(x0-x+.5)/g-.5],[0,1/g,(y0-y+.5)/g-.5]]); r=cv2.warpAffine(q,M,(x1-x0,y1-y0),flags=cv2.INTER_LINEAR|cv2.WARP_INVERSE_MAP,borderMode=cv2.BORDER_REPLICATE)
        if a<1: r=cv2.addWeighted(r,a,b[y0:y1,x0:x1],1-a,0)
        b[y0:y1,x0:x1]=r
@functools.lru_cache(200)
def _sch(w,h): return schatten(w,h,4,26,.6)
