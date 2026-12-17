"""Erzeugt die Prüfdaten für Phase2Check in test/daten/lage.

Aufruf im Projektordner:
    pip install numpy rasterio pyproj tifffile
    python tools/pruefdaten_lage.py
Sollwerte: Abbildung und Koordinatensystem von GDAL, Punkte, Ecken und Entfernungen von PROJ.
"""
import numpy as np, rasterio, os, warnings, math, shutil, gzip, random, re
from rasterio.transform import Affine
from rasterio.crs import CRS
import pyproj; from pyproj import Transformer, Geod
warnings.filterwarnings('ignore')
import tifffile
D='test/daten/lage'; shutil.rmtree(D,ignore_errors=True); os.makedirs(D)
W,H=24,16
def gelaende():
    y,x=np.mgrid[0:H,0:W]; return (100+3*x+2*(H-1-y)+40*np.exp(-((x-17)**2+(y-4)**2)/6)).astype('f4')   # Gipfel rechts oben, in Spalte 17, Zeile 4
A=gelaende(); rows=[]
def save(name,crs=None,t=None,arr=None,text='',**kw):
    with rasterio.open(f'{D}/{name}.tif','w',driver='GTiff',width=W,height=H,count=1,dtype='float32',crs=crs,transform=t or Affine.identity(),**kw) as d: d.write(A if arr is None else arr,1)
    rows.append((name,text))
def keys(name,k,doubles=(),ascii='',scale=(30,30,0),tie=(0,0,0,500000,6000000,0),matrix=None,text='',arr=None):
    d=[1,1,0,len(k)]
    for q in k: d+=list(q)
    ex=[(34735,'H',len(d),d,False)]
    if len(doubles): ex.append((34736,'d',len(doubles),list(doubles),False))
    if ascii: ex.append((34737,'s',0,ascii,False))
    if matrix: ex.append((34264,'d',16,matrix,False))
    else: ex+=[(33550,'d',3,list(scale),False),(33922,'d',6,list(tie),False)]
    tifffile.imwrite(f'{D}/{name}.tif',A if arr is None else arr,extratags=ex,metadata=None); rows.append((name,text))
