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
import java.util.Map;
import java.util.Properties;

import com.dan.layer.Layer;
import com.dan.layer.Style;
import com.dan.raster.Analysis;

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
    /** Fassung 2 kennt Auswertungen und Höhenlinien. Ohne sie bleibt es bei 1, dann öffnet auch ein älteres Programm die Datei. */
    private static final int VERSION = 2;

    /**
     * @param palette leer: die für neue Dateien übliche
     * @param style    {@code null}: wie die Datei es nahelegt
     * @param analysis was aus dem Band gerechnet wird, oder {@code null}
     */
    public record Entry(Layer.Source source, int band, String palette, String name, boolean visible, Style style, Analysis analysis) {

        public Entry(Layer.Source source, int band, String palette, String name, boolean visible, Style style) {
            this(source, band, palette, name, visible, style, null);
        }

        private boolean isNew() {
            return analysis != null || style != null && (style.mode() == Style.Mode.LINES || !style.lines().equals(Style.Lines.PLAIN));
        }
    }

    /**
     * @param reference Nummer der Ebene, in deren Koordinatensystem der Blickpunkt steht
     * @param whole     alles war zu sehen, auch wenn das Fenster beim Öffnen anders groß ist
     */
    public record View(int reference, float yaw, float pitch, double x, double y, double metres, double across, float exaggeration, boolean whole) { }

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
        put(sb, "version", layers.stream().anyMatch(Entry::isNew) ? VERSION : 1);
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
            if (e.analysis != null) {
                analysis(sb, k, e.analysis);
            }
            if (e.style != null) {
                style(sb, k, e.style);
            }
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
            put(sb, "ansicht.alles", view.whole ? "ja" : "nein");
        }
        sb.append('\n');
        put(sb, "licht.schummerung", light.hillshade ? "ja" : "nein");
        put(sb, "licht.richtung", light.azimuth);
        put(sb, "licht.hoehe", light.altitude);
        put(sb, "farbskala.gemeinsam", light.commonRange ? "ja" : "nein");
        return sb.toString();
    }

    private static void analysis(StringBuilder sb, String k, Analysis a) {
        put(sb, k + "auswertung", word(a.kind()));
        put(sb, k + "mass", word(a.variant()));
        if (a.kind().usesGradient()) {
            put(sb, k + "verfahren", word(a.gradient()));
        }
        if (a.kind() == Analysis.Kind.HILLSHADE) {
            put(sb, k + "licht.richtung", a.azimuth());
            put(sb, k + "licht.hoehe", a.altitude());
            put(sb, k + "ueberhoehung", a.factor());
        }
    }

    private static Analysis analysis(Properties p, String k) {
        Analysis.Kind kind = named(Analysis.Kind.class, p.getProperty(k + "auswertung"), null);
        if (kind == null) {
            return null;
        }
        Analysis d = Analysis.of(kind);
        return new Analysis(kind, named(Analysis.Variant.class, p.getProperty(k + "mass"), d.variant()), named(Analysis.Gradient.class, p.getProperty(k + "verfahren"), d.gradient()),
                whole(p, k + "licht.richtung", d.azimuth()), whole(p, k + "licht.hoehe", d.altitude()), (float) number(p, k + "ueberhoehung", 1));
    }

    private static void lines(StringBuilder sb, String k, Style.Lines l) {
        put(sb, k + "linien.abstand", l.interval());
        put(sb, k + "linien.farbe", word(l.ink()));
        put(sb, k + "linien.staerke", l.width());
        put(sb, k + "linien.zahlen", l.labels() ? "ja" : "nein");
    }

    private static Style.Lines lines(Properties p, String k) {
        Style.Lines d = Style.Lines.PLAIN;
        return new Style.Lines((float) number(p, k + "linien.abstand", d.interval()), named(Style.Ink.class, p.getProperty(k + "linien.farbe"), d.ink()),
                (float) number(p, k + "linien.staerke", d.width()), yes(p, k + "linien.zahlen", d.labels()));
    }

    /** Geschrieben wird nur, was für die gewählte Darstellung von Belang oder verändert ist. */
    private static void style(StringBuilder sb, String k, Style s) {
        Style d = Style.PLAIN;
        put(sb, k + "darstellung", word(s.mode()));
        if (s.mode() == Style.Mode.PICTURE) {
            put(sb, k + "farbbaender", (s.red() + 1) + "," + (s.green() + 1) + "," + (s.blue() + 1));
        }
        if (s.stretch() != d.stretch()) {
            put(sb, k + "wertebereich", word(s.stretch()));
        }
        if (s.low() != d.low() || s.high() != d.high()) {
            put(sb, k + "von", s.low());
            put(sb, k + "bis", s.high());
        }
        if (s.mode() == Style.Mode.CLASSES || s.classes() != d.classes() || s.division() != d.division()) {
            put(sb, k + "klassen", s.classes());
            put(sb, k + "einteilung", word(s.division()));
        }
        if (s.reversed()) {
            put(sb, k + "umgekehrt", "ja");
        }
        if (s.opacity() != 1) {
            put(sb, k + "deckkraft", s.opacity());
        }
        if (s.relief() != null) {
            put(sb, k + "gelaende", s.relief() ? "ja" : "nein");
        }
        if (s.mode() == Style.Mode.LINES || !s.lines().equals(d.lines())) {
            lines(sb, k, s.lines());
        }
    }

    private static Style style(Properties p, String k) {
        Style d = Style.PLAIN;
        Style.Mode mode = named(Style.Mode.class, p.getProperty(k + "darstellung"), null);
        if (mode == null) {
            return null;
        }
        int[] b = d.bands();
        String[] t = p.getProperty(k + "farbbaender", "").split(",");
        for (int i = 0; i < 3 && t.length == 3; i++) {
            try {
                b[i] = Math.max(0, Integer.parseInt(t[i].trim()) - 1);
            } catch (NumberFormatException ex) {
                b[i] = i;
            }
        }
        String relief = p.getProperty(k + "gelaende");
        return new Style(mode, b[0], b[1], b[2], named(Style.Stretch.class, p.getProperty(k + "wertebereich"), d.stretch()), (float) number(p, k + "von", d.low()),
                (float) number(p, k + "bis", d.high()), whole(p, k + "klassen", d.classes()), named(Style.Division.class, p.getProperty(k + "einteilung"), d.division()),
                yes(p, k + "umgekehrt", false), (float) number(p, k + "deckkraft", 1), relief == null ? null : (Boolean) relief.trim().equals("ja"), lines(p, k));
    }

    private static final Map<Enum<?>, String> WORDS = Map.ofEntries(Map.entry(Style.Mode.RAMP, "verlauf"), Map.entry(Style.Mode.CLASSES, "klassen"),
            Map.entry(Style.Mode.PICTURE, "farbbild"), Map.entry(Style.Mode.TABLE, "farbtabelle"), Map.entry(Style.Stretch.AUTO, "automatisch"),
            Map.entry(Style.Stretch.FULL, "alles"), Map.entry(Style.Stretch.CUT, "ohne2prozent"), Map.entry(Style.Stretch.MANUAL, "vonhand"),
            Map.entry(Style.Division.ROUND, "rund"), Map.entry(Style.Division.EQUAL, "gleichbreit"), Map.entry(Style.Division.COUNT, "gleichviele"),
            Map.entry(Style.Division.VALUES, "einzeln"), Map.entry(Style.Mode.LINES, "linien"), Map.entry(Style.Ink.BROWN, "braun"), Map.entry(Style.Ink.BLACK, "schwarz"),
            Map.entry(Style.Ink.WHITE, "weiss"), Map.entry(Style.Ink.PALETTE, "palette"), Map.entry(Analysis.Kind.SLOPE, "neigung"),
            Map.entry(Analysis.Kind.ASPECT, "richtung"), Map.entry(Analysis.Kind.HILLSHADE, "schummerung"), Map.entry(Analysis.Kind.ROUGHNESS, "rauheit"),
            Map.entry(Analysis.Kind.POSITION, "lageindex"), Map.entry(Analysis.Kind.CURVATURE, "kruemmung"), Map.entry(Analysis.Variant.DEGREES, "grad"),
            Map.entry(Analysis.Variant.PERCENT, "prozent"), Map.entry(Analysis.Variant.DIRECTION, "azimut"), Map.entry(Analysis.Variant.SINGLE, "einfach"),
            Map.entry(Analysis.Variant.COMBINED, "mitneigung"), Map.entry(Analysis.Variant.MULTIPLE, "vierlichter"), Map.entry(Analysis.Variant.SOFT, "weich"),
            Map.entry(Analysis.Variant.RANGE, "spannweite"), Map.entry(Analysis.Variant.RILEY, "riley"), Map.entry(Analysis.Variant.WILSON, "wilson"),
            Map.entry(Analysis.Variant.TPI, "tpi"), Map.entry(Analysis.Variant.PROFILE, "fallrichtung"), Map.entry(Analysis.Variant.TANGENT, "quer"),
            Map.entry(Analysis.Variant.MEAN, "mittel"), Map.entry(Analysis.Gradient.HORN, "horn"), Map.entry(Analysis.Gradient.ZEVENBERGEN_THORNE, "zevenbergen"));

    private static String word(Enum<?> e) {
        return WORDS.get(e);
    }

    private static <E extends Enum<E>> E named(Class<E> type, String word, E otherwise) {
        for (E e : type.getEnumConstants()) {
            if (word != null && word(e).equals(word.trim())) {
                return e;
            }
        }
        return otherwise;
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
                layers.add(new Entry(s, Math.max(0, whole(p, k + "band", 1) - 1), p.getProperty(k + "palette", ""), name, yes(p, k + "sichtbar", true), style(p, k), analysis(p, k)));
            }
        }
        View view = p.containsKey("ansicht.drehung") ? new View(whole(p, "ansicht.bezug", 1) - 1, (float) number(p, "ansicht.drehung", 45),
                (float) number(p, "ansicht.neigung", 35), number(p, "ansicht.x", 0), number(p, "ansicht.y", 0), number(p, "ansicht.hoehe", Double.NaN),
                number(p, "ansicht.breite", 0), (float) Math.max(1e-6, Math.min(1e6, number(p, "ansicht.ueberhoehung", 1))), yes(p, "ansicht.alles", false)) : null;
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
