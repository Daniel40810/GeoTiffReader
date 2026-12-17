package com.dan.raster;

import java.io.IOException;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.dan.geotiff.CellType;
import com.dan.geotiff.GdalMetadata;
import com.dan.geotiff.GeoReference;
import com.dan.geotiff.GeoTiffFile;

/**
 * Dateiauskunft: alles Wissenswerte über ein GeoTIFF in lesbarer Form, für
 * das Fenster „Dateiauskunft“ und für die Konsole ({@code run_demo.bat}).
 */
public final class FileReport {

    /** Eine Zeile; ohne Wert ist sie eine Überschrift. */
    public record Line(String label, String value) {
        public boolean isHeading() {
            return value == null;
        }
    }

    private final List<Line> lines = new ArrayList<>();

    private FileReport() { }

    public List<Line> getLines() { return lines; }

    /** Aufbau, Speicherung, Lage und Zusatzangaben; liest keine Zellwerte und ist deshalb sofort fertig. */
    public static FileReport structure(GeoTiffFile f) throws IOException {
        FileReport r = new FileReport();
        CellType type = f.getCellType();
        Path path = f.getPath().toAbsolutePath();
        r.heading("Datei");
        r.add("Name", path.getFileName().toString());
        r.add("Ordner", String.valueOf(path.getParent()));
        r.add("Größe", bytes(f.getFileSize()));
        r.add("Format", (f.isBigTiff() ? "BigTIFF" : "TIFF") + ", " + (f.isLittleEndian() ? "Little Endian" : "Big Endian"));
        if (f.getPageCount() > 1) {
            r.add("Bilder in der Datei", f.getPageCount() + " (gezeigt wird das erste)");
        }

        r.heading("Raster");
        r.add("Zellen", whole(f.getWidth()) + " × " + whole(f.getHeight()) + " = " + whole((long) f.getWidth() * f.getHeight()));
        r.add("Bänder", String.valueOf(f.getBandCount()));
        r.add("Zelltyp", type.gdalName() + " – " + type.description());
        Double nd = f.getNoData();
        r.add("NoData-Wert", nd == null ? "nicht angegeben" : number(nd));
        if (f.hasMask()) {
            r.add("Maske", f.isMaskExternal() ? "ja, in einer eigenen Datei (.msk)" : "ja, in der Datei");
        }
        if (f.getLevelCount() > 1) {
            StringBuilder sb = new StringBuilder();
            for (int l = 1; l < f.getLevelCount(); l++) {
                sb.append(l > 1 ? ", " : "").append(whole(f.getWidth(l))).append(" × ").append(whole(f.getHeight(l)));
            }
            r.add("Übersichten", sb + (f.isOverviewExternal() ? " (in einer .ovr-Datei)" : ""));
        } else {
            r.add("Übersichten", "keine");
        }

        r.heading("Speicherung");
        r.add("Aufbau", f.isTiled() ? "Kacheln zu " + f.getBlockWidth() + " × " + f.getBlockHeight()
                : "Streifen zu " + (f.getBlockHeight() == 1 ? "1 Zeile" : whole(f.getBlockHeight()) + " Zeilen"));
        if (f.getBandCount() > 1) {
            r.add("Bandfolge", f.isBandSeparate() ? "jedes Band für sich" : "Bänder je Zelle hintereinander");
        }
        r.add("Kompression", f.getCompression() + (f.getPredictor() > 1 ? " mit Predictor " + f.getPredictor() : "")
                + (f.isBuiltIn() ? "" : " (nicht eingebaut, gelesen über GDAL)"));
        double full = (double) f.getWidth() * f.getHeight() * f.getBandCount() * type.bits() / 8;
        if (f.isCompressed() && full > 0) {
            r.add("Packmaß", number(Math.round(1000 * f.getStoredBytes() / full) / 10.0) + " % der ungepackten Größe");
        }

        r.location(f);
        r.extras(f);
        return r;
    }

    private void location(GeoTiffFile f) {
        GeoReference g = f.getGeoReference();
        heading("Lage");
        String name = g.getCitation() == null || g.getCitation().equalsIgnoreCase("unnamed") ? "" : g.getCitation();
        String kind = switch (g.getModel()) {
            case PROJECTED -> "projiziert";
            case GEOGRAPHIC -> "Länge/Breite";
            case GEOCENTRIC -> "geozentrisch";
            default -> "";
        };
        String crs = g.getEpsg() > 0 ? "EPSG:" + g.getEpsg() + (name.isEmpty() ? "" : " – " + name)
                : name.isEmpty() ? "nicht angegeben" : name + " (ohne EPSG-Nummer)";
        add("Koordinatensystem", crs);
        if (!kind.isEmpty()) {
            add("Art", kind);
        }
        if (g.getVerticalEpsg() > 0) {
            add("Höhensystem", "EPSG:" + g.getVerticalEpsg());
        }
        if (!g.hasTransform()) {
            add("Zuordnung", g.getControlPointCount() > 0 ? "nur " + g.getControlPointCount() + " Passpunkte" : "keine Lage in der Datei");
            return;
        }
        String unit = g.getModel() == GeoReference.Model.GEOGRAPHIC ? " °" : g.getLinearUnit().isEmpty() ? "" : " " + g.getLinearUnit();
        double[] t = g.getTransform();
        add("Zellgröße", number(Math.hypot(t[1], t[4])) + " × " + number(Math.hypot(t[2], t[5])) + unit);
        double[] e = RasterLoader.extent(f);
        add("West – Ost", coordinate(e[0], g) + " bis " + coordinate(e[2], g) + unit);
        add("Süd – Nord", coordinate(e[1], g) + " bis " + coordinate(e[3], g) + unit);
        if (g.isRotated()) {
            add("Drehung", number(Math.round(Math.toDegrees(Math.atan2(t[4], t[1])) * 1000) / 1000.0) + "° gegen die Ostrichtung");
        } else if (t[5] > 0) {
            add("Zeilenfolge", "von Süden nach Norden (wird für die Anzeige gedreht)");
        }
        if (g.isPixelIsPoint()) {
            add("Bezugspunkt", "Zellmitte (PixelIsPoint)");
        }
    }

