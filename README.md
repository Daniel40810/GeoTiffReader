<p align="center">
  <img src="docs/bilder/banner.png" width="100%" alt="GeoTIFF Terrain Studio: Symbol, Titel und das Höhenmodell des Mount St. Helens">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-21-DE9150?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Swing-F--Style-23A39D?style=for-the-badge" alt="Swing, F-Style">
  <img src="https://img.shields.io/badge/GeoTIFF-3D-6FB06A?style=for-the-badge" alt="GeoTIFF in 3D">
  <img src="https://img.shields.io/badge/Oracle-GeoRaster-C8404A?style=for-the-badge" alt="Oracle GeoRaster">
</p>

<p align="center">
  <a href="#rundgang">Rundgang</a> ·
  <a href="#schnellstart">Schnellstart</a> ·
  <a href="#bedienung">Bedienung</a> ·
  <a href="#oracle">Oracle</a> ·
  <a href="#aufbau">Aufbau</a> ·
  <a href="#grenzen">Grenzen</a>
</p>

**GeoTIFF Terrain Studio** liest Höhenraster aus GeoTIFF-Dateien oder Oracle GeoRaster und zeigt sie als farbiges
3D-Gelände, das sich mit der Maus drehen und zoomen lässt. Geschrieben in Java mit Swing, gerendert ohne Grafikkarte
und ohne 3D-Bibliothek.

Zum Start braucht das Programm nichts außer sich selbst: Ein Beispielraster und eine Höhenpalette sind eingebaut,
Oracle ist optional.

<p align="center">
  <img src="docs/bilder/studio.png" width="920" alt="Programmfenster mit dem Höhenmodell des Mount St. Helens, links Palette, Überhöhung und Licht">
</p>

---

## Rundgang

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

## Schnellstart

**Voraussetzung:** NetBeans mit der Java-Plattform **JDK_21**. Alle Bibliotheken liegen in `lib/`, die
F-Style-Komponenten im Quellbaum; weitere Projekte sind nicht nötig.

1. Projekt in NetBeans öffnen und **Clean and Build** ausführen.
2. Mit **Run** starten oder das gebaute Programm direkt aufrufen:

```powershell
java -jar dist/GeoTiffReader.jar
```

Ein eigenes Raster lädst du über **Datei öffnen**.

### Weitere Einstiegspunkte

| Klasse | Zweck |
| :-- | :-- |
| `com.dan.f3dterrain.SpatialTerrainStudio` | Das vollständige Programm (Hauptklasse) |
| `com.dan.f3dterrain.TerrainViewerTool` | Schlanker Viewer ohne Regler |
| `com.dan.f3dterrain.TerrainRenderDemo` | Rendert ohne Fenster in eine PNG-Datei |
| `com.dan.fdal.raster.RasterTerrainDAODemo` | Gibt die Metadaten eines Rasters aus (`run_demo.bat`) |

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
| **PNG exportieren** | Aktuelle Ansicht als Bild speichern |
| **Aus Oracle laden** | GeoRaster nach RID auswählen |
| **In Oracle speichern** | Geladene Datei als neues GeoRaster ablegen |

---

## Oracle

Oracle wird nur für weitere Paletten und für GeoRaster gebraucht. Ist die Datenbank nicht erreichbar, läuft das
Programm mit der Palette „Elevation (eingebaut)“ weiter.

| Was | Wo |
| :-- | :-- |
| Verbindung | [`TerrainDevConfig.java`](src/com/dan/fdal/raster/TerrainDevConfig.java): `JDBC_URL`, `DB_USER`, `DB_PASSWORD` |
| Paletten | Schema `COLOR_ADMIN`, View `CA_PALETTE_V` |
| Raster | Tabelle `GR_SIMPLE` (Spalten `RID`, `RASTER`) |
| Prozeduren | [`oracle/Proc_STS.sql`](oracle/Proc_STS.sql) (Export), [`oracle/STS_IMPORT.sql`](oracle/STS_IMPORT.sql) (Import) |

> Die eingetragenen Zugangsdaten gelten nur für die lokale Entwicklung. Für jeden anderen Einsatz gehören sie in eine
> Konfiguration außerhalb des Repositorys.

---

## Aufbau

<p align="center">
  <img src="docs/terrain-pipeline.svg" width="100%" alt="Datenfluss von der Quelle über GeoTIFFReader, ElevationClipRange, TerrainMeshBuilder und F3DColorizer zum F3DRenderer">
</p>

| Ordner | Inhalt |
| :-- | :-- |
| `src/com/dan/f3dterrain/` | Gelände: Netz, Farben, Schummerung, Renderer, Programmfenster, Symbol |
| `src/com/dan/fdal/raster/` | GeoTIFF lesen, mitgeliefertes Raster, GeoRaster in Oracle |
| `src/com/dan/fdal/color/` | Paletten aus `COLOR_ADMIN` |
| `src/com/dan/f*/` | F-Style-Komponenten für die Oberfläche |
| `oracle/` | Prozeduren für GeoRaster-Export und -Import |
| `packaging/` | Programmsymbol als `.ico` |
| `lib/` | Oracle JDBC- und Spatial-Bibliotheken |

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

- **Kompression:** Am zuverlässigsten sind unkomprimierte TIFFs mit Float- oder Ganzzahlwerten. Komprimierte Dateien
  liest der TIFF-Decoder des JDK, der bei Float-Werten nicht in jedem Fall geprüft ist.
- **Koordinaten:** Lage und Auflösung kommen aus `ModelPixelScale` und `ModelTiepoint`. Das Koordinatensystem (EPSG)
  wird nicht ausgewertet.
- **Seitenverhältnis:** Raster mit mehr als 256 × 256 Punkten werden auf ein quadratisches Netz verkleinert. Längliche
  Gebiete erscheinen dadurch gestaucht.
- **Projektion:** Die Ansicht ist orthografisch, also ohne perspektivische Verkürzung.

---

Höhendaten der Beispielbilder: Mount St. Helens, USGS (gemeinfrei), nicht Teil des Projekts.
