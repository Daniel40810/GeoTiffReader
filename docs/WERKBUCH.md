# Werkbuch: GeoTIFF Studio

Stand: 18.12.2026

## Ziel

Eine eigenständige, allgemeingültige GeoTIFF-Anwendung. Sie öffnet jedes praxisübliche GeoTIFF, zeigt es an der
richtigen Stelle, wertet es aus und schreibt es wieder heraus. Sie läuft als `.exe`, ohne Oracle und ohne fremde
Programme. Die mitgelieferte Datei ist nur ein Beispiel; nichts im Programm darf auf sie zugeschnitten sein.

## Woran sich „Goldstandard“ misst

| Maßstab | Ziel | Zu Beginn | Version 1.0 |
|---|---|---|---|
| **Lesen** | alle Testvarianten zellgenau wie GDAL | 15 von 30 | **30 von 30**, erweitert 102 von 102 |
| **Koordinatensystem** | EPSG-Nummer erkannt, Koordinate auf 1/10 Zelle genau | EPSG in 0 von 30, Lage in 3 Varianten falsch | **6278 Systeme** gerechnet, Abweichung von PROJ unter 1 mm; Lage in allen Dateien richtig |
| **Große Dateien** | 10 000 × 10 000 Zellen: erstes Bild unter 1 s, höchstens 1 GB Speicher | 10 bis 12 s bis zum ersten Bild, bis 1,2 GB | **0,5 bis 0,7 s** bis zum ersten Bild bei frisch gestartetem Java, 0,05 bis 0,5 s im laufenden Programm; höchstens **0,6 GB**, mit vier solchen Dateien nacheinander 0,7 GB, auch bei Farbbildern mit drei Bändern |
| **Darstellen** | Höhenraster, Luftbild und Satellitenszene in den richtigen Farben an der richtigen Stelle | ein Band, nur 3D | **jeder Bildpunkt** der Karte stimmt mit der Formel überein, höchstens 2 von 255 Stufen Abweichung; Karte und Gelände decken sich |
| **Rechnen** | Slope, Aspect und Co. wie GDAL, Abweichung unter 0,01° | nicht vorhanden | **14 Auswertungen** Zelle für Zelle gleich: Neigung auf 0,004°, Richtung auf 0,0001°, Schummerung auf eine von 255 Stufen; 10 000 × 10 000 Zellen: erstes Bild nach 0,7 bis 1,0 s, ganz gerechnet nach 5 bis 7 s auf zwei Prozessorkernen |
| **Messen** | Testkörper mit bekannten Maßen auf 0,1 % genau | nicht vorhanden | Längen auf **1,5 Milliardstel**, Flächen auf 5 Milliardstel wie PROJ; Volumen von Quader, Pyramide, Kegel, Halbkugel und Halde auf **0,005 %** |
| **Umrechnen** | Umprojizieren und Zuschneiden wie GDAL | nicht vorhanden | jede Zelle wie in `gdalwarp`, bei Höhen bis 460 m auf 2 mm; 10 000 × 10 000 Zellen: erstes Bild nach rund 1 s, ganz gerechnet nach 3 bis 7 s |
| **Schreiben** | GDAL und QGIS lesen jede exportierte Datei fehlerfrei | nur PNG ohne Lage | **313 Dateien** von GDAL wieder eingelesen, Werte, Lage, NoData, Farbtabellen und Namen gleich; jedes COG nach den Regeln von GDAL; Kartenblatt fehlerfrei für qpdf und pdfium, seine Lage wie PROJ; 10 000 × 10 000 Zellen als COG in rund 10 s |
| **Datenbank** | ein Raster ist nach Hin- und Rückweg durch Oracle unverändert, jedes vorhandene GeoRaster lesbar | ein Raster aus `GR_SIMPLE` über zwei Prozeduren, Zugangsdaten im Code | **alle elf Zahlentypen** hin und zurück Zelle für Zelle gleich, mit NoData, Lage, Namen und Pyramide; Oracle liest dieselben Zellen und Orte; Profile statt Zugangsdaten, das Passwort nur für den Programmlauf |
| **Bedienung** | nichts friert ein, lange Vorgänge abbrechbar, jede Funktion über Menü und Taste | drei Knöpfe, kein Menü | **jede Funktion** über Menü, Taste und Befehlssuche, jede in der Hilfe erklärt (`F1`, durchsuchbar, ohne Internet); alles Langsame läuft im Hintergrund, das Lesen großer Dateien lässt sich anhalten |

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

## Prüfreihe Lage

`test/com/dan/crs/Phase2Check.java`, in NetBeans mit Umschalt+F6, Dauer rund eine Sekunde. Sollwerte von PROJ 9.8 und
GDAL 3.12 in `test/daten/lage`, erzeugt mit `tools/pruefdaten_lage.py`.

| Gruppe | Umfang | Ergebnis |
|---|---|---|
| Punkte in jedem umrechenbaren System, hin, zurück und nach WGS 84 | 12 522 Punkte | größte Abweichung 0,4 mm |
| Systeme als Text (GDAL, ESRI, WKT 2) ohne Nummer | 1642 Texte | alle richtig, 1638 im Register wiedergefunden |
| Dateien: gedreht, gespiegelt, PixelIsPoint, selbst definiert, mit Begleitdateien | 36 Dateien | Abbildung, Ecken, Maße am Boden und 3D-Netz richtig |
| Abgeschnittene und unsinnige Texte | 1809 Texte | kein Absturz |

**Wahl der Datumsparameter:** Für manche Bezugssysteme nennt das Register je nach Gegend andere Parameter. Gewählt wird wie
in PROJ der genaueste Übergang, dessen Gebiet den Ort enthält. Für ein Raster gilt die Wahl an seiner Mitte, damit alle
Zellen zusammenpassen. Am Rand solcher Gebiete kann PROJ für einzelne Punkte anders wählen; der Unterschied bleibt in der
Größenordnung der angezeigten Genauigkeit. Außerhalb aller Gebiete steht „keine Genauigkeit bekannt“ dabei.

## Prüfreihe Große Dateien

`test/com/dan/f3dterrain/Phase3Check.java`, in NetBeans mit Umschalt+F6, Dauer 15 bis 60 Sekunden, braucht vorübergehend
500 MB im Ordner für Zwischendateien. Der Lauf schreibt seine Raster selbst aus einer Formel und rechnet jede gelesene
Zelle nach.

