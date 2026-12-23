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
| E02 Karte und Gelände | `e02_geotiff_karte_gelaende` | 1:17 |

`stand.py e02 12.5` malt ein einzelnes Bild. Einen Abschnitt neu: `bauen.py e02 NAME 4`.

**Die Regie** (`test/…/Regie.java`) startet das Programm mit leeren Einstellungen und bedient es mit Maus und Befehlen. Bewegungen
entstehen Bild für Bild: Jedes wartet, bis Karte und Gelände fertig sind, und beide rechnen ihr Bild dafür doppelt so fein.
Eine Datenbank braucht sie nicht. Ein Dreh dauert etwa sieben Minuten.

**Umgebung:** `einrichten.sh` holt alles Nötige unter Ubuntu: JDK 21, Xvfb (`-screen 0 3072x1728x24`, Oberfläche mit
`uiScale=2`), ffmpeg, fluidsynth, die Schriften Inter und Selawik (maßgleich mit Segoe UI), die Python-Bibliotheken und im Ordner
`FILM_MODELLE` die Stimme und die Spracherkennung. Name der App, Musik und Klasse stehen in `reihe.json`.

**Rechte**
- **Höhen** (`daten/Spitzbergen_2009.tif`): Norwegian Polar Institute (2014), Terrengmodell Svalbard (S0 Terrengmodell),
  [doi 10.21334/NPOLAR.2014.DCE53A47](https://doi.org/10.21334/NPOLAR.2014.DCE53A47), CC BY 4.0; Ausschnitt aus
  [xdem-data](https://github.com/GlacioHack/xdem-data)
- **Musik:** Verdi, La Traviata, Preludio. Noten vom Mutopia Project (Satz Alberto Corella), CC0 1.0
  (`traviata_preludio.midi`); Klang MuseScore_General (MIT)
- **Stimme:** Thorsten (CC0)
