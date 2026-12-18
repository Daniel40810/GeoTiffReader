<p align="center">
  <img src="docs/bilder/banner.png" width="100%" alt="GeoTIFF Studio: Symbol, Titel und das Höhenmodell des Mount St. Helens">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Version-1.0.0-DDB45C?style=for-the-badge" alt="Version 1.0.0">
  <img src="https://img.shields.io/badge/Java-21-DE9150?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21">
  <img src="https://img.shields.io/badge/Swing-F--Style-23A39D?style=for-the-badge" alt="Swing, F-Style">
  <img src="https://img.shields.io/badge/GeoTIFF-3D-6FB06A?style=for-the-badge" alt="GeoTIFF in 3D">
  <img src="https://img.shields.io/badge/Oracle-GeoRaster-C8404A?style=for-the-badge" alt="Oracle GeoRaster">
</p>

<p align="center">
  <a href="#rundgang">Rundgang</a> ·
  <a href="#-auswertung">Auswertung</a> ·
  <a href="#-messen-und-zuschneiden">Werkzeuge</a> ·
  <a href="#-export">Export</a> ·
  <a href="#was-sich-öffnen-lässt">Formate</a> ·
  <a href="#schnellstart">Schnellstart</a> ·
  <a href="#bedienung">Bedienung</a> ·
  <a href="#oracle">Oracle</a> ·
  <a href="#aufbau">Aufbau</a> ·
  <a href="#grenzen">Grenzen</a> ·
  <a href="#lizenz">Lizenz</a>
</p>

**GeoTIFF Studio** öffnet GeoTIFF-Raster jeder gängigen Bauart, gibt Auskunft über ihren Inhalt, rechnet ihre
Koordinaten in über 6000 Systeme um und zeigt sie als Karte und als maßstäbliches 3D-Gelände, vom Überblick bis zur
einzelnen Zelle. Aus Höhen rechnet es Hangneigung, Hangrichtung, Schummerung, Rauheit, Krümmung und Höhenlinien. Es
misst Strecken, Flächen und Volumen, zeichnet Höhenprofile, schneidet zu, projiziert um und verrechnet Raster
miteinander. Die Ergebnisse schreibt es als GeoTIFF und Cloud Optimized GeoTIFF, Karten als Bild mit World-Datei und als
Kartenblatt im PDF, Höhenlinien und Messungen als GeoJSON. Höhenraster, Luftbilder und Satellitenszenen liegen als Ebenen übereinander oder nebeneinander. Auch Raster
mit hundert Millionen Zellen erscheinen in rund einer Sekunde. Geschrieben in Java mit Swing, mit eigenem TIFF-Leser,
ohne Grafikkarte und ohne 3D-Bibliothek.

Zum Start braucht das Programm nichts außer sich selbst: Ein Beispielraster und eine Höhenpalette sind eingebaut,
Oracle und GDAL sind optional. Dies ist **Version 1.0.0**; wie sie in zehn Phasen entstand und woran sie gemessen wird, steht
im [Werkbuch](docs/WERKBUCH.md). Im Programm erklärt `F1` alles Weitere.

<p align="center">
  <img src="docs/bilder/studio.png" width="920" alt="Programmfenster mit Karte und 3D-Gelände einer Bergkette bei Jacksboro, Tennessee; eine gemessene Strecke mit drei Stücken liegt in beiden Ansichten, rechts stehen Länge, letztes Stück, Luftlinie und Richtung">
</p>

---

## Rundgang

### 🗺️ Karte und Gelände

Links die Karte, rechts dasselbe im Gelände. Verschiebst oder zoomst du die eine Ansicht, folgt die andere, und der
Mauszeiger ist in beiden zu sehen. Mit `F9` und `Umschalt+F9` füllt eine von ihnen das ganze Fenster, `Strg+F9` zeigt
wieder beide. Legende, Maßstab und Nordpfeil stehen mit im Bild, auch im gespeicherten.

<p align="center">
  <img src="docs/bilder/karte.png" width="920" alt="Drei Karten derselben Gegend: Höhen mit Farbverlauf und Schummerung, eine Satellitenszene in natürlichen Farben und dieselbe Szene mit Infrarot als Falschfarbenbild">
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
  <img src="docs/bilder/hoehenlinien.png" width="920" alt="Höhenlinien auf der farbigen Karte mit Beschriftung, auf dem 3D-Gelände und allein, nach der Höhe gefärbt">
