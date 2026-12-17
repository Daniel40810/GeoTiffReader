"""Erzeugt die Prüfdaten für Phase6Check in test/daten/auswertung.

Aufruf im Projektordner:
    pip install numpy rasterio pyproj
    python tools/pruefdaten_auswertung.py
Sollwerte: GDAL 3.12 (gdaldem, gdal_contour, gdalinfo -stats -hist). Die Programme selbst sind nicht nötig; gerufen wird
die Bibliothek, die rasterio mitbringt.
"""
import ctypes as C, glob, gzip, math, os, shutil, tempfile
os.environ['GDAL_PAM_ENABLED']='NO'   # keine .aux.xml neben den Dateien
import numpy as np, pyproj, rasterio
from rasterio.transform import Affine

D='test/daten/auswertung'; shutil.rmtree(D,ignore_errors=True); os.makedirs(D)
TMP=tempfile.mkdtemp()

# --- GDAL aus dem Paket von rasterio
def library():
    base=os.path.dirname(os.path.dirname(rasterio.__file__))
    for p in glob.glob(base+'/rasterio.libs/*gdal*')+glob.glob(base+'/rasterio/.dylibs/*gdal*'):
        try:
            l=C.CDLL(p); l.GDALDEMProcessing; return l
        except (OSError,AttributeError): pass
    raise SystemExit('Die Bibliothek von GDAL war im Paket rasterio nicht zu finden')
G=library(); P=C.c_void_p; S=C.c_char_p; DD=C.POINTER(C.c_double)
def declare(name,result,*args):
    f=getattr(G,name); f.restype=result; f.argtypes=args; return f
declare('GDALOpen',P,S,C.c_int); declare('GDALClose',C.c_int,P); declare('GDALGetRasterBand',P,P,C.c_int)
declare('GDALDEMProcessingOptionsNew',P,C.POINTER(S),P); declare('GDALDEMProcessing',P,S,P,S,S,P,C.POINTER(C.c_int))
declare('GDALContourGenerateEx',C.c_int,P,P,C.POINTER(S),P,P)
declare('GDALComputeRasterStatistics',C.c_int,P,C.c_int,DD,DD,DD,DD,P,P)
declare('GDALGetRasterHistogramEx',C.c_int,P,C.c_double,C.c_double,C.c_int,C.POINTER(C.c_uint64),C.c_int,C.c_int,P,P)
declare('OGRGetDriverByName',P,S); declare('OGR_Dr_CreateDataSource',P,P,S,P); declare('OGR_DS_CreateLayer',P,P,S,P,C.c_int,P)
declare('OGR_Fld_Create',P,S,C.c_int); declare('OGR_L_CreateField',C.c_int,P,P,C.c_int); declare('OGR_L_ResetReading',None,P)
declare('OGR_L_GetNextFeature',P,P); declare('OGR_F_GetGeometryRef',P,P); declare('OGR_F_GetFieldAsDouble',C.c_double,P,C.c_int)
declare('OGR_G_GetPointCount',C.c_int,P); declare('OGR_G_GetX',C.c_double,P,C.c_int); declare('OGR_G_GetY',C.c_double,P,C.c_int)
G.GDALAllRegister()
def words(*w): return (S*(len(w)+1))(*[str(x).encode() for x in w],None)

def dem(src,mode,*opt):
    out=f'{TMP}/{mode}.tif'; e=C.c_int(0); h=G.GDALOpen(src.encode(),0)
    r=G.GDALDEMProcessing(out.encode(),h,mode.encode(),None,G.GDALDEMProcessingOptionsNew(words('-compute_edges',*opt),None),C.byref(e))
    assert r and not e.value,(src,mode,opt)
    G.GDALClose(r); G.GDALClose(h)
    with rasterio.open(out) as d:
        v=d.read(1).astype('f4'); v[v==np.float32(d.nodata)]=-9999
    return v

# --- Gelände. Alle Höhen sind Vielfache von 1/16 m: Damit rechnet auch GDAL, das einfache Genauigkeit nimmt, ohne Rundung
W,H=60,44
y,x=np.mgrid[0:H,0:W].astype('f8')
rng=np.random.default_rng(6)
def rough(c,amount): return 400+c*(6*np.sin(x/5)*np.cos(y/7)+9*np.exp(-((x-40)**2+(y-14)**2)/60)-5*np.exp(-((x-14)**2+(y-30)**2)/40)+.06*x-.04*y)+rng.normal(size=(H,W))*amount
def sixteenth(v): return (np.round(v*16)/16).astype('f4')
berg=sixteenth(rough(5,.8)); berg[20:24,48:56]=410   # eine waagerechte Fläche
holes=berg.copy(); holes[8:11,20:26]=-9999; holes[0,33]=-9999; holes[30,0:2]=-9999; holes[25,41]=-9999; holes[43,59]=-9999; holes[33:40,30]=-9999
files={}
def save(name,v,t,**kw):
    with rasterio.open(f'{D}/{name}.tif','w',driver='GTiff',width=W,height=H,count=1,dtype=v.dtype,transform=t,compress='deflate',predictor=1,**kw) as d: d.write(v,1)
    files[name]=t
save('berg',berg,Affine(10,0,560000,0,-10,5930000))
save('loecher',holes,Affine(10,0,560000,0,-10,5930000),nodata=-9999)
save('rechteck',sixteenth(rough(4,.5)),Affine(5,0,560000,0,-12,5930000))
save('ganzzahl',np.round(rough(6,3)).astype('i2'),Affine(25,0,560000,0,-25,5930000))
save('utm',sixteenth(rough(8,1)),Affine(20,0,700000,0,-20,6000000),crs=25832)
save('grad',sixteenth(rough(6,1)),Affine(1/3600,0,10,0,-1/3600,54),crs=4326)
save('mercator',sixteenth(rough(6,1)),Affine(30,0,1120000,0,-30,7230000),crs=3857)

