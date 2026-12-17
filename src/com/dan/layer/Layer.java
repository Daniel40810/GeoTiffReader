package com.dan.layer;

import java.io.File;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Raster;

/**
 * Eine Ebene: ein Band einer Rasterdatei mit Name, Sichtbarkeit und Farben.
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
    boolean visible = true;
    String paletteName;
    PaletteDTO palette = Palettes.builtIn();
    State state = State.LOADING;
    String error = "";
    Raster raster;
    ElevationClipRange range;
    /** Die Datei, aus der das Raster gerade kommt; auch beim Beispielraster gesetzt, bei Oracle nicht. */
    File file;
    double progress = 1;
    /** Zählt die Ladevorgänge; nur der letzte darf sein Ergebnis eintragen. */
    int request;

    public Layer(Source source, int band, String paletteName) {
        this.source = source;
        this.band = band;
        this.paletteName = paletteName;
        this.name = source.title();
    }

    public Source getSource() { return source; }

    public String getName() { return name; }

    public int getBand() { return band; }

    public boolean isVisible() { return visible; }

    /** Die gewünschte Palette; ohne Oracle kann {@link #getPalette} eine andere sein. */
    public String getPaletteName() { return paletteName; }

    public PaletteDTO getPalette() { return palette; }

    public State getState() { return state; }

    /** Grund, wenn die Datei sich nicht öffnen ließ. */
    public String getError() { return error; }

    /** {@code null}, solange die Datei nicht geöffnet ist. */
    public Raster getRaster() { return raster; }

    public ElevationClipRange getRange() { return range; }

    public File getFile() { return file; }

    public boolean isReady() { return state == State.READY; }

    /** Fortschritt beim Durchlesen einer großen Datei, 0 bis 1; danach 1. */
    public double getProgress() { return progress; }

    /** {@code true}: Die Werte sind Höhen in bekanntem Maß. */
    public boolean hasScale() {
        return raster != null && range.hasScale(raster);
    }

    @Override
    public String toString() { return name; }
}