</p>

### 📊 Statistik und Histogramm

Verteilung und Kennzahlen jeder Ebene über alle Zellen, auch die einer Auswertung. Die Balken tragen die Farben der
Karte; zeigst du auf einen, siehst du seinen Anteil und wie viele Zellen darunter liegen. **Kopieren** legt alles als
Tabelle in die Zwischenablage. Bei Himmelsrichtungen steht dort die mittlere Richtung statt eines Mittelwerts, der
zwischen 350° und 10° auf Süden käme.

<p align="center">
  <img src="docs/bilder/statistik.png" width="920" alt="Fenster Statistik und Histogramm einer Hangneigung: Balken von hellgrün bis dunkelviolett, darunter neun Kennzahlen">
</p>

### 📏 Messen und zuschneiden

Strecke, Fläche oder Rechteck zeichnest du auf der Karte oder direkt ins Gelände: Punkte anklicken, Doppelklick schließt
ab. Ecken lassen sich danach noch ziehen, die Maße folgen. Gemessen wird auf dem Erdellipsoid, das Ergebnis hängt also
nicht davon ab, wie stark die Karte verzerrt.

<p align="center">
  <img src="docs/bilder/messen.png" width="920" alt="Eine Fläche mit fünf Ecken auf der Karte, eine Strecke mit drei Stücken auf dem 3D-Gelände und ein entlang eines Umrisses zugeschnittenes Gelände">
</p>

**Zuschneiden** macht aus der gezeichneten Fläche einen Ausschnitt als neue Ebene, bei einem Rechteck mit geraden Rändern,
sonst entlang des Umrisses. Ohne Zeichnung ziehst du zuerst ein Rechteck auf. Das geht mit Höhen, Klassen und
Luftbildern.

### 📈 Höhenprofil

Der Schnitt durch das Gelände entlang der gemessenen Strecke, in den Farben der Karte. Zeigst du darauf, erscheint die
Stelle auch in Karte und Gelände. Eine zweite Ebene legt sich als Linie darüber, etwa dasselbe Gelände zu einer anderen
Zeit.

<p align="center">
  <img src="docs/bilder/hoehenprofil.png" width="920" alt="Fenster Höhenprofil: ein Schnitt über 23 Kilometer durch zwei Gelände im Vergleich, darunter Kennzahlen wie Anstieg, Abstieg und steilstes Stück">
</p>

### 🧊 Volumen

Wie viel liegt über oder unter einer Bezugsfläche? Das kann eine feste Höhe sein, der tiefste oder höchste Punkt am Rand
des Umrisses, die schräge Ebene durch den Rand, gut für eine Halde am Hang, oder ein anderes Gelände. Dann heißen die
Werte **Auftrag** und **Abtrag**. Zellen am Rand zählen mit dem Teil, der innerhalb liegt.

| Testkörper mit Zellen von 0,5 m | Gerechnet | Wirklich |
| :-- | --: | --: |
| Quader, 60 × 40 × 12,5 m | 30.000,00 m³ | 30.000,00 m³ |
| Pyramide, 100 m breit, 30 m hoch | 100.005,00 m³ | 100.000,00 m³ |
| Kegel, 50 m Radius, 40 m hoch | 104.719,82 m³ | 104.719,76 m³ |
| Halbkugel, 40 m Radius | 134.044,30 m³ | 134.041,29 m³ |
| Derselbe Kegel als Halde am Hang | 104.719,83 m³ | 104.719,76 m³ |

### 🧮 Rasterrechner

Jede Ebene bekommt einen Buchstaben, eine Formel macht daraus eine neue. `a3` meint das dritte Band von `a`. Haben die
Raster verschiedene Zellen oder Koordinatensysteme, rechnet das Programm sie vorher auf ein gemeinsames Gitter um. Was an
der Formel nicht stimmt, steht gleich darunter.

