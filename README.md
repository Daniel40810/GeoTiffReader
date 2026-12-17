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
  <a href="#-auswertung">Auswertung</a> ·
  <a href="#was-sich-öffnen-lässt">Formate</a> ·
  <a href="#schnellstart">Schnellstart</a> ·
  <a href="#bedienung">Bedienung</a> ·
  <a href="#oracle">Oracle</a> ·
  <a href="#aufbau">Aufbau</a> ·
  <a href="#grenzen">Grenzen</a>
</p>

**GeoTIFF Studio** öffnet GeoTIFF-Raster jeder gängigen Bauart, gibt Auskunft über ihren Inhalt, rechnet ihre
Koordinaten in über 6000 Systeme um und zeigt sie als Karte und als maßstäbliches 3D-Gelände, vom Überblick bis zur
einzelnen Zelle. Aus Höhen rechnet es Hangneigung, Hangrichtung, Schummerung, Rauheit, Krümmung und Höhenlinien. Höhenraster, Luftbilder und Satellitenszenen liegen als Ebenen übereinander oder nebeneinander. Auch
Raster mit hundert Millionen Zellen erscheinen in rund einer Sekunde. Geschrieben in Java mit Swing, mit eigenem
TIFF-Leser, ohne Grafikkarte und ohne 3D-Bibliothek.

Zum Start braucht das Programm nichts außer sich selbst: Ein Beispielraster und eine Höhenpalette sind eingebaut,
Oracle und GDAL sind optional. Das Programm wächst weiter; Ziel und Fahrplan stehen im [Werkbuch](docs/WERKBUCH.md).

<p align="center">
  <img src="docs/bilder/studio.png" width="920" alt="Programmfenster mit Karte und 3D-Gelände nebeneinander: Hangneigung und Höhenlinien liegen über dem Höhenmodell einer Bergkette bei Jacksboro, Tennessee; links die Ebenen und die Einstellungen der Auswertung">
</p>

---

## Rundgang

### 🗺️ Karte und Gelände

Links die Karte, rechts dasselbe im Gelände. Verschiebst oder zoomst du die eine Ansicht, folgt die andere, und der
Mauszeiger ist in beiden zu sehen. Mit `F9` und `Umschalt+F9` füllt eine von ihnen das ganze Fenster, `Strg+F9` zeigt
wieder beide. Legende, Maßstab und Nordpfeil stehen mit im Bild, auch im gespeicherten.

<p align="center">
  <img src="docs/bilder/karte.png" width="920" alt="Drei Karten: Höhenraster mit Farbverlauf, Satellitenszene in natürlichen Farben und dieselbe Szene mit Infrarot als Falschfarbenbild">
</p>

### 📐 Auswertung

Aus einem Höhenraster entsteht mit einem Klick eine neue Ebene: im Menü **Auswertung**, in der Werkzeugleiste oder mit
der rechten Maustaste auf der Ebene. Jede Zelle wird in voller Auflösung gerechnet und mit ihrer wirklichen Größe am
Boden, auch bei Rastern in Länge und Breite, in Web-Mercator und bei gedrehten.

<p align="center">
  <img src="docs/bilder/auswertung.png" width="920" alt="Sechs Karten derselben Bergkette: Hangneigung, Hangrichtung, Schummerung, Rauheit, Lageindex und Krümmung">
</p>

| Auswertung | Was sie zeigt | Maße |
| :-- | :-- | :-- |
| **Hangneigung** | wie steil es ist | Grad, Prozent |
| **Hangrichtung** | wohin die Hänge abfallen | Grad von Nord |
| **Schummerung** | Licht und Schatten als eigenes Bild | eine Lichtquelle, mit Neigung, vier Lichtquellen, weich |
| **Rauheit** | wie stark die Höhen von Zelle zu Zelle wechseln | Spannweite, TRI nach Riley oder Wilson |
| **Lageindex** | Rücken und Rinnen | TPI |
| **Krümmung** | wo das Gelände gewölbt und wo es hohl ist | in Fallrichtung, quer zum Hang, im Mittel |

