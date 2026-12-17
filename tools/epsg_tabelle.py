"""Erzeugt das Verzeichnis der Koordinatensysteme aus der Datenbank von PROJ.

Aufruf im Projektordner, nur nötig, wenn eine neue Fassung des EPSG-Registers übernommen werden soll:
    pip install pyproj
    python tools/epsg_tabelle.py
Danach Phase2Check ausführen.
"""
import pyproj, re, sys, warnings, collections
from pyproj.database import query_crs_info
from pyproj.enums import PJType
from pyproj.transformer import TransformerGroup
warnings.filterwarnings('ignore')
OK={'tmerc','utm','lcc','longlat','aea','stere','omerc','laea','sterea','merc','somerc','cass','krovak','cea','eqc'}
def num(v):
    s=repr(round(float(v),12)); return s[:-2] if s.endswith('.0') else s
def area(b): return '' if not b or b.west<-900 else f"{num(b.west)},{num(b.south)},{num(b.east)},{num(b.north)}"
stat=collections.Counter(); AS=3.141592653589793/180/3600
def ops(code,g):
    """Datumsübergänge nach WGS 84 ohne Gitterdateien, in der Reihenfolge von PROJ."""
    out=[]; ts=list(TransformerGroup(f'EPSG:{code}','EPSG:4326',always_xy=True).transformers); ar=g.area_of_use
    if all('Ballpark' in (t.description or '') for t in ts) and ar and ar.west>-900:
        # Nennt das Register nur Gitter, findet PROJ beim Rechnen oft noch einen Umweg über ETRS89
        t=pyproj.Transformer.from_crs(code,4326,always_xy=True); u=g.axis_info[0].unit_conversion_factor*57.29577951308232
        pm=g.prime_meridian.longitude*g.prime_meridian.unit_conversion_factor*57.29577951308232
        t.transform(((ar.west+(ar.east if ar.east>ar.west else ar.east+360))/2-pm)/u,(ar.south+ar.north)/2/u)
        try: ts=[t.get_last_used_operation()]+ts; stat['Umweg']+=1
        except Exception: pass
    for t in ts:
        d=t.definition
        if 'Ballpark' in (t.description or ''):
            if not out or out[-1][0]!='b': out.append(('b',-1,''))
            continue
        if re.search('gridshift|deformation|tinshift|horner|proj=affine',d): raise SystemExit('Gitter? '+d)
        chain=[]; off=[0.0,0.0]
        m=re.search(r'inv proj=longlat[^|]*?pm=(\S+)',d.split('cart')[0])
        if m:
            try: v=float(m[1])
            except ValueError: v=None
            have=g.prime_meridian.longitude*g.prime_meridian.unit_conversion_factor*57.29577951308232
            if v is not None and abs(v-have)>1e-9: off[0]+=v-have
        m=re.search(r'proj=geogoffset([^|]*?)(?= step|$)',d)
        if m:
            p=dict(re.findall(r'(\w+)=(\S+)',m[1])); off[0]+=float(p.get('dlon',0))/3600; off[1]+=float(p.get('dlat',0))/3600
        for st in re.split(r'\bstep\b',d):
            m=re.search(r'proj=(helmert|molobadekas)\b',st)
            if not m: continue
            p=dict(re.findall(r'(\w+)=(\S+)',st)); v=[float(p.get(k,0)) for k in ('x','y','z','rx','ry','rz','s')]; ex=re.search(r'\bexact\b',st); cf=p.get('convention')=='coordinate_frame'
            if ex:
                assert cf and m[1]=='helmert',d
                chain.append('e'+','.join(num(x) for x in v)); continue
            if cf: v[3:6]=[-a for a in v[3:6]]
            if m[1]=='molobadekas':
                P=[float(p.get(k,0)) for k in ('px','py','pz')]; s=1+v[6]*1e-6; rx,ry,rz=[a*AS for a in v[3:6]]
                A=[[1,-rz,ry],[rz,1,-rx],[-ry,rx,1]]
                for i in range(3): v[i]+=P[i]-s*sum(A[i][j]*P[j] for j in range(3))
            assert 'theta' not in p
            chain.append(('i' if re.search(r'^\s*inv\b',st) else '')+','.join(num(x) for x in v).replace('-0,','0,'))
        head=[f"g{num(off[0])},{num(off[1])}"] if any(off) else []
        if 'geogoffset' in d and 'cart' in d:
            assert re.search(r'geogoffset.*?proj=cart ellps=GRS80',d),d   # nach dem Zuschlag gilt ein anderes Ellipsoid
            head.append('E6378137,298.257222101')
        if 'cart' not in d: text=head or ['n']
        else: text=head+([c for c in chain if c.strip('i')!='0,0,0,0,0,0,0'] or ['0'])
        an=t.area_of_use.name if t.area_of_use else ''
        out.append((('o' if '- offshore' in an else '')+';'.join(text),t.accuracy if t.accuracy is not None else -1,area(t.area_of_use)))
    return out