<p align="center">
  <img src="docs/bilder/rechner.png" width="920" alt="Unterschied zweier Gelände in Blau und Rot auf der Schummerung, nur Höhen über 700 Meter auf der Schummerung, und dasselbe Gelände mit Zellen von 900 Metern">
</p>

| Formel | Ergebnis |
| :-- | :-- |
| `b - a` | Unterschied zweier Gelände |
| `(a4 - a3) / (a4 + a3)` | Vegetationsindex aus dem vierten und dritten Band |
| `wenn(a > 20 und b > 500; b; leer)` | Höhen nur dort, wo es steiler als 20° und höher als 500 m ist |
| `sonst(a; b)` | `a`, und wo es Lücken hat, `b` |
| `a * 0,3048` | Fuß in Meter |

Dazu kommen Wurzel, Logarithmen, Winkelfunktionen, Runden, Minimum und Maximum und die Koordinaten `x` und `y`. Ein Komma
oder ein Punkt trennt die Nachkommastellen, ein Semikolon die Werte einer Funktion.

### 🌐 Umprojizieren und Auflösung ändern

Bringt eine Ebene in jedes der über 6000 Koordinatensysteme, auf größere oder kleinere Zellen oder beides. Zur Wahl stehen
nächste Zelle, bilinear, kubisch und Mittelwert; Klassen und Farbnummern werden nie gemittelt. Das Fenster zeigt vorher,
wie groß das neue Raster wird. Die Werte stimmen mit denen von `gdalwarp` überein, bei Höhen bis 460 m auf 2 mm.

> Zuschnitt, neues Gitter und Formel sind wie die Auswertungen Rechenwege. Sie belegen keinen Platz auf der Platte,
> lassen sich hintereinander schalten und stehen so im Projekt. Als Datei brauchst du sie erst mit dem Export.

### 📤 Export

Unter **Datei → Exportieren** verlässt alles das Programm in Formaten, die jedes GIS liest:

| Was | Wie | Taste |
| :-- | :-- | :-- |
| **Ebene als GeoTIFF** | GeoTIFF oder Cloud Optimized GeoTIFF, Deflate oder LZW, Streifen oder Kacheln, mit Übersichten | `Strg+T` |
| **Karte als Bild** | PNG oder JPEG in frei wählbarer Breite, mit World-Datei und System in `.aux.xml` | `Strg+Umschalt+W` |
| **Höhenlinien** | GeoJSON in Länge und Breite oder im System des Rasters, jede Linie mit Höhe und Zähllinie | `Strg+Umschalt+J` |
| **Kartenblatt** | PDF in A4 bis A2 mit Legende, Maßstab, Nordpfeil und Koordinaten am Rand, mit Lage | `Strg+Umschalt+P` |
| **Messung** | Strecke oder Fläche als GeoJSON, mit Länge, Umfang und Fläche auf dem Ellipsoid | `Strg+Umschalt+Y` |

Eine geöffnete Datei kommt unverändert hinein: alle Bänder, Zahlentyp, NoData oder Maske, Farbtabelle, Bandnamen,
Einheit und Skalierung. Ein Zuschnitt behält die Werte der Datei, jeder andere Rechenweg liefert die Werte, die du im
Programm siehst. Geschrieben wird im Hintergrund in eine Datei daneben, die erst am Ende das Ziel ersetzt; abgebrochen
bleibt nichts zurück. 10 000 × 10 000 Zellen werden in rund zehn Sekunden ein COG.

<p align="center">
  <img src="docs/bilder/export.png" width="920" alt="Kartenblatt im PDF mit Höhen, Schummerung, Höhenlinien, Gitter, Legende, Nordpfeil und Maßstab 1 : 125.000, daneben das Fenster Kartenblatt als PDF mit Vorschau, Papier A3 quer und Gitterlinien">
</p>

Im Prüflauf liest GDAL jede Art geschriebener Datei wieder ein und vergleicht sie mit dem Original; das Kartenblatt prüfen
qpdf und pdfium, seine Lage PROJ.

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

Neun Paletten sind eingebaut, von klassischen Höhenstufen über Viridis bis zur Meerestiefe, jede auch umgekehrt. Nach
der ersten Verbindung zu Oracle kommen die aus dem Schema `COLOR_ADMIN` dazu. Statt eines Verlaufs zeigt eine Ebene auf Wunsch
Klassen: mit runden Grenzen, gleichen Abständen, gleich vielen Zellen oder einer Farbe je Wert. Bringt die Datei eine
Farbtabelle mit, gilt diese.

