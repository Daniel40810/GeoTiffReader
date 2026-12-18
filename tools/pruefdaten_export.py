"""
Prüfdaten für Phase 8 (Export): GDAL 3.12, PROJ 9, qpdf und pdfium prüfen, was GeoTIFF Studio schreibt.

    pip install numpy rasterio pyproj pyogrio pikepdf pypdfium2
    java -cp "build/classes:build/test/classes:lib/*" com.dan.studio.Phase8Check --schreiben <Ordner>
    python tools/pruefdaten_export.py <Ordner>

Für jede Datei, die der Prüflauf als „Rezept“ schreibt, entsteht ein Urteil: „ok“ oder was nicht stimmt. Es kommt nach
test/daten/export/gdal.csv (Name;SHA-256;Urteil;Angaben), die geprüften Dateien selbst nach test/daten/export/geprueft.zip.
Phase8Check schreibt die Rezepte neu und vergleicht mit beiden.

Die Regeln für COG stammen aus GDALs validate_cloud_optimized_geotiff.py; GDAL nennt die Stellen der Verzeichnisse und
Blöcke, die Masken liest dieses Skript selbst.
"""
import glob, hashlib, math, os, struct, subprocess, sys, warnings, zipfile
warnings.filterwarnings('ignore')
os.environ['GDAL_PAM_ENABLED'] = 'NO'
import numpy as np, pyproj, pyogrio, pikepdf, pypdfium2, rasterio

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'test', 'daten', 'export')
READ = os.path.join(ROOT, 'test', 'daten', 'lesen')
EAST, NORTH, CELL, W, H = 560000.0, 5930000.0, 10.0, 140, 100

TYPES = {'Byte': ('u', 8, 'uint8'), 'Int8': ('i', 8, 'int8'), 'UInt16': ('u', 16, 'uint16'), 'Int16': ('i', 16, 'int16'), 'UInt32': ('u', 32, 'uint32'),
         'Int32': ('i', 32, 'int32'), 'UInt64': ('u', 64, 'uint64'), 'Int64': ('i', 64, 'int64'), 'Float16': ('f', 16, 'float16'),
         'Float32': ('f', 32, 'float32'), 'Float64': ('f', 64, 'float64')}
LAYOUTS = ['streifen', 'kacheln', 'cog']


def value_range(kind, bits):
    if kind == 'u':
        return 0.0, (2.0 ** 50 if bits == 64 else 2.0 ** bits - 1)
    if kind == 'i':
        return (-2.0 ** 50, 2.0 ** 50) if bits == 64 else (-2.0 ** (bits - 1), 2.0 ** (bits - 1) - 1)
    return -1000.0, 1000.0


def expected(kind, bits, band, w=W, h=H):
    """Wie Phase8Check.value: NaN = keine Daten."""
    x = np.arange(w)[None, :].astype(np.int64)
    y = np.arange(h)[:, None].astype(np.int64)
    lo, hi = value_range(kind, bits)
    base = ((x * 7919 + y * 104729 + band * 31) % 1000) / 999.0
    v = lo + base * (hi - lo)
    if kind in 'ui':
        v = np.rint(v)
        v[0, 0] = lo
        v[0, 1] = hi
    elif bits == 16:
        v = v.astype(np.float32).astype(np.float16).astype(np.float64)
    elif bits == 32:
        v = v.astype(np.float32).astype(np.float64)
    v = np.where((x * 3 + y * 5) % 97 == 0, np.nan, v)
    return v


def expected_nodata(kind, bits, layout):
    if kind in 'ui':
        return None if bits == 8 or layout > 0 else value_range(kind, bits)[0] + 1
    return [float('nan'), -2048.0, None][layout]


def same_nodata(a, b):
    if a is None or b is None:
        return a is None and b is None
    return a == b or (math.isnan(a) and math.isnan(b))


# ------------------------------------------------------------------ COG