    private void extras(GeoTiffFile f) throws IOException {
        Map<String, String> text = f.getTextFields();
        Map<String, String> items = f.getMetadata().getItems();
        if (text.isEmpty() && items.isEmpty()) {
            return;
        }
        heading("Zusatzangaben");
        text.forEach((k, v) -> add(k, shorten(v)));
        items.forEach((k, v) -> add(k, shorten(v)));
    }

    /** Ergänzt die Kennzahlen eines Bandes; liest alle seine Zellen. */
    public static FileReport statistics(GeoTiffFile f, int band) throws IOException {
        FileReport r = new FileReport();
        BandStatistics s = BandStatistics.compute(f, band);
        GdalMetadata m = f.getMetadata();
        r.heading(RasterLoader.bandNames(f)[band]);
        long total = s.valid() + s.empty();
        if (s.valid() > 0) {
            r.add("Kleinster Wert", number(s.min()));
            r.add("Größter Wert", number(s.max()));
            r.add("Mittelwert", number(s.mean()));
            r.add("Standardabweichung", number(s.deviation()));
        }
        r.add("Zellen ohne Daten", s.empty() == 0 ? "keine"
                : whole(s.empty()) + " (" + number(Math.round(10000.0 * s.empty() / total) / 100.0) + " %)");
        if (m.getScale(band) != 1 || m.getOffset(band) != 0) {
            r.add("Skalierung", "Wert × " + number(m.getScale(band)) + (m.getOffset(band) < 0 ? " − " : " + ")
                    + number(Math.abs(m.getOffset(band))) + " (in der Anzeige angewandt)");
        }
        if (!m.getUnit(band).isEmpty()) {
            r.add("Einheit", m.getUnit(band));
        }
        return r;
    }

    private void heading(String text) {
        lines.add(new Line(text, null));
    }

    private void add(String label, String value) {
        lines.add(new Line(label, value));
    }

    // ------------------------------------------------------------------ Schreibweise

    private static String whole(long v) {
        return String.format(Locale.GERMANY, v < 10000 ? "%d" : "%,d", v);
    }

    /** Zahl mit höchstens neun gültigen Stellen, sehr große und kleine mit Zehnerpotenz. */
    static String number(double v) {
        if (Double.isNaN(v)) {
            return "NaN";
        }
        if (Double.isInfinite(v)) {
            return v > 0 ? "unendlich" : "−unendlich";
        }
        double a = Math.abs(v);
        DecimalFormatSymbols de = DecimalFormatSymbols.getInstance(Locale.GERMANY);
        de.setMinusSign('−');
        String pattern;
        if (a != 0 && (a >= 1e12 || a < 1e-9)) {
            pattern = "0.######E0";
        } else {
            int before = a < 1 ? 0 : (int) Math.floor(Math.log10(a)) + 1;
            int after = a != 0 && a < 1 ? (int) Math.ceil(-Math.log10(a)) + 6 : Math.max(0, 9 - before);
            pattern = (a < 10000 ? "0" : "#,##0") + (after > 0 ? "." + "#".repeat(after) : "");
        }
        return new DecimalFormat(pattern, de).format(v);
    }

    private static String coordinate(double v, GeoReference g) {
        DecimalFormatSymbols de = DecimalFormatSymbols.getInstance(Locale.GERMANY);
        de.setMinusSign('−');
        return new DecimalFormat(g.getModel() == GeoReference.Model.GEOGRAPHIC ? "0.000000" : Math.abs(v) < 10000 ? "0.###" : "#,##0.###", de).format(v);
    }

    private static String bytes(long n) {
        return n < 1024 ? n + " Byte" : n < 1 << 20 ? number(Math.round(n / 102.4) / 10.0) + " KB"
                : n < 1 << 30 ? number(Math.round(n / 104857.6) / 10.0) + " MB" : number(Math.round(n / 10737418.24) / 100.0) + " GB";
    }

    private static String shorten(String s) {
        String one = s.replaceAll("\\s+", " ");
        return one.length() > 300 ? one.substring(0, 300) + " …" : one;
    }

    /** Als Text mit einer Zeile je Angabe, zum Kopieren und für die Konsole. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        for (Line l : lines) {
            if (l.isHeading()) {
                sb.append(sb.length() == 0 ? "" : "\n").append(l.label()).append('\n');
            } else {
                sb.append(String.format("  %-22s %s%n", l.label(), l.value()));
            }
        }
        return sb.toString();
    }

    /** Gibt die Auskunft zu einer oder mehreren Dateien aus; ohne Angabe zum mitgelieferten Raster. */
    public static void main(String[] args) throws Exception {
        List<Path> files = new ArrayList<>();
        for (String a : args) {
            files.add(Path.of(a));
        }
        if (files.isEmpty()) {
            files.add(BundledRaster.asFile().toPath());
        }
        for (Path p : files) {
            try (GeoTiffFile f = GeoTiffFile.open(p)) {
                System.out.print(structure(f).toText());
                for (int b = 0; b < f.getBandCount(); b++) {
                    System.out.print("\n" + statistics(f, b).toText());
                }
            } catch (IOException ex) {
                System.out.println(p + ": " + ex.getMessage());
            }
            System.out.println();
        }
    }
}