Die Farbskala reicht vom tiefsten bis zum höchsten Punkt; einzelne Ausreißer bleiben außen vor. Bei Werten, die keine
Höhen sind, gilt das 2. bis 98. Perzentil. Beides lässt sich ändern, auch mit eigenen Grenzen.

<p align="center">
  <img src="docs/bilder/klassen.png" width="920" alt="Höhen in acht Klassen, Landbedeckung mit 60 Prozent Deckkraft über der Schummerung, und stark vergrößerte Zellen mit ihren Werten">
</p>

### 🗂️ Ebenen

Jede Datei wird zu einer Ebene mit eigener Palette und eigenem Band. Kacheln schließen nahtlos aneinander an, auch wenn
sie in verschiedenen Koordinatensystemen liegen. Mit gemeinsamer Farbskala bedeutet dieselbe Farbe überall dieselbe Höhe.
Passen zwei Ebenen nicht in ein Bild, weil sie weit auseinanderliegen oder einer die Lage fehlt, blendet das Programm
eine davon aus und sagt, warum.

<p align="center">
  <img src="docs/bilder/ebenen.png" width="920" alt="Vier Kacheln als ein Gelände, dieselben Kacheln mit vier verschiedenen Paletten und mit einer ausgeblendeten Kachel">
</p>

### 🧷 Projekt und Sitzung

Beim nächsten Start liegt alles wieder da, wo es war: Ebenen, Farben und Blick. Eine Zusammenstellung, die bleiben soll,
speicherst du als Projektdatei (`.gtstudio`). Sie merkt sich die Orte der Dateien auch relativ zu ihrem eigenen Ordner und
übersteht es deshalb, wenn der ganze Ordner umzieht.

### ⌨️ Befehle

Jede Funktion steht im Menü und hat eine Taste; `Umschalt+F1` zeigt alle. Mit `Strg+K` suchst du einen Befehl oder eine
Palette nach dem Namen. Die Statuszeile nennt Koordinate, Wert und Zelle unter der Maus; ein Klick darauf wechselt zwischen dem
System der Datei und Länge und Breite.

<p align="center">
  <img src="docs/bilder/befehle.png" width="920" alt="Befehlssuche über dem Programmfenster mit den Befehlen zum Messen und ihren Tasten">
</p>

### ❓ Hilfe

`F1` öffnet die Hilfe im Programm, ohne Internet: 24 Kapitel vom ersten Öffnen bis zu Oracle, durchsuchbar, auch ohne
Umlaute. Die Fundstellen sind markiert, `Eingabe` springt zur nächsten. Die Tastenliste und die Funktionen des
Rasterrechners entstehen aus dem Programm selbst und stimmen deshalb immer. `Strg+F1` zeigt Version, Urheber, die Quellen
fremder Daten und wo die Einstellungen liegen.

<p align="center">
  <img src="docs/bilder/hilfe.png" width="920" alt="Fenster Hilfe mit der Suche nach Höhenlinien, markierten Fundstellen und den passenden Kapiteln, daneben das Fenster Über GeoTIFF Studio mit Symbol, Version 1.0.0 und Quellen">
</p>

### 🔭 Vom Überblick bis zur Zelle

Beim Heranzoomen lädt das Programm den sichtbaren Ausschnitt feiner nach, bis jede Zelle des Rasters ihren eigenen Punkt
im Gelände hat. Auf der Karte wird sie dann zur Fläche, mit Gitterlinien und ihrem Wert. Der Zoom folgt dem Mauszeiger.
Wie fein das Netz im Gelände gerade ist, steht unten links im Bild.

<p align="center">
  <img src="docs/bilder/zoom.png" width="920" alt="Ein Testraster mit 10 000 × 10 000 Zellen ganz, näher und bis zur einzelnen Zelle mit Gitterlinien vergrößert">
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
  <img src="docs/bilder/auskunft.png" width="920" alt="Fenster Dateiauskunft mit den Abschnitten Datei, Raster, Speicherung und Lage">