def side(name,ext,s): open(f'{D}/{name}.{ext}','w',encoding='utf-8').write(s)
def raw(name,text): tifffile.imwrite(f'{D}/{name}.tif',A,metadata=None); rows.append((name,text))
# --- Systeme mit Nummer
save('utm32',25832,Affine(10,0,574000,0,-10,6020000),text='ETRS89 / UTM 32N')
save('gk3',31467,Affine(25,0,3574000,0,-25,6022000),text='Gauß-Krüger Zone 3')
save('laea',3035,Affine(100,0,4321000,0,-100,3450000),text='LAEA Europa')
save('webmercator',3857,Affine(50,0,1120000,0,-50,7230000),text='Web Mercator bei 54° Nord')
save('laenge_breite',4326,Affine(1/3600,0,10,0,-1/3600,54.5),text='Länge und Breite, eine Bogensekunde')
save('osgb',27700,Affine(50,0,400000,0,-50,300000),text='British National Grid')
save('schweiz',2056,Affine(25,0,2600000,0,-25,1200000),text='Schweiz LV95')
save('rd_neu',28992,Affine(25,0,155000,0,-25,463000),text='Niederlande RD New')
save('krovak',5514,Affine(100,0,-740000,0,-100,-1040000),text='Krovak')
save('nad27_fuss',2225,Affine(100,0,1500000,0,-100,600000),text='NAD27 Kalifornien, US-Fuß') 
save('antarktis',3031,Affine(1000,0,-500000,0,-1000,1500000),text='Polar stereografisch')
save('ntf_paris',27572,Affine(100,0,600000,0,-100,2400000),text='NTF (Paris) Lambert II')
# --- gedreht, gespiegelt, Zellmitte
r=Affine.translation(574000,6020000)*Affine.rotation(-30)*Affine.scale(10,-10)
save('gedreht_30',25832,r,text='um 30° gedreht')
save('gedreht_geo',4326,Affine.translation(10,54.5)*Affine.rotation(20)*Affine.scale(1/3600,-1/3600),text='gedreht in Länge/Breite')
save('gedreht_90',25832,Affine(0,10,574000,10,0,6020000),None,text='Zeilen nach Osten, Spalten nach Norden')
save('sued_nach_nord',25832,Affine(10,0,574000,0,10,6019840),A[::-1],text='erste Zeile im Süden')
save('ost_nach_west',25832,Affine(-10,0,574240,0,-10,6020000),A[:,::-1],text='erste Spalte im Osten')
save('zellmitte',25832,Affine(10,0,574000,0,-10,6020000),text='PixelIsPoint')
with rasterio.open(f'{D}/zellmitte.tif','r+') as d: d.update_tags(AREA_OR_POINT='Point')
# --- selbst definiert
S=lambda s:CRS.from_wkt(pyproj.CRS.from_user_input(s).to_wkt())
save('eigen_laea',S('+proj=laea +lat_0=54 +lon_0=10 +ellps=GRS80 +towgs84=0,0,0 +units=m'),Affine(50,0,-600,0,-50,400),text='eigene LAEA')
save('eigen_tmerc',S('+proj=tmerc +lat_0=0 +lon_0=9.5 +k=0.99995 +x_0=150000 +y_0=-5900000 +ellps=bessel +towgs84=598.1,73.7,418.2,0.202,0.045,-2.455,6.7 +units=m'),Affine(5,0,190000,0,-5,120000),text='eigene TM auf Bessel mit TOWGS84')
save('eigen_lcc',S('+proj=lcc +lat_1=53 +lat_2=55 +lat_0=54 +lon_0=10 +datum=WGS84 +units=m'),Affine(50,0,-600,0,-50,400),text='eigener Kegelentwurf')
save('eigen_aea',S('+proj=aea +lat_1=29.5 +lat_2=45.5 +lat_0=37.5 +lon_0=-96 +datum=NAD83 +units=m'),Affine(100,0,-2000000,0,-100,900000),text='Albers USA')
save('eigen_stere',S('+proj=stere +lat_0=90 +lat_ts=71 +lon_0=-39 +datum=WGS84 +units=m'),Affine(1000,0,-600000,0,-1000,-1200000),text='Grönland, polar stereografisch')
save('eigen_merc',S('+proj=merc +lat_ts=54 +lon_0=0 +datum=WGS84 +units=m'),Affine(50,0,650000,0,-50,4200000),text='Mercator mit wahrer Breite')
save('eigen_sinu',S('+proj=sinu +lon_0=0 +R=6371007.181 +units=m'),Affine(463.3127,0,650000,0,-463.3127,6000000),text='MODIS Sinusoidal')
save('eigen_utm_fuss',S('+proj=utm +zone=10 +datum=NAD83 +units=us-ft'),Affine(100,0,1800000,0,-100,17000000),text='UTM in US-Fuß')
save('esri_pe',S('+proj=aea +lat_1=43 +lat_2=62 +lat_0=30 +lon_0=10 +x_0=0 +y_0=0 +ellps=intl +units=m'),Affine(100,0,0,0,-100,2700000),GEOTIFF_KEYS_FLAVOR='ESRI_PE',text='Schlüssel nach ESRI')
keys('schluessel_utm',[(1024,0,1,1),(1025,0,1,1),(3072,0,1,32767),(3074,0,1,16032),(2048,0,1,4326),(3076,0,1,9001)],tie=(0,0,0,574000,6020000,0),text='nur Projektionsnummer 16032')
keys('schluessel_gk',[(1024,0,1,1),(1025,0,1,1),(2048,0,1,4314),(3072,0,1,32767),(3074,0,1,32767),(3075,0,1,1),(3076,0,1,9001),(3080,34736,1,0),(3081,34736,1,1),(3082,34736,1,2),(3083,34736,1,1),(3092,34736,1,3)],[9,0,3500000,1],tie=(0,0,0,3574000,6022000,0),text='Gauß-Krüger in Einzelangaben')
keys('einheit_fuss',[(1024,0,1,1),(1025,0,1,1),(3072,0,1,32104),(3076,0,1,9003)],tie=(0,0,0,2400000,500000,0),scale=(100,100,0),text='Nummer in Metern, Koordinaten in Fuß')
# --- Begleitdateien
raw('welt_tfw','World-Datei .tfw, System in .prj (ESRI)'); side('welt_tfw','tfw','10\n0\n0\n-10\n574005\n6019995\n'); side('welt_tfw','prj',pyproj.CRS.from_epsg(25832).to_wkt('WKT1_ESRI'))
raw('welt_gedreht','gedrehte World-Datei mit Komma'); t=r; m=t*(.5,.5); side('welt_gedreht','tfw','\r\n'.join(str(v).replace('.',',') for v in (t.a,t.d,t.b,t.e,m[0],m[1]))); side('welt_gedreht','prj',pyproj.CRS.from_epsg(31467).to_wkt('WKT1_ESRI'))
raw('welt_wld','World-Datei .wld, System in .prj (GDAL)'); side('welt_wld','wld','25\n0\n0\n-25\n3574012.5\n6021987.5\n'); side('welt_wld','prj',pyproj.CRS.from_epsg(31467).to_wkt('WKT1_GDAL'))
raw('pam','alles in .aux.xml'); side('pam','tif.aux.xml',f'<PAMDataset><SRS dataAxisToSRSAxisMapping="2,1">{pyproj.CRS.from_epsg(3035).to_wkt("WKT2_2019").replace(chr(34),"&quot;")}</SRS><GeoTransform> 4.3210e+06, 1.0e+02, 0.0, 3.45e+06, 0.0, -1.0e+02</GeoTransform><PAMRasterBand band="1"><NoDataValue>100</NoDataValue><UnitType>m</UnitType></PAMRasterBand></PAMDataset>')
save('pam_vor_datei',25832,Affine(10,0,574000,0,-10,6020000),text='.aux.xml hat Vorrang'); side('pam_vor_datei','tif.aux.xml','<PAMDataset><SRS>EPSG:25833</SRS><GeoTransform>400000,20,0,6000000,0,-20</GeoTransform></PAMDataset>')
save('datei_vor_tfw',25832,Affine(10,0,574000,0,-10,6020000),text='Datei hat Vorrang vor .tfw'); side('datei_vor_tfw','tfw','1\n0\n0\n-1\n0\n0\n')
# --- Soll
out=open(D+'/liste.csv','w',encoding='utf-8',newline='\n'); out.write('# Name;Beschreibung;sechs Werte der Abbildung (GDAL);Ecken und Mitte in WGS 84 (PROJ);Breite und Höhe in der Mitte am Boden (Geodäte, m)\n')
PRJ={'welt_tfw':25832,'welt_gedreht':31467,'welt_wld':31467}
for name,text in rows:
    with rasterio.open(f'{D}/{name}.tif') as d: t=d.transform; c=d.crs
    crs=pyproj.CRS.from_epsg(PRJ[name]) if name in PRJ else pyproj.CRS.from_wkt(c.to_wkt())
    tr=Transformer.from_crs(crs,4326,always_xy=True); P=[t*p for p in ((0,0),(W,0),(W,H),(0,H),(W/2,H/2))]; L=[tr.transform(*p) for p in P]
    g=crs.geodetic_crs; e=Geod(a=g.ellipsoid.semi_major_metre,rf=g.ellipsoid.inverse_flattening or None) if g.ellipsoid.inverse_flattening else Geod(a=g.ellipsoid.semi_major_metre,b=g.ellipsoid.semi_major_metre)
    u=g.axis_info[0].unit_conversion_factor*57.29577951308232; ll=Transformer.from_crs(crs,g,always_xy=True)
    def dist(p,q): a=ll.transform(*(t*p)); b=ll.transform(*(t*q)); return e.inv(a[0]*u,a[1]*u,b[0]*u,b[1]*u)[2]
    b=dist((0,H/2),(W,H/2)); h=dist((W/2,0),(W/2,H))
    out.write(f"{name};{text};{','.join(repr(v) for v in (t.c,t.a,t.b,t.f,t.d,t.e))};{','.join(f'{lo:.9f} {la:.9f}' for lo,la in L)};{b:.4f} {h:.4f}\n")
