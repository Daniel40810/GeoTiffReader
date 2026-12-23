#!/usr/bin/env python3
"""Schnitt der Erklärvideos.

Aus den Bildern der Regie (platten/*.jpg, 3840 x 2160, und aufnahme.json mit den Flächen der Bauteile), der Stimme und der
Musik wird ein Film: weicher Mauszeiger, Klickringe, Zoom, Hervorhebung, Tastenkappen, Untertitel, Vor- und Abspann.
Das Drehbuch einer Folge steht in eNN.py und füllt einen Film."""
import json,math,os,subprocess,sys,wave,functools,bisect
import numpy as np, cv2, cairocffi as cairo
cv2.setNumThreads(1)
W,H,FPS=1920,1080,30
NACHT=(0x07,0x14,0x22); TIEF=(0x0B,0x24,0x3A); GOLD=(0xE3,0xB3,0x4C); CREME=(0xF6,0xEC,0xD6); TUERKIS=(0x19,0xB5,0xA5); ROT=(0xB8,0x3A,0x3A); GRAU=(0x9F,0xB0,0xC0)
HIER=os.path.dirname(os.path.abspath(__file__))
REIHE=json.load(open(os.path.join(HIER,'reihe.json'),encoding='utf-8'))   # Name der App, Musik, Paket: siehe reihe.json

def weich(x): x=min(1.,max(0.,x)); return x*x*x*(x*(6*x-15)+10)
def raus(x): x=min(1.,max(0.,x)); return 1-(1-x)**3
def rampe(t,a,e,f=.25):
    """0..1..0: blendet bei a ein und ist bei e wieder weg."""
    return max(0.,min(1.,(t-a)/f,(e-t)/f))

# ---------------------------------------------------------------- Malen mit Cairo
def leinwand(w,h):
    s=cairo.ImageSurface(cairo.FORMAT_ARGB32,int(math.ceil(w)),int(math.ceil(h))); return s,cairo.Context(s)
def farbe(c,f,a=1.): c.set_source_rgba(f[0]/255,f[1]/255,f[2]/255,a)
def rund(c,x,y,w,h,r):
    r=min(r,w/2,h/2); c.new_sub_path(); c.arc(x+w-r,y+r,r,-math.pi/2,0); c.arc(x+w-r,y+h-r,r,0,math.pi/2); c.arc(x+r,y+h-r,r,math.pi/2,math.pi); c.arc(x+r,y+r,r,math.pi,1.5*math.pi); c.close_path()
def schrift(c,px,fett=False,kursiv=False,familie='Inter'):
    c.select_font_face(familie,cairo.FONT_SLANT_ITALIC if kursiv else cairo.FONT_SLANT_NORMAL,cairo.FONT_WEIGHT_BOLD if fett else cairo.FONT_WEIGHT_NORMAL); c.set_font_size(px)
    o=cairo.FontOptions(); o.set_antialias(cairo.ANTIALIAS_GRAY); o.set_hint_style(cairo.HINT_STYLE_NONE); o.set_hint_metrics(cairo.HINT_METRICS_OFF); c.set_font_options(o)
_m=leinwand(4,4)[1]
def breite(t,px,fett=False,sperr=0.): schrift(_m,px,fett); return _m.text_extents(t)[4]+sperr*max(0,len(t)-1)
def text(c,t,x,y,px,f=CREME,fett=False,a=1.,sperr=0.):
    schrift(c,px,fett); farbe(c,f,a)
    if not sperr: c.move_to(x,y); c.show_text(t); return
    for z in t: c.move_to(x,y); c.show_text(z); x+=c.text_extents(z)[4]+sperr