</p>

### 📍 Koordinaten

Ecken und Mitte des Rasters im System der Datei und in jedem anderen: UTM, Gauß-Krüger, WGS 84, Web Mercator, LAEA
Europa oder eines der übrigen aus dem EPSG-Register. Vorgeschlagen werden die Systeme der Gegend, alle weiteren findet
die Suche nach Nummer oder Name. Für einen eigenen Punkt zeigt das Fenster Zelle und Wert und auf Wunsch die Stelle in
Karte und Gelände. Wechselt beim Umrechnen das geodätische Bezugssystem, steht dabei, wie genau das Ergebnis ist.

<p align="center">
  <img src="docs/bilder/koordinaten.png" width="920" alt="Fenster Koordinaten mit den Ecken und der Mitte des Rasters in UTM und in WGS 84">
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
  <img src="docs/bilder/ueberhoehung.png" width="920" alt="Dasselbe Gelände in flachem Blick maßstäblich, mit 2,5-facher Überhöhung und mit der passenden für dieses Gelände">
</p>

### 🧭 Mitgeliefertes Raster

Beim ersten Start erscheint `SH_Topo_Slope.tif`, der Raum um die Lübecker Bucht.

<p align="center">
  <img src="docs/bilder/raster.png" width="920" alt="Mitgeliefertes Raster um die Lübecker Bucht von oben und in Schrägansicht">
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
- **`Phase5Check`:** Höhenraster, Luftbild und Satellitenszene Bildpunkt für Bildpunkt gegen die Formel, Karte und Gelände
  gegeneinander, Maßstab in drei Koordinatensystemen, die Kopplung der Ansichten und die Darstellung im Projekt
- **`Phase6Check`:** jede Auswertung Zelle für Zelle gegen GDAL, 556 Höhenlinien, Kennzahlen und Histogramme; Ebene, Kugel,
  Walze und Kegel mit bekannter Neigung und Krümmung; 10 000 × 10 000 Zellen mit begrenztem Speicher; dazu die Auswertungen
  im laufenden Programm, im Projekt und im Dauerlauf
- **`Phase7Check`:** 124 Strecken, Flächen und kürzeste Wege gegen PROJ; Umrechnen und Zuschneiden Zelle für Zelle gegen
  GDAL; Quader, Pyramide, Kegel, Halbkugel und Halde mit bekanntem Volumen; 18 Formeln und 40 000 Zufallstexte für den
  Rechner; Messen mit der Maus auf Karte und Gelände, alle Fenster, Projekt und Dauerlauf
- **`Phase8Check`:** 313 geschriebene Dateien, von GDAL, PROJ, qpdf und pdfium wieder eingelesen und ohne Beanstandung:
  elf Zahlentypen mit drei Kompressionen als Streifen, Kacheln und COG, 188 Kopien der Lesedateien, eigene
  Koordinatensysteme, Zuschnitt und Umprojektion, Bilder, Höhenlinien, Messungen und Kartenblätter; dazu die COG-Regeln
  von GDAL, 10 000 × 10 000 Zellen mit begrenztem Speicher und alle Fenster im laufenden Programm
- **`Phase9Check`:** Oracle GeoRaster hin und zurück. Ohne Datenbank: die Metadaten deiner Datenbank, 21 Arten der
  Ablage im Speicher nachgebaut und 92 Varianten, die der Schreiber an Oracle schicken würde. Mit Datenbank: elf
  Zahlentypen, die Lesedateien und 5000 × 4000 Zellen hin und zurück, dazu jedes vorhandene GeoRaster; Schiedsrichter
  ist Oracle selbst mit `getCellValue`, `getModelCoordinate` und `validateGeoRaster`. Das Passwort kommt aus
  `GTS_ORACLE_PASSWORT` oder aus einem Fenster, geschrieben wird nur in Tabellen mit `GTS_PRUEF_`, die am Ende wieder
  weg sind.
- **`Phase10Check`:** Version 1.0: jedes Kapitel der Hilfe und jeder Verweis, jede im Text genannte Taste gibt es, jeder
  Befehl ist erklärt, die Suche findet; Version und Urheber an einer Stelle für Programm, `.exe` und `LICENSE`; README
  mit einheitlichen Bildern, `.gitignore` und `lib/`; Hilfe und Über-Fenster im laufenden Programm

