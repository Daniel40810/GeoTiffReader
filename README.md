<p align="center">
  <img src="docs/terrain-pipeline.svg" alt="GeoTIFF Terrain Studio: GeoTIFF, 3D-Mesh, Swing Studio und Oracle" width="100%">
</p>

<p align="center">
  <a href="#schnellstart"><img src="https://img.shields.io/badge/Java-21-ff8c42?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21"></a>
  <a href="#technologien"><img src="https://img.shields.io/badge/Oracle-GeoRaster-c68b13?style=for-the-badge&logo=oracle&logoColor=white" alt="Oracle GeoRaster"></a>
  <a href="#features"><img src="https://img.shields.io/badge/GeoTIFF-3D%20Terrain-0f766e?style=for-the-badge" alt="GeoTIFF 3D Terrain"></a>
  <img src="https://img.shields.io/badge/Status-Development-2563eb?style=for-the-badge" alt="Entwicklungsstand">
</p>

# GeoTIFF Terrain Studio

Eine Java/Swing-Anwendung zum Einlesen von GeoTIFF-Höhenrastern (DEM), zur farbigen 3D-Visualisierung und zur Anbindung an **Oracle GeoRaster**. Aus einem Höhenraster entsteht ein interaktiv dreh- und zoombares Terrain – mit Hillshade, Höhenpalette und konfigurierbarer Überhöhung.

> **Kurz gesagt:** Datei öffnen → Höhenmodell lesen → Mesh erzeugen → Terrain entdecken.

## Features

| Bereich | Was das Studio kann |
| :-- | :-- |
| 🗺️ **GeoTIFF-Import** | Liest TIFF/GeoTIFF-Höhenraster inklusive best-effort Geotransform, NoData-Wert und Höhenbereich. |
| ⛰️ **3D-Rendering** | Erzeugt ein Terrain-Mesh, perspektivische Projektion und optionale Schummerung (Hillshade). |
| 🎨 **Farbgebung** | Wendet Oracle-verwaltete Höhenpaletten an; robuste 2./98.-Perzentil-Clip-Range vermeidet Ausreißer. |
| 🖱️ **Interaktion** | Terrain drehen, zoomen, Ansicht zurücksetzen und PNG-Schnappschüsse exportieren. |
| 🗄️ **Oracle GeoRaster** | GeoTIFFs als GeoRaster importieren bzw. vorhandene Raster per RID laden. |
| 🧩 **F-Style UI** | Eigene Swing-Komponenten für Frame, Buttons, Slider, Tabellen, Dialoge und Themes. |

## Architektur

```text
GeoTIFF-Datei / Oracle GeoRaster
              │
              ▼
     GeoTIFFReader + RasterDTO
              │
              ▼
ElevationClipRange → TerrainMeshBuilder → F3DMeshNode
              │                               │
              └──── Palette + Hillshade ──────┘
                              │
                              ▼
                  F3DRenderer / Swing Canvas
```

## Schnellstart

### Voraussetzungen

- **JDK 21** (die Projektquellen verwenden ein Java-11-kompatibles Sprachlevel)
- Apache Ant oder NetBeans
- Für Paletten und GeoRaster: Oracle Database mit Spatial/GeoRaster und den beiliegenden JDBC-/SDO-Bibliotheken in `lib/`

### 1. Projekt bauen

```powershell
ant clean jar
```

Alternativ das NetBeans-Projekt öffnen und **Clean and Build** ausführen.

### 2. Entwicklungswerte anpassen

In [`TerrainDevConfig.java`](src/com/dan/fdal/raster/TerrainDevConfig.java) werden lokale Werte zentral festgelegt:

```java
public static final String JDBC_URL = "jdbc:oracle:thin:@localhost:1521/PDBORCL";
public static final String DB_USER = "…";
public static final String DB_PASSWORD = "…";
public static final String DEFAULT_TIFF_PATH = "C:\\Pfad\\zu\\deinem\\hoehenmodell.tif";
```

> Zugangsdaten gehören bei einem geteilten oder produktiven Einsatz in eine externe, nicht eingecheckte Konfiguration. Die vorhandenen Werte sind ausschließlich für die lokale Entwicklung gedacht.

### 3. Anwendung starten

```powershell
java -cp "build/classes;lib/*" com.dan.f3dterrain.SpatialTerrainStudio
```

Unter macOS/Linux den Klassenpfad-Trenner `:` verwenden:

```bash
java -cp "build/classes:lib/*" com.dan.f3dterrain.SpatialTerrainStudio
```

Im Studio kann über **Datei öffnen** ein eigenes GeoTIFF geladen werden. Die Oracle-Schaltflächen setzen eine passend eingerichtete Datenbank einschließlich der im Ordner [`oracle/`](oracle/) enthaltenen Prozeduren voraus.

## Weitere Einstiegspunkte

| Klasse | Zweck |
| :-- | :-- |
| `com.dan.f3dterrain.SpatialTerrainStudio` | Vollständige Desktop-Anwendung mit Datei- und Oracle-Workflow. |
| `com.dan.f3dterrain.TerrainViewerTool` | Schlanker interaktiver 3D-Viewer für lokale Dateien. |
| `com.dan.f3dterrain.TerrainRenderDemo` | Rendert ein Terrain ohne UI als PNG; praktisch für Smoke-Tests. |
| `com.dan.fdal.raster.RasterTerrainDAODemo` | Gibt Metadaten eines lokalen GeoTIFFs auf der Konsole aus. |

Beispiel für einen PNG-Renderlauf:

```powershell
java -cp "build/classes;lib/*" com.dan.f3dterrain.TerrainRenderDemo `
  "C:\Daten\hoehenmodell.tif" Elevation "C:\Daten\terrain.png"
```

## Technologien

- **Java 21 / Swing** – Desktop-Oberfläche und eigene F-Style-Komponenten
- **Java ImageIO TIFF** – TIFF-Decoding ohne zusätzliches Bild-Plugin
- **Oracle JDBC, SDO API & GeoRaster** – Persistenz, Paletten und Rasteraustausch
- **Apache Ant / NetBeans** – Build und Projektverwaltung

## Hinweise zu GeoTIFF-Dateien

Der Reader ist für unkomprimierte, chunky Float-/Int-TIFFs besonders robust: Er liest deren Strips direkt und umgeht damit bekannte Probleme des JDK-TIFF-Decoders bei Float32-Daten. Für komprimierte oder planar getrennte Dateien fällt er auf den regulären ImageIO-Pfad zurück.

Georeferenzierungsdaten werden aus `ModelPixelScale` und `ModelTiepoint` best-effort übernommen. Eine vollständige CRS-/EPSG-Auflösung aus `GeoKeyDirectoryTag` ist derzeit nicht Bestandteil des Readers.

## Projektstruktur

```text
src/com/dan/f3dterrain/   3D-Mesh, Renderer und Terrain-Studio
src/com/dan/fdal/raster/  GeoTIFF-Lesen, Raster-DTOs und Oracle-DAO
src/com/dan/fdal/color/   Oracle-Palettenzugriff
src/com/dan/f*/           Wiederverwendbare F-Style Swing-Komponenten
oracle/                   SQL-Prozeduren für GeoRaster-Import/-Export
lib/                      Oracle JDBC- und Spatial-Bibliotheken
```

## Entwicklungsstand

Das Projekt befindet sich in aktiver Entwicklung. Pull Requests, Bug-Reports und Ideen für weitere Rasterformate, CRS-Unterstützung oder Render-Optimierungen sind willkommen.