| Gruppe | Umfang |
|---|---|
| Verteilung der Werte gegen sortierte Zellen | 4 Datensätze mit je 1 Million Werten, Perzentile auf 1/1000 genau |
| Raster mit 4,9 Millionen Zellen: Stichprobe, Übersichten, Ausschnitte, Einzelzellen, Wertebereich | 10 Bauarten |
| Abbrechen | Schließen beendet das Durchlesen sofort, die Datei ist danach frei |
| Ansicht und Netz | Verschieben, Zoom zum Mauszeiger, Drehpunkt, lückenloser Übergang vom groben zum feinen Netz |
| 10 000 × 10 000 Zellen mit höchstens 768 MB Arbeitsspeicher | 3 Bauarten, erstes Bild jeweils unter 1 s |

Gemessen auf zwei Prozessorkernen, Java jedes Mal frisch gestartet, die Datei schon im Zwischenspeicher des Systems:

| Datei | Erstes Bild | Ganz gelesen | Vor Phase 3 |
|---|---|---|---|
| unkomprimiert, Streifen | 0,5 s | 1,2 s | 6,1 s |
| Deflate, Kacheln zu 256 | 0,6 s | 2,1 s | 7,1 s |
| Deflate, Kacheln mit Übersichten | 0,7 s | 1,4 s | 7,3 s |

Die letzte Spalte stammt von Dateien derselben Größe und Bauart aus GDAL. Das ganze Programm mit Fenster belegte nach
vier solchen Dateien hintereinander, samt Zoomen und Drehen, 0,5 GB, vorher schon die einzelne Datei bis zu 1,5 GB.

## Prüfreihe Oberfläche

`test/com/dan/studio/Phase4Check.java`, in NetBeans mit Umschalt+F6, Dauer 15 bis 45 Sekunden. Der Lauf bedient das echte
Programm mit Fenster, Menü und Szene, ohne es auf den Bildschirm zu bringen; Einstellungen und Dateien liegen in einem
vorübergehenden Ordner. Die eigenen Einstellungen und die Zwischenablage bleiben unberührt.

| Gruppe | Umfang |
|---|---|
| Projektdatei und Einstellungen | hin und zurück mit Sonderzeichen, umgezogene Ordner, 3000 beschädigte Projektdateien, unzulässige Dateinamen |
| Befehle | jeder Menüpunkt hat eine Taste, keine ist doppelt; alle ohne Fenster nacheinander ausgeführt |
| Mehrere Ebenen | vier Kacheln in zwei Koordinatensystemen, gemeinsame Ecke auf unter 1 cm; Wert unter der Maus an 600 Stellen gegen die Formel |
| Was nicht zusammenpasst | weit entfernt, ohne Lage: eine Ebene weicht, mit Begründung; Zahlen, die keine Höhen sind, legen sich auf das Gelände |
| Liste und Dateien | Duplikate, Umordnen, fehlende Datei, neu zuordnen, Ziehen und Ablegen |
| Projekt und Sitzung | Ebenen, Farben und Blick nach dem Öffnen und nach einem Neustart; 80 beschädigte Projekte im laufenden Programm |
| Dauerlauf | fünf Sekunden zufällige Handgriffe in schneller Folge; danach zeigen Karte und Szene genau die sichtbaren Ebenen |

## Prüfreihe Karte

`test/com/dan/studio/Phase5Check.java`, in NetBeans mit Umschalt+F6, Dauer 30 bis 60 Sekunden, braucht vorübergehend
rund 100 MB im Ordner für Zwischendateien. Alle Raster entstehen aus Formeln; für jeden Bildpunkt ist bekannt, welche
Farbe er haben muss. Den Unterbau, das Programm ohne Bildschirm, teilt sich der Lauf mit Phase 4
(`test/com/dan/studio/Bench.java`).

| Gruppe | Umfang |
|---|---|
| Farbbilder | Luftbild mit und ohne Deckkraft, Farbtabelle, Graustufen und Negativ, vertauschte Bänder: 120 000 Bildpunkte je Bild |
| Satellitenszene | Bänder nach ihrem Namen, Spreizung vom 2. bis zum 98. Perzentil je Band, Falschfarben |
| Höhenraster | Verlauf, Grenzen von Hand, umgekehrt, halb deckend, Schattierung einer schiefen Ebene, vier Arten von Klassen |
| Lage und Maßstab | UTM, Länge und Breite und Web-Mercator übereinander; Meter je Bildpunkt auf 0,1 % genau; Länge des Maßstabsbalkens |
| Karte und Gelände | senkrecht von oben Bildpunkt für Bildpunkt dasselbe, mit und ohne Licht, mit aufgelegtem Luftbild; gleiche Stelle und gleicher Maßstab nach 60 Bewegungen, ganz nah und ganz fern; Umschalten der Ansichten |
| Projekt | Darstellung nach dem Öffnen Bildpunkt für Bildpunkt gleich; Projekte aus Phase 4 |
| Fremde und große Dateien | 97 Testdateien aus Phase 1; Farbbild mit 8 000 × 8 000 Zellen |
| Dauerlauf | acht Sekunden zufällige Handgriffe an Darstellung, Ansicht und Ebenen |

## Prüfreihe Auswertung

`test/com/dan/studio/Phase6Check.java`, in NetBeans mit Umschalt+F6, Dauer 30 bis 100 Sekunden, braucht vorübergehend rund
400 MB im Ordner für Zwischendateien. Sollwerte von GDAL 3.12 in `test/daten/auswertung`, erzeugt mit
`tools/pruefdaten_auswertung.py`. Den Unterbau teilt sich der Lauf mit Phase 4 und 5.

| Gruppe | Umfang |
|---|---|
| Gegen GDAL | 14 Auswertungen auf 7 Rastern (mit Löchern, 5 × 12 m, ganze Zahlen, UTM, Länge und Breite, Web-Mercator), jede Zelle außer den vier Ecken |
| Höhenlinien gegen GDAL | 556 Linien, zusammen 12 100 Zellen lang: kein Punkt daneben, auch am Rand und neben Löchern |
| Kennzahlen gegen GDAL | Grenzen, Mittel, Standardabweichung und sieben Histogramme Klasse für Klasse |
| Körper | schiefe Ebene in acht Lagen; Raster von 45° bis 70° Nord; Kugel, Schale, Walze, Kegel und Sattel für die Krümmung, die GDAL nicht kennt |
| Große Raster | 4,9 Millionen Zellen gegen eine zweite, einfache Rechnung, Übersichten, Lücken ohne Vermerk; 10 000 × 10 000 Zellen mit höchstens 768 MB |
| Im Programm | Ebenen, Farben je Bildpunkt, Linien je Bildpunkt, Beschriftung, Gelände, Einstellungen, Statistikfenster, Projekt, 25 verfälschte Projekte, Dauerlauf |

