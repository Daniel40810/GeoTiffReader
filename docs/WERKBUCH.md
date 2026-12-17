# Werkbuch: GeoTIFF Studio

Stand: 17.12.2026

## Ziel

Eine eigenständige, allgemeingültige GeoTIFF-Anwendung. Sie öffnet jedes praxisübliche GeoTIFF, zeigt es an der
richtigen Stelle, wertet es aus und schreibt es wieder heraus. Sie läuft als `.exe`, ohne Oracle und ohne fremde
Programme. Die mitgelieferte Datei ist nur ein Beispiel; nichts im Programm darf auf sie zugeschnitten sein.

## Woran sich „Goldstandard“ misst

| Maßstab | Ziel | Zu Beginn | Nach Phase 1 |
|---|---|---|---|
| **Lesen** | alle Testvarianten zellgenau wie GDAL | 15 von 30 | **30 von 30**, erweitert 102 von 102 |
| **Koordinatensystem** | EPSG-Nummer erkannt, Koordinate auf 1/10 Zelle genau | EPSG in 0 von 30, Lage in 3 Varianten falsch | EPSG und Lage in allen richtig gelesen; Umrechnung fehlt noch |
| **Große Dateien** | 10 000 × 10 000 Zellen: erstes Bild unter 1 s, höchstens 1 GB Speicher | 10 bis 12 s bis zum ersten Bild, bis 1,2 GB | Lesen 1 bis 2 s, danach 8 s für den Wertebereich |
| **Rechnen** | Slope, Aspect und Co. wie GDAL, Abweichung unter 0,01° | nicht vorhanden | unverändert |
| **Schreiben** | GDAL und QGIS lesen jede exportierte Datei fehlerfrei | nur PNG ohne Lage | unverändert |
| **Bedienung** | nichts friert ein, lange Vorgänge abbrechbar, jede Funktion über Menü und Taste | drei Knöpfe, kein Menü | dazu Dateiauskunft und Bandauswahl |

## Prüfreihe Lesen

`test/com/dan/geotiff/Phase1Check.java`, in NetBeans mit Umschalt+F6, Dauer rund eine Sekunde. Die Dateien und die
Sollwerte von GDAL 3.12 liegen in `test/daten/lesen`.

| Gruppe | Dateien |
|---|---|
| Zahlentypen | 20 |
| Kompression | 25 |
| Aufbau (Streifen, Kacheln, BigTIFF, Bänder, Übersichten) | 23 |
| NoData und Masken | 8 |
| Lage | 14 |
| Dateien fremder Programme | 7 |
| Über GDAL (LERC, LZMA, WebP, CCITT) | 5 |

Dazu 11 Prüfungen für Anzeige und Statistik und 406 beschädigte Dateien, die alle mit einer verständlichen Meldung enden
müssen. Ohne installiertes GDAL überspringt der Lauf die letzten 5 Dateien und prüft nur die Meldung.

## Aufbau

| Schicht | Aufgabe | Kennt |
|---|---|---|
| **GeoTIFF** (`com.dan.geotiff`) | Dateien lesen und schreiben | nur Java |
| **Raster** (`com.dan.raster`) | Kacheln, Statistik, Koordinaten, Auswertungen | GeoTIFF |
| **Ansichten** | Karte (2D) und Gelände (3D) | Raster, Swing |
| **Anwendung** | Menü, Ebenen, Werkzeuge, Export, Oracle | alles darunter, FStyle, ab Phase 4 Steuerhaus |

Die beiden unteren Schichten kommen ohne Oberfläche aus. Dadurch lassen sie sich automatisch prüfen und später auch in
Oracle_Developer verwenden.

## Fahrplan

Jede Phase ist eine eigene Lieferung, die das Programm lauffähig hinterlässt, mit eigenem Prüflauf.

### Phase 1: Lesen (erledigt 17.12.2026)
- Eigener TIFF-Leser: Streifen und Kacheln, BigTIFF, beide Byte-Reihenfolgen, alle Zahlentypen, mehrere Bänder
- Kompression: LZW, Deflate, PackBits, JPEG, ZSTD, jeweils mit Predictor; LERC über GDAL, falls installiert, sonst
  eine klare Meldung
- NoData und interne Masken aus der Datei; Zellen ohne Daten bleiben leer
- Dateiauskunft: Größe, Zelltyp, Bänder, Kompression, Lage, Statistik
- **Fertig, wenn** die Prüfreihe auf mindestens 60 Varianten gewachsen ist und alle stimmen

