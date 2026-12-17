package com.dan.raster;

import java.io.IOException;
import java.nio.file.Path;

import com.dan.geotiff.GeoReference;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffFile;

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
        GeoTiffFile file = GeoTiffFile.open(path);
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
        GeoTiffFile file = GeoTiffFile.open(path);
        try {
            Raster heights = prepare(file, band, false, 1, null);
            heights.openForAnalysis();
            if (heights.isComplete()) {
                file.close();
            }
            return analyse(heights, analysis);
        } catch (IOException | RuntimeException | Error ex) {
            file.close();
            throw ex;
        }
    }

    /** Wie {@link #load(Path, int)} mit einer schon geöffneten Datei, die der Aufrufer erst nach dem Raster schließt. */
    public static Raster load(GeoTiffFile file, int band) throws IOException {
        return load(file, band, false, 1, null);
    }

    /**
     * @param categories die Werte sind Klassen und dürfen nicht gemittelt werden
     * @param share      Zahl der Bänder, die zugleich geöffnet werden
     * @param like       ein schon geöffnetes Band derselben Datei oder {@code null}
     */
    static Raster load(GeoTiffFile file, int band, boolean categories, int share, Raster like) throws IOException {
        Raster raster = prepare(file, band, categories, share, like);
        raster.open(like);
        return raster;
    }

    private static Raster prepare(GeoTiffFile file, int band, boolean categories, int share, Raster like) throws IOException {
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
        RasterMetadataDTO meta = new RasterMetadataDTO(file.getPath().getFileName().toString(), geo.getEpsg(),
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
        Raster r = new Raster(new AnalysisCells(source, analysis), source.getMetadata().of(analysis), source.isFlippedX(), source.isFlippedY(),
                analysis.mix(), 1);
        try {
            r.open(null);
            if (r.isComplete()) {
                r.release();
            }
            return r;
        } catch (IOException | RuntimeException | Error ex) {
            r.close();
            throw ex;
        }
    }

    /** Anzeigenamen der Bänder, etwa „Band 1: Rot“. */
    public static String[] bandNames(GeoTiffFile file) {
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
