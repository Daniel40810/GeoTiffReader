package com.dan.raster;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.stream.IntStream;

import com.dan.geotiff.GeoTiffFile.CellRow;
import com.dan.raster.Analysis.Gradient;

/**
 * Das Ergebnis einer Auswertung als Raster. Es liegt nirgends fertig vor:
 * Jeder Ausschnitt wird aus den Höhen gerechnet, wenn er gebraucht wird, immer
 * in voller Auflösung. Dadurch braucht eine Auswertung weder Platz auf der
 * Platte noch mehr Arbeitsspeicher als eine Datei.
 * <p>
 * Am Rand des Rasters werden die fehlenden Nachbarn geradlinig ergänzt, neben
 * Löchern gilt die Höhe der Zelle selbst, beides wie in GDAL mit
 * {@code -compute_edges}. Eine Krümmung braucht alle acht Nachbarn.
 */
final class AnalysisCells implements Cells {

    /** So viele Zellen gehen mindestens auf einmal durch. */
    private static final int STEP_CELLS = 4 << 20;
    /** Zeilen, die ein Thread am Stück rechnet. */
    private static final int CHUNK = 16;

    private Raster source;
    private boolean repeat;
    private final int width;
    private final int height;
    private final int[] block;
    private final Analysis analysis;
    private final CellGround ground;
    /** Es zählen nur Zellen, deren acht Nachbarn alle da sind. */
    private final boolean complete;
    /** Meter je Wert. */
    private final double metres;
    // Schummerung: Licht nach Osten, Norden und oben
    private final double lightE;
    private final double lightN;
    private final double lightZ;
    private final double side;

    AnalysisCells(Raster source, Analysis analysis) {
        this.source = source;
        this.analysis = analysis;
        complete = analysis.kind() == Analysis.Kind.CURVATURE;
        width = source.getWidth();
        height = source.getHeight();
        block = source.getBlockSize();
        ground = new CellGround(source.getMetadata().getLocation(), source.isFlippedX(), source.isFlippedY());
        double m = source.getMetadata().getMetresPerValue();
        metres = (Double.isNaN(m) ? 1 : m) * (analysis.kind() == Analysis.Kind.HILLSHADE ? analysis.factor() : 1);
        double a = Math.toRadians(analysis.azimuth());
        double h = Math.toRadians(analysis.altitude());
        side = Math.cos(h);
        lightE = side * Math.sin(a);
        lightN = side * Math.cos(a);
        lightZ = Math.sin(h);
    }

    private Raster source() throws IOException {
        Raster s = source;
        if (s == null) {
            throw new IOException("Das Raster ist geschlossen");
        }
        return s;
    }

    @Override
    public int getLevelCount() { return 1; }

    @Override
    public int getWidth(int level) { return width; }

    @Override
    public int getHeight(int level) { return height; }

    @Override
    public int[] getBlockSize(int level) { return block.clone(); }

    @Override
    public double getScale() { return 1; }

    @Override
    public double getOffset() { return 0; }

    @Override
    public boolean isNoDataKnown() { return true; }

    @Override
    public boolean isWhole() { return analysis.kind() == Analysis.Kind.HILLSHADE; }

    @Override
    public boolean isDirect() {
        Raster s = source;
        return s != null && s.isDirect();
    }

    // ------------------------------------------------------------------ Ausschnitte

    @Override
    public void read(int level, int x, int y, int w, int h, float[] out) throws IOException {
        scan(level, x, y, w, h, (cx, cy, v, n) -> {
            int o = cy * w + cx;
            for (int i = 0; i < n; i++) {
                out[o + i] = (float) v[i];
            }
        });
    }

    @Override
    public void scan(int level, int x, int y, int w, int h, CellRow sink) throws IOException {
        // Dazu je eine Zelle Rand; am Rand des Rasters mindestens zwei, damit sich die nächste ergänzen lässt
        int zx = Math.max(0, Math.min(x - 1, width - 2));
        int zy = Math.max(0, Math.min(y - 1, height - 2));
        int zw = Math.min(width, Math.max(x + w + 1, 2)) - zx;
        int zh = Math.min(height, Math.max(y + h + 1, 2)) - zy;
        float[] z = new float[Math.multiplyExact(zw, zh)];
        source().readShown(zx, zy, zw, zh, z);
        compute(new Window(z, zx, zy, zw), x, y, w, h, 0, sink);
    }