out.close(); print(len(rows),'Dateien')

# --- Punkte in allen Systemen und Systeme als Text
random.seed(11); pts=[]; texts=[]; cache={}; seen=0
MUST={25832,25833,31466,31467,31468,31469,4326,4258,4314,3857,3035,3034,32632,32633,2056,21781,28992,27700,2154,27572,5514,3031,3413,2180,31370,31256,3006,2193,3978,5070,3577}
# 6996 und 6997 stehen mit einem falschen Maßstab im Register; bei den übrigen geht die Art der Abbildung beim Schreiben als Text verloren
BAD={6996,6997}; LOSSY={3973,3974,3975,9311,31300,9895,32662,3785,9822}|set(range(6200,6210))
for l in open('src/com/dan/crs/epsg.txt',encoding='utf-8'):
    f=l.rstrip('\n').split('|')
    if l[0]=='#' or f[0] in 'DT' or not f[3] or not f[5] or int(f[0]) in BAD: continue
    code=int(f[0]); w,s,e,n=map(float,f[5].split(',')); e+=360 if e<w else 0
    c=pyproj.CRS.from_epsg(code); g=c.geodetic_crs; pm=g.prime_meridian.longitude*g.prime_meridian.unit_conversion_factor*57.29577951308232
    u=g.axis_info[0].unit_conversion_factor*57.29577951308232
    if f[2] not in cache: cache[f[2]]=Transformer.from_crs(g,4326,always_xy=True)
    t=None if c.is_geographic else Transformer.from_crs(g,c,always_xy=True); k=9 if c.is_geographic else 5; first=None
    for i in range(2):
        lon=w+(e-w)*(0.02+0.96*random.random()); lat=round(s+(n-s)*(0.02+0.96*random.random()),5); lon=round(lon-360 if lon>180 else lon,5)
        a,b=(lon-pm)/u,lat/u; x,y=(a,b) if t is None else t.transform(a,b); lo,la=cache[f[2]].transform(a,b)
        if all(map(math.isfinite,(x,y,lo,la))):
            pts.append(f"{code};{lon};{lat};{round(x,k)!r};{round(y,k)!r};{round(lo,10)!r};{round(la,10)!r}"); first=first or f"{lon};{lat};{x!r};{y!r}"
    seen+=1
    if first and (code in MUST or seen%12==0 and code not in LOSSY):
        for v in ('WKT1_GDAL','WKT1_ESRI','WKT2_2019'):
            try: text=c.to_wkt(v)
            except Exception: text=None
            if text: texts.append(f"{code}\t{v}\t{first}\t"+re.sub(r',\s*(?:ID|AUTHORITY)\["EPSG",\s*"?\d+"?\]','',' '.join(text.split())))
def packed(name,head,lines):
    with open(f'{D}/{name}','wb') as f, gzip.GzipFile('','wb',9,f,mtime=0) as z: z.write((head+'\n'+'\n'.join(lines)+'\n').encode())
packed('punkte.csv.gz',f'# Sollwerte von PROJ {pyproj.proj_version_str}: EPSG;Länge;Breite (eigenes Bezugssystem, Grad);x;y;Länge WGS 84;Breite WGS 84',pts)
packed('texte.tsv.gz','# EPSG, Schreibweise, Länge;Breite;x;y, Koordinatensystem als Text ohne Nummer (aus PROJ)',texts)
print(len(pts),'Punkte',len(texts),'Texte')