**Wo das Ergebnis bewusst von GDAL abweicht:**

- Gerechnet wird mit Metern am Boden, nicht mit Kartenmetern. Für den Vergleich bekommt GDAL dasselbe Maß vorgegeben
  (`-xscale`, `-yscale`). Ohne diese Angabe zeigt es in Web-Mercator bei 54° Nord 19° statt 30°.
- In Länge und Breite hat jede Zeile ihre eigene Zellbreite; GDAL nimmt eine für das ganze Raster.
- Hangrichtung und weiche Schummerung stimmen auch bei Zellen, die nicht quadratisch sind, und bei gedrehten Rastern.
- In den vier Ecken wird nach beiden Seiten ergänzt. Eine schiefe Ebene hat dadurch überall dieselbe Neigung.
- In Sattelfeldern entscheidet die Höhe der Mitte, welche Höhenlinien zusammengehören; GDAL verbindet immer gleich.

## Prüfreihe Werkzeuge

`test/com/dan/studio/Phase7Check.java`, in NetBeans mit Umschalt+F6, Dauer 45 bis 150 Sekunden, braucht vorübergehend rund
300 MB im Ordner für Zwischendateien. Sollwerte von PROJ 9 und GDAL 3.12 in `test/daten/werkzeuge`, erzeugt mit
`tools/pruefdaten_werkzeuge.py`. Den Unterbau teilt sich der Lauf mit Phase 4 bis 6.

| Gruppe | Umfang |
|---|---|
| Längen, Flächen, kürzeste Wege gegen PROJ | 124 Messungen in 13 Systemen, vom Garten bis zur Antarktis und um die halbe Erde, auch um den Pol |
| Umrechnen gegen GDAL | 11 Gitter, vier Verfahren, 263 000 Zellen, mit Lücken und aus einem gedrehten Raster |
| Zuschneiden gegen GDAL | 9 Umrisse, 56 700 Zellen |
| Rasterrechner | 18 Formeln gegen Java, 14 typische Fehler mit verständlicher Meldung, 40 000 Zufallstexte, fehlende Werte, Einheiten, Raster mit verschiedenen Zellen |
| Körper | Quader, Pyramide, Kegel, Halbkugel, Grube, Rampe, Halde am Hang; Auftrag und Abtrag, auch gegen ein Gelände in einem anderen System; ein Streifen von 10° bis 70° Nord |
| Höhenprofil | Rampe mit Knick, Kegel, Lücken, dieselbe Strecke durch zwei Koordinatensysteme |
| Große Raster | Lücken ohne Vermerk auf jedem Rechenweg; 10 000 × 10 000 Zellen mit höchstens 768 MB |
| Im Programm | Zeichnen mit der Maus auf Karte und Gelände, Höhenprofil, Volumen, Zuschnitt, Umprojizieren und Rechner in ihren Fenstern, Projekt, 25 verfälschte Projekte, Dauerlauf |

**Wo das Ergebnis bewusst von GDAL abweicht:**

- Wie stark sich Zellen vergrößern, misst das Programm in der Mitte des Rasters. GDAL nimmt das Verhältnis der
  Ausdehnungen; bei gedrehten Rastern zeichnet es dadurch weicher als nötig. Für den Vergleich ist ihm das Maß vorgegeben.
- Fehlen dem kubischen Verfahren zu viele Nachbarn, rechnet es dort bilinear statt Ausreißer zu erzeugen.
- Hangrichtungen drehen sich beim Umprojizieren mit Gitternord; GDAL ließe die Zahlen stehen.

## Prüfreihe Export

`test/com/dan/studio/Phase8Check.java`, in NetBeans mit Umschalt+F6, Dauer 30 bis 90 Sekunden, braucht vorübergehend rund
600 MB im Ordner für Zwischendateien. Das Urteil von GDAL 3.12, PROJ 9, qpdf und pdfium steht in `test/daten/export`:
`gdal.csv` und die geprüften Dateien selbst in `geprueft.zip`. Erzeugt wird es mit `tools/pruefdaten_export.py` aus den
Dateien, die `Phase8Check --schreiben <Ordner>` schreibt. Der Prüflauf schreibt sie neu und vergleicht: Byte für Byte, und
wo ein anderes zlib oder JDK anders packt, nach Werten, Bildpunkten, Aufbau und Text.

| Gruppe | Umfang |
|---|---|
| Zahlentypen | 11 Typen von Byte bis Float64 × Deflate, LZW, ohne × Streifen, Kacheln mit Übersichten, COG; Grenzen des Typs, NoData, Maske, ein und drei Bänder |
| Größen | 28 Dateien von 1 × 1 bis 1025 × 3 Zellen, Kacheln zu 16 bis 512, BigTIFF |
| LZW | Rauschen, eine Farbe, Treppen, fast gleiche Werte; die Tabelle läuft voll und beginnt neu |
| Kopien | die 94 Lesedateien aus Phase 1 als GeoTIFF und als COG: Werte, Masken, NoData, Lage, System, Farbtabellen, Namen, Einheit, Skalierung |
| Koordinatensysteme | 8 selbst definierte Systeme ohne EPSG-Nummer, dazu gedreht und mit Süden oben: PROJ findet dieselben Orte |
| COG | 41 Dateien nach den Regeln von GDALs `validate_cloud_optimized_geotiff.py`, nachgebaut in Java und Python |
| Rechenwege | Zuschnitt entlang eines Umrisses, Umprojektion, Hangneigung: GDAL liest genau die Werte, die das Programm zeigt |
| GeoJSON | Höhenlinien eines Kegels in UTM und WGS 84 auf 0,011 Zellen am Kreis; Strecke und Fläche gegen PROJ; 35 Millionen Zellen je 2 × 2 gemittelt |
| Bild und Kartenblatt | Marken im Bild auf 0,2 Bildpunkte an der Stelle der World-Datei; PDF mit gültigem Aufbau, Text, Gitter und Lage |
| Große Raster | 10 000 × 10 000 Zellen als COG mit höchstens 768 MB |
| Im Programm | alle fünf Fenster, gemerkte Einstellungen, die offene Quelle bleibt unberührt, Abbrechen ohne Reste, fehlender Ordner, Tasten |