    /** Höhen eines Ausschnitts, zeilenweise; in {@code z[0]} steht die Zelle ({@code x}, {@code y}). */
    private record Window(float[] z, int x, int y, int w) { }

    /**
     * Geht das Raster in Streifen durch. Die letzten beiden Zeilen eines Streifens bleiben für den nächsten stehen,
     * deshalb wird kein Datenblock zweimal gelesen; gerechnet wird immer eine Zeile weniger weit, als gelesen ist.
     */
    @Override
    public boolean pass(BooleanSupplier cancelled, DoubleConsumer progress, CellRow sink) throws IOException {
        Raster s = source();
        int step = s.rowsPerStep(STEP_CELLS);
        float[] z = new float[Math.multiplyExact(width, Math.min(height, step + 2))];
        float[] next = step >= height ? z : new float[Math.multiplyExact(width, step)];
        int kept = 0;
        for (int y = 0; y < height; y += step) {
            if (cancelled.getAsBoolean()) {
                return false;
            }
            int n = Math.min(step, height - y);
            s.readShown(0, y, width, n, next);
            if (!s.isNoDataSettled() && ValueDistribution.mayHideNoData(next, n * width)) {
                if (!s.settleNoData(cancelled)) {
                    return false;
                }
                repeat = s.getGuessedNoData() != null;
                if (repeat) {
                    return true;
                }
            }
            if (next != z) {
                System.arraycopy(next, 0, z, kept * width, n * width);
            }
            int first = y - kept;
            int rows = kept + n;
            boolean end = y + n == height;
            int from = y == 0 ? 0 : y - 1;
            int to = end ? height : y + n - 1;
            if (to > from) {
                compute(new Window(z, 0, first, width), 0, from, width, to - from, from, sink);
            }
            if (!end) {
                kept = Math.min(2, rows);
                System.arraycopy(z, (rows - kept) * width, z, 0, kept * width);
            }
            if (progress != null) {
                progress.accept((double) (y + n) / height);
            }
        }
        return true;
    }

    @Override
    public boolean mustRepeat() {
        boolean r = repeat;
        repeat = false;
        return r;
    }

    @Override
    public int rowsPerStep(int cells) {
        Raster s = source;
        return s == null ? height : s.rowsPerStep(cells);
    }

    /** @param shift wird auf die Zeilennummern aufgeschlagen, die {@code sink} bekommt */
    private void compute(Window in, int x, int y, int w, int h, int shift, CellRow sink) {
        int chunks = (h + CHUNK - 1) / CHUNK;
        IntStream range = IntStream.range(0, chunks);
        (chunks > 1 ? range.parallel() : range).forEach(k -> {
            float[] a = new float[w + 2];
            float[] b = new float[w + 2];
            float[] c = new float[w + 2];
            double[] out = new double[w];
            double[] factors = new double[Math.max(4, w * ground.stride())];
            int from = k * CHUNK;
            fill(in, x, y + from - 1, a);
            fill(in, x, y + from, b);
            for (int r = from; r < Math.min(h, from + CHUNK); r++) {
                fill(in, x, y + r + 1, c);
                if (analysis.kind() != Analysis.Kind.ROUGHNESS && analysis.kind() != Analysis.Kind.POSITION) {
                    ground.row(x, y + r, w, factors);
                }
                row(a, b, c, w, factors, out);
                sink.accept(0, shift + r, out, w);
                float[] t = a;
                a = b;
                b = c;
                c = t;
            }
        });
    }

