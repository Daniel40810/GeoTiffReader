"""Erzeugt die Prüfdaten für Phase7Check in test/daten/werkzeuge.

Aufruf im Projektordner:
    pip install numpy rasterio pyproj shapely
    python tools/pruefdaten_werkzeuge.py
Sollwerte: GDAL 3.12 für das Umrechnen auf andere Gitter und den Zuschnitt, PROJ 9 mit den Formeln von Karney für Längen
und Flächen auf dem Ellipsoid.
"""
import math, os, shutil
os.environ['GDAL_PAM_ENABLED']='NO'
import numpy as np, pyproj, rasterio
from rasterio.features import geometry_mask
from rasterio.transform import Affine
from rasterio.warp import reproject, Resampling

D='test/daten/werkzeuge'; shutil.rmtree(D,ignore_errors=True); os.makedirs(D)
rng=np.random.default_rng(7)

# --- Längen und Flächen. Gemessen wird die in der Karte gerade Linie: Sie wird fein geteilt und auf das Ellipsoid gebracht
def measured(epsg,xy,closed,parts=4000):
    crs=pyproj.CRS.from_epsg(epsg); geod=crs.get_geod()
    back=pyproj.Transformer.from_crs(crs,crs.geodetic_crs,always_xy=True)
    p=np.array(xy,'f8').reshape(-1,2); p=np.vstack([p,p[:1]]) if closed else p
    t=np.linspace(0,1,parts+1)[:,None]
    pieces=[a+(b-a)*t[:-1] for a,b in zip(p[:-1],p[1:])]+[p[-1:]]
    lon,lat=back.transform(*np.vstack(pieces).T)
    if closed: return abs(geod.polygon_area_perimeter(lon[:-1],lat[:-1])[0])
    return geod.line_length(lon,lat)
def shortest(epsg,xy):
    crs=pyproj.CRS.from_epsg(epsg); back=pyproj.Transformer.from_crs(crs,crs.geodetic_crs,always_xy=True)
    a,b=back.transform(*xy[:2]),back.transform(*xy[2:]); az,_,d=crs.get_geod().inv(*a,*b)
    return d,az%360

places={25832:(560000,6020000,1),31467:(3560000,6020000,1),4326:(10.1,54.3,1e-5),4258:(9.5,47.2,1e-5),3857:(1124000,7230000,1),3035:(4300000,3500000,1),
        2056:(2600000,1200000,1),27700:(430000,400000,1),32760:(300000,5200000,1),3413:(-400000,-1200000,1),2154:(700000,6600000,1),5070:(-500000,2000000,1),
        2263:(990000,200000,3.2808)}
rows=[]
for epsg,(cx,cy,per) in places.items():
    for size,parts in ((200,4),(8000,100),(150000,4000)): # viele kurze Stücke vergrößern nur den Rundungsfehler
        s=size*per
        if abs(cy)<91: s=min(s,20)
        line=[cx,cy]
        for k in range(4): line+=[cx+rng.uniform(-s,s),cy+rng.uniform(-s,s)/2]
        rows.append(('laenge',epsg,measured(epsg,line,False,parts),0,line))
        a=np.sort(rng.uniform(0,2*math.pi,7)); r=rng.uniform(.4,1,7)*s/2
        area=np.column_stack([cx+r*np.cos(a),cy+r*np.sin(a)]).ravel().tolist()
        rows.append(('flaeche',epsg,measured(epsg,area,True,parts),0,area))
        two=line[:4]; d,az=shortest(epsg,two); rows.append(('kurz',epsg,d,az,two))
# Weite Wege, ein Umriss um den Pol und einer über die Datumsgrenze
for two in ([10,54,-74,40],[151.2,-33.9,-0.1,51.5],[0,0,90,0],[10,50,10,60]):
    d,az=shortest(4326,two); rows.append(('kurz',4326,d,az,two))
rows.append(('flaeche',3413,measured(3413,[1e6,1e6,-1.2e6,9e5,-8e5,-1e6,9e5,-1.1e6],True),0,[1e6,1e6,-1.2e6,9e5,-8e5,-1e6,9e5,-1.1e6]))
rows.append(('flaeche',32760,measured(32760,[100000,8000000,900000,8000000,900000,8200000,100000,8200000],True),0,[100000,8000000,900000,8000000,900000,8200000,100000,8200000]))
rows.append(('flaeche',4326,measured(4326,[5,40,25,40,25,60,5,60],True),0,[5,40,25,40,25,60,5,60]))
with open(f'{D}/masse.csv','w',encoding='utf-8',newline='\n') as f:
    f.write('art;epsg;soll;richtung;koordinaten\n')
    for art,epsg,v,az,xy in rows: f.write(f"{art};{epsg};{v:.9f};{az:.9f};{' '.join(repr(float(q)) for q in xy)}\n")