**Wo das Ergebnis bewusst von GDAL abweicht:**

- Übersichten mitteln je vier Zellen, wie `gdaladdo -r average`; Klassen und Farbnummern nehmen die nächste Zelle. GDALs
  COG-Treiber rechnet ohne Angabe kubisch und kann dabei über die Werte darunter hinausschießen.
- 1-Bit-Raster werden als Byte geschrieben. GDAL behält 1 Bit und gibt der Kopie eine Farbtabelle Schwarz-Weiß dazu.
- JPEG wird beim Kopieren nicht wieder verlustbehaftet gepackt. Die Kopie trägt die Werte, die dieses Programm entpackt;
  GDALs Decoder liest dieselbe Originaldatei um bis zu 3 Stufen anders.
- NoData bei Float16 steht so in der Datei, wie der Wert in den Zellen ankommt, aus -9999 wird -10000. GDAL schreibt den
  genannten Wert und erkennt dann seine eigenen leeren Zellen nicht wieder.

## Prüfreihe Oracle

`test/com/dan/studio/Phase9Check.java`, in NetBeans mit Umschalt+F6. Ohne Datenbank dauert er rund eine Sekunde, mit
Datenbank einige Minuten. Das Profil ist `DB02@PDBORCL` auf diesem Rechner oder, wenn gesetzt, die Umgebungsvariable
`GTS_ORACLE` (`benutzer@rechner:port/dienst`); das Passwort kommt aus `GTS_ORACLE_PASSWORT` oder aus einem Fenster.
Geschrieben wird nur in `GTS_PRUEF_RASTER` und ihre Rasterdatentabelle und Sequence, die am Ende wieder verschwinden.
Was Oracle in deiner 21c wirklich tut, haben `oracle/GeoRaster_Erkundung.sql` und `oracle/GeoRaster_Schreibprobe.sql`
gezeigt; ihre Berichte liegen in `docs/`.

| Gruppe | Umfang |
|---|---|
| Metadaten | die XML-Metadaten aus deiner Datenbank (`test/daten/georaster`): Größe, Zelltiefe, Blöcke, Lage an Ecke und Zellmitte, NoData, Farbtabelle, Bandnamen, Skalierung |
| Ablage nachgebaut | 21 Arten: jede Zelltiefe von 1 bis 64 Bit, BSQ, BIL und BIP, Bandblöcke zu 1, 2, 3 und 4, schmale Streifen, Deflate mit und ohne Kopf, NoData als Bereich, verschobene linke obere Zelle; auf allen Pyramidenstufen, als Ausschnitt und als Stichprobe |
| Schreiben ohne Datenbank | 92 Varianten: elf Zahlentypen × ungepackt und Deflate × ein und drei Bänder × NoData und Maske, gegen eine nachgemachte Verbindung geschrieben und zurückgelesen; dazu blockMBR und bestellte Pyramide |
| Zahlentypen | elf Typen × ungepackt und Deflate × ein und drei Bänder in Oracle: Werte, NoData, Lage, Namen, Einheiten, Pyramide; Oracle liest mit `getCellValue` dieselben Zellen auf Stufe 0 und 1 (64-Bit-Kommazahlen auf eine Einheit der 15. Stelle, denn `getCellValue` gibt nur 15 Stellen zurück) und findet mit `getModelCoordinate` dieselben Orte |
| Kopien | die Lesedateien aus Phase 1 als GeoRaster und zurück |
| Fremde GeoRaster | jedes GeoRaster, das der Benutzer sonst lesen darf, etwa in `GR_SIMPLE`: alle Stufen und Bänder wie `getCellValue`, die Lage wie `getModelCoordinate` |
| Große Raster | 5000 × 4000 Zellen Float32 hin und zurück |
| Abbrechen | ein abgebrochenes Speichern lässt keine Zeile zurück |
| Im Programm | Befehle und Tasten, Profile, Speichern aus einer Datei, Laden über das Fenster, Farbbild als Farbbild, Projekt, GeoTIFF-Export einer Oracle-Ebene |

**Wo das Ergebnis bewusst von Oracle abweicht oder Oracle umgangen wird:**

- Die Blöcke schreibt das Programm selbst in die Rasterdatentabelle, nicht über `SDO_GEOR.importFrom`; das braucht
  weder Dateizugriff der Datenbank noch Java in der Datenbank.
- Mit Deflate packt das Programm selbst. `SDO_GEOR.changeFormatCopy` mit `compression=DEFLATE` lehnt deine 21c ab
  (ORA-13454); dass Oracle die Blöcke trotzdem lesen kann, zeigt `getCellValue`.
- NoData steht über `SDO_GEOR.addNODATA` darin. `setNODATA` gibt es in 21c nicht. `addNODATA` legt den Wert mit 15
  Stellen ab; braucht er mehr, etwa bei 64-Bit-Ganzzahlen, trägt das Programm ihn danach selbst genau ein. Sonst gälte bei
  Werten um 10¹⁵ auch der Nachbar als leer.
- Gültig ist, was gespeichert ist. Für ein Raster im Speicher meldete `validateGeoRaster` direkt nach `georeference` 13454,
  obwohl `schemaValidate` nichts fand; gespeichert und neu gelesen war dasselbe Raster gültig. Der Schreiber prüft deshalb
  am Ende das gespeicherte Raster und Zwischenstände mit neu eingelesenen Metadaten.
- Die Zahl der Pyramidenstufen nennt das Programm (`rLevel`), bis die kleinste in einen Block passt. Ohne Angabe legte
  Oracle bei kleinen Rastern keine an.
- `GR_SIMPLE` 1 und 2 tragen SRID 3824 (TWD97, Taiwan), liegen aber über Deutschland. Vermutlich hat GDAL beim Laden
  das System falsch zugeordnet. Weil TWD97 wie WGS 84 rechnet, erscheinen sie trotzdem an der richtigen Stelle.