    /** Eine Zeile der Höhen mit je einer Zelle mehr an beiden Enden; was außerhalb des Rasters liegt, wird geradlinig ergänzt. */
    private void fill(Window in, int x, int row, float[] out) {
        if (row < 0 || row >= height) {
            int edge = row < 0 ? 0 : height - 1;
            fill(in, x, edge, out);
            float[] inner = out.clone();
            if (height > 1) {
                fill(in, x, row < 0 ? 1 : height - 2, inner);
            }
            for (int i = 0; i < out.length; i++) {
                out[i] = beyond(out[i], inner[i]);
            }
            return;
        }
        int from = Math.max(0, x - 1);
        int to = Math.min(width, x + out.length - 1);
        int at = (row - in.y) * in.w - in.x;
        System.arraycopy(in.z, at + from, out, from - x + 1, to - from);
        if (x == 0) {
            out[0] = beyond(out[1], in.z[at + Math.min(1, width - 1)]);
        }
        if (x + out.length - 2 == width) {
            int last = out.length - 1;
            out[last] = beyond(out[last - 1], in.z[at + Math.max(0, width - 2)]);
        }
    }

    /** Höhe einer Zelle gleich außerhalb des Rasters. */
    private float beyond(float edge, float inner) {
        return complete ? Float.NaN : 2 * edge - inner;
    }

    // ------------------------------------------------------------------ Stichprobe

    @Override
    public void sample(int level, int[] cols, int[] rows, float[] out) throws IOException {
        int[] allCols = around(cols, width);
        int[] allRows = around(rows, height);
        float[] z = new float[Math.multiplyExact(allCols.length, allRows.length)];
        source().sampleShown(allCols, allRows, z);
        IntStream.range(0, rows.length).parallel().forEach(j -> {
            float[][] near = new float[3][3];
            double[] one = new double[1];
            double[] factors = new double[4];
            int[] lines = new int[3];
            boolean[] outside = new boolean[3];
            for (int k = 0; k < 3; k++) {
                int r = rows[j] + k - 1;
                outside[k] = r < 0 || r >= height;
                lines[k] = outside[k] ? -1 : Arrays.binarySearch(allRows, r) * allCols.length;
            }
            for (int i = 0; i < cols.length; i++) {
                for (int k = 0; k < 3; k++) {
                    if (!outside[k]) {
                        pick(z, lines[k], allCols, cols[i], near[k]);
                    }
                }
                for (int k = 0; k < 3; k += 2) {
                    for (int q = 0; q < 3 && outside[k]; q++) {
                        near[k][q] = beyond(near[1][q], near[height > 1 ? 2 - k : 1][q]);
                    }
                }
                ground.row(cols[i], rows[j], 1, factors);
                row(near[0], near[1], near[2], 1, factors, one);
                out[j * cols.length + i] = (float) one[0];
            }
        });
    }

    private void pick(float[] z, int line, int[] allCols, int col, float[] out) {
        int at = line + Arrays.binarySearch(allCols, col);
        out[1] = z[at];
        boolean left = col > 0;
        boolean right = col < width - 1;
        out[0] = left ? z[at - 1] : beyond(z[at], right ? z[at + 1] : z[at]);
        out[2] = right ? z[at + 1] : beyond(z[at], left ? z[at - 1] : z[at]);
    }

    /** Jede Stelle mit ihren beiden Nachbarn, aufsteigend und ohne Wiederholung. */
    private static int[] around(int[] at, int limit) {
        return Arrays.stream(at).flatMap(a -> IntStream.rangeClosed(a - 1, a + 1)).filter(a -> a >= 0 && a < limit).sorted().distinct().toArray();
    }

    @Override
    public long sampleCost(int level, int[] cols, int[] rows) {
        Raster s = source;
        return s == null ? 0 : s.sampleCost(around(cols, width), around(rows, height));
    }

    // ------------------------------------------------------------------ Formeln

    private static final double DEGREES = 180 / Math.PI;

