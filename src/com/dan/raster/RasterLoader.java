package com.dan.raster;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import com.dan.geotiff.GeoReference;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.RasterSource;

/**
 * Öffnet ein Band einer GeoTIFF-Datei zur Anzeige: Norden nach oben,
 * Skalierung angewandt, Zellen ohne Daten als {@code NaN}.
 */
public final class RasterLoader {

    private RasterLoader() { }

    /**
     * Öffnet eine Datei. Ein kleines Raster steht danach ganz im Speicher, bei einem großen bleibt die Datei offen, bis
     * {@link Raster#close} gerufen wird.
     *
     * @param band ab 0 gezählt
     * @throws GeoTiffException mit dem Grund, wenn sich die Datei nicht lesen lässt
     */
    public static Raster load(Path path, int band) throws IOException {
        return load(path, band, false);
    }

    /** @param categories die Werte sind Klassen und dürfen nicht gemittelt werden */
    public static Raster load(Path path, int band, boolean categories) throws IOException {
        return load(RasterSource.file(path), band, categories);
    }

    /** Wie {@link #load(Path, int, boolean)} für jede Quelle, etwa ein GeoRaster. */
    public static Raster load(RasterSource.Opener opener, int band, boolean categories) throws IOException {
        RasterSource file = opener.open();
        try {
            Raster r = load(file, band, categories, 1, null);
            if (r.isComplete()) {
                file.close();
            }
            return r;
        } catch (IOException | RuntimeException | Error ex) {
            file.close();
            throw ex;
        }
    }

    /** Öffnet eine Datei und zeigt statt des Bandes eine Auswertung davon. */
    public static Raster load(Path path, int band, Analysis analysis) throws IOException {
        return load(path, band, false, List.of(analysis));
    }

    /**
     * Öffnet eine Datei und zeigt, was am Ende eines Rechenwegs aus dem Band geworden ist.
     *
     * @param steps leer: das Band selbst
     */
    public static Raster load(Path path, int band, boolean categories, List<? extends Step> steps) throws IOException {
        return load(RasterSource.file(path), band, categories, steps);
    }

    /** Wie {@link #load(Path, int, boolean, List)} für jede Quelle. */
    public static Raster load(RasterSource.Opener opener, int band, boolean categories, List<? extends Step> steps) throws IOException {
        return steps.isEmpty() ? load(opener, band, categories) : load(opener, band, categories, steps, 1, null);
    }

    /** @param like ein schon geöffnetes Raster mit denselben Zellen, dessen Stichprobe gilt, oder {@code null} */
    static Raster load(RasterSource.Opener opener, int band, boolean categories, List<? extends Step> steps, int share, Raster like) throws IOException {
        RasterSource file = opener.open();
        Raster root;
        try {
            root = prepare(file, band, categories, share, null);
        } catch (IOException | RuntimeException | Error ex) {
            file.close();
            throw ex;
        }
        return finish(derive(root, steps, share), like);
    }

    /** Wie {@link #load(Path, int, boolean, List)}, aber ohne Vorschau: für ein Raster, aus dem nur gerechnet wird. */
    public static Raster source(Path path, int band, boolean categories, List<? extends Step> steps) throws IOException {
        return source(RasterSource.file(path), band, categories, steps);
    }

    /** Wie {@link #source(Path, int, boolean, List)} für jede Quelle. */
    public static Raster source(RasterSource.Opener opener, int band, boolean categories, List<? extends Step> steps) throws IOException {
        RasterSource file = opener.open();
        try {
            return derive(prepare(file, band, categories, 1, null), steps, 1);
        } catch (IOException | RuntimeException | Error ex) {
            file.close();
            throw ex;
        }
    }

    /** Wie {@link #load(Path, int)} mit einer schon geöffneten Datei, die der Aufrufer erst nach dem Raster schließt. */
    public static Raster load(RasterSource file, int band) throws IOException {
        return load(file, band, false, 1, null);
    }

    /**
     * @param categories die Werte sind Klassen und dürfen nicht gemittelt werden
     * @param share      Zahl der Bänder, die zugleich geöffnet werden
     * @param like       ein schon geöffnetes Band derselben Datei oder {@code null}
     */
    static Raster load(RasterSource file, int band, boolean categories, int share, Raster like) throws IOException {
        Raster raster = prepare(file, band, categories, share, like);
        raster.open(like);
        return raster;
    }

    private static Raster prepare(RasterSource file, int band, boolean categories, int share, Raster like) throws IOException {
        Raster.checkBand(file, band);
        GeoReference geo = file.getGeoReference();
        double[] t = geo.getTransform();
        boolean flipY = t != null && t[5] > 0;
        boolean flipX = t != null && t[1] < 0;
        if (t != null && t[1] * t[5] - t[2] * t[4] > 0 == (flipX == flipY)) {
            flipY = !flipY; // sonst erschiene ein stark gedrehtes Raster spiegelverkehrt
        }
        String unit = file.getMetadata().getUnit(band);
        if (unit.isEmpty() && file.getBandCount() == 1) {
            unit = geo.getVerticalUnit();
        }
        RasterMetadataDTO meta = new RasterMetadataDTO(file.getName(), geo.getEpsg(),
                RasterLocation.of(geo, file.getWidth(), file.getHeight(), flipX, flipY), band, bandNames(file), unit,
                like != null ? like.getMetadata().getAppearance() : Appearance.of(file));
        Mix mix = categories || meta.getAppearance().colourTable() != null ? Mix.NEAREST : Mix.MEAN;
        return new Raster(new FileCells(file, band), meta, flipX, flipY, mix, share);
    }

