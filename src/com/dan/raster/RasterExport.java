package com.dan.raster;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import com.dan.geotiff.CellType;
import com.dan.geotiff.GeoReference;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffFile;
import com.dan.geotiff.GeoTiffWriter;
import com.dan.geotiff.RasterSource;

/**
 * Was beim Export einer Ebene in die GeoTIFF-Datei kommt. Drei Fälle:
 * <ul>
 * <li>Eine Datei, wie sie ist: alle Bänder, die Werte Bit für Bit, dazu Lage,
 * Schlüssel des Koordinatensystems, NoData, Maske, Farbtabelle, Namen und
 * Einheiten der Bänder.</li>
 * <li>Eine Datei nach Zuschnitt oder Umrechnen: Alle Bänder gehen denselben
 * Weg, der Zahlentyp bleibt. Ein bloßer Zuschnitt holt die Werte unmittelbar
 * aus der Datei und ändert keinen; sonst gilt die Genauigkeit der Rechnung,
 * 32-Bit-Kommazahlen.</li>
 * <li>Eine Auswertung oder Formel: ein Band mit 32-Bit-Kommazahlen, Zellen
 * ohne Daten als {@code NaN}.</li>
 * </ul>
 */
public final class RasterExport implements Closeable {

    private final GeoTiffWriter writer;
    private final List<Closeable> open;
    private final String summary;

    private RasterExport(GeoTiffWriter writer, List<Closeable> open, String summary) {
        this.writer = writer;
        this.open = open;
        this.summary = summary;
    }

    /** Die Datei unverändert, nur vielleicht anders gepackt oder aufgebaut. */
    public static RasterExport ofFile(Path path) throws IOException {
        return ofSource(RasterSource.file(path));
    }

    /** Eine Quelle unverändert: eine Datei oder ein GeoRaster, mit allen Bändern und Werten. */
    public static RasterExport ofSource(RasterSource.Opener opener) throws IOException {
        RasterSource f = opener.open();
        try {
            int w = f.getWidth();
            CellType type = typeOf(f);
            GeoTiffWriter.Source src = (band, y, rows, out) -> f.read(0, band, 0, y, w, rows, out);
            GeoTiffWriter writer = new GeoTiffWriter(w, f.getHeight(), f.getBandCount(), type, src);
            GeoReference geo = f.getGeoReference();
            writer.transform(geo.getTransform()).crs(geo.getCrs(), geo).noData(f.getNoData()).mask(f.hasMask());
            describe(writer, f, true, true);
            if (f instanceof GeoTiffFile file) {
                writer.text(file.getTextFields().getOrDefault("Beschreibung", ""));
            }
            return new RasterExport(writer, List.of(f), summary(f.getBandCount(), type, w, f.getHeight()));
        } catch (IOException | RuntimeException | Error ex) {
            f.close();
            throw ex;
        }
    }

    /**
     * Alle Bänder einer Datei nach einem Rechenweg aus Zuschnitten und neuen Gittern.
     *
     * @param categories die Werte sind Klassen und werden nie gemittelt
     * @throws IllegalArgumentException wenn der Rechenweg eine Auswertung enthält
     */
    public static RasterExport ofSteps(Path path, boolean categories, List<? extends Step> steps) throws IOException {
        return ofSteps(RasterSource.file(path), categories, steps);
    }