def _ifds(b):
    big = struct.unpack('<H', b[2:4])[0] == 43
    off = struct.unpack('<Q' if big else '<I', b[8:16] if big else b[4:8])[0]
    out = []
    while off:
        n = struct.unpack('<Q' if big else '<H', b[off:off + (8 if big else 2)])[0]
        p = off + (8 if big else 2)
        es = 20 if big else 12
        t = {}
        for i in range(n):
            e = b[p + i * es:p + (i + 1) * es]
            tag, typ = struct.unpack('<HH', e[:4])
            cnt = struct.unpack('<Q' if big else '<I', e[4:12] if big else e[4:8])[0]
            size = {1: 1, 2: 1, 3: 2, 4: 4, 5: 8, 12: 8, 16: 8}[typ] * cnt
            vo = e[12:] if big else e[8:]
            data = b[struct.unpack('<Q' if big else '<I', vo)[0]:][:size] if size > len(vo) else vo[:size]
            if typ in (3, 4, 16):
                t[tag] = struct.unpack('<' + {3: 'H', 4: 'I', 16: 'Q'}[typ] * cnt, data)
        out.append((off, t))
        off = struct.unpack('<Q' if big else '<I', b[p + n * es:p + n * es + (8 if big else 4)])[0]
    return big, out


def cog_problems(path):
    """Die Regeln von validate_cloud_optimized_geotiff.py; leer, wenn die Datei ihnen folgt."""
    errors = []
    b = open(path, 'rb').read()
    big, ifds = _ifds(b)
    start = 16 if big else 8
    head = b[start:start + 43].decode('latin1')
    if not head.startswith('GDAL_STRUCTURAL_METADATA_SIZE='):
        return ['ohne Strukturtext']
    size = int(head[30:36])
    md = b[start + 43:start + 43 + size].decode('latin1')
    leader = 'BLOCK_LEADER=SIZE_AS_UINT4' in md
    trailer = 'BLOCK_TRAILER=LAST_4_BYTES_REPEATED' in md
    rowmajor = 'BLOCK_ORDER=ROW_MAJOR' in md
    maskinter = 'MASK_INTERLEAVED_WITH_IMAGERY=YES' in md
    if 'KNOWN_INCOMPATIBLE_EDITION=YES' in md:
        errors.append('KNOWN_INCOMPATIBLE_EDITION=YES')
    want = start + 43 + size
    want += want % 2
    with rasterio.open(path) as s:
        if s.tags(ns='IMAGE_STRUCTURE').get('LAYOUT') != 'COG':
            errors.append('GDAL erkennt kein COG')
        ovr = [None] + list(range(len(s.overviews(1))))

        def item(k, o):
            return s.get_tag_item(k, 'TIFF', bidx=1, ovr=o)

        ifd = [int(item('IFD_OFFSET', o)) for o in ovr]
        if ifd[0] != want:
            errors.append('Hauptverzeichnis bei %d statt %d' % (ifd[0], want))
        if any(ifd[i] > ifd[i + 1] for i in range(len(ifd) - 1)):
            errors.append('Verzeichnisse nicht aufsteigend')
        blocks = {}
        for o in ovr:
            res, y = [], 0
            while item('BLOCK_SIZE_0_%d' % y, o) is not None:
                x = 0
                while item('BLOCK_SIZE_%d_%d' % (x, y), o) is not None:
                    res.append((int(item('BLOCK_OFFSET_%d_%d' % (x, y), o) or 0), int(item('BLOCK_SIZE_%d_%d' % (x, y), o))))
                    x += 1
                y += 1
            blocks[o] = res
        first = [blocks[o][0][0] for o in ovr]
        if first[-1] < max(off for off, t in ifds):
            errors.append('Daten vor dem letzten Verzeichnis')
        for i in range(len(first) - 2, 0, -1):
            if first[i] < first[i + 1]:
                errors.append('Übersicht vor der kleineren')
        if len(first) > 1 and first[0] < first[1]:
            errors.append('Hauptbild vor der ersten Übersicht')
        masks = [t for off, t in ifds if t.get(254, (0,))[0] & 4]
        for i, o in enumerate(ovr):
            ms = [t for t in masks if (t[254][0] == 4) == (o is None)]
            m = None if not ms else ms[0] if o is None else (ms[o] if o < len(ms) else None)
            last = 0
            for k, (off, cnt) in enumerate(blocks[o]):
                if rowmajor and off < last:
                    errors.append('Block %d nicht in Zeilenfolge' % k)
                if leader and struct.unpack('<I', b[off - 4:off])[0] != cnt:
                    errors.append('Vorspann von Block %d' % k)
                if trailer and cnt >= 4 and b[off + cnt - 4:off + cnt] != b[off + cnt:off + cnt + 4]:
                    errors.append('Nachspann von Block %d' % k)
                last = off
                if maskinter and m is not None:
                    if m[324][k] != off + cnt + (4 if leader else 0) + (4 if trailer else 0):
                        errors.append('Maske nicht hinter Block %d' % k)
                    last = m[324][k]
    return sorted(set(errors))