    /**
     * Eine Auswertung eines geöffneten Rasters, selbst wieder ein Raster mit denselben Zellen. Es übernimmt {@code source}
     * und schließt es mit.
     */
    public static Raster analyse(Raster source, Analysis analysis) throws IOException {
        return derive(source, List.of(analysis));
    }

    /** Geht einen Rechenweg von einem geöffneten Raster aus. Das Ergebnis übernimmt {@code source} und schließt es mit. */
    public static Raster derive(Raster source, List<? extends Step> steps) throws IOException {
        return steps.isEmpty() ? source : finish(derive(source, steps, 1), null);
    }

    /** Das Ergebnis ist noch nicht geöffnet. */
    private static Raster derive(Raster source, List<? extends Step> steps, int share) throws IOException {
        Raster r = source;
        try {
            for (Step s : steps) {
                r.openForAnalysis();
                Raster next = next(r, s, share);
                if (r.isComplete()) {
                    r.release();
                }
                r = next;
            }
            return r;
        } catch (IllegalArgumentException ex) { // ein Schritt passt nicht zu diesem Raster
            r.close();
            throw new GeoTiffException(ex.getMessage());
        } catch (IOException | RuntimeException | Error ex) {
            r.close();
            throw ex;
        }
    }

    private static Raster finish(Raster r, Raster like) throws IOException {
        try {
            r.open(like);
            if (r.isComplete()) {
                r.release();
            }
            return r;
        } catch (IOException | RuntimeException | Error ex) {
            r.close();
            throw ex;
        }
    }

    private static Raster next(Raster r, Step step, int share) {
        RasterMetadataDTO m = r.getMetadata();
        return switch (step) {
            case Analysis a -> new Raster(new AnalysisCells(r, a), m.of(a), r.isFlippedX(), r.isFlippedY(), a.mix(), share);
            case Crop c -> {
                Crop.Window w = c.window(m.getLocation());
                int[] p = w.cells();
                yield new Raster(new CropCells(r, p, w.outline()), m.at(m.getLocation().window(p[0], p[1], p[2], p[3]), false), false, false, r.getMix(), share);
            }
            case Resampling g -> onto(r, g.grid(m.getLocation()), g.method(), share);
        };
    }

    private static Raster onto(Raster r, RasterLocation grid, Resampling.Method method, int share) {
        return new Raster(new WarpCells(r, grid, method), r.getMetadata().at(grid, method != Resampling.Method.NEAREST && r.getMix() != Mix.NEAREST), false, false,
                r.getMix(), share);
    }

    /**
     * Bringt ein Raster auf die Zellen eines anderen; liegt es schon darauf, bleibt es, wie es ist.
     *
     * @throws GeoTiffException wenn beide nichts miteinander zu tun haben
     */
    static Raster align(Raster r, RasterLocation grid) throws GeoTiffException {
        RasterLocation own = r.getMetadata().getLocation();
        if (own.isSameAs(grid)) {
            return r;
        }
        if (!own.isMetric() || !grid.isMetric()) {
            throw new GeoTiffException("„" + r.getMetadata().getSourceName() + "“ hat andere Zellen, und nicht beide Raster nennen eine Lage");
        }
        try {
            return onto(r, grid, Resampling.Method.BILINEAR, 1);
        } catch (IllegalArgumentException ex) {
            throw new GeoTiffException("„" + r.getMetadata().getSourceName() + "“: " + ex.getMessage());
        }
    }

    /**
     * Rechnet eine Formel über mehrere Raster. Liegen sie nicht auf denselben Zellen, gelten die des angegebenen, die anderen
     * werden bilinear umgerechnet. Das Ergebnis übernimmt alle Raster und schließt sie mit.
     *
     * @param sources in der Reihenfolge von {@link Formula#getNames}, dahinter vielleicht noch eines, das nur die Zellen vorgibt
     * @param grid    Nummer des Rasters, dessen Zellen gelten
     */
    public static Raster calculate(Formula formula, List<Raster> sources, int grid, String unit) throws IOException {
        Raster[] in = sources.toArray(new Raster[0]);
        try {
            RasterMetadataDTO m = sources.get(grid).getMetadata();
            for (int i = 0; i < in.length; i++) {
                in[i].openForAnalysis();
                in[i] = align(in[i], m.getLocation());
            }
            return finish(new Raster(new FormulaCells(formula, in), m.of(formula.getText(), unit), false, false, Mix.MEAN, 1), null);
        } catch (IOException | RuntimeException | Error ex) {
            for (Raster r : sources) {
                r.close();
            }
            throw ex;
        }
    }

    /** Anzeigenamen der Bänder, etwa „Band 1: Rot“. */
    public static String[] bandNames(RasterSource file) {
        String[] out = new String[file.getBandCount()];
        for (int b = 0; b < out.length; b++) {
            String s = file.getMetadata().getDescription(b);
            if (s.isEmpty()) {
                s = file.getBandMeaning(b);
            }
            out[b] = "Band " + (b + 1) + (s.isEmpty() ? "" : ": " + s);
        }
        return out;
    }
}