### Phase 2: Lage
- EPSG, Zellgröße in Metern, gedrehte und gespiegelte Raster, PixelIsPoint, World-Datei (`.tfw`) und `.prj`
- Umrechnung zwischen den gängigen Systemen: UTM, Gauß-Krüger, WGS 84, Web Mercator, LAEA Europa
- Echte Proportionen im 3D-Bild; Überhöhung 1 heißt maßstäblich, der Startwert richtet sich nach dem Gelände
- **Fertig, wenn** Eckpunkte und Umrechnungen mit GDAL/PROJ übereinstimmen

### Phase 3: Große Dateien und Tempo
- Kacheln nach Bedarf laden, fester Speicherrahmen, eingebettete Übersichten nutzen oder selbst anlegen
- Wertebereich aus dem Histogramm statt durch Sortieren aller Zellen
- 3D-Bild auf allen Kernen (Probeaufbau: 2- bis 3-mal so schnell auf zwei Kernen, kein abweichendes Pixel)
- **Fertig, wenn** die Ziele der Tabelle oben erreicht sind

### Phase 4: Oberfläche
- Menü, Befehlspalette, Tastenkürzel, Statuszeile mit Koordinate und Zellwert, Andockbereiche
- Ebenenliste, zuletzt geöffnete Dateien, Ziehen und Ablegen, Einstellungen, Projektdatei
- **Fertig, wenn** jede Funktion über Menü und Taste erreichbar ist

### Phase 5: Kartenansicht
- 2D-Karte mit Verschieben und Zoomen bis zur einzelnen Zelle, gekoppelt mit der 3D-Ansicht
- Einzelband mit Farbverlauf oder Klassen, Mehrband als RGB, Kontrastspreizung
- Farblegende mit Werten und Einheit, Maßstab, Nordpfeil; Luftbild über das Gelände legen
- **Fertig, wenn** Höhenraster, Luftbild und Satellitenszene gleichermaßen richtig erscheinen

### Phase 6: Auswertung
- Slope, Aspect, Schummerung, Rauheit, Krümmung, Höhenlinien, Histogramm und Statistik
- Gerechnet auf dem vollen Raster, mit echter Zellgröße; jedes Ergebnis ist eine eigene Ebene
- **Fertig, wenn** die Werte mit GDAL übereinstimmen

### Phase 7: Werkzeuge
- Strecke und Fläche messen, Höhenprofil, Zuschneiden (Rechteck und Polygon), Rasterrechner, Volumen
- Umprojizieren und Auflösung ändern
- **Fertig, wenn** Testkörper mit bekannten Maßen die richtigen Werte liefern

### Phase 8: Export
- GeoTIFF und Cloud Optimized GeoTIFF mit Lage, NoData, Kompression und Übersichten
- Bild mit World-Datei, Höhenlinien als GeoJSON, Kartenblatt als PDF mit Legende, Maßstab und Nordpfeil
- **Fertig, wenn** jede Datei nach dem Wiedereinlesen mit GDAL unverändert ist

### Phase 9: Oracle GeoRaster
- Laden und Speichern mit SRID, Bändern und Pyramiden; Verbindung über Profile statt fest im Code
- **Fertig, wenn** ein Raster nach Hin- und Rückweg unverändert ist

### Phase 10: Version 1.0
- Hilfe im Programm, README mit neuen Bildern, Über-Fenster, `.exe`
- `build/` und `dist/` aus der Versionsverwaltung nehmen
- **Fertig, wenn** alle Maßstäbe oben erfüllt sind

Das erste Paket aus der Ideenliste ist enthalten: Zellgröße, CRS und NoData in den Phasen 1 und 2, Tempo in 3, Layer in
4, Farblegende in 5, Slope und Aspect in 6.

## Entschieden

- **Oberfläche:** `FStyle.jar` und der Kern von `Steuerhaus.jar`, wie in Oracle_Developer. `FStyle.jar` ist seit Phase 1
  eingebunden, die Kopien der F-Komponenten im Quellbaum sind entfallen; Steuerhaus kommt mit dem Menü in Phase 4.
- **Name:** „GeoTIFF Studio“. Projekt und Repository heißen weiter GeoTiffReader.
- **Java 21**, weil `FStyle.jar` dafür gebaut ist.
- **LERC, WebP und andere seltene Verfahren** laufen über ein installiertes GDAL oder QGIS, alles Gängige ist eingebaut.

## Stand

| Datum | Erledigt |
|---|---|
| 17.12.2026 | Beispielraster im Programm, Ausrichtung berichtigt, Symbol, README |
| 17.12.2026 | Ant-Target `exe`, Prüfreihe Lesen aufgestellt, Fahrplan |
| 17.12.2026 | **Phase 1:** eigener Leser, NoData und Masken, Bandauswahl, Dateiauskunft, `FStyle.jar`, neuer Name |