Maß, Verfahren (Horn oder Zevenbergen und Thorne) und Licht änderst du danach links unter **Ausgewählte Ebene**, das
Bild folgt sofort. Das Ergebnis belegt keinen Platz auf der Platte: Im Projekt steht nur, was zu rechnen ist. Auf dem
Gelände liegt es wie ein Luftbild, solange die Höhen darunter sichtbar sind.

Die Werte stimmen Zelle für Zelle mit denen von GDAL überein. Kleine Unterschiede gibt es dort, wo GDAL ohne weitere Angaben mit
Kartenmetern rechnet und dieses Programm mit Metern am Boden: in UTM höchstens 0,03°, in Web-Mercator bei 54° Nord
dagegen wird ein Hang von 30° bei GDAL zu 19°.

### 🏔️ Höhenlinien

Der Abstand passt sich dem Raster an oder kommt von dir. Jede vierte oder fünfte Linie ist stärker und trägt ihre Höhe;
wird es beim Herauszoomen zu eng, bleiben nur die starken stehen. Farbe und Strichstärke sind wählbar, auch nach der Höhe
gefärbt.

<p align="center">
  <img src="docs/bilder/hoehenlinien.png" width="920" alt="Höhenlinien auf der schattierten Karte mit beschrifteten Linien, auf dem farbigen 3D-Gelände und allein auf grauem Gelände">
</p>

### 📊 Statistik und Histogramm

Verteilung und Kennzahlen jeder Ebene über alle Zellen, auch die einer Auswertung. Die Balken tragen die Farben der
Karte; zeigst du auf einen, siehst du seinen Anteil und wie viele Zellen darunter liegen. **Kopieren** legt alles als
Tabelle in die Zwischenablage. Bei Himmelsrichtungen steht dort die mittlere Richtung statt eines Mittelwerts, der
zwischen 350° und 10° auf Süden käme.

<p align="center">
  <img src="docs/bilder/statistik.png" width="620" alt="Fenster Statistik und Histogramm einer Hangneigung: Balken von hellgrün bis dunkelviolett, darunter neun Kennzahlen">
</p>

### 🛰️ Luftbild und Satellitenszene

Welche Bänder Rot, Grün und Blau sind, entnimmt das Programm der Datei, auch den Bandnamen von Sentinel-2 sowie Landsat
8 und 9. Du kannst sie frei tauschen, etwa für ein Falschfarbenbild mit Infrarot. Szenen mit 16 Bit werden gespreizt,
damit sie nicht schwarz erscheinen; Luftbilder aus Bytes bleiben, wie sie sind.

Höhen formen das Gelände, alles andere legt sich darauf: Luftbild, Satellitenszene und Landbedeckung. Über die
Deckkraft scheint durch, was darunter liegt.

<p align="center">
  <img src="docs/bilder/auflage.png" width="920" alt="Dasselbe Gelände mit Höhenfarben, mit aufgelegtem Luftbild und mit aufgelegter Satellitenszene">
</p>

### 🎨 Farben und Klassen

Neun Paletten sind eingebaut, von klassischen Höhenstufen über Viridis bis zur Meerestiefe, jede auch umgekehrt. Ist
Oracle erreichbar, kommen die aus dem Schema `COLOR_ADMIN` dazu. Statt eines Verlaufs zeigt eine Ebene auf Wunsch
Klassen: mit runden Grenzen, gleichen Abständen, gleich vielen Zellen oder einer Farbe je Wert. Bringt die Datei eine
Farbtabelle mit, gilt diese.

Die Farbskala reicht vom tiefsten bis zum höchsten Punkt; einzelne Ausreißer bleiben außen vor. Bei Werten, die keine
Höhen sind, gilt das 2. bis 98. Perzentil. Beides lässt sich ändern, auch mit eigenen Grenzen.