    /**
     * Rechnet {@code n} Zellen einer Zeile.
     *
     * @param a Zeile darüber; die Zelle {@code i} steht an Stelle {@code i + 1}
     * @param b die Zeile selbst
     * @param c Zeile darunter
     * @param g Faktoren aus {@link CellGround#row}
     */
    private void row(float[] a, float[] b, float[] c, int n, double[] g, double[] out) {
        boolean horn = analysis.gradient() == Gradient.HORN;
        int stride = n == 1 ? 0 : ground.stride();
        for (int i = 0; i < n; i++) {
            double z4 = b[i + 1];
            if (z4 != z4) {
                out[i] = Double.NaN;
                continue;
            }
            double z0 = a[i];
            double z1 = a[i + 1];
            double z2 = a[i + 2];
            double z3 = b[i];
            double z5 = b[i + 2];
            double z6 = c[i];
            double z7 = c[i + 1];
            double z8 = c[i + 2];
            double all = z0 + z1 + z2 + z3 + z5 + z6 + z7 + z8;
            if (all != all) {
                if (complete) {
                    out[i] = Double.NaN;
                    continue;
                }
                z0 = z0 == z0 ? z0 : z4;
                z1 = z1 == z1 ? z1 : z4;
                z2 = z2 == z2 ? z2 : z4;
                z3 = z3 == z3 ? z3 : z4;
                z5 = z5 == z5 ? z5 : z4;
                z6 = z6 == z6 ? z6 : z4;
                z7 = z7 == z7 ? z7 : z4;
                z8 = z8 == z8 ? z8 : z4;
            }
            switch (analysis.kind()) {
                case SLOPE, ASPECT, HILLSHADE -> {
                    double dc = horn ? (z2 + 2 * z5 + z8 - z0 - 2 * z3 - z6) / 8 : (z5 - z3) / 2;
                    double dr = horn ? (z6 + 2 * z7 + z8 - z0 - 2 * z1 - z2) / 8 : (z7 - z1) / 2;
                    int q = i * stride;
                    double east = (dc * g[q] + dr * g[q + 1]) * metres;
                    double north = (dc * g[q + 2] + dr * g[q + 3]) * metres;
                    out[i] = switch (analysis.kind()) {
                        case SLOPE -> slope(east, north);
                        case ASPECT -> aspect(east, north);
                        default -> Math.floor(light(east, north) + 0.5);
                    };
                }
                case ROUGHNESS -> out[i] = switch (analysis.variant()) {
                    case RILEY -> Math.sqrt(square(z0 - z4) + square(z1 - z4) + square(z2 - z4) + square(z3 - z4)
                            + square(z5 - z4) + square(z6 - z4) + square(z7 - z4) + square(z8 - z4));
                    case WILSON -> (Math.abs(z0 - z4) + Math.abs(z1 - z4) + Math.abs(z2 - z4) + Math.abs(z3 - z4)
                            + Math.abs(z5 - z4) + Math.abs(z6 - z4) + Math.abs(z7 - z4) + Math.abs(z8 - z4)) / 8;
                    default -> Math.max(z4, Math.max(Math.max(Math.max(z0, z1), Math.max(z2, z3)), Math.max(Math.max(z5, z6), Math.max(z7, z8))))
                            - Math.min(z4, Math.min(Math.min(Math.min(z0, z1), Math.min(z2, z3)), Math.min(Math.min(z5, z6), Math.min(z7, z8))));
                };
                case POSITION -> out[i] = z4 - (z0 + z1 + z2 + z3 + z5 + z6 + z7 + z8) / 8;
                case CURVATURE -> out[i] = curvature(z0, z1, z2, z3, z4, z5, z6, z7, z8, g, i * stride);
            }
        }
    }

    private static double square(double v) {
        return v * v;
    }

    private double slope(double east, double north) {
        double s = Math.sqrt(east * east + north * north);
        return analysis.variant() == Analysis.Variant.PERCENT ? 100 * s : Math.atan(s) * DEGREES;
    }

    /** Richtung, in die der Hang abfällt. */
    private static double aspect(double east, double north) {
        if (east == 0 && north == 0) {
            return Double.NaN;
        }
        double d = Math.atan2(-east, -north) * DEGREES;
        d = d < 0 ? d + 360 : d;
        return (float) d >= 360 ? 0 : d + 0.0; // ohne den Zusatz stünde genau im Norden −0
    }