**`Gesamtpruefung`** ruft alle zehn nacheinander auf, jeden in einem eigenen Java, und zeigt am Ende eine Übersicht. Mit
ihr zeigt sich, ob alle Maßstäbe des [Werkbuchs](docs/WERKBUCH.md) erfüllt sind.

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
Zip. Name, Version und Urheber stehen in [`version.properties`](src/com/dan/studio/version.properties); dieselbe Datei
liest das Fenster „Über“.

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
| ⌨️ `Alt+Umschalt+D`, `G`, `Q` | Strecke, Fläche, Rechteck messen |
| 🖱️ Klick, Doppelklick, rechte Taste beim Messen | Punkt setzen, abschließen; eine Ecke lässt sich auch danach ziehen |
| ⌨️ `Eingabe`, `Rücktaste`, `Esc` beim Messen | Abschließen, letzten Punkt zurücknehmen, entfernen |
| ⌨️ `Alt+Umschalt+P`, `O`, `X` | Höhenprofil, Volumen, Zuschneiden |
| ⌨️ `Alt+Umschalt+Z`, `E` | Umprojizieren und Auflösung ändern, Rasterrechner |
| ⌨️ `F8`, `Strg+B` | Nächste Palette, nächstes Band |
| ⌨️ `Alt+Umschalt+1` bis `5` | Darstellung: Farbverlauf, Klassen, Farbbild, Farbtabelle, Höhenlinien |
| ⌨️ `Strg+Umschalt+R`, `Strg+U` | Nächster Wertebereich, Palette umkehren |
| ⌨️ `Alt+Bild↑`, `Alt+Bild↓` | Deckkraft der Ebene |
| ⌨️ `F6`, `F7` | Gelände senkrecht von oben, Schrägansicht |
| ⌨️ `Strg+M`, `Strg+Umschalt+M` | Maßstäbliche Höhen, Vorschlag für dieses Gelände |
| ⌨️ `Strg+E`, `Strg+Umschalt+C` | Ansicht als PNG speichern, in die Zwischenablage kopieren |
| ⌨️ `Strg+T`, `Strg+Umschalt+P` | Ebene als GeoTIFF, Kartenblatt als PDF |
| ⌨️ `Strg+Umschalt+W`, `J`, `Y` | Karte als Bild, Höhenlinien und Messung als GeoJSON |
| ⌨️ `Strg+L`, `Strg+Umschalt+L`, `Strg+Alt+L` | GeoRaster laden, Ebene als GeoRaster speichern, Verbindungen zu Oracle |
| ⌨️ `F4`, `F2`, `F3`, `F11` | Ebenen, Darstellung und Meldungen auf- und zuklappen, nur das Bild zeigen |
| ⌨️ `Strg+K` | Befehl suchen |
| ⌨️ `F1`, `Umschalt+F1`, `Strg+F1` | Hilfe, Tasten und Maus, Über GeoTIFF Studio |

Unter **Datei → Einstellungen** wählst du, womit das Programm startet, das Aussehen (Labor oder Nautik), die Palette für
neue Dateien und den Ordner von GDAL. Die Einstellungen liegen in `%APPDATA%\GeoTiffStudio`.

---

## Oracle

Oracle ist nicht nötig. Mit einer Datenbank, die Oracle Spatial enthält, lädst und speicherst du GeoRaster, und die
Paletten aus dem Schema `COLOR_ADMIN` kommen zu den eingebauten dazu. Gebraucht wird nur der JDBC-Treiber in `lib/`;
alles Übrige erledigt das Programm selbst.

| Befehl unter **Datei → Oracle** | Wirkung | Taste |
| :-- | :-- | :-- |
| **GeoRaster laden …** | zeigt jedes GeoRaster, das der Benutzer lesen darf, aus allen Tabellen, mit Größe, Zahlentyp, Bändern und System; mehrere auf einmal | `Strg+L` |
| **Ebene als GeoRaster speichern …** | schreibt die gewählte Ebene in die Tabelle `GTS_RASTER`, wahlweise mit Deflate und Pyramide | `Strg+Umschalt+L` |
| **Verbindungen …** | Profile anlegen, ändern, prüfen und eines davon wählen | `Strg+Alt+L` |