def metres(name):
    """Meter am Boden je Einheit der Karte nach Osten und Norden, in der Mitte des Rasters."""
    crs=rasterio.open(f'{D}/{name}.tif').crs
    if not crs: return 1,1
    t=files[name]; cx,cy=t*(W/2,H/2); q=pyproj.Transformer.from_crs(crs.to_epsg(),4326,always_xy=True); g=pyproj.Geod(ellps='WGS84' if crs.to_epsg() in (3857,4326) else 'GRS80')
    def length(dx,dy):
        a=q.transform(cx-dx/2,cy-dy/2); b=q.transform(cx+dx/2,cy+dy/2); return g.inv(*a,*b)[2]
    s=1e-3 if crs.is_geographic else 50
    return length(s,0)/s,length(0,s)/s

JOBS=[('SLOPE DEGREES HORN',['slope']),('SLOPE PERCENT HORN',['slope','-p']),('SLOPE DEGREES ZEVENBERGEN_THORNE',['slope','-alg','ZevenbergenThorne']),
 ('ASPECT DIRECTION HORN',['aspect']),('ASPECT DIRECTION ZEVENBERGEN_THORNE',['aspect','-alg','ZevenbergenThorne']),
 ('HILLSHADE SINGLE HORN',['hillshade','-z','2','-az','200','-alt','30']),('HILLSHADE SINGLE ZEVENBERGEN_THORNE',['hillshade','-z','2','-az','200','-alt','30','-alg','ZevenbergenThorne']),
 ('HILLSHADE COMBINED HORN',['hillshade','-z','2','-az','200','-alt','30','-combined']),('HILLSHADE MULTIPLE HORN',['hillshade','-z','2','-alt','30','-multidirectional']),
 ('HILLSHADE SOFT HORN',['hillshade','-z','2','-az','200','-igor']),
 ('ROUGHNESS RANGE HORN',['roughness']),('ROUGHNESS RILEY HORN',['TRI','-alg','Riley']),('ROUGHNESS WILSON HORN',['TRI','-alg','Wilson']),('POSITION TPI HORN',['TPI'])]
stats=[]; lines=[]
for name,t in files.items():
    src=f'{D}/{name}.tif'; kx,ky=metres(name); made=[]
    for title,(mode,*opt) in JOBS:
        # GDAL beachtet bei der Richtung die Größe der Zellen nicht; vergleichbar ist sie nur bei quadratischen
        if (mode=='aspect' or '-igor' in opt) and abs(t.a*kx/(-t.e*ky)-1)>1e-6: continue
        if mode in ('slope','hillshade'): opt=opt+['-xscale',repr(kx),'-yscale',repr(ky)]
        made.append((title,dem(src,mode,*opt)))
    with rasterio.open(f'{D}/{name}_soll.tif','w',driver='GTiff',width=W,height=H,count=len(made),dtype='float32',nodata=-9999,compress='deflate',predictor=3,interleave='band') as d:
        for i,(title,v) in enumerate(made): d.write(v,i+1); d.set_band_description(i+1,title)
    # Kennzahlen und Histogramm
    h=G.GDALOpen(src.encode(),0); b=G.GDALGetRasterBand(h,1); q=[C.c_double() for _ in range(4)]
    assert G.GDALComputeRasterStatistics(b,0,*[C.byref(v) for v in q],None,None)==0
    n=40; lo=math.floor(q[0].value); hi=math.ceil(q[1].value)+1; c=(C.c_uint64*n)()
    assert G.GDALGetRasterHistogramEx(b,lo,hi,n,c,1,0,None,None)==0
    stats.append(';'.join([name]+[repr(v.value) for v in q]+[str(lo),str(hi)]+[str(v) for v in c]))
    # Höhenlinien, in Spalten und Zeilen
    step={'ganzzahl':5}.get(name,7.5)
    ds=G.OGR_Dr_CreateDataSource(G.OGRGetDriverByName(b'MEM'),b'm',None); l=G.OGR_DS_CreateLayer(ds,b'c',None,2,None)
    for f,k in ((b'id',0),(b'z',2)): G.OGR_L_CreateField(l,G.OGR_Fld_Create(f,k),1)
    assert G.GDALContourGenerateEx(b,l,words('ID_FIELD=0','ELEV_FIELD=1',f'LEVEL_INTERVAL={step}',*(['NODATA=-9999'] if name=='loecher' else [])),None,None)==0
    G.OGR_L_ResetReading(l); inv=~t
    while (f:=G.OGR_L_GetNextFeature(l)):
        g=G.OGR_F_GetGeometryRef(f); p=[inv*(G.OGR_G_GetX(g,i),G.OGR_G_GetY(g,i)) for i in range(G.OGR_G_GetPointCount(g))]
        lines.append(f'{name};{step};{G.OGR_F_GetFieldAsDouble(f,1)!r};'+' '.join(f'{a:.6f} {b:.6f}' for a,b in p))
    G.GDALClose(h); G.GDALClose(ds); print(name,len(made),'Auswertungen',len(lines),'Linien bisher')
open(f'{D}/kennzahlen.csv','w').write('\n'.join(stats)+'\n')
with gzip.GzipFile(f'{D}/hoehenlinien.csv.gz','wb',mtime=0) as f: f.write(('\n'.join(lines)+'\n').encode())
shutil.rmtree(TMP)
print(sum(os.path.getsize(f'{D}/{f}') for f in os.listdir(D))//1024,'KB')
