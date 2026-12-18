package com.dan.layer;

import java.io.File;
import java.util.List;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Analysis;
import com.dan.raster.Appearance;
import com.dan.raster.Crop;
import com.dan.raster.Picture;
import com.dan.raster.Raster;
import com.dan.raster.Resampling;
import com.dan.raster.Step;

/**
 * Eine Ebene: ein Band einer Rasterdatei oder was auf einem Rechenweg daraus
 * geworden ist, mit Name, Sichtbarkeit und Farben.
 * Geändert wird sie nur über {@link LayerStack} und {@link LayerLoader}, damit
 * alle Ansichten davon erfahren; gelesen im Oberflächen-Thread.
 */
public final class Layer {

    /** Wo das Raster herkommt. */
    public enum Kind { FILE, BUNDLED, ORACLE, FORMULA }

    /**
     * @param file        die Datei; {@code null}, wenn das Raster woanders herkommt
     * @param id          Kennung des GeoRasters in Oracle ({@link com.dan.georaster.GeoRasterKey#text}), sonst leer
     * @param calculation die Formel mit ihren Rastern, oder {@code null}
     */
    public record Source(Kind kind, File file, String id, Calculation calculation) {

        public static Source of(File file) {
            return new Source(Kind.FILE, file.getAbsoluteFile(), "", null);
        }

        public static Source bundled() {
            return new Source(Kind.BUNDLED, null, "", null);
        }

        /** @param key die Kennung als Text oder, aus alten Projekten, die Nummer in GR_SIMPLE */
        public static Source oracle(String key) {
            return new Source(Kind.ORACLE, null, key, null);
        }

        public static Source oracle(com.dan.georaster.GeoRasterKey key) {
            return oracle(key.text());
        }

        public static Source of(Calculation c) {
            return new Source(Kind.FORMULA, null, "", c);
        }

        private static String oracleTitle(String id) {
            try {
                return com.dan.georaster.GeoRasterKey.parse(id).title();
            } catch (IllegalArgumentException ex) {
                return "GeoRaster " + id;
            }
        }

        /** Name ohne Ordner und Endung. */
        public String title() {
            String n = switch (kind) {
                case FILE -> file.getName();
                case BUNDLED -> com.dan.raster.TerrainDevConfig.DEFAULT_TIFF_RESOURCE;
                case ORACLE -> oracleTitle(id);
                case FORMULA -> calculation.formula().length() > 48 ? calculation.formula().substring(0, 47).strip() + "…" : calculation.formula();
            };
            int dot = n.lastIndexOf('.');
            return dot > 0 && (kind == Kind.FILE || kind == Kind.BUNDLED) ? n.substring(0, dot) : n;
        }
    }

    public enum State { LOADING, READY, FAILED }

    Source source;
    String name;
    int band;
    /** Was der Reihe nach aus dem Band gerechnet wird; leer, wenn es selbst zu sehen ist. Höchstens ein Schritt ist eine Auswertung. */
    List<Step> steps;
    boolean visible = true;
    /** {@code null}, bis die Datei geöffnet ist und ihre eigene Vorgabe gilt. */
    Style style;
    /** Der Stil ist die Vorgabe der Datei, der Benutzer hat nichts geändert. */
    boolean suggested;
    String paletteName;
    PaletteDTO palette = Palettes.builtIn();
    State state = State.LOADING;
    String error = "";
    Raster raster;
    ElevationClipRange range;
    /** Drei Bänder als Farbbild; {@link #raster} ist dann sein rotes Band. */
    Picture picture;
    /** Vorkommende Werte, wenn jeder für sich steht. */
    float[] values = {};
    /** Die Datei, aus der das Raster gerade kommt; auch beim Beispielraster gesetzt, bei Oracle nicht. */
    File file;
    double progress = 1;
    /** Zählt die Ladevorgänge; nur der letzte darf sein Ergebnis eintragen. */
    int request;
    /** Der letzte Ladevorgang, der zu Ende ist, auch wenn er gescheitert ist. */
    int answered;

    /**
     * @param paletteName {@code null}: die für neue Dateien übliche
     * @param style       {@code null}: wie die Datei es nahelegt
     */
    public Layer(Source source, int band, String paletteName, Style style) {
        this(source, band, paletteName, style, List.of());
    }