Ein **Profil** besteht aus Name, Rechner, Port, Dienst und Benutzer; voreingestellt ist `DB02` auf
`localhost:1521/PDBORCL`. Das Passwort fragt das Programm einmal je Programmlauf ab, wenn es die Verbindung zum ersten
Mal braucht. Gespeichert wird es nirgends. Die Paletten aus `COLOR_ADMIN` erscheinen nach der ersten Verbindung im
Programmlauf, etwa nach „Verbindung prüfen“.

<p align="center">
  <img src="docs/bilder/oracle.png" width="920" alt="Die Fenster Verbindungen zu Oracle mit dem Profil DB02@PDBORCL, Mit Oracle verbinden mit dem Feld für das Passwort und Ebene als GeoRaster speichern mit Kompression, Blöcken und Pyramide">
</p>

Gespeichert wird alles, was die Ebene trägt: alle Bänder im eigenen Zahlentyp, NoData oder Maske, Bandnamen, Einheit,
Skalierung, Farbtabelle und die Lage mit SRID. Die Pyramide rechnet Oracle. Bevor das Raster bleibt, muss Oracle es mit
`SDO_GEOR.validateGeoRaster` für gültig erklären; abgebrochen oder gescheitert bleibt nichts zurück. Die Tabelle legt das
Programm beim ersten Speichern selbst an:

| Spalte | Inhalt |
| :-- | :-- |
| `ID` | Nummer aus der Sequence `GTS_RASTER_SEQ` |
| `NAME`, `QUELLE`, `ERSTELLT` | Name im Programm, Herkunft, Zeitpunkt |
| `EINHEITEN` | Einheit je Band, durch `\|` getrennt |
| `RASTER` | das GeoRaster; seine Blöcke liegen in `GTS_RASTER_RDT` |

Gelesen werden die Blöcke direkt: 1 bis 64 Bit, BSQ, BIL und BIP, ungepackt oder mit Deflate. Die Pyramide des
GeoRasters dient als Übersicht, deshalb öffnet auch ein großes Raster sofort. Im Projekt steht eine solche Ebene mit
Profil, Tabelle und Raster-ID; beim Öffnen fragt das Programm nach dem Passwort.

---

## Aufbau

<p align="center">
  <img src="docs/terrain-pipeline.svg" width="100%" alt="Datenfluss von der Quelle über GeoTiffFile, RasterLocation, DerivedCells, ElevationClipRange, TerrainMeshBuilder und Colouring zu MapRenderer und F3DRenderer">
</p>