<p align="center">
  <img src="docs/bilder/klassen.png" width="920" alt="Höhen in Klassen zu 500 Metern, Landbedeckung mit 60 Prozent Deckkraft über der Schummerung, und stark vergrößerte Zellen mit ihren Werten">
</p>

### 🗂️ Ebenen

Jede Datei wird zu einer Ebene mit eigener Palette und eigenem Band. Kacheln schließen nahtlos aneinander an, auch wenn
sie in verschiedenen Koordinatensystemen liegen. Mit gemeinsamer Farbskala bedeutet dieselbe Farbe überall dieselbe Höhe.
Passen zwei Ebenen nicht in ein Bild, weil sie weit auseinanderliegen oder einer die Lage fehlt, blendet das Programm
eine davon aus und sagt, warum.

<p align="center">
  <img src="docs/bilder/ebenen.png" width="920" alt="Vier Kacheln als ein Gelände, mit vier verschiedenen Paletten und mit einer ausgeblendeten Kachel">
</p>

### 🧷 Projekt und Sitzung

Beim nächsten Start liegt alles wieder da, wo es war: Ebenen, Farben und Blick. Eine Zusammenstellung, die bleiben soll,
speicherst du als Projektdatei (`.gtstudio`). Sie merkt sich die Orte der Dateien auch relativ zu ihrem eigenen Ordner und
übersteht es deshalb, wenn der ganze Ordner umzieht.

### ⌨️ Befehle

Jede Funktion steht im Menü und hat eine Taste; `F1` zeigt alle. Mit `Strg+K` suchst du einen Befehl oder eine Palette
nach dem Namen. Die Statuszeile nennt Koordinate, Wert und Zelle unter der Maus; ein Klick darauf wechselt zwischen dem
System der Datei und Länge und Breite.

<p align="center">
  <img src="docs/bilder/befehle.png" width="920" alt="Befehlssuche über dem Programmfenster mit Treffern zum Thema Darstellung und ihren Tasten">
</p>

### 🔭 Vom Überblick bis zur Zelle

Beim Heranzoomen lädt das Programm den sichtbaren Ausschnitt feiner nach, bis jede Zelle des Rasters ihren eigenen Punkt
im Gelände hat. Auf der Karte wird sie dann zur Fläche, mit Gitterlinien und ihrem Wert. Der Zoom folgt dem Mauszeiger.
Wie fein das Netz im Gelände gerade ist, steht unten links im Bild.

<p align="center">
  <img src="docs/bilder/zoom.png" width="920" alt="Ein Testraster mit 10 000 × 10 000 Zellen ganz, 9-fach und 88-fach vergrößert">
</p>

### ⚡ Große Dateien

Gelesen wird nur, was zu sehen ist. Das erste Bild entsteht aus den Übersichten der Datei oder aus einer Stichprobe;
danach liest das Programm das Raster im Hintergrund einmal durch, und Farbskala und Formen stimmen auf jede Zelle. Das
Gelände lässt sich währenddessen schon drehen und zoomen. Mit `Strg+Punkt` hältst du den Vorgang an; die Ebene bleibt
mit der Vorschau benutzbar.

| 10 000 × 10 000 Zellen | Erstes Bild | Ganz gelesen |
| :-- | --: | --: |
| unkomprimiert, Streifen | 0,5 s | 1,2 s |
| Deflate, Kacheln zu 256 | 0,6 s | 2,1 s |
| Deflate, Kacheln zu 512, mit Übersichten | 0,7 s | 1,4 s |
| Farbbild, drei Bänder, Deflate, Kacheln | 1,1 s | 5,4 s |
| Farbbild, drei Bänder, JPEG, Kacheln | 0,8 s | 6,5 s |

Gemessen auf zwei Prozessorkernen, die ersten drei Zeilen mit `Phase3Check`, frisch gestartetem Java und höchstens 768 MB
Arbeitsspeicher, die Farbbilder im laufenden Programm bis zur fertigen Karte.

### 🔎 Dateiauskunft