# ------------------------------------------------------------------ Prüfungen je Art

def read_all(s):
    return [s.read(i + 1, masked=True) for i in range(s.count)]


def check_synthetic(path, name):
    _, tn, comp, layout = name[:-4].split('_')
    kind, bits, dtype = TYPES[tn]
    layout = LAYOUTS.index(layout)
    msg = []
    with rasterio.open(path) as s:
        if s.dtypes[0] != dtype:
            msg.append('Typ %s' % s.dtypes[0])
        if s.crs is None or s.crs.to_epsg() != 25832:
            msg.append('System %s' % s.crs)
        if tuple(s.transform)[:6] != (CELL, 0, EAST, 0, -CELL, NORTH):
            msg.append('Lage %s' % (tuple(s.transform)[:6],))
        if not same_nodata(s.nodata, expected_nodata(kind, bits, layout)):
            msg.append('NoData %s' % s.nodata)
        if s.descriptions[0] != 'Höhe <über NN> & mehr' or s.units[0] != 'm':
            msg.append('Name %s %s' % (s.descriptions, s.units))
        want_comp = {'none': None, 'lzw': 'LZW', 'deflate': 'DEFLATE'}[comp]
        if (s.compression.name.upper() if s.compression else None) != want_comp:
            msg.append('Kompression %s' % s.compression)
        d = s.read(1, masked=True)
        v = expected(kind, bits, 0)
        hole = np.isnan(v)
        mask = np.ma.getmaskarray(d)
        if kind == 'f' and layout == 2:
            got = d.data.astype(np.float64)
            same = np.array_equal(np.isnan(got), hole) and np.array_equal(got[~hole], v[~hole])
        else:
            same = np.array_equal(mask, hole) and np.array_equal(d.data.astype(np.float64)[~hole], v[~hole])
        if not same:
            msg.append('Werte')
        if layout > 0 and len(s.overviews(1)) != 3:
            msg.append('%d Übersichten' % len(s.overviews(1)))
    if layout == 2:
        msg += cog_problems(path)
    return msg, '%s, %s, %s' % (tn, comp, LAYOUTS[layout])


def check_rgb(path):
    msg = []
    with rasterio.open(path) as s:
        if s.count != 3 or tuple(c.name for c in s.colorinterp) != ('red', 'green', 'blue'):
            msg.append('Farben %s' % (s.colorinterp,))
        for b in range(3):
            d = s.read(b + 1, masked=True)
            v = expected('u', 8, b)
            hole = np.isnan(v)
            if not (np.array_equal(np.ma.getmaskarray(d), hole) and np.array_equal(d.data[~hole], v[~hole])):
                msg.append('Band %d' % b)
        if s.mask_flag_enums[0][0].name != 'per_dataset':
            msg.append('Maske %s' % s.mask_flag_enums)
    return msg + cog_problems(path), 'RGB mit Maske'