## Prüfreihe Version 1.0

`test/com/dan/studio/Phase10Check.java` prüft, was zur Auslieferung gehört: Die Hilfe hat jedes Kapitel mit Titel,
Stichwörtern und Text, jeder Verweis führt zu einem vorhandenen, jede im Text genannte Taste ist wirklich belegt, jeder Befehl
der Menüs steht mit seiner Taste in der Tastenliste und ist erklärt, die Suche findet zuerst das passende Kapitel. Version und
Urheber stehen nur in `version.properties`, Programm, `.exe` und `LICENSE` stimmen damit überein. Jedes Bild der README ist
vorhanden und gleich gebaut, `.gitignore` hält `build/` und `dist/` fern, `lib/` enthält genau die genutzten Bibliotheken.

`test/com/dan/studio/Gesamtpruefung.java` ruft die Prüfläufe aller zehn Phasen nacheinander auf, jeden in einem eigenen
Java, und schließt mit einer Übersicht. Grün heißt: Alle Maßstäbe oben sind erfüllt.

## Aufbau

| Schicht | Aufgabe | Kennt |
|---|---|---|
| **Koordinaten** (`com.dan.crs`) | Register, Projektionen, Wechsel des Bezugssystems, Längen und Flächen auf dem Ellipsoid | nur Java |
| **GeoTIFF** (`com.dan.geotiff`) | Dateien und Begleitdateien lesen, GeoTIFF und COG schreiben | Koordinaten |
| **GeoRaster** (`com.dan.georaster`) | Profile, Metadaten, Blöcke aus Oracle lesen, GeoRaster schreiben, Verzeichnis aller GeoRaster | GeoTIFF, Koordinaten, JDBC |
| **Raster** (`com.dan.raster`) | Öffnen, Übersichten und Ausschnitte, Lage und Maße am Boden, Rechenwege (Auswertung, Zuschnitt, neues Gitter, Formel), Höhenlinien, Profil, Volumen, Statistik, Export als GeoTIFF und GeoJSON | GeoTIFF, Koordinaten |
| **Ebenen** (`com.dan.layer`) | Liste der geöffneten Raster, Laden im Hintergrund, Darstellung und Farben, gemeinsamer Stand beider Ansichten (`Stage`), Zeichnung (`Drawing`) | Raster |
| **Karte** (`com.dan.map`) | Ebenen von oben gezeichnet, umgerechnet auf ein gemeinsames Maß; Zeichnen mit der Maus, Legende, Maßstab, Nordpfeil, Bild mit World-Datei, Kartenblatt im PDF | Ebenen, Swing |
| **Gelände** (`com.dan.f3dterrain`) | Szene aus allen sichtbaren Ebenen, Netz, Licht, Bild; die Karte dient als Auflage | Karte, Ebenen, Swing |
| **Anwendung** (`com.dan.studio`) | Fenster, Befehle, Werkzeuge, Projekt, Einstellungen, Export, Hilfe | alles darunter, FStyle, Steuerhaus |

Die vier unteren Schichten kommen ohne Oberfläche aus. Dadurch lassen sie sich automatisch prüfen und später auch in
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

### Phase 2: Lage (erledigt 17.12.2026)
- EPSG, Zellgröße in Metern, gedrehte und gespiegelte Raster, PixelIsPoint, World-Datei (`.tfw`), `.prj` und `.aux.xml`
- Umrechnung zwischen UTM, Gauß-Krüger, WGS 84, Web Mercator, LAEA Europa und den übrigen Systemen des EPSG-Registers
- Echte Proportionen im 3D-Bild; Überhöhung 1 heißt maßstäblich, der Startwert richtet sich nach dem Gelände
- Vorgezogen aus Phase 3: 3D-Bild auf allen Kernen, weil das Fenster jetzt maximiert startet
- **Fertig, wenn** Eckpunkte und Umrechnungen mit GDAL/PROJ übereinstimmen

### Phase 3: Große Dateien und Tempo (erledigt 17.12.2026)
- Gelesen wird, was zu sehen ist; im Speicher bleiben nur verkleinerte Fassungen, eingebettete oder selbst angelegte
- Das erste Bild entsteht aus einer Übersicht oder Stichprobe, danach liest das Programm im Hintergrund einmal alles
- Wertebereich aus dem Histogramm statt durch Sortieren aller Zellen
- 3D-Bild mit feinerem Netz beim Heranzoomen, bis jede Zelle eine Ecke ist; Verschieben, Zoom zum Mauszeiger
- Dazugekommen: weiche Schummerung statt einer Farbe je Dreieck, Fortschritt in Statuszeile und Dateiauskunft
- **Fertig, wenn** die Ziele der Tabelle oben erreicht sind

### Phase 4: Oberfläche (erledigt 17.12.2026)
- Menü, Befehlspalette, Tastenkürzel, Statuszeile mit Koordinate und Zellwert, Andockbereiche
- Ebenenliste, zuletzt geöffnete Dateien, Ziehen und Ablegen, Einstellungen, Projektdatei
- Dazugekommen: mehrere Ebenen in einem 3D-Bild, auch aus verschiedenen Koordinatensystemen; letzte Sitzung beim Start;
  sieben eingebaute Paletten; Stelle aus „Koordinaten“ im Gelände zeigen; zweites Aussehen „Nautik“
- **Fertig, wenn** jede Funktion über Menü und Taste erreichbar ist

### Phase 5: Kartenansicht (erledigt 17.12.2026)
- 2D-Karte mit Verschieben und Zoomen bis zur einzelnen Zelle, gekoppelt mit der 3D-Ansicht
- Einzelband mit Farbverlauf oder Klassen, Mehrband als RGB, Kontrastspreizung
- Farblegende mit Werten und Einheit, Maßstab, Nordpfeil; Luftbild über das Gelände legen
- Dazugekommen: Deckkraft je Ebene, Farbtabellen der Datei, Zellwerte als Zahlen auf der Karte, Vorschaubilder in der
  Ebenenliste; Regler wirken schon während des Ziehens auf das Bild
- **Fertig, wenn** Höhenraster, Luftbild und Satellitenszene gleichermaßen richtig erscheinen