Aufbau, Zelltyp, Kompression, Koordinatensystem, Maße am Boden, Ecken in Länge und Breite und die Kennzahlen jedes
Bandes auf einen Blick, mit einem Klick kopiert. Dieselbe Auskunft gibt es auf der Konsole: Zieh eine oder mehrere Dateien auf `run_demo.bat`.

<p align="center">
  <img src="docs/bilder/auskunft.png" width="620" alt="Fenster Dateiauskunft mit den Abschnitten Datei, Raster, Speicherung und Lage">
</p>

### 📍 Koordinaten

Ecken und Mitte des Rasters im System der Datei und in jedem anderen: UTM, Gauß-Krüger, WGS 84, Web Mercator, LAEA
Europa oder eines der übrigen aus dem EPSG-Register. Vorgeschlagen werden die Systeme der Gegend, alle weiteren findet
die Suche nach Nummer oder Name. Für einen eigenen Punkt zeigt das Fenster Zelle und Wert und auf Wunsch die Stelle in
Karte und Gelände. Wechselt beim Umrechnen das geodätische Bezugssystem, steht dabei, wie genau das Ergebnis ist.

<p align="center">
  <img src="docs/bilder/koordinaten.png" width="620" alt="Fenster Koordinaten mit den Ecken des Rasters in UTM und WGS 84 und einem eigenen Punkt">
</p>

### 🌄 Licht und Schatten

Die Schummerung beleuchtet das Gelände nach seiner Neigung, mit weichen Übergängen von Zelle zu Zelle. Richtung und Höhe
des Lichts stellst du mit zwei Reglern ein; der Startwert ist Nordwest, wie auf gedruckten Karten.

<p align="center">
  <img src="docs/bilder/licht.png" width="920" alt="Dasselbe Gelände ohne Schummerung, mit Licht aus Nordwest und mit flachem Licht aus Ost">
</p>

### ⛰️ Überhöhung

Breite, Tiefe und Höhe haben denselben Maßstab, auch bei Rastern in Länge und Breite und bei gedrehten. **1-fach** heißt
deshalb wirklich maßstäblich. Damit flaches Land nicht wie ein Brett aussieht, beginnt jedes Raster mit einem Faktor,
der zu seinem Relief passt; **Passend** stellt ihn wieder her.

<p align="center">
  <img src="docs/bilder/ueberhoehung.png" width="920" alt="Dasselbe Gelände maßstäblich, mit 2-facher und mit 3-facher Überhöhung">
</p>

### 🧭 Mitgeliefertes Raster

Beim ersten Start erscheint `SH_Topo_Slope.tif`, der Raum um die Lübecker Bucht.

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
| **Bänder** | beliebig viele, einzeln oder drei als Farbbild, auch mit Deckkraft (Alpha) und Farbtabelle |
| **Kompression** | LZW, Deflate, PackBits, JPEG und ZSTD, mit Predictor 2 und 3 |
| **Über GDAL** | LERC, WebP, LZMA, CCITT und andere, sobald GDAL oder QGIS installiert ist |
| **Fehlende Werte** | NoData-Wert der Datei, Masken in der Datei oder als `.msk`; solche Zellen bleiben leer |
| **Lage** | EPSG-Nummer oder selbst definiertes System, gedrehte und gespiegelte Raster, PixelIsPoint |
| **Begleitdateien** | World-Datei (`.tfw`, `.tifw`, `.wld`), `.prj`, `.aux.xml` von GDAL und QGIS |
| **Koordinatensysteme** | 6278 Systeme des EPSG-Registers, gerechnet ohne fremde Bibliothek |
| **Dazu** | Übersichten in der Datei oder als `.ovr`, Bandnamen, Einheit, Skalierung und Versatz |

Geprüft wird das im Ordner `test`, in NetBeans mit Umschalt+F6:

- **`Phase1Check`:** 102 Dateien, deren Zellwerte GDAL vorgibt, und 400 absichtlich beschädigte
- **`Phase2Check`:** 12 522 Punkte in allen Koordinatensystemen, Abweichung von PROJ unter 1 mm, dazu 1642 Systeme als
  Text und 36 Dateien mit allen Arten, eine Lage anzugeben
- **`Phase3Check`:** Übersichten, Ausschnitte und Wertebereich großer Raster, Zelle für Zelle nachgerechnet, dazu Tempo
  und Speicherbedarf mit 10 000 × 10 000 Zellen
- **`Phase4Check`:** bedient das ganze Programm unsichtbar: alle Befehle, Ebenen in verschiedenen Koordinatensystemen,
  Wert unter der Maus gegen eine Formel, Projekt und Sitzung, dazu fünf Sekunden zufällige Handgriffe in schneller Folge
- **`Phase6Check`:** jede Auswertung Zelle für Zelle gegen GDAL, 556 Höhenlinien, Kennzahlen und Histogramme; Ebene, Kugel,
  Walze und Kegel mit bekannter Neigung und Krümmung; 10 000 × 10 000 Zellen mit begrenztem Speicher; dazu die Auswertungen
  im laufenden Programm, im Projekt und im Dauerlauf
- **`Phase5Check`:** Höhenraster, Luftbild und Satellitenszene Bildpunkt für Bildpunkt gegen die Formel, Karte und Gelände
  gegeneinander, Maßstab in drei Koordinatensystemen, die Kopplung der Ansichten und die Darstellung im Projekt

---

## Schnellstart

**Voraussetzung:** NetBeans mit der Java-Plattform **JDK_21**. Alle Bibliotheken liegen in `lib/`,
weitere Projekte sind nicht nötig.

1. Projekt in NetBeans öffnen und **Clean and Build** ausführen.
2. Mit **Run** starten oder das gebaute Programm direkt aufrufen:

```powershell
java -jar dist/GeoTiffReader.jar
```

Eigene Raster ziehst du auf das Fenster, auch mehrere oder einen ganzen Ordner, oder öffnest sie mit `Strg+O`.

### Als .exe

In NetBeans im Fenster **Files** Rechtsklick auf `build.xml` → **Run Target** → **Other Targets** → **`exe`**.

Es entsteht der Ordner `exe\GeoTiffStudio` mit `GeoTiffStudio.exe`, Programmsymbol und eigener Java-Laufzeit, rund
190 MB. Der Zielrechner braucht kein Java. Der Ordner gehört als Ganzes zusammen; zum Weitergeben packst du ihn als
Zip. Name, Version und Symbol stehen am Anfang des Targets in [`build.xml`](build.xml).

### Weitere Einstiegspunkte

