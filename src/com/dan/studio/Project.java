package com.dan.studio;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import com.dan.layer.Layer;

/**
 * Ein Projekt, wie es in der Datei steht: Ebenen, Ansicht und Licht. Die Datei
 * ist lesbarer Text in UTF-8. Pfade stehen darin, wenn es geht, relativ zur
 * Projektdatei; so lässt sich ein Ordner mit Projekt und Rastern verschieben.
 *
 * @param layers die oberste zuerst
 * @param active Nummer der ausgewählten Ebene, ab 0, oder −1
 * @param view   {@code null}: alles zeigen
 */
public record Project(List<Entry> layers, int active, View view, Light light) {

    /** Endung der Projektdateien. */
    public static final String EXTENSION = "gtstudio";
    private static final int VERSION = 1;

    public record Entry(Layer.Source source, int band, String palette, String name, boolean visible) { }

    /** @param reference Nummer der Ebene, in deren Koordinatensystem der Blickpunkt steht */
    public record View(int reference, float yaw, float pitch, double x, double y, double metres, double across, float exaggeration) { }

    public record Light(boolean hillshade, int azimuth, int altitude, boolean commonRange) {
        public static final Light DEFAULT = new Light(true, 315, 45, true);
    }

    public static Project empty() {
        return new Project(List.of(), -1, null, Light.DEFAULT);
    }

    // ------------------------------------------------------------------ Schreiben

