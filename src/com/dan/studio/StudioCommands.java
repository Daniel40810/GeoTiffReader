package com.dan.studio;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

import com.dan.f3dterrain.F3DTerrainCanvas;
import com.dan.layer.Layer;
import com.dan.layer.Sketch;
import com.dan.layer.Stage;
import com.dan.layer.Style;
import com.dan.raster.Analysis;
import com.dan.raster.RoundStep;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.thema.Thema;

/**
 * Alles, was das Programm kann, an einer Stelle: Menü, Tasten, Befehlspalette
 * und Symbole lesen nur hier. Weil die Liste der letzten Dateien dazugehört,
 * entsteht das Register nach jeder Änderung daran neu.
 */
final class StudioCommands {

    private final Befehle all = new Befehle();
    private final StudioWindow window;
    private final Studio studio;
    private final F3DTerrainCanvas canvas;

    private final BooleanSupplier any;
    private final BooleanSupplier ready;
    private final BooleanSupplier visible;
    private final BooleanSupplier terrain;

    private StudioCommands(StudioWindow window) {
        this.window = window;
        studio = window.studio;
        canvas = studio.canvas;
        any = () -> active() != null;
        ready = () -> active() != null && active().isReady();
        visible = () -> studio.stage.getFrame() != null;
        terrain = () -> visible.getAsBoolean() && studio.getMode().hasTerrain();
    }

    static Befehle create(StudioWindow window) {
        StudioCommands c = new StudioCommands(window);
        c.file();
        c.layer();
        c.view();
        c.analysis();
        c.tools();
        return c.all;
    }

    private Layer active() {
        return studio.layers.getActive();
    }

    private Befehl add(String id, String menu, String name, String key, Runnable action) {
        return all.neu(id, menu, name, key, action);
    }

    // ------------------------------------------------------------------ Datei

    private void file() {
        add("file.open", "Datei", "Öffnen …", "ctrl O", window::openFile).hilfe("Raster als neue Ebene oder ein Projekt öffnen");
        recent();
        add("file.sample", "Datei", "Beispielraster öffnen", "ctrl shift N", studio::openSample);
        add("project.new", "Datei/Projekt", "Neues Projekt", "ctrl N", window::newProject);
        add("project.open", "Datei/Projekt", "Projekt öffnen …", "ctrl shift O", window::openProject);
        add("project.save", "Datei/Projekt", "Projekt speichern", "ctrl S", window::saveProject).wenn(() -> !studio.layers.isEmpty());
        add("project.saveAs", "Datei/Projekt", "Projekt speichern unter …", "ctrl shift S", window::saveProjectAs).wenn(() -> !studio.layers.isEmpty());
        add("image.save", "Datei", "Bild speichern …", "ctrl E", window::saveImage).wenn(visible).hilfe("Die Ansicht als PNG, ohne Fenster und Beschriftung");
        add("image.copy", "Datei", "Bild kopieren", "ctrl shift C", window::copyImage).wenn(visible);
        String export = "Datei/Exportieren";
        add("export.geotiff", export, "Ebene als GeoTIFF …", "ctrl T", window::exportGeoTiff).wenn(ready)
                .hilfe("Die ausgewählte Ebene als GeoTIFF oder Cloud Optimized GeoTIFF, mit Lage und NoData");
        add("export.image", export, "Karte als Bild mit World-Datei …", "ctrl shift W", window::exportImage).wenn(visible)
                .hilfe("PNG oder JPEG mit seiner Lage, für jedes GIS");
        add("export.contours", export, "Höhenlinien als GeoJSON …", "ctrl shift J", window::exportContours)
                .wenn(() -> Studio.canAnalyse(active())).hilfe("Linien gleicher Höhe der ausgewählten Ebene, aus allen Zellen");
        add("export.sheet", export, "Kartenblatt als PDF …", "ctrl shift P", window::exportSheet).wenn(visible)
                .hilfe("Karte mit Titel, Legende, Maßstab und Nordpfeil zum Drucken, georeferenziert");
        add("export.measure", export, "Messung als GeoJSON …", "ctrl shift Y", window::exportMeasurement)
                .wenn(() -> studio.finished(false) != null || studio.finished(true) != null).hilfe("Die gemessene Strecke oder Fläche mit ihren Maßen");
        add("oracle.load", "Datei/Oracle", "GeoRaster laden …", "ctrl L", () -> window.oracle.load())
                .hilfe("Aus jeder GeoRaster-Tabelle, die das aktive Profil lesen darf");
        add("oracle.save", "Datei/Oracle", "Ebene als GeoRaster speichern …", "ctrl shift L", () -> window.oracle.save(active())).wenn(ready)
                .hilfe("Dasselbe wie beim GeoTIFF-Export, in die Tabelle " + com.dan.georaster.GeoRasterWriter.TABLE + " der Datenbank");
        add("oracle.connections", "Datei/Oracle", "Verbindungen …", "ctrl alt L", () -> window.oracle.connections())
                .hilfe("Profile für Oracle: Rechner, Dienst, Benutzer; das Passwort wird je Programmlauf erfragt");
        add("app.settings", "Datei", "Einstellungen …", "ctrl COMMA", window::showSettings);
        add("app.exit", "Datei", "Beenden", "ctrl Q", window::exit);
    }