### Phase 6: Auswertung (erledigt 17.12.2026)
- Slope, Aspect, Schummerung, Rauheit, Krümmung, Höhenlinien, Histogramm und Statistik
- Gerechnet auf dem vollen Raster, mit echter Zellgröße; jedes Ergebnis ist eine eigene Ebene
- Dazugekommen: Lageindex (TPI); Maß, Verfahren und Licht nachträglich änderbar; Höhenlinien auch auf dem Gelände; zwei
  Paletten für Steilheit und Himmelsrichtung; Auswertungen im Menü der rechten Maustaste
- **Fertig, wenn** die Werte mit GDAL übereinstimmen

### Phase 7: Werkzeuge (erledigt 17.12.2026)
- Strecke und Fläche messen, Höhenprofil, Zuschneiden (Rechteck und Polygon), Rasterrechner, Volumen
- Umprojizieren und Auflösung ändern
- Dazugekommen: Messen auch im Gelände, Ecken nachträglich ziehen; Profil zweier Ebenen im Vergleich; Auftrag und Abtrag
  zwischen zwei Geländen; Formeln nachträglich ändern; alles auch für Luftbilder und hintereinander; die Befehlssuche
  nennt die Tasten beim deutschen Namen
- **Fertig, wenn** Testkörper mit bekannten Maßen die richtigen Werte liefern

### Phase 8: Export (erledigt 18.12.2026)
- GeoTIFF und Cloud Optimized GeoTIFF mit Lage, NoData, Kompression und Übersichten
- Bild mit World-Datei, Höhenlinien als GeoJSON, Kartenblatt als PDF mit Legende, Maßstab und Nordpfeil
- Dazugekommen: Messungen als GeoJSON; alle elf Zahlentypen und BigTIFF; selbst definierte Systeme ohne EPSG-Nummer;
  Vorschau des Kartenblatts mit Papier, Ausrichtung, Maßstab und Gitter; Koordinaten am Blattrand; Rechenwege schreiben
  die Werte, die das Programm zeigt; die offene Quelldatei wird nie überschrieben
- **Fertig, wenn** jede Datei nach dem Wiedereinlesen mit GDAL unverändert ist

### Phase 9: Oracle GeoRaster (erledigt 18.12.2026)
- Laden und Speichern mit SRID, Bändern und Pyramiden; Verbindung über Profile statt fest im Code
- Dazugekommen: jedes GeoRaster aus jeder Tabelle laden, nicht nur aus `GR_SIMPLE`; mehrere auf einmal; die Pyramide
  als Übersicht; Deflate beim Lesen und Schreiben; Bandnamen, Einheiten, Skalierung und Farbtabelle hin und zurück;
  Oracle-Ebenen auch als GeoTIFF exportieren; Zugangsdaten und die Prozeduren `STS`/`STS_IMPORT` sind aus dem Projekt
- **Fertig, wenn** ein Raster nach Hin- und Rückweg unverändert ist

### Phase 10: Version 1.0 (erledigt 18.12.2026)
- Hilfe im Programm, README mit neuen Bildern, Über-Fenster, `.exe`
- `build/` und `dist/` aus der Versionsverwaltung nehmen
- Dazugekommen: die Hilfe durchsucht alle Kapitel, auch ohne Umlaute, und erzeugt Tastenliste und Funktionen des
  Rasterrechners aus dem Programm; Version und Urheber an einer Stelle für Programm und `.exe`; `LICENSE`; die drei
  Oracle-Bibliotheken für Spatial, die seit Phase 9 niemand braucht, sind aus `lib/`; `Gesamtpruefung` ruft alle
  Prüfläufe nacheinander auf
- **Fertig, wenn** alle Maßstäbe oben erfüllt sind

Das erste Paket aus der Ideenliste ist enthalten: Zellgröße, CRS und NoData in den Phasen 1 und 2, Tempo in 3, Layer in
4, Farblegende in 5, Slope und Aspect in 6.

## Entschieden

- **Oberfläche:** `FStyle.jar` und der Kern von `Steuerhaus.jar`, wie in Oracle_Developer. Aus Steuerhaus kommen
  Befehlsregister, Menü, Befehlssuche, Andockbereiche, Einstellungen und Farbthemen. Beide liegen als Kopie in `lib/`.
- **Name:** „GeoTIFF Studio“. Projekt und Repository heißen weiter GeoTiffReader.
- **Java 21**, weil `FStyle.jar` dafür gebaut ist.
- **Koordinatensysteme ohne fremde Bibliothek:** Das Verzeichnis `src/com/dan/crs/epsg.txt` ist aus dem EPSG-Register
  (Fassung 12.029) abgeleitet und lässt sich mit `tools/epsg_tabelle.py` erneuern. Gitterdateien wie BeTA2007 bleiben
  außen vor; sie wären groß und müssten je Land mitgeliefert werden.
- **Achsenfolge** ist überall Ost vor Nord und Länge vor Breite, wie in GeoTIFF-Dateien. Nur die Eingabe eines eigenen
  Punktes fragt zuerst nach der Breite, weil Kartendienste sie so ausgeben.
- **Höhen werden nicht abgeschnitten.** Die Darstellung reicht vom tiefsten bis zum höchsten Punkt; nur weit abgesetzte
  Einzelwerte und Werte, die keine Höhen sind, werden begrenzt.
- **Kein Kachel-Zwischenspeicher:** Ein Ausschnitt ist in wenigen Millisekunden gelesen, das Betriebssystem hält die
  Datei ohnehin vor. Was im Speicher steht, bleibt dadurch klein und vorhersehbar:
  je Ebene höchstens 45 Millionen Zellen, rund 180 MB. Einzige Ausnahme sind 64 MB für entpackte Blöcke von
  Farbbildern, weil jeder Block für drei Bänder gebraucht wird.
- **Was gemeinsam zu sehen ist:** Ebenen teilen sich ein Bild, wenn beide eine Lage haben und höchstens fünf Längen des
  größeren Rasters auseinanderliegen. Sonst weicht die bisherige, und das Programm nennt den Grund. Eine Ebene gibt das
  Maß vor, die übrigen werden auf ihr System umgerechnet.
- **Was das Gelände formt:** sichtbare Ebenen mit Höhen in Metern. Alles andere liegt als Bild darauf; ohne Höhen liegt es
  flach. Mit „Formt das Gelände“ lässt sich das je Ebene ändern.
