# Erklärvideos zu GeoTIFF Studio

Baut die Videos in `docs/videos/`. Nichts davon gehört zum Programm; `build.xml` und das Studio kennen den Ordner nicht.

| Schritt | Datei | Ergebnis |
|---|---|---|
| 1 Sprechen | `stimme.py e02` liest `e02_text.json` | `e02/ton/*.wav` (liegen bei) |
| 2 Filmen | `drehen.sh E02` startet `test/com/dan/studio/FilmE02.java` | `e02/platten/*.jpg`, `e02/aufnahme.json` |
| 3 Drehbuch | `e02.py` | wann welches Bild, Zeiger, Zoom, Untertitel; dazu der Text der Beschreibung |
| 4 Schneiden | `bauen.py e02 e02_geotiff_karte_gelaende` | beide MP4, mit und ohne Stimme |
| 5 Beschreiben | `beschreibung.py e02 NAME ../../docs/videos` | `NAME.txt`, Eintrag in `videos.json` |

| Folge | Name | Dauer |
|---|---|---|
| E01 Rundgang | `e01_geotiff_rundgang` | 1:07 |
| E02 Karte und Gelände | `e02_geotiff_karte_gelaende` | 1:17 |
| E03 Farben, Licht, Überhöhung | `e03_geotiff_farben_licht` | 1:03 |
| E04 Ebenen und Projekt | `e04_geotiff_ebenen_projekt` | 1:00 |
| E05 Auswertung | `e05_geotiff_auswertung` | 1:00 |
| E06 Messen und Profil | `e06_geotiff_messen_profil` | 1:00 |
| E07 Export | `e07_geotiff_export` | 0:59 |
| E08 Zwei Zeiten vergleichen | `e08_geotiff_zwei_zeiten` | 1:02 |
| E09 Koordinaten | `e09_geotiff_koordinaten` | 1:01 |
| E10 Oracle GeoRaster | `e10_geotiff_oracle_georaster` | 0:59 |

Ab E04 teilen sich die Drehbücher `helfer.py`: Vorspann, Abspann, Auswahllisten, Regler, Mausrad, Datei am Mauszeiger.

E07 zeigt eine Seite aus dem PDF, das der Dreh in `Karten` ablegt; vor dem Schneiden:
`pdftoppm -r 300 -png -singlefile Karten/Spitzbergen_2009.pdf e07/seite`.

`stand.py e02 12.5` malt ein einzelnes Bild. Einen Abschnitt neu: `bauen.py e02 NAME 4`.

**Die Regie** (`test/…/Regie.java`) startet das Programm mit leeren Einstellungen und bedient es mit Maus und Befehlen. Bewegungen
entstehen Bild für Bild: Jedes wartet, bis Karte und Gelände fertig sind, und beide rechnen ihr Bild dafür doppelt so fein.
Eine Datenbank braucht sie nicht: Für E10 stellt `FilmDatenbank.java` Oracle im Speicher nach, als JDBC-Treiber, der genau die
Anweisungen des Programms versteht. Ein Dreh dauert drei bis sieben Minuten.

**Umgebung:** `einrichten.sh` holt alles Nötige unter Ubuntu: JDK 21, Xvfb (`-screen 0 3072x1728x24`, Oberfläche mit
`uiScale=2`), ffmpeg, fluidsynth, die Schriften Inter und Selawik (maßgleich mit Segoe UI), die Python-Bibliotheken und im Ordner
`FILM_MODELLE` die Stimme und die Spracherkennung. Name der App, Musik und Klasse stehen in `reihe.json`.

**Rechte**
- **Höhen** (`daten/Spitzbergen_1990.tif`, `Spitzbergen_2009.tif`): Norwegian Polar Institute (2014), Terrengmodell Svalbard (S0 Terrengmodell),
  [doi 10.21334/NPOLAR.2014.DCE53A47](https://doi.org/10.21334/NPOLAR.2014.DCE53A47), CC BY 4.0; Ausschnitt aus
  [xdem-data](https://github.com/GlacioHack/xdem-data)
- **Kacheln** (`daten/Kachel_NW.tif`, `NO`, `SW`, `SO`): dieselben Höhen von 2009, in vier Teile geschnitten mit `daten/machen.py`
- **Gletscherflächen** (`daten/Gletscher_2010.tif`): König, M., Kohler, J., Nuth, C. (2013), Glacier Area Outlines - Svalbard 1936-2010,
  Norwegian Polar Institute, [doi 10.21334/NPOLAR.2013.89F430F8](https://doi.org/10.21334/NPOLAR.2013.89F430F8), CC BY 4.0; mit
  `daten/machen.py` auf das Raster der Höhen gebracht
- **Satellitenbild** (`daten/Everest_Landsat.tif`): Landsat 7, 30.10.2000, U.S. Geological Survey, gemeinfrei; aus
  [geoutils-data](https://github.com/GlacioHack/geoutils-data)
- **Musik:** Verdi, La Traviata, Preludio. Noten vom Mutopia Project (Satz Alberto Corella), CC0 1.0
  (`traviata_preludio.midi`); Klang MuseScore_General (MIT)
- **Stimme:** Thorsten (CC0)