    private void recent() {
        List<File> files = studio.settings.getRecent();
        String menu = "Datei/Zuletzt geöffnet";
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            add("file.recent." + (i + 1), menu, f.getName(), "ctrl " + (i + 1), () -> window.open(List.of(f))).wenn(f::isFile).hilfe(f.getPath());
        }
        add("file.recent.clear", menu, "Liste leeren", "ctrl 0", () -> {
            studio.settings.clearRecent();
            window.rebuildCommands();
        }).wenn(() -> !files.isEmpty());
    }

    // ------------------------------------------------------------------ Ebene

    private void layer() {
        add("layer.visible", "Ebene", "Im Bild zeigen", "ctrl H", () -> studio.setVisible(active(), !active().isVisible())).wenn(any)
                .schalter(() -> active() != null && active().isVisible());
        add("layer.only", "Ebene", "Nur diese zeigen", "ctrl shift H", () -> studio.showOnly(active())).wenn(any);
        add("layer.all", "Ebene", "Alle zeigen", "ctrl shift A", studio::showAll).wenn(any).hilfe("Alle Ebenen, die zur ausgewählten passen");
        add("view.fitLayer", "Ebene", "Auf Ebene zoomen", "shift HOME", () -> studio.zoomTo(active()))
                .wenn(() -> ready.getAsBoolean() && active().isVisible());
        add("layer.up", "Ebene/Reihenfolge", "Nach oben", "alt UP", () -> move(-1)).wenn(any);
        add("layer.down", "Ebene/Reihenfolge", "Nach unten", "alt DOWN", () -> move(1)).wenn(any);
        add("layer.previous", "Ebene/Reihenfolge", "Ebene darüber auswählen", "ctrl PAGE_UP", () -> studio.stepActive(-1)).wenn(any);
        add("layer.next", "Ebene/Reihenfolge", "Ebene darunter auswählen", "ctrl PAGE_DOWN", () -> studio.stepActive(1)).wenn(any);
        BooleanSupplier bands = () -> ready.getAsBoolean() && active().getRaster().getMetadata().getBandCount() > 1;
        add("band.next", "Ebene/Band", "Nächstes Band", "ctrl B", () -> studio.stepBand(active(), 1)).wenn(bands);
        add("band.previous", "Ebene/Band", "Voriges Band", "ctrl shift B", () -> studio.stepBand(active(), -1)).wenn(bands);
        add("palette.choose", "Ebene/Palette", "Palette wählen …", "ctrl P", window::choosePalette).wenn(any);
        add("palette.next", "Ebene/Palette", "Nächste Palette", "F8", () -> window.layerSettings.stepPalette(1)).wenn(any);
        add("palette.previous", "Ebene/Palette", "Vorige Palette", "shift F8", () -> window.layerSettings.stepPalette(-1)).wenn(any);
        for (String name : window.layerSettings.getPalettes()) {
            add("palette." + name, "Palette", name, null, () -> studio.loader.setPalette(active(), name)).wenn(any).nurPalette()
                    .schalter(() -> active() != null && active().getPalette().getPaletteName().equals(name));
        }
        look();
        add("layer.info", "Ebene", "Dateiauskunft …", "ctrl I", window::showInfo).wenn(() -> ready.getAsBoolean() && active().getFile() != null);
        add("layer.rename", "Ebene", "Umbenennen", "ctrl R", window::renameLayer).wenn(any);
        add("layer.duplicate", "Ebene", "Duplizieren", "ctrl D", () -> studio.duplicate(active())).wenn(any)
                .hilfe("Dieselbe Datei noch einmal, etwa für ein anderes Band");
        add("layer.reload", "Ebene", "Neu laden", "F5", () -> studio.loader.load(active())).wenn(any);
        add("layer.relink", "Ebene", "Andere Datei zuordnen …", "ctrl shift F", window::relink).wenn(() -> any.getAsBoolean() && active().getSource().kind() != Layer.Kind.FORMULA).hilfe("Name, Platz und Palette bleiben");
        add("layer.remove", "Ebene", "Entfernen", "DELETE", () -> studio.layers.remove(active())).wenn(any).hilfe("Die Datei bleibt unverändert");
    }

    private void look() {
        String menu = "Ebene/Darstellung";
        for (Style.Mode m : Style.Mode.values()) {
            add("style." + m.name().toLowerCase(Locale.ROOT), menu, m.toString(), "alt shift " + (m.ordinal() + 1), () -> style(s -> s.withMode(m)))
                    .wenn(() -> ready.getAsBoolean() && LayerSettings.modes(active()).contains(m)).schalter(() -> ready.getAsBoolean() && active().getStyle().mode() == m);
        }
        BooleanSupplier scaled = () -> ready.getAsBoolean() && !active().getStyle().isCategories();
        add("style.stretch", menu, "Nächster Wertebereich", "ctrl shift R", () -> style(s -> s.withStretch(next(s.stretch())))).wenn(scaled)
                .hilfe("Automatisch, alle Werte oder ohne die äußersten 2 %");
        BooleanSupplier classes = () -> scaled.getAsBoolean() && active().getStyle().mode() == Style.Mode.CLASSES;
        add("style.division", menu, "Nächste Einteilung der Klassen", "ctrl shift E", () -> style(s -> s.withDivision(
                Style.Division.values()[(s.division().ordinal() + 1) % Style.Division.values().length])))
                .wenn(() -> ready.getAsBoolean() && active().getStyle().mode() == Style.Mode.CLASSES);
        add("style.more", menu, "Mehr Klassen", "alt shift PLUS", () -> style(s -> s.withClasses(s.classes() + 1))).wenn(classes);
        add("style.fewer", menu, "Weniger Klassen", "alt shift MINUS", () -> style(s -> s.withClasses(s.classes() - 1))).wenn(classes);
        add("style.reversed", menu, "Palette umkehren", "ctrl U", () -> style(s -> s.withReversed(!s.reversed())))
                .wenn(() -> ready.getAsBoolean() && active().getStyle().mode() != Style.Mode.PICTURE && active().getStyle().mode() != Style.Mode.TABLE)
                .schalter(() -> ready.getAsBoolean() && active().getStyle().reversed());
        add("style.opaque", menu, "Deckkraft erhöhen", "alt PAGE_UP", () -> style(s -> s.withOpacity(Math.min(1, s.opacity() + 0.1f)))).wenn(ready);
        add("style.clear", menu, "Deckkraft verringern", "alt PAGE_DOWN", () -> style(s -> s.withOpacity(Math.max(0, s.opacity() - 0.1f)))).wenn(ready);
        add("style.relief", menu, "Formt das Gelände", "ctrl shift T", () -> style(s -> s.withRelief(!active().isRelief())))
                .wenn(() -> scaled.getAsBoolean() && active().getStyle().mode() != Style.Mode.PICTURE)
                .schalter(() -> ready.getAsBoolean() && active().isRelief()).hilfe("Im 3D-Bild werden die Werte zu Höhen; sonst liegt die Ebene als Bild auf dem Gelände");
    }

    private void style(UnaryOperator<Style> change) {
        studio.loader.setStyle(active(), change.apply(active().getStyle()));
    }

    /** Der Reihe nach, ohne die Eingabe von Hand. */
    private static Style.Stretch next(Style.Stretch s) {
        return s == Style.Stretch.AUTO ? Style.Stretch.FULL : s == Style.Stretch.FULL ? Style.Stretch.CUT : Style.Stretch.AUTO;
    }

    private void move(int step) {
        studio.layers.move(active(), studio.layers.getLayers().indexOf(active()) + step);
    }

    // ------------------------------------------------------------------ Ansicht

    private void view() {
        String[] modeKeys = {"F9", "shift F9", "ctrl F9"};
        for (ViewPane.Mode m : ViewPane.Mode.values()) {
            add("mode." + m.name().toLowerCase(Locale.ROOT), "Ansicht", m.toString(), modeKeys[m.ordinal()], () -> window.setMode(m)).schalter(() -> studio.getMode() == m);
        }
        add("view.fit", "Ansicht", "Alles zeigen", "HOME", studio::fitAll).wenn(visible);
        String dir = "Ansicht/Blickrichtung";
        add("view.top", dir, "Senkrecht von oben, Norden oben", "F6", () -> canvas.look(0, 0)).wenn(terrain);
        add("view.oblique", dir, "Schräg von Südwesten", "F7", () -> canvas.look(45, 35)).wenn(terrain);
        String[] names = {"Nach Norden", "Nach Osten", "Nach Süden", "Nach Westen"};
        for (int i = 0; i < 4; i++) {
            float yaw = new float[] {0, 90, 180, 270}[i];
            add("view.yaw" + i, dir, names[i], "alt " + (i + 1), () -> canvas.setYaw(yaw)).wenn(terrain);
        }
        String move = "Ansicht/Bewegen";
        add("view.in", move, "Näher heran", "ctrl PLUS", studio::zoomIn).wenn(visible);
        add("view.out", move, "Weiter weg", "ctrl MINUS", studio::zoomOut).wenn(visible);
        String[] keys = {"LEFT", "RIGHT", "UP", "DOWN"};
        String[] turn = {"Nach links drehen", "Nach rechts drehen", "Flacher blicken", "Steiler blicken"};
        String[] pan = {"Nach links rücken", "Nach rechts rücken", "Nach oben rücken", "Nach unten rücken"};
        int[][] step = {{-1, 0}, {1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < 4; i++) {
            int[] s = step[i];
            add("view.turn" + i, move, turn[i], "ctrl " + keys[i], () -> canvas.arrow(false, s[0], s[1])).wenn(terrain);
        }
        for (int i = 0; i < 4; i++) {
            int[] s = step[i];
            add("view.pan" + i, move, pan[i], "ctrl shift " + keys[i], () -> studio.arrow(s[0], s[1])).wenn(visible);
        }
        heights();
        light();
        String extras = "Ansicht/Einblenden";
        String[] extraNames = {"Legende", "Maßstab", "Nordpfeil"};
        String[] extraKeys = {"alt shift L", "alt shift M", "alt shift N"};
        for (StudioSettings.Extra e : StudioSettings.Extra.values()) {
            add("extra." + e.name().toLowerCase(Locale.ROOT), extras, extraNames[e.ordinal()], extraKeys[e.ordinal()], () -> {
                studio.settings.setShown(e, !studio.settings.isShown(e));
                studio.repaintViews();
                window.display.sync();
            }).schalter(() -> studio.settings.isShown(e));
        }
        add("view.overlay", extras, "Angaben zum 3D-Bild", "ctrl shift I", () -> canvas.setShowOverlay(!canvas.isShowOverlay())).schalter(canvas::isShowOverlay);
        String areas = "Ansicht/Bereiche";
        add("dock.left", areas, "Ebenen", "F4", window.left::klappe).schalter(window.left::offen);
        add("dock.right", areas, "Darstellung", "F2", window.right::klappe).schalter(window.right::offen);
        add("dock.bottom", areas, "Meldungen", "F3", window.bottom::klappe).schalter(window.bottom::offen);
        add("view.pure", areas, "Nur das Bild", "F11", window::togglePure).schalter(window::isPure);
        for (Thema t : Thema.values()) {
            add("theme." + t.schluessel(), "Ansicht/Aussehen", t.name, "alt " + (8 + t.ordinal()), t::anwenden).schalter(() -> Thema.aktuell() == t);
        }
        add("palette", "Ansicht", "Befehl suchen …", "ctrl K", window::showPalette).hilfe("Alle Befehle und Paletten nach Namen finden");
    }

    private void heights() {
        String menu = "Ansicht/Überhöhung";
        Stage stage = studio.stage;
        BooleanSupplier relief = () -> visible.getAsBoolean() && !stage.isFlat();
        BooleanSupplier scaled = () -> relief.getAsBoolean() && stage.isScaled();
        add("height.true", menu, "Maßstäblich", "ctrl M", () -> stage.setExaggeration(1)).wenn(scaled);
        add("height.suggest", menu, "Passend zum Gelände", "ctrl shift M", () -> stage.setExaggeration(stage.getSuggestedExaggeration())).wenn(relief);
        add("height.more", menu, "Stärker", "alt PLUS", () -> stage.setExaggeration(round(stage.getExaggeration() * 1.25f))).wenn(relief);
        add("height.less", menu, "Schwächer", "alt MINUS", () -> stage.setExaggeration(round(stage.getExaggeration() / 1.25f))).wenn(relief);
        add("colour.common", "Ansicht", "Gemeinsame Farbskala", "ctrl shift G", () -> stage.setCommonRange(!stage.isCommonRange()))
                .schalter(stage::isCommonRange).hilfe("Gleiche Höhen haben in allen sichtbaren Ebenen dieselbe Farbe");
    }

    /** Zwei gültige Stellen; nahe 1 rastet der Faktor bei „maßstäblich“ ein. */
    private static float round(float f) {
        if (f > 0.93f && f < 1.07f) {
            return 1;
        }
        double unit = Math.pow(10, Math.floor(Math.log10(f)) - 1);
        return (float) (Math.round(f / unit) * unit);
    }

    private void light() {
        String menu = "Ansicht/Licht";
        Stage s = studio.stage;
        BooleanSupplier on = s::isLight;
        add("light.on", menu, "Schummerung", "ctrl J", () -> light(!s.isLight(), 0, 0)).schalter(on);
        add("light.left", menu, "Licht gegen den Uhrzeigersinn drehen", "alt shift LEFT", () -> light(true, -15, 0)).wenn(on);
        add("light.right", menu, "Licht im Uhrzeigersinn drehen", "alt shift RIGHT", () -> light(true, 15, 0)).wenn(on);
        add("light.up", menu, "Licht höher", "alt shift UP", () -> light(true, 0, 5)).wenn(on);
        add("light.down", menu, "Licht tiefer", "alt shift DOWN", () -> light(true, 0, -5)).wenn(on);
    }

    private void light(boolean on, float turn, float lift) {
        Stage s = studio.stage;
        s.setLight(on, s.getAzimuth() + turn, s.getAltitude() + lift);
        window.display.sync();
    }

    // ------------------------------------------------------------------ Auswertung

    private void analysis() {
        String menu = "Auswertung";
        BooleanSupplier can = () -> Studio.canAnalyse(active());
        Analysis.Kind[] kinds = Analysis.Kind.values();
        String[] keys = {"alt shift H", "alt shift R", "alt shift S", "alt shift U", "alt shift I", "alt shift K"};
        String[] hints = {"Wie steil das Gelände ist", "Wohin die Hänge abfallen", "Licht und Schatten als eigenes Bild", "Wie stark die Höhen von Zelle zu Zelle wechseln",
            "Rücken und Rinnen: Höhe über dem Mittel der Nachbarn", "Wo das Gelände gewölbt und wo es hohl ist"};
        for (Analysis.Kind k : kinds) {
            add("analysis." + k.name().toLowerCase(Locale.ROOT), menu, k.toString(), keys[k.ordinal()], () -> studio.analyse(k)).wenn(can).hilfe(hints[k.ordinal()]);
        }
        add("analysis.contours", menu, "Höhenlinien", "alt shift C", studio::contours).wenn(can).hilfe("Linien gleicher Höhe als eigene Ebene");
        add("analysis.statistics", menu, "Statistik und Histogramm …", "alt shift T", window::showStatistics).wenn(ready)
                .hilfe("Kennzahlen und Verteilung der Werte über alle Zellen");

        String tune = "Auswertung/Anpassen";
        BooleanSupplier made = () -> ready.getAsBoolean() && active().getAnalysis() != null;
        add("analysis.variant", tune, "Nächstes Maß", "alt shift V", () -> analysis(a -> {
            List<Analysis.Variant> all = a.kind().variants();
            return a.withVariant(all.get((all.indexOf(a.variant()) + 1) % all.size()));
        })).wenn(() -> made.getAsBoolean() && active().getAnalysis().kind().variants().size() > 1).hilfe("Etwa Grad oder Prozent, Spannweite oder TRI");
        add("analysis.gradient", tune, "Verfahren wechseln", "alt shift W", () -> analysis(a -> a.withGradient(
                Analysis.Gradient.values()[(a.gradient().ordinal() + 1) % Analysis.Gradient.values().length])))
                .wenn(() -> made.getAsBoolean() && active().getAnalysis().kind().usesGradient()).hilfe("Neigung nach Horn oder nach Zevenbergen und Thorne");
        add("analysis.light", tune, "Licht der Ansicht übernehmen", "alt shift J", () -> analysis(a -> a.withLight(Math.round(studio.stage.getAzimuth()),
                Math.round(studio.stage.getAltitude()))))
                .wenn(() -> made.getAsBoolean() && active().getAnalysis().kind() == Analysis.Kind.HILLSHADE);
        BooleanSupplier lines = () -> ready.getAsBoolean() && active().isLines();
        add("lines.denser", tune, "Höhenlinien dichter", "alt shift COMMA", () -> interval(-1)).wenn(lines);
        add("lines.wider", tune, "Höhenlinien weiter auseinander", "alt shift PERIOD", () -> interval(1)).wenn(lines);
        add("lines.auto", tune, "Abstand der Höhenlinien automatisch", "alt shift A", () -> lines(l -> l.withInterval(0))).wenn(lines);
        add("lines.ink", tune, "Nächste Linienfarbe", "alt shift F", () -> lines(l -> l.withInk(Style.Ink.values()[(l.ink().ordinal() + 1) % Style.Ink.values().length])))
                .wenn(lines);
        add("lines.labels", tune, "Höhenlinien beschriften", "alt shift B", () -> lines(l -> l.withLabels(!l.labels()))).wenn(lines)
                .schalter(() -> lines.getAsBoolean() && active().getStyle().lines().labels());
    }

    private void analysis(UnaryOperator<Analysis> change) {
        studio.loader.setAnalysis(active(), change.apply(active().getAnalysis()));
    }

    private void lines(UnaryOperator<Style.Lines> change) {
        style(s -> s.withLines(change.apply(s.lines())));
    }

    /** Der nächste runde Abstand. */
    private void interval(int direction) {
        double now = studio.stage.getColouring(active()).getContour().step();
        lines(l -> l.withInterval((float) (direction > 0 ? RoundStep.atLeast(now * 1.0001) : RoundStep.below(now))));
    }

    // ------------------------------------------------------------------ Werkzeuge, Hilfe

    private void tools() {
        String measure = "Werkzeuge/Messen";
        Sketch.Kind[] kinds = Sketch.Kind.values();
        String[] keys = {"alt shift D", "alt shift G", "alt shift Q"};
        String[] hints = {"Länge eines Weges auf dem Erdellipsoid", "Fläche und Umfang eines Umrisses", "Fläche und Seiten eines Rechtecks"};
        for (Sketch.Kind k : kinds) {
            add("measure." + k.name().toLowerCase(Locale.ROOT), measure, k + " messen", keys[k.ordinal()], () -> {
                studio.measure(k, null);
                window.focusView();
            }).wenn(visible).schalter(() -> studio.drawing.isActive() && studio.drawing.getKind() == k).hilfe(hints[k.ordinal()]);
        }
        add("measure.undo", measure, "Letzten Punkt zurücknehmen", "BACK_SPACE", studio.drawing::undo).wenn(studio.drawing::canUndo);
        add("measure.finish", measure, "Messung abschließen", "ENTER", studio.drawing::finish).wenn(studio.drawing::canFinish);
        add("measure.copy", measure, "Messung kopieren", "alt shift Y", window::copyMeasurement).wenn(() -> studio.finished(false) != null || studio.finished(true) != null)
                .hilfe("Maße und Eckpunkte als Text");
        add("measure.clear", measure, "Messung entfernen", "ESCAPE", studio.drawing::clear).wenn(() -> studio.drawing.isActive() || studio.drawing.getSketch() != null);
        BooleanSupplier values = () -> visible.getAsBoolean() && Studio.canAnalyse(active());
        add("tool.profile", "Werkzeuge", "Höhenprofil …", "alt shift P", window::showProfile).wenn(values).hilfe("Werte entlang einer Strecke, auch zweier Ebenen im Vergleich");
        add("tool.volume", "Werkzeuge", "Volumen …", "alt shift O", window::showVolume).wenn(values).hilfe("Rauminhalt über und unter einer Höhe, einer Ebene oder einem anderen Gelände");
        add("tool.crop", "Werkzeuge", "Zuschneiden", "alt shift X", () -> {
            studio.crop();
            window.focusView();
        }).wenn(() -> visible.getAsBoolean() && ready.getAsBoolean()).hilfe("Auf die gemessene Fläche; ohne eine wird zuerst ein Rechteck aufgezogen");
        add("tool.resample", "Werkzeuge", "Umprojizieren und Auflösung ändern …", "alt shift Z", window::showResampling).wenn(ready)
                .hilfe("In ein anderes Koordinatensystem oder auf andere Zellen bringen");
        add("tool.calculator", "Werkzeuge", "Rasterrechner …", "alt shift E", window::showCalculator)
                .wenn(() -> studio.layers.getLayers().stream().anyMatch(l -> l.isReady())).hilfe("Mit einer Formel aus mehreren Ebenen eine neue rechnen");
        add("tool.coordinates", "Werkzeuge", "Koordinaten …", "ctrl G", window::showCoordinates)
                .wenn(() -> ready.getAsBoolean() && active().getRaster().getMetadata().getLocation().isConvertible())
                .hilfe("Ecken umrechnen, einen Punkt nachschlagen und im Bild zeigen");
        add("tool.copyCoordinate", "Werkzeuge", "Koordinate unter der Maus kopieren", "ctrl C", window::copyCoordinate);
        add("tool.coordinateStyle", "Werkzeuge", "Schreibweise der Koordinate wechseln", "ctrl shift K", window::nextCoordinateStyle);
        add("tool.clearMarker", "Werkzeuge", "Markierung entfernen", "ctrl shift D", studio::clearMarker).wenn(studio::hasMarker);
        add("tool.stop", "Werkzeuge", "Lesen anhalten", "ctrl PERIOD", () -> studio.loader.stop()).wenn(studio.loader::isReading)
                .hilfe("Große Dateien bleiben mit der Vorschau benutzbar; „Neu laden“ liest sie ganz");
        add("help.help", "Hilfe", "Hilfe …", "F1", window::showHelp).hilfe("Alle Kapitel mit Suche, auch ohne Internet");
        add("help.keys", "Hilfe", "Tasten und Maus …", "shift F1", window::showKeys).hilfe("Maus und alle Befehle mit ihren Tasten");
        add("help.about", "Hilfe", "Über " + AppInfo.name() + " …", "ctrl F1", window::showAbout).hilfe("Version, Urheber, Quellen und Umgebung");
    }
}
