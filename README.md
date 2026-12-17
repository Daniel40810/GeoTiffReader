<p align="center">
  <img src="docs/bilder/banner.png" width="100%" alt="GeoTIFF Studio: Symbol, Titel und das Höhenmodell des Mount St. Helens">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-21-DE9150?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Swing-F--Style-23A39D?style=for-the-badge" alt="Swing, F-Style">
  <img src="https://img.shields.io/badge/GeoTIFF-3D-6FB06A?style=for-the-badge" alt="GeoTIFF in 3D">
  <img src="https://img.shields.io/badge/Oracle-GeoRaster-C8404A?style=for-the-badge" alt="Oracle GeoRaster">
</p>

<p align="center">
  <a href="#rundgang">Rundgang</a> ·
  <a href="#was-sich-öffnen-lässt">Formate</a> ·
  <a href="#schnellstart">Schnellstart</a> ·
  <a href="#bedienung">Bedienung</a> ·
  <a href="#oracle">Oracle</a> ·
  <a href="#aufbau">Aufbau</a> ·
  <a href="#grenzen">Grenzen</a>
</p>

**GeoTIFF Studio** öffnet GeoTIFF-Raster jeder gängigen Bauart, gibt Auskunft über ihren Inhalt und zeigt sie als
farbiges 3D-Gelände, das sich mit der Maus drehen und zoomen lässt. Geschrieben in Java mit Swing, mit eigenem
TIFF-Leser, ohne Grafikkarte und ohne 3D-Bibliothek.

Zum Start braucht das Programm nichts außer sich selbst: Ein Beispielraster und eine Höhenpalette sind eingebaut,
Oracle und GDAL sind optional. Das Programm wächst weiter; Ziel und Fahrplan stehen im [Werkbuch](docs/WERKBUCH.md).

<p align="center">
  <img src="docs/bilder/studio.png" width="920" alt="Programmfenster mit dem Höhenmodell des Mount St. Helens, links Palette, Überhöhung und Licht">
</p>

---

## Rundgang

### 🔎 Dateiauskunft

Aufbau, Zelltyp, Kompression, Koordinatensystem, Ausdehnung und die Kennzahlen jedes Bandes auf einen Blick, mit einem
Klick kopiert. Dieselbe Auskunft gibt es auf der Konsole: Zieh eine oder mehrere Dateien auf `run_demo.bat`.

<p align="center">
  <img src="docs/bilder/auskunft.png" width="620" alt="Fenster Dateiauskunft mit den Abschnitten Datei, Raster, Speicherung und Lage">
</p>

### 🌄 Licht und Schatten

Die Schummerung beleuchtet jedes Dreieck des Geländes. Richtung und Höhe des Lichts stellst du mit zwei Reglern ein;
der Startwert ist Nordwest, wie auf gedruckten Karten.

<p align="center">
  <img src="docs/bilder/licht.png" width="920" alt="Dasselbe Gelände ohne Schummerung, mit Licht aus Nordwest und mit flachem Licht aus Ost">
</p>

### ⛰️ Überhöhung

Flaches Gelände wird mit Überhöhung lesbar. Der Regler reicht vom Einfachen bis zum Zehnfachen.

<p align="center">
  <img src="docs/bilder/ueberhoehung.png" width="920" alt="Dasselbe Gelände mit 1,0-facher, 1,5-facher und 2,0-facher Überhöhung">
</p>

### 🎨 Farben

Die eingebaute Palette führt von Wasser über Niederung, Sand und Ocker bis zum hellen Gipfel. Ist Oracle erreichbar,
kommen die Paletten aus dem Schema `COLOR_ADMIN` dazu. Die Farbskala reicht vom 2. bis zum 98. Perzentil, damit
einzelne Ausreißer sie nicht zusammendrücken.

### 🧭 Mitgeliefertes Raster

Beim Start erscheint `SH_Topo_Slope.tif`, der Raum um die Lübecker Bucht. Norden liegt in der Kartenansicht oben.

<p align="center">
  <img src="docs/bilder/raster.png" width="920" alt="Mitgeliefertes Raster von oben mit Neustadt, Pelzerhaken, Scharbeutz, Timmendorfer Strand und Travemünde, daneben in Schrägansicht">
