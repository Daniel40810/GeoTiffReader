package com.dan.layer;

import java.io.File;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Analysis;
import com.dan.raster.Appearance;
import com.dan.raster.Picture;
import com.dan.raster.Raster;

/**
 * Eine Ebene: ein Band einer Rasterdatei oder eine Auswertung davon, mit Name,
 * Sichtbarkeit und Farben.
 * Geändert wird sie nur über {@link LayerStack} und {@link LayerLoader}, damit
 * alle Ansichten davon erfahren; gelesen im Oberflächen-Thread.
 */
public final class Layer {

    /** Wo das Raster herkommt. */
    public enum Kind { FILE, BUNDLED, ORACLE }

    /**
     * @param file die Datei; {@code null} beim Beispielraster und bei Oracle
     * @param id   Nummer des GeoRasters in Oracle, sonst leer
     */
    public record Source(Kind kind, File file, String id) {

        public static Source of(File file) {
            return new Source(Kind.FILE, file.getAbsoluteFile(), "");
        }

        public static Source bundled() {
            return new Source(Kind.BUNDLED, null, "");
        }

        public static Source oracle(String rid) {
            return new Source(Kind.ORACLE, null, rid);
        }

        /** Name ohne Ordner und Endung. */
        public String title() {
            String n = switch (kind) {
                case FILE -> file.getName();
                case BUNDLED -> com.dan.raster.TerrainDevConfig.DEFAULT_TIFF_RESOURCE;
                case ORACLE -> "GeoRaster " + id;
            };
            int dot = n.lastIndexOf('.');
            return dot > 0 && kind != Kind.ORACLE ? n.substring(0, dot) : n;
        }
    }

    public enum State { LOADING, READY, FAILED }

    Source source;
    String name;
    int band;
    /** Was aus dem Band gerechnet wird, oder {@code null}, wenn die Werte selbst zu sehen sind. */
    Analysis analysis;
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
        this(source, band, paletteName, style, null);
    }

    /** @param analysis {@code null}: die Werte der Datei selbst */
    public Layer(Source source, int band, String paletteName, Style style, Analysis analysis) {
        this.source = source;
        this.band = band;
        this.paletteName = paletteName;
        this.style = style;
        this.analysis = analysis;
        this.name = title();
    }

    /** Der Name, solange der Benutzer keinen anderen vergibt. */
    String title() {
        return analysis == null ? source.title() : analysis.kind() + " · " + source.title();
    }

    public Source getSource() { return source; }

    public String getName() { return name; }

    public int getBand() { return band; }

    /** Was aus dem Band gerechnet wird, oder {@code null}. */
    public Analysis getAnalysis() { return analysis; }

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
        return getStyle().relief() != null ? getStyle().relief() : hasScale() && !a.greyImage() && a.colourBands() == null && !isLines();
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