- **Karte und Gelände zeigen dieselbe Stelle in derselben Größe.** Beide nutzen dasselbe Maß, dieselben Farben und
  dieselben Grenzen für den Zoom. Eingepasst wird jede für sich, weil ein schräger Blick anders ins Fenster passt.
- **Farbbilder aus Bytes werden nicht gespreizt**, sie sind schon für das Auge gemacht. Alles andere beginnt mit dem 2. bis
  98. Perzentil je Band.
- **Schattiert werden auf der Karte nur Höhen.** Ein Luftbild bringt seine Schatten mit; erst im Gelände liegt das Licht
  auch auf ihm.
- **Überhöhung und Licht** gelten für die ganze Szene, Darstellung, Palette und Band für die einzelne Ebene. Die
  Farbskala ist gemeinsam, damit gleiche Höhen gleich aussehen; das lässt sich abschalten.
- **Einstellungen und Sitzung** liegen in `%APPDATA%\GeoTiffStudio`, Projektdateien sind lesbarer Text mit relativen und
  absoluten Pfaden. Rückgefragt wird nur bei geänderten Projekten; ohne Projekt gilt die Sitzung.
- **Einstellungen für Java:** `-XX:+UseSerialGC -Xms128m -XX:MinHeapFreeRatio=15 -XX:MaxHeapFreeRatio=35` stehen in
  `build.xml` (für die `.exe`) und in `nbproject/project.properties` (für Run). Ohne die ersten beiden reserviert Java auf
  einem Rechner mit 64 GB gleich 1 GB und mehr, ohne es zu brauchen; die anderen geben freien Speicher früher zurück. Eine
  feste Obergrenze gibt es nicht, damit auch ungewöhnlich gebaute Dateien aufgehen.
- **Eine Auswertung ist ein Rechenweg, keine Datei:** Im Projekt steht, was aus welchem Band zu rechnen ist. Jeder Ausschnitt
  entsteht bei Bedarf aus den Höhen, die Übersicht im Hintergrund, genau wie beim Lesen einer Datei. Deshalb braucht das
  Ergebnis keinen Platz auf der Platte, passt immer zu den Höhen und lässt sich nachträglich ändern. Als Datei
  herausschreiben lässt es sich mit dem Export.
- **Grundlage ist immer die Datei:** Ist eine Auswertung ausgewählt, rechnet die nächste mit denselben Höhen, nicht mit deren
  Ergebnis. Eine Hangrichtung der Hangneigung will fast nie jemand, beides nebeneinander dagegen oft.
- **Übersichten mitteln das Ergebnis**, nicht die Höhen; sonst würde das Gelände beim Herauszoomen scheinbar flacher.
  Himmelsrichtungen werden als Richtungen gemittelt.
- **Höhenlinien sind eine Darstellung** der Höhen und entstehen für den sichtbaren Ausschnitt. Wird es zu eng, bleibt nur jede
  vierte oder fünfte, dann jede achte oder zehnte und so weiter.
- **Krümmung** nach Evans (Fläche zweiten Grades durch neun Zellen), als Kehrwert des Radius in 1/m; gewölbt ist positiv.
- **Projektdateien** tragen die kleinste Fassung, die genügt: 3 mit Zuschnitten, neuen Gittern oder Formeln, 2 mit
  Auswertungen oder Höhenlinien, sonst 1. So öffnet auch ein älteres Programm, was es verstehen kann.
- **Zuschnitt, neues Gitter und Formel sind Rechenwege** wie die Auswertungen. Sie lassen sich hintereinander schalten; der
  Rechenweg steht links unter dem Namen der Ebene. Als Datei herausschreiben lässt sich jedes Ergebnis mit dem Export.
- **Eine Formel hängt nicht an den Ebenen**, aus denen sie entstand, sondern an deren Dateien. Die Ebenen dürfen danach
  verschwinden oder sich ändern.
- **Gemessen wird, was gezeichnet ist:** die in der Karte gerade Linie, ihre Länge auf dem Ellipsoid. Der kürzeste Weg über
  die Erde steht als „Luftlinie“ daneben.
- **Volumen:** Jede Zelle ist eine Säule über ihrer wahren Fläche am Boden, am Rand zählt der Teil innerhalb des Umrisses.
- **Wer zuschneidet oder umprojiziert, sieht danach nur das Neue:** Die alte Ebene wird ausgeblendet, nicht entfernt. Ein
  Zuschnitt läge sonst unsichtbar auf dem Ganzen.
- **Im neuen Koordinatensystem** liegen die Gitterlinien auf Vielfachen der Zellgröße. Zwei mit denselben Angaben umgerechnete
  Raster passen dadurch Zelle auf Zelle. Im selben System bleibt die linke obere Ecke, wo sie war.
- **Das Ergebnis einer Formel formt das Gelände nicht von selbst.** Meist ist es ein Unterschied oder ein Index. Wo es Höhen
  sind, genügt ein Haken bei „Formt das Gelände“.
- **Messungen stehen nicht im Projekt.** Sie sind Handgriffe, kein Inhalt; kopieren lassen sie sich mit allen Punkten.
- **LERC, WebP und andere seltene Verfahren** laufen über ein installiertes GDAL oder QGIS, alles Gängige ist eingebaut.
- **Geschrieben wird ohne fremde Bibliothek:** TIFF, COG, PDF und GeoJSON entstehen im eigenen Code. Gepackt wird mit
  Deflate oder LZW, beide verlustfrei und überall lesbar; JPEG, ZSTD und LERC bleiben zum Lesen.
- **Ein COG sieht aus wie eines von GDAL:** Strukturtext, Verzeichnisse vorn, kleinste Übersicht zuerst, Blöcke in
  Zeilenfolge mit Größe davor und den letzten vier Bytes dahinter, Maske direkt hinter ihrem Block. Leser, die auf GDALs
  Bauart setzen, holen so jeden Block mit einer Anfrage.
- **Was in die Datei kommt:** Eine geöffnete Datei unverändert, mit allen Bändern; ein Zuschnitt mit den Werten der Datei;
  jeder andere Rechenweg mit den Werten, die das Programm zeigt, als Float32, Ganzzahlen bleiben Ganzzahlen.
- **Erst fertig, dann ersetzen:** Jede Datei entsteht daneben als `.part` und ersetzt das Ziel in einem Schritt.
  Abgebrochen oder gescheitert bleibt das alte Ziel, wie es war. Eine als Ebene geöffnete Datei ist als Ziel gesperrt.