class Flicken:
    """Ein fertig gemaltes Stück mit Durchsicht (vormultipliziert)."""
    def __init__(s,fl):
        fl.flush(); a=np.frombuffer(fl.get_data(),np.uint8).reshape(fl.get_height(),fl.get_stride()//4,4)[:,:fl.get_width()].copy()
        s.bgr=a[:,:,:3].copy(); s.inv=cv2.merge([255-a[:,:,3]]*3); s.h,s.w=a.shape[:2]
    def auf(s,b,x,y,a=1.):
        x,y=int(round(x)),int(round(y)); x0,y0=max(0,x),max(0,y); x1,y1=min(b.shape[1],x+s.w),min(b.shape[0],y+s.h)
        if x1<=x0 or y1<=y0 or a<=.003: return
        p=s.bgr[y0-y:y1-y,x0-x:x1-x]; i=s.inv[y0-y:y1-y,x0-x:x1-x]; r=b[y0:y1,x0:x1]
        if a<.997: p=cv2.convertScaleAbs(p,alpha=a); i=cv2.convertScaleAbs(i,alpha=a,beta=255*(1-a))
        cv2.add(cv2.multiply(r,i,scale=1/255.),p,dst=r)
def schatten(w,h,r,weit=26,a=.55):
    s,c=leinwand(w+4*weit,h+4*weit); farbe(c,(0,0,0),a); rund(c,2*weit,2*weit,w,h,r); c.fill(); s.flush()
    m=np.frombuffer(s.get_data(),np.uint8).reshape(s.get_height(),s.get_stride()//4,4).copy()
    k=cv2.resize(m,None,fx=.25,fy=.25,interpolation=cv2.INTER_AREA); k=cv2.GaussianBlur(k,(0,0),weit/4/1.6); m=cv2.resize(k,(m.shape[1],m.shape[0]),interpolation=cv2.INTER_LINEAR)
    f=Flicken.__new__(Flicken); f.bgr=m[:,:,:3].copy(); f.inv=cv2.merge([255-m[:,:,3]]*3); f.h,f.w=m.shape[:2]; return f

@functools.lru_cache(None)
def zeiger():
    s,c=leinwand(64,76); c.translate(12,8)
    def weg(): c.new_path(); [c.line_to(*p) for p in((0,0),(0,41),(9.6,32),(16,47),(23.4,43.8),(17,29.4),(30,28.6))]; c.close_path()
    c.save(); c.translate(2.5,4); weg(); farbe(c,(0,0,0),.28); c.set_line_width(7); c.set_line_join(cairo.LINE_JOIN_ROUND); c.stroke_preserve(); c.fill(); c.restore()
    weg(); farbe(c,(8,18,30)); c.set_line_width(5); c.set_line_join(cairo.LINE_JOIN_ROUND); c.stroke_preserve(); farbe(c,(255,255,255)); c.fill()
    return Flicken(s)
@functools.lru_cache(64)
def ring(k):
    p=k/16; r=10+34*raus(p); s,c=leinwand(100,100); c.arc(50,50,r,0,2*math.pi); farbe(c,GOLD,.30*(1-p)); c.fill_preserve(); farbe(c,GOLD,1-p); c.set_line_width(5-3*p); c.stroke(); return Flicken(s)
def umbruch(t,px,maxb):
    if breite(t,px)<=maxb: return [t]
    w=t.split(' '); best=None
    if breite(t,px)>2*maxb-60:                                    # drei Zeilen, gleich lang
        z=['']; ziel=breite(t,px)/3
        for x in w:
            if z[-1] and len(z)<3 and breite(z[-1]+' '+x,px)>ziel+60: z.append(x)
            else: z[-1]=(z[-1]+' '+x).strip()
        return z
    for i in range(1,len(w)):
        a,b=' '.join(w[:i]),' '.join(w[i:]); m=max(breite(a,px),breite(b,px)); 
        if best is None or m<best[0]: best=(m,[a,b])
    return best[1]
@functools.lru_cache(None)
def untertitel(t,maxb=1180):
    px=35; z=umbruch(t,px,maxb); b=max(breite(x,px) for x in z)+68; h=46*len(z)+34
    s,c=leinwand(b+8,h+8); rund(c,4,4,b,h,16); farbe(c,(6,15,26),.90); c.fill_preserve(); farbe(c,GOLD,.55); c.set_line_width(1.6); c.stroke()
    for i,x in enumerate(z): text(c,x,4+(b-breite(x,px))/2,4+17+35+46*i,px)
    return Flicken(s)
@functools.lru_cache(None)
def tasten(ks,gross=1.):
    px=36*gross; hh=70*gross; ab=20*gross; bs=[max(hh,breite(k,px,True)+44*gross) for k in ks]; pfeile=all(k in '←→↑↓' for k in ks); plus=14*gross if pfeile else breite('+',px,True)+26*gross
    w=sum(bs)+plus*(len(ks)-1)+2*ab; s,c=leinwand(w,hh+2*ab); x=ab
    for i,k in enumerate(ks):
        if i:                                          # Pfeile stehen nebeneinander: die eine oder die andere
            if not pfeile: text(c,'+',x+13*gross,ab+hh/2+px*.36,px,GOLD,True)
            x+=plus
        rund(c,x,ab+5*gross,bs[i],hh,14*gross); farbe(c,(3,8,14),.95); c.fill()
        rund(c,x,ab,bs[i],hh-3*gross,14*gross); g=cairo.LinearGradient(0,ab,0,ab+hh); g.add_color_stop_rgba(0,.20,.29,.38,1); g.add_color_stop_rgba(1,.08,.14,.21,1); c.set_source(g); c.fill_preserve(); farbe(c,GOLD,.95); c.set_line_width(2.4*gross); c.stroke()
        text(c,k,x+(bs[i]-breite(k,px,True))/2,ab+hh/2-2*gross+px*.36,px,CREME,True); x+=bs[i]
    return Flicken(s)
@functools.lru_cache(None)
def kapitelmarke(nr,t):
    px=27; b=breite(t,px,True)+96; s,c=leinwand(b+8,60); rund(c,4,4,b,50,25); farbe(c,(6,15,26),.93); c.fill_preserve(); farbe(c,GOLD,.8); c.set_line_width(1.8); c.stroke()
    c.arc(4+27,29,16,0,2*math.pi); farbe(c,GOLD); c.fill(); text(c,str(nr),31-breite(str(nr),22,True)/2,37,22,NACHT,True); text(c,t,60,38.5,px,CREME,True); return Flicken(s)
@functools.lru_cache(256)
def rahmen(w,h):
    s,c=leinwand(w+24,h+24)
    for d,a in((9,.12),(6,.2),(3,1.)): rund(c,12,12,w,h,12); farbe(c,GOLD,a); c.set_line_width(d); c.stroke()
    return Flicken(s)
@functools.lru_cache(64)
def lochmaske(w,h):
    s,c=leinwand(w,h); rund(c,0,0,w,h,12); farbe(c,(255,255,255)); c.fill(); s.flush(); return np.frombuffer(s.get_data(),np.uint8).reshape(s.get_height(),s.get_stride()//4,4)[:,:int(math.ceil(w)),3].copy()

# ---------------------------------------------------------------- Meer
_x=np.arange(-8,W+17,8)
def wellenlinie(t,y,h,l,v,ph): return y+h*np.sin(_x/l+v*t+ph)+h*.45*np.sin(_x/(l*.53)-v*.7*t+ph*2)
def fuelle(b,lin,f,a=1.):
    p=np.concatenate([np.stack([_x,lin],1),[[W+16,H+20],[-8,H+20]]]); p=np.round(p*16).astype(np.int32)
    if a>=1: cv2.fillPoly(b,[p],f[::-1],cv2.LINE_AA,4); return
    y0=max(0,int(lin.min())-2); 
    if y0>=H: return
    r=b[y0:]; o=r.copy(); q=p.copy(); q[:,1]-=y0*16; cv2.fillPoly(o,[q],f[::-1],cv2.LINE_AA,4); cv2.addWeighted(o,a,r,1-a,0,dst=r)
@functools.lru_cache(None)
def himmel():
    g=np.linspace(0,1,H)[:,None,None]; a=np.array(NACHT[::-1])[None,None]*.72; m=np.array(TIEF[::-1])[None,None]; b=np.where(g<.72,a+(m-a)*(g/.72),m); b=np.repeat(b,W,1)
    yy,xx=np.mgrid[0:H,0:W]; d=np.exp(-(((xx-W*.5)/900.)**2+((yy-H*.72)/330.)**2)); b=b+d[:,:,None]*np.array([40,38,20])[None,None]
    r=np.random.default_rng(3); b=b+r.normal(0,1.1,(H,W,1)); b=np.clip(b,0,255).astype(np.uint8)
    for _ in range(110):
        x,y=r.integers(0,W),int(r.random()**1.4*H*.55); h=r.integers(60,170); cv2.circle(b,(int(x),y),1,(int(h),int(h*.95),int(h*.85)),-1,cv2.LINE_AA)
    return b
def meer(b,t,y=820):
    for i,(dy,h,l,v,ph,f,a) in enumerate(((0,15,210,.55,.3,(0x12,0x3A,0x58),.85),(52,17,170,-.62,1.7,(0x0E,0x2E,0x49),.9),(112,19,240,.5,3.1,(0x0A,0x22,0x38),.95),(178,16,190,-.45,4.4,(0x07,0x18,0x29),1.))):
        l_=wellenlinie(t,y+dy,h,l,v,ph); fuelle(b,l_,f,a)
        if i==0: cv2.polylines(b,[np.round(np.stack([_x,l_],1)*16).astype(np.int32)],False,GOLD[::-1],2,cv2.LINE_AA,4)
def wellenblende(a,b,p,t):
    """Eine Welle läuft von unten nach oben und legt b frei."""
    y=H+120-(H+260)*weich(p); l=wellenlinie(t*2.4,y,24,150,1.6,.4); m=np.zeros((H,W),np.uint8)
    q=np.round(np.concatenate([np.stack([_x,l+70],1),[[W+16,H+400],[-8,H+400]]])*16).astype(np.int32); cv2.fillPoly(m,[q],255,cv2.LINE_AA,4)
    z=a.copy()
    for dy,f,al in((-58,(0x12,0x3A,0x58),.55),(-26,(0x14,0x54,0x74),.7),(8,TUERKIS,.75),(38,(0xE8,0xF4,0xF2),.9)): fuelle(z,wellenlinie(t*2.4,y+dy,24,150+dy*.6,1.6,.4+dy*.012),f,al)
    i=cv2.merge([m]*3); return cv2.add(cv2.multiply(b,i,scale=1/255.),cv2.multiply(z,255-i,scale=1/255.))

# ---------------------------------------------------------------- Film
class Film:
    def __init__(s,kuerzel):
        s.e=kuerzel; s.ord=os.path.join(os.environ.get('FILM_ZIEL',HIER),kuerzel); s.auf=json.load(open(s.ord+'/aufnahme.json',encoding='utf-8')); s.orte=s.auf['orte']; s.saetze={k:u for k,_,u in json.load(open(os.path.join(HIER,kuerzel+'_text.json'),encoding='utf-8'))}
        s.pl=[]; s.mz=[]; s.kl=[]; s.kam=[(0,(768,432,1.))]; s.licht=[]; s.tast=[]; s.ut=[]; s.kap=[]; s.sprache=[]; s.szenen=[]; s.zeigersicht=[]; s.halten=[]; s.klaenge=[]; s.dauer=0; s.crf=21
        s.mass=s.auf['mass']; s.lm=W/s.auf['breite']
    # -- Drehbuch
    def laenge(s,k):
        with wave.open(f'{s.ord}/ton/{k}.wav') as w: return w.getnframes()/w.getframerate()
    def sprich(s,t,k,x=W/2,oben=False):
        """Satz k ab t; x: Mitte des Untertitels, wenn er etwas verdecken würde; oben: am oberen Rand. Liefert das Ende."""
        d=s.laenge(k); s.sprache.append((t,k,d)); s.ut.append((t-.05,t+d+.35,s.saetze[k],x,oben)); return t+d
    def platte(s,t,name,nr=1,fade=.12): s.pl.append((t,name,nr,fade))
    def reihe(s,t,name,bps=30,bis=None,danach=None,fade=.12):
        n=s.auf['reihen'][name]
        for i in range(n): s.pl.append((t+i/bps,name,i+1,.0 if i else .06))
        if danach: s.pl.append((t+n/bps,danach,1,fade))
        return t+n/bps
    def ort(s,o,fx=.5,fy=.5): r=s.orte[o] if isinstance(o,str) else o; return r[0]+r[2]*fx,r[1]+r[3]*fy
    def maus(s,t,o,d=.6,fx=.5,fy=.5): s.mz.append((t-d,t,s.ort(o,fx,fy)))
    def klick(s,t,o=None,d=.6,fx=.5,fy=.5):
        if o is not None: s.maus(t-.08,o,d,fx,fy)
        s.kl.append(t)
    def zieh(s,a,e,o,taste=True):
        """Die Maus geht geradeaus und so beschleunigt wie bei der Aufnahme; taste: dabei gedrückt."""
        s.mz.append((a,e,s.ort(o),1))
        if taste: s.halten.append((a-.12,e+.08)); s.kl.append(a-.12)
    def klang(s,t,datei,ab,d,pegel=-10.):
        """Echter Ton eines Mediums aus klang/: d Sekunden ab Stelle ab; die Musik tritt dabei zurück."""
        s.klaenge.append((t,datei,ab,d,pegel))
    def kamera(s,t,d,x,y,z):
        hb,hh=768/z,432/z; s.kam.append((t,(min(1536-hb,max(hb,x)),min(864-hh,max(hh,y)),z),d))
    def heb(s,a,e,o,rand=5,dunkel=.5): r=s.orte[o] if isinstance(o,str) else o; s.licht.append((a,e,(r[0]-rand,r[1]-rand,r[2]+2*rand,r[3]+2*rand),dunkel))
    def taste(s,a,e,*k,x=W/2): s.tast.append((a,e,k,x))
    def kapitel(s,t,name): s.kap.append((t,name))
    def szene(s,a,e,f): s.szenen.append((a,e,f))
    def fertig(s,dauer): s.dauer=dauer; s.pl.sort(key=lambda p:p[0]); s.mz.sort(key=lambda m:m[1]); s.kam[1:]=sorted(s.kam[1:],key=lambda k:k[0]); s._pt=[p[0] for p in s.pl]
    # -- Bild
    @functools.lru_cache(6)
    def _lies(s,name,nr):
        b=cv2.imread(f'{s.ord}/platten/{name}_{nr:03d}.jpg'); assert b is not None,(name,nr); return b
    def kam_bei(s,t):
        k=s.kam[0][1]
        for (t0,z,d) in s.kam[1:]:
            if t<t0: break
            p=weich((t-t0)/d) if d else 1.; za,zb=k[2],z[2]
            # Zoom gleichmäßig empfunden: im Logarithmus; Mitte passend dazu
            q=za*(zb/za)**p; f=p if abs(zb-za)<1e-6 else (1/za-1/q)/(1/za-1/zb); k=(k[0]+(z[0]-k[0])*f,k[1]+(z[1]-k[1])*f,q)
        return k
    def _warp(s,ref,k):
        n=(ref,tuple(round(v,4) for v in k))
        if getattr(s,'_wk',None)==n: return s._wb
        f=s.lm*k[2]/s.mass; i=1/f; sx=k[0]*s.mass-W/2*i; sy=k[1]*s.mass-H/2*i
        M=np.float32([[i,0,sx+.5*i-.5],[0,i,sy+.5*i-.5]]); b=cv2.warpAffine(s._lies(*ref),M,(W,H),flags=cv2.INTER_LINEAR|cv2.WARP_INVERSE_MAP,borderMode=cv2.BORDER_REPLICATE)
        s._wk,s._wb=n,b; return b
    def schirm(s,k,x,y): f=s.lm*k[2]; return (x-k[0])*f+W/2,(y-k[1])*f+H/2
    def app(s,t):
        i=max(0,bisect.bisect_right(s._pt,t)-1); p=s.pl[i]; k=s.kam_bei(t); b=s._warp((p[1],p[2]),k)
        if p[3]>0 and t<p[0]+p[3] and i>0:
            q=s.pl[i-1]
            if (q[1],q[2])!=(p[1],p[2]): sk,sb=s._wk,s._wb; v=s._warp((q[1],q[2]),k); a=(t-p[0]+1/FPS)/(p[3]+1/FPS); b=cv2.addWeighted(b,a,v,1-a,0); s._wk,s._wb=sk,sb
        b=b.copy()
        for a,e,r,du in s.licht:
            v=rampe(t,a,e,.3)
            if v<=0: continue
            x0,y0=s.schirm(k,r[0],r[1]); x1,y1=s.schirm(k,r[0]+r[2],r[1]+r[3]); x0,y0,x1,y1=[int(round(q)) for q in(x0,y0,x1,y1)]
            hell=b.copy(); cv2.convertScaleAbs(b,dst=b,alpha=1-du*v); ax,ay,bx,by=max(0,x0),max(0,y0),min(W,x1),min(H,y1)
            if bx<=ax or by<=ay: b=hell; continue               # gerade nicht im Bild
            m=lochmaske(x1-x0,y1-y0)[ay-y0:by-y0,ax-x0:bx-x0]; cv2.copyTo(hell[ay:by,ax:bx],m,b[ay:by,ax:bx]); rahmen(x1-x0,y1-y0).auf(b,x0-12,y0-12,v)
        return b,k
    def maus_bei(s,t):
        if not s.mz: return None
        p=s.mz[0][2]
        for a,e,z,*art in s.mz:
            if t<a: break
            if art: q=min(1.,(t-a)/(e-a)); q=q*q*(3-2*q); p=(p[0]+(z[0]-p[0])*q,p[1]+(z[1]-p[1])*q); continue
            q=weich((t-a)/(e-a)); dx,dy=z[0]-p[0],z[1]-p[1]; bo=math.sin(math.pi*q)*min(26,.10*math.hypot(dx,dy)); l=math.hypot(dx,dy) or 1; p=(p[0]+dx*q-dy/l*bo,p[1]+dy*q+dx/l*bo)
        return p
    def bild(s,t):
        for a,e,f in s.szenen:
            if a<=t<e:
                b=f(s,t-a,t,e-a)
                break
        else: b=s.ansicht(t)
        for i,(a,n) in enumerate(s.kap):
            v=rampe(t,a,a+3.4,.3)
            if v>0: m=kapitelmarke(i+1,n); m.auf(b,(W-m.w)/2,22-16*(1-raus(v)),v)
        for a,e,k,mitte in s.tast:
            v=rampe(t,a,e,.16)
            if v>0: m=tasten(k); m.auf(b,mitte-m.w/2,H-298+14*(1-raus(v)),v)
        for a,e,x,mitte,oben in s.ut:
            v=rampe(t,a,e,.18)
            if v>0: m=untertitel(x,1180 if mitte==W/2 else 860); m.auf(b,mitte-m.w/2,92 if oben else H-40-m.h,v)
        return b
    def ansicht(s,t):
        b,k=s.app(t); p=s.maus_bei(t); v=max([rampe(t,a,e,.3) for a,e in s.zeigersicht] or [0])
        if p is not None and v>0:
            x,y=s.schirm(k,*p)
            for c in s.kl:
                if 0<=t-c<.55: ring(int((t-c)/.55*16)).auf(b,x-50,y-50,v)
            zeiger().auf(b,x-12,y-8+(3 if any(0<=t-c<.12 for c in s.kl) or any(a<=t<e for a,e in s.halten) else 0),v)
        return b
    # -- Ausgabe
    def rendern(s,a,e,ziel):
        """Schreibt die Bilder a..e (Nummern) in eine Datei."""
        tmp=ziel[:-4]+'.halb.mp4'
        p=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','bgr24','-s',f'{W}x{H}','-r',str(FPS),'-i','-','-vf','scale=out_color_matrix=bt709:out_range=tv,format=yuv420p','-c:v','libx264','-preset','slow','-crf',str(s.crf),'-tune','animation','-threads','1','-g','60','-colorspace','bt709','-color_primaries','bt709','-color_trc','bt709','-color_range','tv','-movflags','+faststart',tmp],stdin=subprocess.PIPE)
        for n in range(a,e): p.stdin.write(s.bild(n/FPS).tobytes())
        p.stdin.close(); assert p.wait()==0; os.replace(tmp,ziel)
    def ton(s,musik,ziel,stimme=True):
        import soundfile as sf
        sr=48000; n=int(round(s.dauer*sr)); m,r=sf.read(musik,dtype='float32'); assert r==sr; m=m[:n]; m=np.pad(m,((0,n-len(m)),(0,0))); t=np.arange(n)/sr
        db=lambda x:10**(x/20); st=np.zeros(n,np.float32)
        if stimme:
            huelle=np.full(n,-9.,np.float32)                       # Musik in den Pausen
            huelle[t<s.sprache[0][0]-.1]=-1.; huelle[t>s.sprache[-1][0]+s.sprache[-1][2]+.1]=-1.  # Vor- und Abspann
            for a,k,d in s.sprache:
                w,r=sf.read(f'{s.ord}/ton/{k}.wav',dtype='float32'); x=np.interp(np.arange(int(len(w)*sr/r))*r/sr,np.arange(len(w)),w).astype(np.float32); i=int(a*sr); st[i:i+len(x)]+=x[:n-i]
                huelle[(t>a-.25)&(t<a+d+.15)]=-17.                 # unter der Stimme
            q=int(.35*sr); c=np.cumsum(np.concatenate([np.full(q,huelle[0]),huelle,np.full(q,huelle[-1])]).astype(np.float64)); huelle=((c[2*q-1:]-np.concatenate([[0],c[:-2*q]]))/(2*q))[:n]; m=m*db(huelle)[:,None].astype(np.float32)
            sf.write(ziel+'.st.wav',st,sr); subprocess.run(['ffmpeg','-v','error','-y','-i',ziel+'.st.wav','-af','highpass=f=70,equalizer=f=180:t=q:w=1:g=1.5,equalizer=f=3200:t=q:w=1.2:g=1.5,acompressor=threshold=-20dB:ratio=2.5:attack=8:release=120,loudnorm=I=-17:TP=-2:LRA=7','-ar',str(sr),'-ac','1',ziel+'.st2.wav'],check=True)
            st=sf.read(ziel+'.st2.wav',dtype='float32')[0][:n]; st=np.pad(st,(0,n-len(st)))
        else: m=m*db(-2)
        kl=np.zeros(n,np.float32)
        if s.klaenge:
            r=int(.3*sr); leise=np.zeros(n,np.float32)
            for a,datei,ab,d,pegel in s.klaenge:
                w,q=sf.read(f'{s.ord}/klang/{datei}',dtype='float32'); w=w if w.ndim==1 else w.mean(1); x=np.interp(np.arange(int(d*sr))*q/sr+ab*q,np.arange(len(w)),w).astype(np.float32)
                k=np.arange(len(x))/sr; x*=(np.minimum(1,np.minimum(k/.03,(d-k)/.25)).clip(0)*db(pegel)).astype(np.float32); i=int(a*sr); kl[i:i+len(x)]+=x[:n-i]; leise[max(0,i-r//2):i+len(x)]=-14.
            c=np.cumsum(np.concatenate([np.zeros(r),leise,np.zeros(r)]).astype(np.float64)); leise=((c[2*r-1:]-np.concatenate([[0],c[:-2*r]]))/(2*r))[:n]; m=m*db(leise)[:,None].astype(np.float32)
        g=m+st[:,None]+kl[:,None]; f=np.minimum(1,np.minimum(t/.05,(s.dauer-t)/.6)).clip(0); g=g*f[:,None].astype(np.float32); sp=np.abs(g).max()
        if sp>.89: g*=.89/sp
        sf.write(ziel,g,sr,subtype='PCM_16')
