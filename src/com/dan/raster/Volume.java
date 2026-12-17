package com.dan.raster;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.stream.IntStream;

/**
 * Was innerhalb eines Umrisses zwischen einem Raster und einer Bezugsfläche
 * liegt. Jede Zelle zählt als Säule über ihrer wahren Fläche am Boden, Zellen
 * am Rand mit dem Teil, der innerhalb liegt. Unveränderlich.
 */
public final class Volume {

    /** Die Fläche, von der aus gemessen wird. */
    public sealed interface Base permits Level, Plane, Surface { }

    /** Eine feste Höhe, in der Einheit der Werte. */
    public record Level(double height) implements Base { }

    /** Eine Ebene über den Zellen des Rasters. */
    public record Plane(double height, double perColumn, double perRow) implements Base {
        double at(double col, double row) {
            return height + perColumn * col + perRow * row;
        }
    }

    /** Ein anderes Raster, etwa dasselbe Gelände zu einer anderen Zeit; es bleibt geöffnet. */
    public record Surface(Raster raster) implements Base { }

    private static final int STEP_CELLS = 2 << 20;
    private static final int RIM_POINTS = 20_000;

    private double area;
    private double empty;
    private double above;
    private double below;
    private double areaAbove;
    private double sum;
    private double ground;
    private double min = Double.POSITIVE_INFINITY;
    private double max = Double.NEGATIVE_INFINITY;
    private long cells;
    private final boolean cubic;

    private Volume(boolean cubic) {
        this.cubic = cubic;
    }

    /**
     * Rechnet über alle Zellen des Umrisses in voller Auflösung.
     *
     * @param outline in Zellen von {@code raster}
     * @return {@code null}, wenn abgebrochen
     * @throws com.dan.geotiff.GeoTiffException wenn der Umriss neben dem Raster liegt oder die Bezugsfläche nicht passt
     */
    public static Volume of(Raster raster, Outline outline, Base base, BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        RasterLocation place = raster.getMetadata().getLocation();
        int[] t = outline.touched(raster.getWidth(), raster.getHeight());
        if (t[2] == 0 || t[3] == 0) {
            throw new com.dan.geotiff.GeoTiffException("Der Umriss liegt neben dem Raster");
        }
        double metres = raster.getMetadata().getMetresPerValue();
        double own = metres == metres ? metres : 1;
        Raster other = base instanceof Surface s ? RasterLoader.align(s.raster, place) : null;
        double theirs = 1; // andere Einheit der Bezugsfläche, in der des Rasters
        if (other != null) {
            double m = other.getMetadata().getMetresPerValue();
            theirs = metres == metres && m == m ? m / metres : 1;
        }
        double factor = theirs;
        CellArea areas = new CellArea(place, t[0], t[1], t[2], t[3]);
        Volume all = new Volume(metres == metres);
        int w = t[2];
        int step = Math.max(1, Math.min(t[3], STEP_CELLS / w));
        for (int y = 0; y < t[3]; y += step) {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            int n = Math.min(step, t[3] - y);
            int top = t[1] + y;
            // Für die Oberfläche je eine Zelle mehr nach allen Seiten
            int x0 = Math.max(0, t[0] - 1);
            int y0 = Math.max(0, top - 1);
            int zw = Math.min(raster.getWidth(), t[0] + w + 1) - x0;
            int zh = Math.min(raster.getHeight(), top + n + 1) - y0;
            float[] z = new float[Math.multiplyExact(zw, zh)];
            raster.readUpright(x0, y0, zw, zh, z);
            float[] b = other == null ? null : new float[w * n];
            if (other != null) {
                other.readUpright(t[0], top, w, n, b);
            }
            int first = y;
            Volume[] rows = new Volume[n];
            IntStream.range(0, n).parallel().forEach(r -> {
                Volume v = new Volume(all.cubic);
                rows[r] = v;
                double[] part = new double[w];
                double[] size = new double[w];
                outline.coverage(top + r, t[0], part);
                areas.row(first + r, size);
                double[] g = place.groundAt(t[0] + w / 2.0, top + r + 0.5);
                for (int i = 0; i < w; i++) {
                    if (part[i] > 0) {
                        int at = (top + r - y0) * zw + t[0] + i - x0;
                        double base0 = switch (base) {
                            case Level l -> l.height;
                            case Plane p -> p.at(t[0] + i + 0.5, top + r + 0.5);
                            case Surface s -> b[r * w + i] * factor;
                        };
                        v.add(z[at], base0, part[i] * size[i], own, steepness(z, at, zw, zh, g, own));
                    }
                }
            });
            for (Volume v : rows) {
                all.add(v); // der Reihe nach, damit das Ergebnis nicht von der Zahl der Prozessoren abhängt
            }
            if (progress != null) {
                progress.accept((double) (y + n) / t[3]);
            }
        }
        return all;
    }

    private void add(float z, double base, double size, double metres, double slope) {
        if (z != z || base != base) {
            empty += size;
            return;
        }
        cells++;
        area += size;
        sum += z * size;
        ground += size * slope;
        min = Math.min(min, z);
        max = Math.max(max, z);
        double h = (z - base) * metres * size;
        if (h > 0) {
            above += h;
            areaAbove += size;
        } else {
            below -= h;
        }
    }

