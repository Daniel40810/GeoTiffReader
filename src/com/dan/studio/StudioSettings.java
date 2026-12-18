package com.dan.studio;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import com.dan.steuerhaus.Einstellungen;

/**
 * Was sich das Programm zwischen zwei Starts merkt. Unter Windows liegt es in
 * {@code %APPDATA%\GeoTiffStudio}, sonst in {@code ~/.geotiffstudio}.
 */
public final class StudioSettings {

    /** Was beim Start erscheint. */
    public enum Start {
        SESSION("Letzte Sitzung"), SAMPLE("Beispielraster"), EMPTY("Leeres Fenster");

        private final String label;

        Start(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    /** Wie die Koordinate unter der Maus geschrieben wird. */
    public enum Coordinates {
        FILE("System der Datei"), DEGREES("Länge und Breite in Grad"), DMS("Länge und Breite in Grad, Minuten, Sekunden");

        private final String label;

        Coordinates(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    /** Was über Karte und Gelände eingeblendet werden kann. */
    enum Extra { LEGEND, SCALE, NORTH }

    static final int RECENT = 9;

    private final File folder;
    private final Einstellungen values;

    public StudioSettings() {
        this(defaultFolder());
    }

    StudioSettings(File folder) {
        this.folder = folder;
        values = new Einstellungen(new File(folder, "einstellungen.properties"));
    }

    private static File defaultFolder() {
        String own = System.getProperty("geotiffstudio.home");
        String appData = System.getenv("APPDATA");
        return own != null ? new File(own) : appData != null ? new File(appData, "GeoTiffStudio")
                : new File(System.getProperty("user.home"), ".geotiffstudio");
    }

    File getFolder() { return folder; }

    /** Die Ebenen der letzten Sitzung, im Format einer Projektdatei. */
    File getSessionFile() { return new File(folder, "sitzung." + Project.EXTENSION); }

    Einstellungen raw() { return values; }

    boolean save() { return values.speichern(); }

    // ------------------------------------------------------------------ Vorlieben

    private static <E extends Enum<E>> E choice(Class<E> type, String text, E otherwise) {
        for (E e : type.getEnumConstants()) {
            if (e.name().equalsIgnoreCase(text)) {
                return e;
            }
        }
        return otherwise;
    }

    Start getStart() { return choice(Start.class, values.text("start", ""), Start.SESSION); }

    void setStart(Start s) { values.setze("start", s.name()); }

    Coordinates getCoordinates() { return choice(Coordinates.class, values.text("koordinaten", ""), Coordinates.FILE); }

    void setCoordinates(Coordinates c) { values.setze("koordinaten", c.name()); }

    /** Palette für neu geöffnete Dateien. */
    String getPalette() { return values.text("palette", com.dan.raster.TerrainDevConfig.DEFAULT_PALETTE_NAME); }

    void setPalette(String name) { values.setze("palette", name); }

    boolean isShown(Extra e) { return values.wahr("einblendung." + e.name().toLowerCase(java.util.Locale.ROOT), true); }

    void setShown(Extra e, boolean on) { values.setze("einblendung." + e.name().toLowerCase(java.util.Locale.ROOT), on); }

    /** Karte, Gelände oder beides. */
    ViewPane.Mode getMode() { return choice(ViewPane.Mode.class, values.text("ansicht", ""), ViewPane.Mode.BOTH); }

    void setMode(ViewPane.Mode m) { values.setze("ansicht", m.name()); }

    /** Ordner mit {@code gdal_translate}, leer = selbst suchen. */
    /** Zuletzt gewählte Einstellung eines Exports. */
    String getExport(String key, String fallback) { return values.text("export." + key, fallback); }

    void setExport(String key, String value) { values.setze("export." + key, value); }

    String getGdalFolder() { return values.text("gdal", ""); }

    void setGdalFolder(String path) { values.setze("gdal", path.isBlank() ? null : path.strip()); }

    /** Ordner, in dem zuletzt eine Datei geöffnet oder gespeichert wurde, oder {@code null}. */
    File getLastFolder() {
        File f = new File(values.text("ordner", ""));
        return f.isDirectory() ? f : null;
    }

    void setLastFolder(File f) {
        if (f != null) {
            values.setze("ordner", f.getPath());
        }
    }

    // ------------------------------------------------------------------ Zuletzt geöffnet

    /** Raster und Projekte, das jüngste zuerst. */
    List<File> getRecent() {
        List<File> out = new ArrayList<>();
        for (int i = 1; i <= RECENT; i++) {
            if (values.hat("zuletzt." + i)) {
                out.add(new File(values.text("zuletzt." + i, "")));
            }
        }
        return out;
    }

    void addRecent(File file) {
        List<File> list = getRecent();
        File f = file.getAbsoluteFile();
        list.remove(f);
        list.add(0, f);
        setRecent(list);
    }

    void clearRecent() {
        setRecent(List.of());
    }

    private void setRecent(List<File> list) {
        for (int i = 1; i <= RECENT; i++) {
            values.setze("zuletzt." + i, i <= list.size() ? list.get(i - 1).getPath() : null);
        }
    }
}