| Klasse | Zweck |
| :-- | :-- |
| `com.dan.studio.GeoTiffStudio` | Das vollständige Programm (Hauptklasse); öffnet die Dateien aus dem Aufruf |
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
| ⌨️ `F9`, `Umschalt+F9`, `Strg+F9` | Karte, Gelände, beides nebeneinander |
| 🖱️ Ziehen auf der Karte | Karte verschieben |
| 🖱️ Ziehen im Gelände | Drehen und neigen, vom Blick senkrecht von oben bis fast zum Horizont |
| 🖱️ Ziehen im Gelände mit der rechten Taste oder mit `Umschalt` | Gelände verschieben |
| 🖱️ Mausrad | Auf die Stelle unter dem Mauszeiger zoomen |
| ⌨️ `+` `-` | Auf die Bildmitte zoomen |
| 🖱️ Doppelklick, `Pos1` | Alles wieder ins Fenster einpassen |
| ⌨️ Pfeiltasten | Auf der Karte verschieben; im Gelände drehen und neigen, mit `Umschalt` verschieben |
| 🖱️ Doppelklick auf eine Ebene | Auf diese Ebene zoomen |
| 🖱️ Ebene in der Liste ziehen | Reihenfolge ändern |
| ⌨️ `Strg+O`, `Strg+1` bis `Strg+9` | Datei öffnen, zuletzt geöffnete noch einmal |
| ⌨️ `Strg+S`, `Strg+Umschalt+O` | Projekt speichern, Projekt öffnen |
| ⌨️ `Strg+H`, `Entf` | Ebene aus- und einblenden, aus der Liste nehmen |
| ⌨️ `Strg+I`, `Strg+G` | Dateiauskunft, Koordinaten |
| ⌨️ `Alt+Umschalt+H`, `R`, `S` | Hangneigung, Hangrichtung, Schummerung als neue Ebene |
| ⌨️ `Alt+Umschalt+U`, `I`, `K` | Rauheit, Lageindex, Krümmung |
| ⌨️ `Alt+Umschalt+C`, `T` | Höhenlinien, Statistik und Histogramm |
| ⌨️ `Alt+Umschalt+V`, `W` | Nächstes Maß, Verfahren wechseln |
| ⌨️ `Alt+Umschalt+Komma`, `Punkt` | Höhenlinien dichter, weiter auseinander |
| ⌨️ `F8`, `Strg+B` | Nächste Palette, nächstes Band |
| ⌨️ `Alt+Umschalt+1` bis `5` | Darstellung: Farbverlauf, Klassen, Farbbild, Farbtabelle, Höhenlinien |
| ⌨️ `Strg+Umschalt+R`, `Strg+U` | Nächster Wertebereich, Palette umkehren |
| ⌨️ `Alt+Bild↑`, `Alt+Bild↓` | Deckkraft der Ebene |
| ⌨️ `F6`, `F7` | Gelände senkrecht von oben, Schrägansicht |
| ⌨️ `Strg+M`, `Strg+Umschalt+M` | Maßstäbliche Höhen, Vorschlag für dieses Gelände |
| ⌨️ `Strg+E`, `Strg+Umschalt+C` | Ansicht als PNG speichern, in die Zwischenablage kopieren |
| ⌨️ `F4`, `F2`, `F3`, `F11` | Ebenen, Darstellung und Meldungen auf- und zuklappen, nur das Bild zeigen |
| ⌨️ `Strg+K`, `F1` | Befehl suchen, alle Tasten zeigen |

Unter **Datei → Einstellungen** wählst du, womit das Programm startet, das Aussehen (Labor oder Nautik), die Palette für
neue Dateien und den Ordner von GDAL. Die Einstellungen liegen in `%APPDATA%\GeoTiffStudio`.

---

## Oracle

Oracle wird nur für weitere Paletten und für GeoRaster gebraucht. Ist die Datenbank nicht erreichbar, läuft das
Programm mit den eingebauten Paletten weiter. GeoRaster lädst und speicherst du unter **Datei → Oracle**.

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
  <img src="docs/terrain-pipeline.svg" width="100%" alt="Datenfluss von der Quelle über GeoTiffFile, RasterLocation, AnalysisCells, ElevationClipRange, TerrainMeshBuilder und Colouring zu MapRenderer und F3DRenderer">
</p>