    /** @param steps der Rechenweg, leer für die Werte der Datei selbst */
    public Layer(Source source, int band, String paletteName, Style style, List<Step> steps) {
        this.source = source;
        this.band = band;
        this.paletteName = paletteName;
        this.style = style;
        this.steps = List.copyOf(steps);
        this.name = title();
    }

    /** Der Name, solange der Benutzer keinen anderen vergibt. */
    String title() {
        if (steps.isEmpty()) {
            return source.title();
        }
        return switch (steps.get(steps.size() - 1)) {
            case Analysis a -> a.kind().toString();
            case Crop c -> "Ausschnitt";
            case Resampling r -> r.epsg() > 0 ? "EPSG:" + r.epsg() : "Neue Zellgröße";
        } + " · " + source.title();
    }

    public Source getSource() { return source; }

    public String getName() { return name; }

    public int getBand() { return band; }

    /** Der Rechenweg vom Band bis zu dem, was zu sehen ist. */
    public List<Step> getSteps() { return steps; }

    /** Die Auswertung auf dem Rechenweg, oder {@code null}, wenn die Werte selbst zu sehen sind. */
    public Analysis getAnalysis() {
        return steps.stream().filter(Analysis.class::isInstance).map(Analysis.class::cast).findFirst().orElse(null);
    }

    /** {@code true}: Was zu sehen ist, steht so in keiner Datei. */
    public boolean isDerived() { return !steps.isEmpty() || source.kind() == Kind.FORMULA; }

    public boolean isVisible() { return visible; }

    /** Die gewünschte Palette; ohne Oracle kann {@link #getPalette} eine andere sein. */
    public String getPaletteName() { return paletteName; }

    public PaletteDTO getPalette() { return palette; }

    public Style getStyle() { return style == null ? Style.PLAIN : style; }

    /** Der Stil, wenn er nicht bloß die Vorgabe der Datei ist, sonst {@code null}. */
    public Style getChosenStyle() { return suggested ? null : style; }

    /** Das Farbbild, oder {@code null}, wenn die Ebene nur ein Band zeigt. */
    public Picture getPicture() { return picture; }

    /** Die vorkommenden Werte, aufsteigend; nur gefüllt, wenn jeder für sich steht. */
    float[] getValues() { return values; }

    public State getState() { return state; }

    /** Grund, wenn die Datei sich nicht öffnen ließ. */
    public String getError() { return error; }

    /** {@code null}, solange die Datei nicht geöffnet ist. */
    public Raster getRaster() { return raster; }

    public ElevationClipRange getRange() { return range; }

    public File getFile() { return file; }

    public boolean isReady() { return state == State.READY; }

    /**
     * {@code true}: Die Datei wird gerade geöffnet. Auch eine Ebene, die schon bereit ist, liest neu, wenn sie andere
     * Bänder zeigen soll; bis dahin steht das bisherige Bild.
     */
    public boolean isLoading() { return state == State.LOADING || answered != request; }

    /** Fortschritt beim Durchlesen einer großen Datei, 0 bis 1; danach 1. */
    public double getProgress() { return progress; }

    /** {@code true}: Die Werte sind Höhen in bekanntem Maß. */
    public boolean hasScale() {
        return raster != null && range.hasScale(raster);
    }

    /** {@code true}: Die Werte formen das Gelände; alles andere legt sich im 3D-Bild darauf. */
    public boolean isRelief() {
        if (raster == null || getStyle().mode() == Style.Mode.PICTURE || getStyle().isCategories()) {
            return false;
        }
        Appearance a = raster.getMetadata().getAppearance();
        return getStyle().relief() != null ? getStyle().relief() : hasScale() && !a.greyImage() && a.colourBands() == null && !isLines()
                && source.kind() != Kind.FORMULA; // meist ein Unterschied oder ein Index; ob es Höhen sind, weiß nur, wer die Formel schrieb
    }

    /** {@code true}: Zu sehen sind nur Höhenlinien, dazwischen ist die Ebene durchsichtig. */
    public boolean isLines() { return getStyle().mode() == Style.Mode.LINES; }

    /** Schließt, was geöffnet ist. */
    void drop() {
        LayerStack.close(raster);
        LayerStack.close(picture);
        raster = null;
        picture = null;
    }

    @Override
    public String toString() { return name; }
}