    private void add(Volume v) {
        area += v.area;
        empty += v.empty;
        above += v.above;
        below += v.below;
        areaAbove += v.areaAbove;
        sum += v.sum;
        ground += v.ground;
        min = Math.min(min, v.min);
        max = Math.max(max, v.max);
        cells += v.cells;
    }

    /**
     * Wie viel größer die Oberfläche einer Zelle ist als ihr Grundriss. Jedes Viertel neigt sich zu seinen beiden Nachbarn
     * hin; dadurch zählen auch Grate und Rinnen voll.
     */
    private static double steepness(float[] z, int at, int w, int h, double[] g, double metres) {
        int col = at % w;
        int row = at / w;
        double here = z[at];
        double west = col > 0 ? here - z[at - 1] : Double.NaN;
        double east = col < w - 1 ? z[at + 1] - here : Double.NaN;
        double north = row > 0 ? here - z[at - w] : Double.NaN;
        double south = row < h - 1 ? z[at + w] - here : Double.NaN;
        west = west == west ? west : east == east ? east : 0;
        east = east == east ? east : west;
        north = north == north ? north : south == south ? south : 0;
        south = south == south ? south : north;
        double flat = Math.abs(g[0] * g[3] - g[2] * g[1]);
        double total = 0;
        for (int k = 0; k < 4; k++) {
            double p = ((k & 1) == 0 ? west : east) * metres;
            double q = ((k & 2) == 0 ? north : south) * metres;
            double a = g[2] * q - p * g[3];
            double b = p * g[1] - g[0] * q;
            total += Math.sqrt(a * a + b * b + flat * flat);
        }
        return total / 4 / flat;
    }

    // ------------------------------------------------------------------ Bezugsflächen aus dem Rand

    /** Die Werte am Rand eines Umrisses: kleinster, größter und die Ebene, die ihm am nächsten kommt; {@code null}, wenn dort keine sind. */
    public record Rim(double low, double high, Plane plane) { }

    public static Rim rim(Raster raster, Outline outline) throws IOException {
        double[] p = outline.getPoints();
        int n = p.length / 2;
        double length = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            length += Math.hypot(p[2 * j] - p[2 * i], p[2 * j + 1] - p[2 * i + 1]);
        }
        double step = Math.max(0.5, length / RIM_POINTS);
        java.util.stream.DoubleStream.Builder at = java.util.stream.DoubleStream.builder();
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            int parts = (int) Math.max(1, Math.ceil(Math.hypot(p[2 * j] - p[2 * i], p[2 * j + 1] - p[2 * i + 1]) / step));
            for (int k = 0; k < parts; k++) {
                double f = (double) k / parts;
                at.add(p[2 * i] + (p[2 * j] - p[2 * i]) * f);
                at.add(p[2 * i + 1] + (p[2 * j + 1] - p[2 * i + 1]) * f);
            }
        }
        double[] cells = at.build().toArray();
        float[] v = Profile.values(raster, cells, () -> false);
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        double[] m = new double[3];
        int count = 0;
        for (int i = 0; i < v.length; i++) {
            if (v[i] == v[i]) {
                low = Math.min(low, v[i]);
                high = Math.max(high, v[i]);
                m[0] += cells[2 * i];
                m[1] += cells[2 * i + 1];
                m[2] += v[i];
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        for (int i = 0; i < 3; i++) {
            m[i] /= count;
        }
        double cc = 0;
        double cr = 0;
        double rr = 0;
        double cz = 0;
        double rz = 0;
        for (int i = 0; i < v.length; i++) {
            if (v[i] == v[i]) {
                double c = cells[2 * i] - m[0];
                double r = cells[2 * i + 1] - m[1];
                double z = v[i] - m[2];
                cc += c * c;
                cr += c * r;
                rr += r * r;
                cz += c * z;
                rz += r * z;
            }
        }
        double det = cc * rr - cr * cr;
        boolean flat = !(det > 1e-9 * cc * rr);
        double a = flat ? 0 : (cz * rr - rz * cr) / det;
        double b = flat ? 0 : (rz * cc - cz * cr) / det;
        return new Rim(low, high, new Plane(m[2] - a * m[0] - b * m[1], a, b));
    }

    // ------------------------------------------------------------------ Angaben

    /** {@code true}: Die Werte sind Längen, die Rauminhalte sind Kubikmeter; sonst Wert mal Quadratmeter. */
    public boolean isCubic() { return cubic; }

    /** Zellen mit Daten, die wenigstens zum Teil innerhalb liegen. */
    public long getCells() { return cells; }

    /** Fläche mit Daten in Quadratmetern. */
    public double getArea() { return area; }

    /** Fläche ohne Daten in Quadratmetern. */
    public double getEmpty() { return empty; }

    /** Rauminhalt über der Bezugsfläche. */
    public double getAbove() { return above; }

    /** Rauminhalt unter der Bezugsfläche, positiv. */
    public double getBelow() { return below; }

    /** Fläche, auf der die Werte über der Bezugsfläche liegen. */
    public double getAreaAbove() { return areaAbove; }

    public double getMin() { return cells == 0 ? Double.NaN : min; }

    public double getMax() { return cells == 0 ? Double.NaN : max; }

    /** Mittelwert, gewichtet mit der Fläche. */
    public double getMean() { return sum / area; }

    /** Oberfläche des Geländes in Quadratmetern. */
    public double getSurface() { return ground; }
}