    /** Wie {@link #ofSteps(Path, boolean, List)} für jede Quelle. */
    public static RasterExport ofSteps(RasterSource.Opener opener, boolean categories, List<? extends Step> steps) throws IOException {
        if (steps.stream().anyMatch(s -> s instanceof Analysis)) {
            throw new IllegalArgumentException("Eine Auswertung hat nur ein Band; dafür gibt es RasterExport.of");
        }
        RasterSource f = opener.open();
        List<Closeable> open = new ArrayList<>(List.of(f));
        try {
            Raster first = RasterLoader.source(opener, 0, categories, List.of());
            open.add(first);
            if (steps.size() == 1 && steps.get(0) instanceof Crop c && !first.isFlippedX() && !first.isFlippedY()) {
                return exactCrop(f, first, c, open);
            }
            int bands = f.getBandCount();
            Raster[] r = new Raster[bands];
            for (int b = 0; b < bands; b++) {
                r[b] = RasterLoader.source(opener, b, categories, steps);
                open.add(r[b]);
            }
            RasterLocation place = r[0].getMetadata().getLocation();
            boolean unscaled = true;
            for (int b = 0; b < bands; b++) {
                unscaled &= f.getMetadata().getScale(b) == 1 && f.getMetadata().getOffset(b) == 0;
            }
            CellType own = typeOf(f);
            // Gerechnet wird mit 32-Bit-Kommazahlen: Ganzzahlen bleiben Ganzzahlen, alles andere wird Float32
            boolean whole = own.isInteger() && unscaled;
            CellType type = whole ? own : new CellType(CellType.Kind.FLOAT, 32);
            GeoTiffWriter writer = new GeoTiffWriter(place.getWidth(), place.getHeight(), bands, type, upright(r));
            GeoReference geo = f.getGeoReference();
            writer.transform(place.getTransform()).crs(place.getCrs(), geo);
            if (!whole) {
                writer.noData(Double.NaN);
            } else if (f.getNoData() != null) {
                writer.noData(f.getNoData());
            } else {
                writer.mask(true); // Neue Gitter und Umrisse lassen am Rand Zellen ohne Daten
            }
            describe(writer, f, whole, false);
            if (categories) {
                writer.classes(true);
            }
            return new RasterExport(writer, open, summary(bands, type, place.getWidth(), place.getHeight()));
        } catch (IOException | RuntimeException | Error ex) {
            close(open);
            throw ex;
        }
    }

    /** Ein Zuschnitt unmittelbar aus der Datei: dieselben Werte, derselbe Zahlentyp, nur weniger Zellen. */
    private static RasterExport exactCrop(RasterSource f, Raster raster, Crop c, List<Closeable> open) throws IOException {
        RasterLocation place = raster.getMetadata().getLocation();
        Crop.Window win;
        try {
            win = c.window(place);
        } catch (IllegalArgumentException ex) {
            throw new GeoTiffException(ex.getMessage());
        }
        int[] p = win.cells();
        Outline outline = win.outline();
        int w = p[2];
        float[] marks = new float[w];
        GeoTiffWriter.Source src = (band, y, rows, out) -> {
            f.read(0, band, p[0], p[1] + y, w, rows, out);
            for (int r = 0; r < rows && outline != null; r++) {
                java.util.Arrays.fill(marks, 0);
                outline.mask(p[1] + y + r, p[0], marks, 0, w);
                for (int i = 0; i < w; i++) {
                    if (marks[i] != 0) {
                        out[r * w + i] = Double.NaN;
                    }
                }
            }
        };
        CellType type = typeOf(f);
        GeoTiffWriter writer = new GeoTiffWriter(w, p[3], f.getBandCount(), type, src);
        GeoReference geo = f.getGeoReference();
        RasterLocation cut = place.window(p[0], p[1], p[2], p[3]);
        writer.transform(geo.getTransform() == null ? null : cut.getTransform()).crs(geo.getCrs(), geo).noData(f.getNoData());
        if (f.getNoData() == null && (outline != null || f.hasMask())) {
            if (type.kind() == CellType.Kind.FLOAT) {
                writer.noData(Double.NaN);
            } else {
                writer.mask(true);
            }
        } else {
            writer.mask(f.hasMask());
        }
        describe(writer, f, true, true);
        return new RasterExport(writer, open, summary(f.getBandCount(), type, w, p[3]));
    }