    public void write(Path file) throws IOException {
        Path target = file.toAbsolutePath();
        Files.createDirectories(target.getParent());
        // Erst daneben schreiben: Geht dabei etwas schief, bleibt die bisherige Fassung erhalten
        Path next = target.resolveSibling(target.getFileName() + ".neu");
        try (BufferedWriter w = Files.newBufferedWriter(next, StandardCharsets.UTF_8)) {
            w.write(toText(target.getParent()));
        }
        Files.move(next, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** @param folder Ordner, auf den sich Pfade beziehen, oder {@code null} für absolute */
    String toText(Path folder) {
        StringBuilder sb = new StringBuilder("# GeoTIFF Studio, Projekt\n");
        put(sb, "version", VERSION);
        put(sb, "ebenen", layers.size());
        put(sb, "ausgewaehlt", active + 1);
        for (int i = 0; i < layers.size(); i++) {
            Entry e = layers.get(i);
            String k = "ebene." + (i + 1) + ".";
            sb.append('\n');
            put(sb, k + "name", e.name);
            switch (e.source.kind()) {
                case FILE -> {
                    String near = relative(folder, e.source.file());
                    if (near != null) {
                        put(sb, k + "datei", near);
                    }
                    put(sb, k + "pfad", e.source.file().getPath());
                }
                case BUNDLED -> put(sb, k + "quelle", "beispiel");
                case ORACLE -> {
                    put(sb, k + "quelle", "oracle");
                    put(sb, k + "nummer", e.source.id());
                }
            }
            put(sb, k + "band", e.band + 1);
            put(sb, k + "palette", e.palette);
            put(sb, k + "sichtbar", e.visible ? "ja" : "nein");
        }
        if (view != null) {
            sb.append('\n');
            put(sb, "ansicht.bezug", view.reference + 1);
            put(sb, "ansicht.drehung", view.yaw);
            put(sb, "ansicht.neigung", view.pitch);
            put(sb, "ansicht.x", view.x);
            put(sb, "ansicht.y", view.y);
            put(sb, "ansicht.hoehe", view.metres);
            put(sb, "ansicht.breite", view.across);
            put(sb, "ansicht.ueberhoehung", view.exaggeration);
        }
        sb.append('\n');
        put(sb, "licht.schummerung", light.hillshade ? "ja" : "nein");
        put(sb, "licht.richtung", light.azimuth);
        put(sb, "licht.hoehe", light.altitude);
        put(sb, "farbskala.gemeinsam", light.commonRange ? "ja" : "nein");
        return sb.toString();
    }

    /** Der Teil, dessen Änderung eine Rückfrage beim Schließen wert ist; die Ansicht gehört nicht dazu. */
    String content() {
        return new Project(layers, -1, null, light).toText(null);
    }

    private static void put(StringBuilder sb, String key, Object value) {
        String v = String.valueOf(value).replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "");
        sb.append(key).append('=').append(v.startsWith(" ") ? "\\" : "").append(v).append('\n');
    }

    private static String relative(Path folder, File file) {
        if (folder == null) {
            return null;
        }
        try {
            return folder.relativize(file.toPath()).toString().replace('\\', '/');
        } catch (IllegalArgumentException ex) {
            return null; // auf einem anderen Laufwerk
        }
    }

    // ------------------------------------------------------------------ Lesen

    /** @throws IOException mit einem verständlichen Grund, wenn es keine Projektdatei ist */
    public static Project read(Path file) throws IOException {
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (java.nio.charset.CharacterCodingException ex) {
            throw new IOException("Das ist keine Projektdatei: " + file.getFileName(), ex);
        }
        return parse(text, file.toAbsolutePath().getParent());
    }

    static Project parse(String text, Path folder) throws IOException {
        Properties p = new Properties();
        try (Reader r = new StringReader(text)) {
            p.load(r);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Die Projektdatei ist beschädigt: " + ex.getMessage(), ex);
        }
        int version = whole(p, "version", 0);
        if (version < 1) {
            throw new IOException("Das ist keine Projektdatei von GeoTIFF Studio");
        }
        if (version > VERSION) {
            throw new IOException("Das Projekt stammt aus einer neueren Fassung des Programms");
        }
        List<Entry> layers = new ArrayList<>();
        int n = Math.min(whole(p, "ebenen", 0), p.size()); // jede Ebene hat wenigstens einen Eintrag
        for (int i = 1; i <= n; i++) {
            String k = "ebene." + i + ".";
            Layer.Source s = source(p, k, folder);
            if (s != null) {
                String name = p.getProperty(k + "name", s.title());
                layers.add(new Entry(s, Math.max(0, whole(p, k + "band", 1) - 1), p.getProperty(k + "palette", ""), name, yes(p, k + "sichtbar", true)));
            }
        }
        View view = p.containsKey("ansicht.drehung") ? new View(whole(p, "ansicht.bezug", 1) - 1, (float) number(p, "ansicht.drehung", 45),
                (float) number(p, "ansicht.neigung", 35), number(p, "ansicht.x", 0), number(p, "ansicht.y", 0), number(p, "ansicht.hoehe", Double.NaN),
                number(p, "ansicht.breite", 0), (float) Math.max(1e-6, Math.min(1e6, number(p, "ansicht.ueberhoehung", 1)))) : null;
        Light light = new Light(yes(p, "licht.schummerung", true), Math.floorMod(whole(p, "licht.richtung", 315), 360),
                Math.max(0, Math.min(90, whole(p, "licht.hoehe", 45))),
                yes(p, "farbskala.gemeinsam", true));
        int active = whole(p, "ausgewaehlt", 1) - 1;
        return new Project(layers, active < layers.size() ? active : layers.size() - 1, view, light);
    }

    private static File beside(Path folder, String near) {
        try {
            return folder.resolve(near).normalize().toFile();
        } catch (InvalidPathException ex) {
            return new File(folder.toFile(), near); // unzulässiges Zeichen, unter Windows etwa „:“; die Ebene meldet die Datei dann als fehlend
        }
    }

    /** Zuerst neben der Projektdatei suchen, dann am alten Ort. */
    private static Layer.Source source(Properties p, String k, Path folder) {
        switch (p.getProperty(k + "quelle", "")) {
            case "beispiel" -> {
                return Layer.Source.bundled();
            }
            case "oracle" -> {
                return Layer.Source.oracle(p.getProperty(k + "nummer", ""));
            }
            default -> { }
        }
        String near = p.getProperty(k + "datei");
        String far = p.getProperty(k + "pfad");
        File beside = near == null || folder == null ? null : beside(folder, near);
        if (beside != null && (far == null || beside.isFile())) {
            return Layer.Source.of(beside);
        }
        return far == null ? null : Layer.Source.of(new File(far));
    }

    private static double number(Properties p, String key, double otherwise) {
        try {
            double v = p.containsKey(key) ? Double.parseDouble(p.getProperty(key).trim()) : otherwise;
            return Double.isFinite(v) ? v : otherwise;
        } catch (NumberFormatException ex) {
            return otherwise;
        }
    }

    private static int whole(Properties p, String key, int otherwise) {
        return (int) number(p, key, otherwise);
    }

    private static boolean yes(Properties p, String key, boolean otherwise) {
        String v = p.getProperty(key);
        return v == null ? otherwise : v.trim().equals("ja");
    }
}