import sqlite3
db=sqlite3.connect(pyproj.datadir.get_data_dir()+'/proj.db')
def names(ge):
    r=db.execute("select g.datum_code,d.name,d.ellipsoid_code from geodetic_crs g join geodetic_datum d on d.auth_name=g.datum_auth_name and d.code=g.datum_code where g.auth_name='EPSG' and g.code=?",(str(ge),)).fetchone()
    if not r: return '||'
    al=[a for a, in db.execute("select alt_name from alias_name where table_name='geodetic_datum' and auth_name='EPSG' and code=? and source<>'PROJ'",(r[0],))]
    return f"{r[0]}|{r[2]}|{';'.join(dict.fromkeys([r[1]]+al))}"
datums={}; lines=[]; nt=0
for i in query_crs_info(auth_name='EPSG',pj_types=[PJType.PROJECTED_CRS,PJType.GEOGRAPHIC_2D_CRS],allow_deprecated=True):
    c=pyproj.CRS.from_epsg(i.code); g=c.geodetic_crs; ge=g.to_epsg() or int(g.to_json_dict()['id']['code'])
    if ge not in datums:
        e=g.ellipsoid; pm=g.prime_meridian; u=g.axis_info[0].unit_conversion_factor
        # unit_conversion_factor der Länge ist in Radiant; das Feld longitude steht in der Einheit des Nullmeridians
        L=[f"D|{ge}|{g.name}|{num(e.semi_major_metre)}|{num(e.inverse_flattening)}|{num(pm.longitude*pm.unit_conversion_factor*57.29577951308232) if pm else 0}|{'g' if abs(u-0.015707963)<1e-6 else ''}|{names(ge)}"]
        for o in dict.fromkeys(ops(ge,g)): L.append(f"T|{o[0]}|{num(o[1])}|{o[2]}"); nt+=1
        datums[ge]=L
    try: s=c.to_proj4()
    except Exception: s=''
    p=dict((x.split('=')+[''])[:2] for x in s.replace('+','').split()); k=p.get('proj','')
    if k=='merc' and 'nadgrids' in p: k='webmerc'
    polar=c.area_of_use and (c.area_of_use.north>80 or c.area_of_use.south<-50)
    away={a.direction for a in c.axis_info}&{'west','south'} and not polar
    use=k if (k in OK or k=='webmerc') and 'axis' not in p and not away else ''
    keep=[f"{q}={p[q]}" for q in ('lat_0','lon_0','lonc','lat_1','lat_2','lat_ts','alpha','gamma','k','k_0','x_0','y_0','zone','R') if p.get(q,'')!='' and not (q in('lat_0','lon_0','x_0','y_0','lat_ts') and float(p[q])==0)]+[q for q in ('south','no_uoff','no_off','hyperbolic') if q in p]
    if 'R_A' in p:
        e=g.ellipsoid; es=1-(e.semi_minor_metre/e.semi_major_metre)**2; keep.append('R='+num(e.semi_major_metre*(1-es*(1/6+es*(17/360+es*67/3024)))))
    if 'a' in p and p.get('a')==p.get('b') and use!='webmerc': keep.append('R='+p['a'])
    if use=='longlat': keep=[]
    if use=='webmerc': keep=[q for q in keep if q!='k=1']
    unit='' if c.is_geographic else num(c.axis_info[0].unit_conversion_factor)
    lines.append((int(i.code),f"{i.code}|{c.name}{' (veraltet)' if i.deprecated else ''}|{ge}|{' '.join([use]+keep) if use else ''}|{unit}|{area(c.area_of_use)}")); stat[use or '-'+k]+=1
with open(sys.argv[1] if len(sys.argv)>1 else 'src/com/dan/crs/epsg.txt','w',encoding='utf-8',newline='\n') as f:
    f.write(f'''# Koordinatensysteme, abgeleitet aus dem EPSG-Register {db.execute("select value from metadata where key='EPSG.VERSION'").fetchone()[0]} der IOGP (epsg.org) über die PROJ-Datenbank {pyproj.proj_version_str}
# D|Nummer|Name|große Halbachse|1/Abplattung|Nullmeridian in Grad|g = Koordinaten in Gon|Nummer des Datums|Nummer des Ellipsoids|Namen des Datums
# T|Übergang des vorstehenden Systems nach WGS 84: dx,dy,dz,rx,ry,rz,ds (Positionsvektor), mehrere Schritte mit Semikolon, \n#   i = umgekehrt, e = strenge Drehung mit umgekehrtem Drehsinn, g = Zuschlag zu Länge und Breite in Grad, E = danach gilt dieses Ellipsoid, n = Länge und Breite bleiben,\n#   0 = nur Wechsel des Ellipsoids, o vorweg = nur auf See; b = ohne bekannte Parameter|Genauigkeit in m, -1 unbekannt|Gebiet
# Nummer|Name|Bezugssystem|Projektion (leer: wird nicht gerechnet)|Meter je Einheit|Gebiet West,Süd,Ost,Nord
''')
    for k in sorted(datums): f.write('\n'.join(datums[k])+'\n')
    for k,l in sorted(set(lines)): f.write(l+'\n')
print(len(datums),'Bezugssysteme',nt,'Übergänge',len(set(lines)),'Systeme')
print(dict(stat))