- **Das Kartenblatt ist ein Vektor-PDF mit Bild:** Karte als Bild mit 200 dpi, Text, Rahmen, Legende und Maßstab als
  Vektoren in den Grundschriften des PDF. Die Lage steht im PDF wie bei GDAL (ISO 32000, `/VP` mit `/Measure /GEO`).
- **Höhenlinien im GeoJSON** stehen nach RFC 7946 in Länge und Breite; auf Wunsch im System des Rasters mit Feld `crs`,
  wie GDAL es schreibt.
- **Oracle über JDBC, ohne Prozeduren in der Datenbank:** Das Programm liest und schreibt die Blöcke selbst und ruft
  nur `SDO_GEOR` auf. In der Datenbank muss nichts installiert sein, und das Programm sieht jedes GeoRaster, nicht nur
  die eigenen.
- **Eine Quelle, zwei Herkünfte:** Datei und GeoRaster sind beide eine `RasterSource`. Alles darüber, von der Übersicht
  bis zum Export, weiß nicht, woher die Zellen kommen.
- **Eigene Tabelle `GTS_RASTER`** mit Name, Herkunft, Einheiten und Zeitpunkt, die Nummer aus einer Sequence. Gelesen
  wird aus allen Tabellen, die `ALL_SDO_GEOR_SYSDATA` nennt.
- **Profile statt Zugangsdaten:** Name, Rechner, Port, Dienst und Benutzer stehen in den Einstellungen. Das Passwort fragt
  das Programm einmal je Programmlauf ab und hält es nur im Speicher; ein falsches darf zweimal neu eingegeben werden.
- **Abgelegt wird BSQ in Blöcken zu 256 oder 512**, big-endian wie Oracle selbst, Randblöcke aufgefüllt. Ganzzahlen mit
  Maske bekommen einen freien Wert als NoData, bevorzugt eine Grenze des Typs.
- **Nichts Halbes in der Datenbank:** Zeile, Blöcke, Lage und Pyramide entstehen in einer Transaktion. Erst wenn
  `validateGeoRaster` `TRUE` sagt, wird sie bestätigt; sonst und beim Abbrechen nimmt das Programm alles zurück.
- **Prüftabellen** heißen `GTS_PRUEF_…` und liegen im Schema `DB02`; der Prüflauf legt sie an und räumt sie weg.
- **Hilfe als Text im Programm:** `hilfe.txt` mit einfacher Auszeichnung, gezeigt als HTML im Fenster. Was sich aus dem
  Programm ergibt, Tastenliste und Funktionen des Rasterrechners, entsteht beim Öffnen und kann nicht veralten. Gesucht wird
  Zeichen für Zeichen ohne Akzente, damit eine Fundstelle im Text an derselben Stelle markiert wird.
- **Version an einer Stelle:** `src/com/dan/studio/version.properties`. Das Über-Fenster liest sie, `build.xml` gibt sie der
  `.exe`.
- **Alle Rechte vorbehalten:** keine offene Lizenz. `LICENSE` nennt die Bedingungen der fremden Bestandteile: EPSG-Register,
  Oracle JDBC und die Java-Laufzeit der `.exe`.
- **`build/` und `dist/` gehören nicht ins Repository**; beides entsteht bei jedem Bauen neu.
- **Projektdateien in Fassung 4**, sobald eine Oracle-Ebene darin steht, die nicht aus `GR_SIMPLE` kommt. Ältere
  Projekte mit einer Nummer aus `GR_SIMPLE` öffnen weiter.

## Stand

| Datum | Erledigt |
|---|---|
| 17.12.2026 | Beispielraster im Programm, Ausrichtung berichtigt, Symbol, README |
| 17.12.2026 | Ant-Target `exe`, Prüfreihe Lesen aufgestellt, Fahrplan |
| 17.12.2026 | **Phase 1:** eigener Leser, NoData und Masken, Bandauswahl, Dateiauskunft, `FStyle.jar`, neuer Name |
| 17.12.2026 | **Phase 2:** Koordinatensysteme und Umrechnung, Begleitdateien, Maße am Boden, maßstäbliches 3D-Bild, Fenster „Koordinaten“, Start maximiert |
| 17.12.2026 | **Phase 3:** große Dateien ohne Wartezeit, Verschieben und Zoom bis zur Zelle, weiche Schummerung, kleiner Speicherbedarf |
| 17.12.2026 | **Phase 4:** neues Programmfenster mit Menü, Tasten und Befehlssuche, Ebenen in einer gemeinsamen Szene, Koordinate und Wert unter der Maus, Projekt und Sitzung, Ziehen und Ablegen |
| 17.12.2026 | **Phase 5:** Karte neben dem Gelände, beide gekoppelt; Farbbilder, Klassen und Farbtabellen, Deckkraft, Legende, Maßstab, Nordpfeil; Luftbild und Satellitenszene auf dem Gelände |
| 17.12.2026 | **Phase 6:** Hangneigung, Hangrichtung, Schummerung, Rauheit, Lageindex und Krümmung als eigene Ebenen; Höhenlinien auf Karte und Gelände; Statistik und Histogramm |
| 17.12.2026 | **Phase 7:** Messen auf Karte und Gelände, Höhenprofil, Volumen, Zuschneiden, Rasterrechner, Umprojizieren und neue Zellgröße |
| 18.12.2026 | **Phase 8:** GeoTIFF und COG schreiben, Karte als Bild mit World-Datei, Kartenblatt als PDF mit Vorschau, Höhenlinien und Messungen als GeoJSON |
| 18.12.2026 | **Phase 9:** GeoRaster aus jeder Tabelle laden und in die eigene Tabelle speichern, mit Lage, NoData, Namen und Pyramide; Verbindungsprofile, Passwort je Programmlauf |
| 18.12.2026 | **Phase 10, Version 1.0:** Hilfe mit Suche, Über-Fenster, Version an einer Stelle, `LICENSE`, alle Bilder der README neu, `build/` und `dist/` aus Git, Gesamtprüfung |
| 24.12.2026 | `FStyle.jar` vom 23.12.2026: neue Dateiauswahl mit Orten, Pfadleiste und Vorschau, merkt sich Größe und Schalter; Bildlaufleisten von FStyle auch in Befehlssuche und „GeoRaster laden“, alle in den Farben des Themas |