    /** Helligkeit von 1 bis 255, in den Fassungen von GDAL; 0 bleibt frei, dort heißt das „keine Daten“. */
    private double light(double east, double north) {
        double s = east * east + north * north;
        double lit = (lightZ - east * lightE - north * lightN) / Math.sqrt(1 + s);
        switch (analysis.variant()) {
            case COMBINED -> {
                double v = 1 - Math.acos(Math.max(-1, Math.min(1, lit))) * Math.atan(Math.sqrt(s)) * 4 / (Math.PI * Math.PI);
                return v <= 0 ? 1 : 1 + 254 * v;
            }
            case MULTIPLE -> {
                if (s == 0) {
                    return 1 + 254 * lightZ;
                }
                // Je mehr ein Hang einem der vier Lichter zu- oder abgewandt ist, desto mehr zählt es
                double h = side * Math.sqrt(0.5);
                double both = east * north;
                double sum = (s / 2 + both) * Math.max(0, lightZ + (east + north) * h)
                        + east * east * Math.max(0, lightZ + east * side)
                        + (s / 2 - both) * Math.max(0, lightZ + (east - north) * h)
                        + north * north * Math.max(0, lightZ - north * side);
                return 1 + 127 * sum / s / Math.sqrt(1 + s);
            }
            case SOFT -> {
                double turn = Math.abs(Math.atan2(-east, -north) - Math.toRadians(analysis.azimuth())) % (2 * Math.PI);
                turn = turn > Math.PI ? 2 * Math.PI - turn : turn;
                return 255 * (1 - Math.atan(Math.sqrt(s)) * 2 / Math.PI * (turn / Math.PI));
            }
            default -> {
                return lit <= 0 ? 1 : 1 + 254 * lit;
            }
        }
    }

    /**
     * Krümmung der Fläche zweiten Grades, die nach Evans am besten durch die neun Punkte geht, als Kehrwert des Radius.
     * Gewölbtes ist positiv. Wo es keine Fallrichtung gibt, gilt das Mittel aller Richtungen.
     */
    private double curvature(double z0, double z1, double z2, double z3, double z4, double z5, double z6, double z7, double z8, double[] g, int q) {
        double dc = (z2 + z5 + z8 - z0 - z3 - z6) / 6;
        double dr = (z6 + z7 + z8 - z0 - z1 - z2) / 6;
        double cc = (z0 + z2 + z3 + z5 + z6 + z8 - 2 * (z1 + z4 + z7)) / 3;
        double rr = (z0 + z1 + z2 + z6 + z7 + z8 - 2 * (z3 + z4 + z5)) / 3;
        double cr = (z0 + z8 - z2 - z6) / 4;
        double ec = g[q];
        double er = g[q + 1];
        double nc = g[q + 2];
        double nr = g[q + 3];
        double p = (dc * ec + dr * er) * metres;
        double t = (dc * nc + dr * nr) * metres;
        double ee = (ec * ec * cc + 2 * ec * er * cr + er * er * rr) * metres;
        double en = (ec * nc * cc + (ec * nr + er * nc) * cr + er * nr * rr) * metres;
        double nn = (nc * nc * cc + 2 * nc * nr * cr + nr * nr * rr) * metres;
        double s = p * p + t * t;
        double root = Math.sqrt(1 + s);
        Analysis.Variant v = s < 1e-12 ? Analysis.Variant.MEAN : analysis.variant();
        return switch (v) {
            case PROFILE -> -(p * p * ee + 2 * p * t * en + t * t * nn) / (s * root * root * root);
            case TANGENT -> -(t * t * ee - 2 * p * t * en + p * p * nn) / (s * root);
            default -> -((1 + t * t) * ee - 2 * p * t * en + (1 + p * p) * nn) / (2 * root * root * root);
        };
    }

    // ------------------------------------------------------------------ Ende

    /** Gibt auch die Höhen frei; was schon gerechnet im Speicher steht, bleibt benutzbar. */
    @Override
    public void close() throws IOException {
        Raster s = source;
        source = null;
        if (s != null) {
            s.close();
        }
    }
}