def check_palette(path):
    msg = []
    pal = [0x1B9E77, 0xD95F02, 0x7570B3, 0xE7298A, 0x66A61E, 0xE6AB02, 0xA6761D, 0x666666, 0x8DD3C7, 0xFFFFB3, 0xBEBADA, 0xFB8072]
    with rasterio.open(path) as s:
        cm = s.colormap(1)
        for i, c in enumerate(pal):
            if cm[i][:3] != (c >> 16, c >> 8 & 255, c & 255):
                msg.append('Farbe %d' % i)
        x = np.arange(W)[None, :]
        y = np.arange(H)[:, None]
        if not np.array_equal(s.read(1), (x // 9 + y // 7) % 12):
            msg.append('Werte')
    return msg, 'Farbtabelle, Übersichten aus der nächsten Zelle'


def check_plain(path, name):
    msg = []
    want = {'gedreht.tif': (8.66, 5, EAST, 5, -8.66, NORTH), 'sued_oben.tif': (CELL, 0, EAST, 0, CELL, NORTH - H * CELL)}
    with rasterio.open(path) as s:
        if name in want and tuple(s.transform)[:6] != want[name]:
            msg.append('Lage %s' % (tuple(s.transform)[:6],))
        if name.startswith('bigtiff'):
            if open(path, 'rb').read(4) != b'II+\x00':
                msg.append('kein BigTIFF')
            kind, bits = ('f', 32)
            d = s.read(1).astype(np.float64)
            v = expected(kind, bits, 0)
            if not np.array_equal(np.isnan(d), np.isnan(v)) or not np.array_equal(d[~np.isnan(v)], v[~np.isnan(v)]):
                msg.append('Werte')
    if name == 'bigtiff_cog.tif':
        msg += cog_problems(path)
    return msg, 'BigTIFF' if name.startswith('bigtiff') else name[:-4]


def check_system(path, name, wkt):
    msg = []
    with rasterio.open(path) as s:
        got = pyproj.CRS.from_wkt(s.crs.to_wkt())
    want = pyproj.CRS.from_wkt(wkt)
    probes = [(10, 50), (-60, -30)] if want.is_geographic else [(1000, 2000), (250000, 300000), (-80000, 900000)]
    a = pyproj.Transformer.from_crs(want, 'EPSG:4326', always_xy=True)
    b = pyproj.Transformer.from_crs(got, 'EPSG:4326', always_xy=True)
    worst = max(math.hypot(*(p - q for p, q in zip(a.transform(*pt), b.transform(*pt)))) for pt in probes)
    if not worst < 1e-9:
        msg.append('Orte %.1e°' % worst)
    return msg, 'eigenes System, Abweichung %.0e°' % worst


def gdal_view(path):
    with rasterio.open(path) as s:
        bands = read_all(s)
        try:
            ct = s.colormap(1)
        except Exception:
            ct = None
        return dict(shape=(s.count, s.height, s.width), crs=s.crs.to_wkt() if s.crs else None, t=tuple(s.transform)[:6], nodata=s.nodata, bands=bands,
                    scales=s.scales, offsets=s.offsets, units=s.units, desc=s.descriptions, ct=ct, ci=s.colorinterp, point=s.tags().get('AREA_OR_POINT'))


def check_copy(path, name):
    original = name.split('_', 2)[2]
    a = gdal_view(os.path.join(READ, original))
    b = gdal_view(path)
    msg = []
    for k in ('shape', 't', 'scales', 'offsets', 'units', 'desc', 'point', 'crs'):
        if a[k] != b[k]:
            msg.append(k)
    if not same_nodata(a['nodata'], b['nodata']):
        msg.append('NoData')
    bit1 = original.startswith('bit1')
    if a['ct'] != b['ct'] and not bit1:
        msg.append('Farbtabelle')
    if a['ci'] != b['ci'] and not bit1:
        msg.append('Farben')
    tol = 3 if 'jpeg' in original else 0
    for i, (x, y) in enumerate(zip(a['bands'], b['bands'])):
        if not np.array_equal(np.ma.getmaskarray(x), np.ma.getmaskarray(y)):
            msg.append('Maske %d' % i)
        xv = x.filled(0).astype(np.float64)
        yv = y.filled(0).astype(np.float64)
        if (np.isnan(xv) != np.isnan(yv)).any():
            msg.append('NaN %d' % i)
        d = np.abs(xv - yv)[~np.isnan(xv)]
        if d.size and d.max() > tol:
            msg.append('Werte %d' % i)
    if name.startswith('k_cog_'):
        msg += cog_problems(path)
    note = 'wie das Original' + (', die Farbtabelle von 1-Bit-Bildern ergänzt GDAL selbst' if bit1 else '') + (', JPEG höchstens 3 auseinander' if tol else '')
    return msg, note


def check_derived(path, name, folder):
    raw = open(os.path.join(folder, name[:-4] + '.werte'), 'rb').read()
    w, h = struct.unpack('<ii', raw[:8])
    v = np.frombuffer(raw[8:], '<f4').reshape(h, w).astype(np.float64)
    msg = []
    epsg = {'ab_zuschnitt.tif': 32632, 'ab_umgerechnet.tif': 3857, 'ab_neigung.tif': 32632}[name]
    with rasterio.open(path) as s:
        d = s.read(1).astype(np.float64)
        if s.crs.to_epsg() != epsg or s.dtypes[0] != 'float32' or not (s.nodata is not None and math.isnan(s.nodata)):
            msg.append('Typ, NoData oder System')
        if not (np.array_equal(np.isnan(d), np.isnan(v)) and np.array_equal(d[~np.isnan(d)], v[~np.isnan(v)])):
            msg.append('Werte')
    if name != 'ab_neigung.tif':
        msg += cog_problems(path)
    return msg, 'genau die Werte, die das Programm zeigt'


def info_lines(folder):
    out = {}
    for line in open(os.path.join(folder, 'info.csv'), encoding='utf-8'):
        t = line.rstrip('\n').split(';')
        out.setdefault(t[0], []).append(t[1:])
    return out


def check_contours(path, name, info):
    cx, cy = map(float, info['kegel'][0][1].split())
    peak, fall = map(float, info['kegel'][0][3].split())
    df = pyogrio.read_dataframe(path)
    crs = pyogrio.read_info(path)['crs']
    msg = []
    wgs = name == 'hl_wgs84.geojson'
    if crs != ('EPSG:4326' if wgs else 'EPSG:32632'):
        msg.append('System %s' % crs)
    to_utm = pyproj.Transformer.from_crs('EPSG:4326', 'EPSG:32632', always_xy=True)
    worst = 0.0
    for hoehe, geom in zip(df['hoehe'], df.geometry):
        xy = np.array(geom.coords)
        if wgs:
            xy = np.array(to_utm.transform(xy[:, 0], xy[:, 1])).T
        r = (peak - hoehe) / fall
        d = np.hypot(xy[:, 0] - cx, xy[:, 1] - cy)
        inside = d < (120 - 1) * 10
        if inside.any():
            worst = max(worst, float(np.abs(d[inside] - r).max()) / 10)
    if not worst < 0.03 or len(df) < 10 or 'zaehllinie' not in df.columns:
        msg.append('Kreise %.3f Zellen, %d Linien' % (worst, len(df)))
    return msg, '%d Linien, höchstens %.3f Zellen vom Kreis (PROJ)' % (len(df), worst)


def check_measure(path, name, info):
    df = pyogrio.read_dataframe(path)
    geod = pyproj.Geod(ellps='WGS84')
    area, perim = geod.geometry_area_perimeter(df.geometry[0])
    msg = []
    if name == 'messung_flaeche.geojson':
        want_area, want_perim = map(float, info['messung_flaeche'][0][1:3])
        if abs(area / want_area - 1) > 1e-5 or abs(perim / want_perim - 1) > 1e-5 or area <= 0:
            msg.append('Fläche %.3f statt %.3f' % (area, want_area))
        if abs(df['flaeche_m2'][0] / want_area - 1) > 1e-9:
            msg.append('Eigenschaft')
        return msg, 'Fläche %.1f m² (PROJ), gegen den Uhrzeigersinn' % area
    xy = np.array(df.geometry[0].coords)
    length = geod.line_length(xy[:, 0], xy[:, 1])
    want = float(info['messung_strecke'][0][1])
    if abs(length / want - 1) > 1e-5:
        msg.append('Länge %.3f statt %.3f' % (length, want))
    return msg, 'Länge %.2f m (PROJ)' % length


def check_image(path, name, info):
    msg = []
    with rasterio.Env(GDAL_PAM_ENABLED='YES'):
        with rasterio.open(path) as s:
            if s.crs is None or s.crs.to_epsg() != 32632:
                msg.append('System %s' % s.crs)
            rgb = s.read([1, 2, 3]).astype(int)
            inv = ~s.transform
            worst = 0.0
            for m in info['marke']:
                x, y = map(float, m[1].split())
                col, row = inv * (x, y)
                c, r = int(col), int(row)
                # Die Marke ist heller als alles um sie herum
                around = rgb[:, max(0, r - 12):r + 13, max(0, c - 12):c + 13].sum(axis=0)
                found = np.argwhere(around >= around.max() - 30)
                fr, fc = found.mean(axis=0)
                worst = max(worst, math.hypot(fr + max(0, r - 12) - (row - 0.5), fc + max(0, c - 12) - (col - 0.5)))
            # JPEG verschmiert die Kanten der Marke etwas, PNG ist verlustfrei
            if worst > (1.0 if name.endswith('.jpg') else 0.5):
                msg.append('Marken %.2f Bildpunkte daneben' % worst)
    return msg, 'Lage aus World-Datei und .aux.xml, Marken %.2f Bildpunkte vom Soll' % worst


def check_pdf(path, info):
    msg = []
    r = subprocess.run(['qpdf', '--check', path], capture_output=True, text=True)
    if r.returncode != 0:
        msg.append('qpdf: ' + r.stdout.strip().splitlines()[-1])
    pdf = pikepdf.open(path)
    page = pdf.pages[0].obj
    vp = page.get('/VP')
    if vp is None:
        return msg + ['ohne Lage'], ''
    meas = vp[0]['/Measure']
    gcs = meas['/GCS']
    if int(gcs['/EPSG']) != 32632 or str(gcs['/Type']) != '/PROJCS' or list(map(float, meas['/Bounds'])) != [0, 1, 0, 0, 1, 0, 1, 1]:
        msg.append('Felder der Lage')
    g = [float(x) for x in meas['/GPTS']]
    to_utm = pyproj.Transformer.from_crs('EPSG:4326', 'EPSG:32632', always_xy=True)
    pts = [to_utm.transform(g[2 * i + 1], g[2 * i]) for i in range(4)]
    cx, cy = map(float, info['blatt'][0][1].split())
    scale = float(info['blatt'][0][2])
    box = list(map(float, info['blatt'][0][3].split()))
    mid = ((pts[0][0] + pts[2][0]) / 2, (pts[0][1] + pts[2][1]) / 2)
    off = math.hypot(mid[0] - cx, mid[1] - cy)
    k = pyproj.Proj('EPSG:32632').get_factors(*pyproj.Transformer.from_crs('EPSG:32632', 'EPSG:4326', always_xy=True).transform(cx, cy)).meridional_scale
    width = math.hypot(pts[3][0] - pts[0][0], pts[3][1] - pts[0][1])
    want = box[2] * scale / 1000 * k
    if off > 0.05 or abs(width / want - 1) > 1e-4:
        msg.append('Mitte %.3f m daneben, Breite %.2f statt %.2f m' % (off, width, want))
    doc = pypdfium2.PdfDocument(path)
    w, h = doc[0].get_size()
    image = doc[0].render(scale=1).to_numpy()
    if abs(w - 841.89) > 0.01 or abs(h - 595.28) > 0.01 or image.mean() > 250:
        msg.append('pdfium: %.2f × %.2f' % (w, h))
    return msg, 'qpdf ohne Fehler, pdfium zeichnet die Seite, Mitte %.3f m vom Soll (PROJ)' % off


def main(folder):
    info = info_lines(folder)
    systems = {t[0]: t[1] for t in info.get('system', [])}
    rows = []
    names = sorted(n for n in os.listdir(folder) if not n.endswith(('.werte', '.daten', '.csv', '.aux.xml', 'gw')))
    for n in names:
        p = os.path.join(folder, n)
        try:
            if n.startswith('t_'):
                msg, note = check_synthetic(p, n)
            elif n.startswith('rgb_'):
                msg, note = check_rgb(p)
            elif n == 'farbtabelle.tif':
                msg, note = check_palette(p)
            elif n.startswith('system_'):
                msg, note = check_system(p, n, systems[n[7:-4]])
            elif n.startswith('k_'):
                msg, note = check_copy(p, n)
            elif n.startswith('ab_'):
                msg, note = check_derived(p, n, folder)
            elif n.startswith('hl_'):
                msg, note = check_contours(p, n, info)
            elif n.startswith('messung_'):
                msg, note = check_measure(p, n, info)
            elif n.startswith('karte'):
                msg, note = check_image(p, n, info)
            elif n.endswith('.pdf'):
                msg, note = check_pdf(p, info)
            else:
                msg, note = check_plain(p, n)
        except Exception as ex:
            msg, note = ['Ausnahme %r' % ex], ''
        rows.append((n, hashlib.sha256(open(p, 'rb').read()).hexdigest(), 'ok' if not msg else ', '.join(msg).replace(';', ','), note.replace(';', ',')))
        if msg:
            print(n, msg)
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, 'gdal.csv'), 'w', encoding='utf-8', newline='\n') as f:
        f.write('datei;sha256;urteil;angaben\n')
        for r in rows:
            f.write(';'.join(r) + '\n')
    with zipfile.ZipFile(os.path.join(OUT, 'geprueft.zip'), 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for n in sorted(os.listdir(folder)):
            if not n.endswith(('.werte', '.daten', '.csv')):
                z.write(os.path.join(folder, n), n)
    bad = sum(1 for r in rows if r[2] != 'ok')
    print('%d Dateien geprüft, %d mit Beanstandung' % (len(rows), bad))


if __name__ == '__main__':
    main(sys.argv[1])