| Ordner | Inhalt |
| :-- | :-- |
| `src/com/dan/studio/` | Anwendung: Fenster, Befehle, Werkzeuge, Projektdatei, Einstellungen, Hilfe (`hilfe.txt`), Über-Fenster, Version, Symbol |
| `src/com/dan/f3dterrain/` | Gelände: Szene aus mehreren Ebenen, Netz, feinere Ausschnitte, Schummerung, Renderer |
| `src/com/dan/map/` | Karte: Umrechnung auf ein gemeinsames Maß, Zeichnen im Hintergrund, Höhenlinien, Messungen, Legende, Maßstab, Nordpfeil, Bild und Kartenblatt im PDF |
| `src/com/dan/layer/` | Ebenen: Liste, Laden im Hintergrund, Darstellung, Farben, gemeinsamer Stand beider Ansichten |
| `src/com/dan/crs/` | Koordinatensysteme: Register, Projektionen, Umrechnung, Längen und Flächen auf dem Ellipsoid; nur auf Java aufgebaut |
| `src/com/dan/geotiff/` | Eigener GeoTIFF-Leser und -Schreiber mit Begleitdateien, auch Cloud Optimized GeoTIFF |
| `src/com/dan/raster/` | Raster öffnen, Übersichten und Ausschnitte, Auswertungen, Zuschnitt, Umrechnen, Formeln, Volumen, Statistik, Dateiauskunft, Export |
| `src/com/dan/georaster/` | Oracle GeoRaster: Profile, Metadaten, Blöcke lesen, Schreiben, Verzeichnis aller GeoRaster; ohne Oberfläche |
| `test/` | Prüfläufe und Testdateien |
| `tools/` | Skripte, die Register und Prüfdaten aus PROJ und GDAL erzeugen und geschriebene Dateien mit GDAL prüfen |
| `oracle/` | Erkundung und Schreibprobe: zeigen, was die eigene Datenbank an GeoRaster kann, und räumen hinter sich auf |
| `packaging/` | Programmsymbol als `.ico`, auch für die `.exe` |
| `docs/WERKBUCH.md` | Ziel, Fahrplan und Stand der Entwicklung |
| `LICENSE` | Urheberrecht und die Bedingungen fremder Bestandteile |
| `lib/` | [FStyle](https://github.com/Daniel40810/FStyle) für Oberfläche und Paletten, Steuerhaus für Menü, Andockbereiche und Befehlssuche, Oracle JDBC |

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
- **Gemessen wird waagerecht:** Längen und Flächen gelten auf der Höhe des Ellipsoids. In 1000 m Höhe ist eine Strecke
  in Wirklichkeit um 0,016 % länger. Das Höhenprofil nennt zusätzlich den Weg über das Gelände.
- **Kompression beim Schreiben:** Deflate, LZW oder keine. JPEG, ZSTD, LERC und WebP liest das Programm, schreibt sie aber
  nicht; eine so gepackte Datei wird mit ihren Werten verlustfrei neu gepackt. 1-Bit-Raster werden als Byte geschrieben.
- **Rechenwege als Datei:** Gerechnet wird mit 32-Bit-Kommazahlen. Ganzzahlen bleiben Ganzzahlen und werden wie bei
  `gdalwarp` gerundet; Werte über 16,7 Millionen verlieren dabei die letzten Stellen. Ein reiner Zuschnitt schreibt die
  Werte der Datei unverändert.
- **Kartenblatt:** Die Lage im PDF braucht ein System mit EPSG-Nummer, sonst entsteht das Blatt ohne sie. Geschrieben
  wird mit den Grundschriften des PDF; Zeichen außerhalb von Windows-1252 werden ersetzt.
- **Höhenlinien großer Raster:** Ab rund 33 Millionen Zellen mittelt der Export je 2 × 2 oder mehr Zellen.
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
- **GeoRaster lesen:** Blöcke mit JPEG oder anderer Kompression als Deflate öffnet das Programm nicht, ebenso keine Lage
  über Passpunkte oder Polynome höherer Ordnung; ein solches Raster meldet das. Die Dateiauskunft gibt es nur für Dateien.
- **GeoRaster schreiben:** GeoRaster kennt weder 16-Bit-Kommazahlen noch 64-Bit-Ganzzahlen; sie stehen als 32- und
  64-Bit-Kommazahlen darin, die Werte bleiben gleich. Hat eine Ganzzahl-Ebene eine Maske und bleibt im Typ kein Wert
  für die leeren Zellen frei, wird sie eine Stufe breiter abgelegt. Ein selbst definiertes System ohne SRID in Oracle geht ohne Lage hinein,
  das Programm sagt es dabei. Die Pyramide rechnet Oracle mit Mittelwert über vier Zellen, Klassen mit der nächsten Zelle.

---

## Lizenz

© 2026 Daniel. Alle Rechte vorbehalten. Ohne Erlaubnis des Urhebers darf das Programm weder ganz noch in Teilen
vervielfältigt, verändert oder weitergegeben werden. Für fremde Bestandteile gelten deren eigene Bedingungen; Einzelheiten
stehen in [`LICENSE`](LICENSE).

---

Höhendaten der Beispielbilder: Mount St. Helens, USGS, und Jacksboro, Tennessee, SRTM der NASA (beide gemeinfrei), nicht
Teil des Projekts. Luftbild, Satellitenszene und Landbedeckung sind aus den Höhen von Jacksboro errechnet und zeigen keine
echten Aufnahmen.<br>
Koordinatensysteme: abgeleitet aus dem EPSG-Register der [IOGP](https://epsg.org), Fassung 12.029, über die Datenbank von
[PROJ](https://proj.org).