# --- Umrechnen auf andere Gitter
W,H=90,70
y,x=np.mgrid[0:H,0:W].astype('f8')
heights=(np.round((300+40*np.sin(x/9)*np.cos(y/11)+60*np.exp(-((x-55)**2+(y-25)**2)/150)+.4*x+rng.normal(size=(H,W))*2)*16)/16).astype('f4')
heights[10:14,20:27]=-9999; heights[40,60]=-9999; heights[55:70,0:8]=-9999
classes=(1+(x//7+y//5)%9).astype('u1')
def save(name,v,t,epsg,nodata=None):
    with rasterio.open(f'{D}/{name}.tif','w',driver='GTiff',width=v.shape[1],height=v.shape[0],count=1,dtype=v.dtype,transform=t,crs=epsg,nodata=nodata,compress='deflate') as d: d.write(v,1)
    return v,t,epsg,nodata
SOURCES={'utm':save('utm',heights,Affine(25,0,690000,0,-25,6010000),25832,-9999),
         'grad':save('grad',heights,Affine(1/1200,0,9.8,0,-1/1800,54.4),4326,-9999),
         'gedreht':save('gedreht',heights,Affine(20,8,560000,8,-20,5940000),25832,-9999),
         'klassen':save('klassen',classes,Affine(25,0,690000,0,-25,6010000),25832)}

def grid(v,t,epsg,to,cell):
    """Dieselbe Regel wie im Programm: im selben System ab der alten Ecke, sonst auf Vielfachen der Zellgröße."""
    q=pyproj.Transformer.from_crs(epsg,to,always_xy=True); h,w=v.shape
    i=np.linspace(0,1,20001)
    c=np.concatenate([i*w,i*w,0*i,0*i+w]); r=np.concatenate([0*i,0*i+h,i*h,i*h])
    X,Y=q.transform(t.a*c+t.b*r+t.c,t.d*c+t.e*r+t.f)
    if epsg==to:
        return Affine(cell,0,X.min(),0,-cell,Y.max()),max(1,round((X.max()-X.min())/cell)),max(1,round((Y.max()-Y.min())/cell))
    x0=math.floor(X.min()/cell)*cell; y1=math.ceil(Y.max()/cell)*cell
    return Affine(cell,0,x0,0,-cell,y1),math.ceil((X.max()-x0)/cell),math.ceil((y1-Y.min())/cell)

def shrink(v,t,epsg,g,w,h,to):
    """Um wie viel die Zellen größer werden, nach Spalten und Zeilen des alten Rasters, gemessen in der Mitte. GDAL nimmt sonst
    das Verhältnis der Ausdehnungen; bei gedrehten Rastern ist das etwas anderes."""
    q=pyproj.Transformer.from_crs(to,epsg,always_xy=True); i=~t
    def cell(c,r): return np.array(i*q.transform(*(g*(c,r))))
    dx=cell(w/2+.5,h/2)-cell(w/2-.5,h/2); dy=cell(w/2,h/2+.5)-cell(w/2,h/2-.5)
    return [1/n if n>1.05 else 1 for n in np.hypot(dx,dy)]

M={'NEAREST':Resampling.nearest,'BILINEAR':Resampling.bilinear,'CUBIC':Resampling.cubic,'MEAN':Resampling.average}
JOBS=[('utm',25833,25,('NEAREST','BILINEAR','CUBIC')),('utm',3035,25,('NEAREST','BILINEAR','CUBIC')),('utm',4258,.0004,('NEAREST','BILINEAR','CUBIC')),
      ('utm',25832,10,('NEAREST','BILINEAR','CUBIC')),('utm',25832,75,('BILINEAR','CUBIC','MEAN')),('utm',25832,60,('BILINEAR','CUBIC','MEAN')),
      ('grad',3857,100,('NEAREST','BILINEAR','CUBIC')),('grad',32632,60,('NEAREST','BILINEAR','CUBIC')),('grad',32632,250,('BILINEAR',)),
      ('gedreht',25832,20,('NEAREST','BILINEAR','CUBIC')),('klassen',3035,20,('NEAREST',))]
for name,to,cell,methods in JOBS:
    v,t,epsg,nodata=SOURCES[name]; g,w,h=grid(v,t,epsg,to,cell); out=np.full((len(methods),h,w),-9999,'f4')
    sx,sy=shrink(v,t,epsg,g,w,h,to)
    for k,m in enumerate(methods):
        reproject(v.astype('f4'),out[k],src_transform=t,src_crs=epsg,src_nodata=nodata,dst_transform=g,dst_crs=to,dst_nodata=-9999,resampling=M[m],tolerance=0,num_threads=1,XSCALE=sx,YSCALE=sy)
    with rasterio.open(f'{D}/{name}_{to}_{str(cell).replace(".","")}_soll.tif','w',driver='GTiff',width=w,height=h,count=len(methods),dtype='float32',transform=g,crs=to,nodata=-9999,compress='deflate',predictor=3) as d:
        d.write(out); d.update_tags(quelle=name,zelle=repr(cell))
        for k,m in enumerate(methods): d.set_band_description(k+1,m)

# --- Zuschnitt entlang eines Umrisses
with open(f'{D}/zuschnitt.csv','w',encoding='utf-8',newline='\n') as f:
    f.write('raster;koordinaten;zellen je Zeile: erste Spalte und 0/1\n')
    for name in ('utm','grad','gedreht'):
        v,t,_,_=SOURCES[name]
        for n in (3,5,12):
            a=np.sort(rng.uniform(0,2*math.pi,n)); r=rng.uniform(.3,1.1,n)
            c,rw=W/2+r*W/2*np.cos(a),H/2+r*H/2*np.sin(a); X=t.a*c+t.b*rw+t.c; Y=t.d*c+t.e*rw+t.f
            xy=[(float(p),float(q)) for p,q in zip(X,Y)]
            m=~geometry_mask([{'type':'Polygon','coordinates':[xy+xy[:1]]}],(H,W),t,all_touched=False)
            f.write(name+';'+' '.join(f'{p!r} {q!r}' for p,q in xy)+';'+''.join('1' if q else '0' for q in m.ravel())+'\n')
print(sorted(os.listdir(D)),sum(os.path.getsize(f'{D}/{n}') for n in os.listdir(D)))