</p>

> Das Raster enthält **Hangneigungen, keine Höhen**. Wasser und Ebenen liegen auf null, jede Geländekante ragt als
> Nadel auf. Ein echtes Höhenraster ergibt ein glattes Gelände wie in den Bildern darüber.

---

## Was sich öffnen lässt

| | |
| :-- | :-- |
| **Dateien** | TIFF und BigTIFF, Cloud Optimized GeoTIFF, Streifen und Kacheln, beide Byte-Reihenfolgen |
| **Zahlentypen** | Ganzzahlen von 1 bis 64 Bit, Kommazahlen mit 16, 24, 32 und 64 Bit, komplexe Zahlen (Realteil) |
| **Bänder** | beliebig viele, wählbar im Programm |
| **Kompression** | LZW, Deflate, PackBits, JPEG und ZSTD, mit Predictor 2 und 3 |
| **Über GDAL** | LERC, WebP, LZMA, CCITT und andere, sobald GDAL oder QGIS installiert ist |
| **Fehlende Werte** | NoData-Wert der Datei, Masken in der Datei oder als `.msk`; solche Zellen bleiben leer |
| **Lage** | EPSG-Nummer, Höhensystem, gedrehte Raster, Raster von Süden nach Norden, PixelIsPoint |
| **Dazu** | Übersichten in der Datei oder als `.ovr`, Bandnamen, Einheit, Skalierung und Versatz |

Geprüft wird das mit 102 Dateien, deren Zellwerte GDAL vorgibt, und mit 400 absichtlich beschädigten Dateien:
`Phase1Check` im Ordner `test`, in NetBeans mit Umschalt+F6.

---

## Schnellstart

**Voraussetzung:** NetBeans mit der Java-Plattform **JDK_21**. Alle Bibliotheken liegen in `lib/`,
weitere Projekte sind nicht nötig.

1. Projekt in NetBeans öffnen und **Clean and Build** ausführen.
2. Mit **Run** starten oder das gebaute Programm direkt aufrufen:

```powershell
java -jar dist/GeoTiffReader.jar
```

Ein eigenes Raster lädst du über **Datei öffnen**.

### Als .exe

In NetBeans im Fenster **Files** Rechtsklick auf `build.xml` → **Run Target** → **Other Targets** → **`exe`**.

Es entsteht der Ordner `exe\GeoTiffStudio` mit `GeoTiffStudio.exe`, Programmsymbol und eigener Java-Laufzeit, rund
190 MB. Der Zielrechner braucht kein Java. Der Ordner gehört als Ganzes zusammen; zum Weitergeben packst du ihn als
Zip. Name, Version und Symbol stehen am Anfang des Targets in [`build.xml`](build.xml).

### Weitere Einstiegspunkte

| Klasse | Zweck |
| :-- | :-- |
| `com.dan.f3dterrain.SpatialTerrainStudio` | Das vollständige Programm (Hauptklasse) |
| `com.dan.f3dterrain.TerrainViewerTool` | Schlanker Viewer ohne Regler |
| `com.dan.f3dterrain.TerrainRenderDemo` | Rendert ohne Fenster in eine PNG-Datei |
| `com.dan.raster.FileReport` | Dateiauskunft auf der Konsole (`run_demo.bat`) |

Ohne Argumente arbeiten alle mit dem mitgelieferten Raster. Ein eigenes übergibst du so:

```powershell
java -cp "dist/GeoTiffReader.jar;lib/*" com.dan.f3dterrain.TerrainRenderDemo `
  "C:\Daten\hoehenmodell.tif" Elevation "C:\Daten\terrain.png"