    /**
     * Ein einzelnes Raster so, wie es gezeigt wird, als 32-Bit-Kommazahlen: für Auswertungen und Formeln. Das Raster
     * bleibt in der Hand des Aufrufers und muss offen bleiben, bis geschrieben ist.
     *
     * @param name Name des Bandes, etwa „Hangneigung“
     */
    public static RasterExport of(Raster raster, String name) {
        RasterLocation place = raster.getMetadata().getLocation();
        CellType type = new CellType(CellType.Kind.FLOAT, 32);
        GeoTiffWriter writer = new GeoTiffWriter(place.getWidth(), place.getHeight(), 1, type, upright(raster));
        writer.transform(place.getTransform()).crs(place.getCrs(), null).noData(Double.NaN);
        writer.band(0, name, raster.getMetadata().getUnit(), 1, 0);
        return new RasterExport(writer, List.of(), summary(1, type, place.getWidth(), place.getHeight()));
    }

    private static GeoTiffWriter.Source upright(Raster... bands) {
        return (band, y, rows, out) -> {
            Raster r = bands[band];
            int w = r.getWidth();
            float[] v = new float[w * rows];
            r.readUpright(0, y, w, rows, v);
            for (int i = 0; i < v.length; i++) {
                out[i] = v[i];
            }
        };
    }

    private static CellType typeOf(RasterSource f) throws GeoTiffException {
        if (f.getCellType().isComplex()) {
            throw new GeoTiffException("Komplexe Zahlen lassen sich nicht exportieren");
        }
        return GeoTiffWriter.storable(f.getCellType());
    }

    /**
     * Was die Datei über Farben und Bänder sagt.
     *
     * @param kept  die Werte sind die der Datei, Farbtabelle und Farbbedeutung gelten weiter
     * @param exact auch Faktor und Versatz gelten weiter; sonst sind sie schon angewandt
     */
    private static void describe(GeoTiffWriter writer, RasterSource f, boolean kept, boolean exact) throws IOException {
        int alpha = -1;
        for (int b = 0; b < f.getBandCount(); b++) {
            if (f.getBandMeaning(b).equals("Alpha")) {
                alpha = b;
            }
            String unit = f.getMetadata().getUnit(b);
            if (unit.isEmpty() && f.getBandCount() == 1 && !exact) {
                unit = f.getGeoReference().getVerticalUnit();
            }
            writer.band(b, f.getMetadata().getDescription(b), unit, exact ? f.getMetadata().getScale(b) : 1, exact ? f.getMetadata().getOffset(b) : 0);
        }
        if (!kept) {
            return;
        }
        if (f.getBandMeaning(0).equals("Farbtabelle") && f.getColorTable() != null && f.getCellType().bits() <= 16) {
            writer.colours(f.getColorTable()).classes(true);
        } else if (f.isColourImage()) {
            writer.photometric(GeoTiffWriter.Photometric.RGB, alpha);
        } else if (f.isWhiteZero()) {
            writer.photometric(GeoTiffWriter.Photometric.WHITE_ZERO, alpha);
        } else {
            writer.photometric(GeoTiffWriter.Photometric.GREY, alpha);
        }
    }

    private static String summary(int bands, CellType type, int w, int h) {
        return String.format(Locale.GERMANY, "%s · %s · %,d × %,d Zellen", bands == 1 ? "1 Band" : bands + " Bänder", type.gdalName(), w, h);
    }

    /** Zum Einstellen von Name, Klassen, Beschreibung, bevor geschrieben wird. */
    public GeoTiffWriter writer() { return writer; }

    /** Bänder, Zahlentyp und Größe in einer Zeile, etwa „3 Bänder · Byte · 900 × 900 Zellen“. */
    public String getSummary() { return summary; }

    /** Schreibt die Datei; siehe {@link GeoTiffWriter#write}. */
    public boolean write(Path target, GeoTiffWriter.Settings settings, BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        return writer.write(target, settings, cancelled, progress);
    }

    @Override
    public void close() throws IOException {
        close(open);
    }

    private static void close(List<Closeable> list) throws IOException {
        IOException first = null;
        for (Closeable c : list) {
            try {
                c.close();
            } catch (IOException ex) {
                first = first == null ? ex : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }
}