| Ordner | Inhalt |
| :-- | :-- |
| `src/com/dan/studio/` | Anwendung: Fenster, Befehle, Projektdatei, Einstellungen, Symbol |
| `src/com/dan/f3dterrain/` | Gelände: Szene aus mehreren Ebenen, Netz, feinere Ausschnitte, Schummerung, Renderer |
| `src/com/dan/map/` | Karte: Umrechnung auf ein gemeinsames Maß, Zeichnen im Hintergrund, Höhenlinien, Legende, Maßstab, Nordpfeil |
| `src/com/dan/layer/` | Ebenen: Liste, Laden im Hintergrund, Darstellung, Farben, gemeinsamer Stand beider Ansichten |
| `src/com/dan/crs/` | Koordinatensysteme: Register, Projektionen, Umrechnung; nur auf Java aufgebaut |
| `src/com/dan/geotiff/` | Eigener GeoTIFF-Leser mit Begleitdateien |
| `src/com/dan/raster/` | Raster öffnen, Übersichten und Ausschnitte, Auswertungen, Statistik, Dateiauskunft, GeoRaster in Oracle |
| `test/` | Prüfläufe und Testdateien |
| `tools/` | Skripte, die Register und Prüfdaten aus PROJ und GDAL erzeugen |
| `oracle/` | Prozeduren für GeoRaster-Export und -Import |
| `packaging/` | Programmsymbol als `.ico`, auch für die `.exe` |
| `docs/WERKBUCH.md` | Ziel, Fahrplan und Stand der Entwicklung |
| `lib/` | [FStyle](https://github.com/Daniel40810/FStyle) für Oberfläche und Paletten, Steuerhaus für Menü, Andockbereiche und Befehlssuche, Oracle JDBC und Spatial |

### Programmsymbol

<p>
  <img src="docs/bilder/symbol_kachel.png" width="112" alt="Symbol Kachel: Kartenkachel mit Höhenschichten und Ortsmarke">
  &nbsp;
  <img src="docs/bilder/symbol_gipfel.png" width="112" alt="Symbol Gipfel: Doppelgipfel über goldenen Wellen">
</p>

Aktiv ist „Kachel“ (links). Den Entwurf wechselst du mit `DEFAULT` in
[`AppIcon.java`](src/com/dan/studio/AppIcon.java); `AppIconExport` schreibt danach die `.ico` neu.

---

## Grenzen

- **Überlappende Höhen:** Formen zwei Ebenen an derselben Stelle das Gelände, ist im Gelände die höhere Fläche zu sehen,
  auf der Karte dagegen die Ebene, die in der Liste oben steht.
- **Luftbild über die Höhen hinaus:** Im Gelände endet ein Bild dort, wo das Höhenraster endet; die Karte zeigt es ganz.
- **Ein einziger Datenblock:** Steckt ein großes Raster komprimiert in einem einzigen Streifen, muss er vor dem ersten
  Bild ganz entpackt werden. Solche Dateien brauchen länger und mehr Speicher.
- **Sehr große Raster:** Über zwei Milliarden Zellen werden nur dann ganz durchgelesen, wenn die Datei keine Übersichten
  enthält. Sonst beruht die Farbskala auf der Übersicht.
- **Wechsel des Bezugssystems:** Gerechnet wird mit den Parametern des EPSG-Registers, zum Beispiel DHDN nach ETRS89 auf
  etwa 3 m. Genauere Gitterdateien wie BeTA2007 werden nicht verwendet.
- **Nicht eingebaute Systeme:** 119 Systeme des Registers werden erkannt, aber nicht umgerechnet, vor allem solche mit
  nach Westen oder Süden zählenden Achsen und die kolumbianischen Stadtnetze.
- **Passpunkte:** Raster, die statt einer Abbildung nur Passpunkte enthalten, gelten als Raster ohne Lage.
- **Auswertung neben Löchern:** Fehlt ein Nachbar, gilt an seiner Stelle die Höhe der Zelle selbst, wie in GDAL; die Neigung
  fällt dort etwas zu klein aus. Eine Krümmung bleibt an solchen Stellen und am Rand des Rasters leer.
- **Auswertung von Auswertungen:** Gerechnet wird immer aus den Werten der Datei, nicht aus einem anderen Ergebnis.
- **Projektion:** Die Ansicht ist orthografisch, also ohne perspektivische Verkürzung.

---

Höhendaten der Beispielbilder: Mount St. Helens, USGS, und Jacksboro, Tennessee, SRTM der NASA (beide gemeinfrei), nicht
Teil des Projekts. Luftbild, Satellitenszene
und Landbedeckung sind daraus errechnet und zeigen keine echten Aufnahmen.<br>
Koordinatensysteme: abgeleitet aus dem EPSG-Register der [IOGP](https://epsg.org), Fassung 12.029, über die Datenbank von
[PROJ](https://proj.org).
