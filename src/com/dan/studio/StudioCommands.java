package com.dan.studio;

import java.io.File;
import java.util.List;
import java.util.function.BooleanSupplier;

import com.dan.f3dterrain.F3DTerrainCanvas;
import com.dan.layer.Layer;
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

    private StudioCommands(StudioWindow window) {
        this.window = window;
        studio = window.studio;
        canvas = studio.canvas;
        any = () -> active() != null;
        ready = () -> active() != null && active().isReady();
        visible = () -> canvas.getScene() != null;
    }

    static Befehle create(StudioWindow window) {
        StudioCommands c = new StudioCommands(window);
        c.file();
        c.layer();
        c.view();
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
        add("oracle.load", "Datei/Oracle", "GeoRaster laden …", "ctrl L", () -> window.oracle.load());
        add("oracle.save", "Datei/Oracle", "Ebene als GeoRaster speichern …", "ctrl shift L", () -> window.oracle.save(active()))
                .wenn(() -> ready.getAsBoolean() && active().getFile() != null);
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
        add("view.fitLayer", "Ebene", "Auf Ebene zoomen", "shift HOME", () -> studio.scene.zoomTo(active()))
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
        add("layer.info", "Ebene", "Dateiauskunft …", "ctrl I", window::showInfo).wenn(() -> ready.getAsBoolean() && active().getFile() != null);
        add("layer.rename", "Ebene", "Umbenennen", "ctrl R", window::renameLayer).wenn(any);
        add("layer.duplicate", "Ebene", "Duplizieren", "ctrl D", () -> studio.duplicate(active())).wenn(any)
                .hilfe("Dieselbe Datei noch einmal, etwa für ein anderes Band");
        add("layer.reload", "Ebene", "Neu laden", "F5", () -> studio.loader.load(active())).wenn(any);
        add("layer.relink", "Ebene", "Andere Datei zuordnen …", "ctrl shift F", window::relink).wenn(any).hilfe("Name, Platz und Palette bleiben");
        add("layer.remove", "Ebene", "Entfernen", "DELETE", () -> studio.layers.remove(active())).wenn(any).hilfe("Die Datei bleibt unverändert");
    }

    private void move(int step) {
        studio.layers.move(active(), studio.layers.getLayers().indexOf(active()) + step);
    }

    // ------------------------------------------------------------------ Ansicht

    private void view() {
        add("view.fit", "Ansicht", "Alles zeigen", "HOME", canvas::fitView).wenn(visible);
        String dir = "Ansicht/Blickrichtung";
        add("view.top", dir, "Karte: senkrecht von oben, Norden oben", "F6", () -> canvas.look(0, 0)).wenn(visible);
        add("view.oblique", dir, "Schräg von Südwesten", "F7", () -> canvas.look(45, 35)).wenn(visible);
        String[] names = {"Nach Norden", "Nach Osten", "Nach Süden", "Nach Westen"};
        for (int i = 0; i < 4; i++) {
            float yaw = new float[] {0, 90, 180, 270}[i];
            add("view.yaw" + i, dir, names[i], "alt " + (i + 1), () -> canvas.setYaw(yaw)).wenn(visible);
        }
        String move = "Ansicht/Bewegen";
        add("view.in", move, "Näher heran", "ctrl PLUS", canvas::zoomIn).wenn(visible);
        add("view.out", move, "Weiter weg", "ctrl MINUS", canvas::zoomOut).wenn(visible);
        String[] keys = {"LEFT", "RIGHT", "UP", "DOWN"};
        String[] turn = {"Nach links drehen", "Nach rechts drehen", "Flacher blicken", "Steiler blicken"};
        String[] pan = {"Nach links rücken", "Nach rechts rücken", "Nach oben rücken", "Nach unten rücken"};
        int[][] step = {{-1, 0}, {1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < 4; i++) {
            int[] s = step[i];
            add("view.turn" + i, move, turn[i], "ctrl " + keys[i], () -> canvas.arrow(false, s[0], s[1])).wenn(visible);
        }
        for (int i = 0; i < 4; i++) {
            int[] s = step[i];
            add("view.pan" + i, move, pan[i], "ctrl shift " + keys[i], () -> canvas.arrow(true, s[0], s[1])).wenn(visible);
        }
        heights();
        light();
        add("view.overlay", "Ansicht", "Angaben im Bild", "ctrl shift I", () -> canvas.setShowOverlay(!canvas.isShowOverlay())).schalter(canvas::isShowOverlay);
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
        BooleanSupplier scaled = () -> visible.getAsBoolean() && studio.scene.isScaled();
        add("height.true", menu, "Maßstäblich", "ctrl M", () -> studio.scene.setExaggeration(1)).wenn(scaled);
        add("height.suggest", menu, "Passend zum Gelände", "ctrl shift M", () -> studio.scene.setExaggeration(studio.scene.getSuggestedExaggeration())).wenn(visible);
        add("height.more", menu, "Stärker", "alt PLUS", () -> studio.scene.setExaggeration(round(studio.scene.getExaggeration() * 1.25f))).wenn(visible);
        add("height.less", menu, "Schwächer", "alt MINUS", () -> studio.scene.setExaggeration(round(studio.scene.getExaggeration() / 1.25f))).wenn(visible);
        add("colour.common", "Ansicht", "Gemeinsame Farbskala", "ctrl shift G", () -> studio.scene.setCommonRange(!studio.scene.isCommonRange()))
                .schalter(studio.scene::isCommonRange).hilfe("Gleiche Höhen haben in allen sichtbaren Ebenen dieselbe Farbe");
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
        var r = canvas.getRenderer();
        add("light.on", menu, "Schummerung", "ctrl J", () -> light(() -> r.setHillshadeEnabled(!r.isHillshadeEnabled()))).schalter(r::isHillshadeEnabled);
        add("light.left", menu, "Licht gegen den Uhrzeigersinn drehen", "alt shift LEFT", () -> light(() -> r.setHillshadeAzimuth((r.getHillshadeAzimuth() + 345) % 360)))
                .wenn(r::isHillshadeEnabled);
        add("light.right", menu, "Licht im Uhrzeigersinn drehen", "alt shift RIGHT", () -> light(() -> r.setHillshadeAzimuth((r.getHillshadeAzimuth() + 15) % 360)))
                .wenn(r::isHillshadeEnabled);
        add("light.up", menu, "Licht höher", "alt shift UP", () -> light(() -> r.setHillshadeAltitude(Math.min(90, r.getHillshadeAltitude() + 5))))
                .wenn(r::isHillshadeEnabled);
        add("light.down", menu, "Licht tiefer", "alt shift DOWN", () -> light(() -> r.setHillshadeAltitude(Math.max(0, r.getHillshadeAltitude() - 5))))
                .wenn(r::isHillshadeEnabled);
    }

    private void light(Runnable change) {
        change.run();
        canvas.markDirty();
        window.display.sync();
    }

    // ------------------------------------------------------------------ Werkzeuge, Hilfe

    private void tools() {
        add("tool.coordinates", "Werkzeuge", "Koordinaten …", "ctrl G", window::showCoordinates)
                .wenn(() -> ready.getAsBoolean() && active().getRaster().getMetadata().getLocation().isConvertible())
                .hilfe("Ecken umrechnen, einen Punkt nachschlagen und im Gelände zeigen");
        add("tool.copyCoordinate", "Werkzeuge", "Koordinate unter der Maus kopieren", "ctrl C", window::copyCoordinate);
        add("tool.coordinateStyle", "Werkzeuge", "Schreibweise der Koordinate wechseln", "ctrl shift K", window::nextCoordinateStyle);
        add("tool.clearMarker", "Werkzeuge", "Markierung entfernen", "ctrl shift D", canvas::clearMarker).wenn(canvas::hasMarker);
        add("tool.stop", "Werkzeuge", "Lesen anhalten", "ctrl PERIOD", () -> studio.loader.stop()).wenn(studio.loader::isReading)
                .hilfe("Große Dateien bleiben mit der Vorschau benutzbar; „Neu laden“ liest sie ganz");
        add("help.keys", "Hilfe", "Tasten und Maus", "F1", window::showKeys);
    }
}