```

---

## Bedienung

| Eingabe | Wirkung |
| :-- | :-- |
| 🖱️ Ziehen | Gelände drehen und neigen, von der Kartenansicht bis fast zum Horizont |
| 🖱️ Mausrad, `+` `-` | Zoomen |
| ⌨️ Pfeiltasten | In kleinen Schritten drehen und neigen |
| **Band** | Anderes Band der Datei zeigen (erscheint bei mehreren Bändern) |
| **Dateiauskunft** | Aufbau, Lage und Kennzahlen der geöffneten Datei |
| **PNG exportieren** | Aktuelle Ansicht als Bild speichern |
| **Aus Oracle laden** | GeoRaster nach RID auswählen |
| **In Oracle speichern** | Geladene Datei als neues GeoRaster ablegen |

---

## Oracle

Oracle wird nur für weitere Paletten und für GeoRaster gebraucht. Ist die Datenbank nicht erreichbar, läuft das
Programm mit der Palette „Elevation (eingebaut)“ weiter.

| Was | Wo |
| :-- | :-- |
| Verbindung | [`TerrainDevConfig.java`](src/com/dan/raster/TerrainDevConfig.java): `JDBC_URL`, `DB_USER`, `DB_PASSWORD` |
| Paletten | Schema `COLOR_ADMIN`, View `CA_PALETTE_V` |
| Raster | Tabelle `GR_SIMPLE` (Spalten `RID`, `RASTER`) |
| Prozeduren | [`oracle/Proc_STS.sql`](oracle/Proc_STS.sql) (Export), [`oracle/STS_IMPORT.sql`](oracle/STS_IMPORT.sql) (Import) |

> Die eingetragenen Zugangsdaten gelten nur für die lokale Entwicklung. Für jeden anderen Einsatz gehören sie in eine
> Konfiguration außerhalb des Repositorys.

---

## Aufbau

<p align="center">
  <img src="docs/terrain-pipeline.svg" width="100%" alt="Datenfluss von der Quelle über GeoTiffFile, ElevationClipRange, TerrainMeshBuilder und F3DColorizer zum F3DRenderer">
</p>

| Ordner | Inhalt |
| :-- | :-- |
| `src/com/dan/f3dterrain/` | Gelände: Netz, Farben, Schummerung, Renderer, Programmfenster, Symbol |
| `src/com/dan/geotiff/` | Eigener GeoTIFF-Leser, nur auf Java aufgebaut |
| `src/com/dan/raster/` | Raster laden, Statistik, Dateiauskunft, GeoRaster in Oracle |
| `test/` | Prüflauf und Testdateien |
| `oracle/` | Prozeduren für GeoRaster-Export und -Import |
| `packaging/` | Programmsymbol als `.ico`, auch für die `.exe` |
| `docs/WERKBUCH.md` | Ziel, Fahrplan und Stand der Entwicklung |
| `lib/` | [FStyle](https://github.com/Daniel40810/FStyle) für Oberfläche und Paletten, Oracle JDBC und Spatial |

### Programmsymbol

<p>
  <img src="docs/bilder/symbol_kachel.png" width="112" alt="Symbol Kachel: Kartenkachel mit Höhenschichten und Ortsmarke">
  &nbsp;
  <img src="docs/bilder/symbol_gipfel.png" width="112" alt="Symbol Gipfel: Doppelgipfel über goldenen Wellen">
</p>

Aktiv ist „Kachel“ (links). Den Entwurf wechselst du mit `DEFAULT` in
[`AppIcon.java`](src/com/dan/f3dterrain/AppIcon.java); `AppIconExport` schreibt danach die `.ico` neu.

---

## Grenzen

- **Mehrband:** Gezeigt wird ein Band nach dem anderen; Luftbilder in Echtfarben folgen mit der Kartenansicht.
- **Große Raster:** Sie werden ganz in den Speicher geladen. Reicht er nicht, nimmt das Programm eine Übersicht aus der
  Datei und sagt es in der Statuszeile.
- **Koordinaten:** Die EPSG-Nummer wird gelesen und angezeigt, umgerechnet wird noch nicht.
- **Seitenverhältnis:** Raster mit mehr als 256 × 256 Punkten werden auf ein quadratisches Netz verkleinert. Längliche
  Gebiete erscheinen dadurch gestaucht.
- **Projektion:** Die Ansicht ist orthografisch, also ohne perspektivische Verkürzung.

---

Höhendaten der Beispielbilder: Mount St. Helens, USGS (gemeinfrei), nicht Teil des Projekts.
