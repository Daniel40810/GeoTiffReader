package com.dan.raster;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.stream.IntStream;

import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffFile;
import com.dan.geotiff.RasterSource;

/**
 * Ein Band einer Rasterdatei oder eine Auswertung davon, beliebig groß. Gelesen
 * wird nur, was gerade gebraucht wird: die Übersicht aus einer verkleinerten
 * Fassung, ein Ausschnitt in voller Auflösung direkt aus der Datei. Im Speicher
 * bleiben höchstens {@link #LEVEL_CELLS} Zellen.
 * <p>
 * Ein kleines Raster ist nach dem Laden vollständig. Bei einem großen liegt
 * zuerst nur eine Stichprobe vor; {@link #complete} liest es einmal ganz durch,
 * danach stimmen Wertebereich und Übersichten genau.
 * <p>
 * Zeile 0 ist der Nordrand, Spalte 0 der Westrand; Zellen ohne Daten sind
 * {@code NaN}.
 */
public final class Raster implements Closeable {

    /** Bis zu dieser Größe steht das ganze Raster im Speicher. */
    private static final int SMALL_CELLS = 4 << 20;
    /** Höchstens so viele Zellen hat die feinste selbst angelegte Übersicht; mit den gröberen sind es ein Drittel mehr. */
    private static final int LEVEL_CELLS = 32 << 20;
    /** Was darüber liegt, wird nicht mehr ganz durchgelesen, wenn die Datei Übersichten mitbringt. */
    private static final long SCAN_CELLS = 2_000_000_000L;
    /** So viele Zellen darf ein Ausschnitt höchstens aus der Datei holen. */
    private static final long WINDOW_CELLS = 24 << 20;
    private static final int PREVIEW_POINTS = 160_000;
    /** Zeit für die Stichprobe vor dem ersten Bild. */
    private static final long PREVIEW_NANOS = 450_000_000L;

    /** Eigene Fäden mit niedriger Priorität, damit das Durchlesen weder Oberfläche noch 3D-Bild ausbremst. */
    private static final ForkJoinPool POOL = new ForkJoinPool(Runtime.getRuntime().availableProcessors(), p -> {
        ForkJoinWorkerThread t = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(p);
        t.setName("Raster-" + t.getPoolIndex());
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    }, null, false);

    /** Eine Auflösungsstufe: in der Datei ({@code memory == null}) oder im Speicher. */
    private record Level(int factor, int width, int height, int fileLevel, MemoryLevel memory) { }

    private final Cells cells;
    private final RasterMetadataDTO metadata;
    private final int width;
    private final int height;
    private final boolean flipX;
    private final boolean flipY;
    private final double scale;
    private final double offset;
    private final Mix mix;
    /** So viele Bänder derselben Datei teilen sich Arbeitsspeicher und Zeit. */
    private final int share;

    private volatile List<Level> levels = List.of();
    private volatile ValueDistribution distribution = new ValueDistribution();
    private volatile Float sentinel;
    private volatile boolean complete;
    private volatile boolean closed;
    private volatile boolean stopped;
    /** Zählt, wie oft {@link #stop} gerufen wurde; was danach beginnt, betrifft es nicht. */
    private volatile int stops;
    private volatile boolean settled;
    private volatile Page page;
    /** Stichprobe für das erste Bild, bis die Datei durchgelesen ist. */
    private volatile RasterGrid preview;
    private Sampling sampling;
    private Runnable onClose;

    /** Zuletzt einzeln nachgeschlagener Bereich. */
    private record Page(int x, int y, int w, int h, float[] values) { }

    /** Die Zellen einer Stichprobe. */
    private record Sampling(Level level, int[] cols, int[] rows, int rx, int ry) { }

    /**
     * @param flipX die Spalten werden von rechts nach links gezeigt
     * @param mix   wie mehrere Zellen zu einer werden
     * @param share Zahl der Bänder, die zugleich geöffnet werden
     */
    Raster(Cells cells, RasterMetadataDTO metadata, boolean flipX, boolean flipY, Mix mix, int share) {
        this.cells = cells;
        this.metadata = metadata;
        this.flipX = flipX;
        this.flipY = flipY;
        width = cells.getWidth(0);
        height = cells.getHeight(0);
        scale = cells.getScale();
        offset = cells.getOffset();
        this.mix = mix;
        this.share = share;
        List<Level> own = new ArrayList<>();
        for (int l = 0; l < cells.getLevelCount(); l++) {
            int w = cells.getWidth(l);
            int h = cells.getHeight(l);
            int f = Math.max(1, (int) Math.round((double) width / w));
            if (Math.abs(w - (double) width / f) <= 1 && Math.abs(h - (double) height / f) <= 1) {
                own.add(new Level(f, w, h, l, null));
            }
        }
        levels = List.copyOf(own);
    }

    /**
     * Liest ein kleines Raster ganz, von einem großen eine Stichprobe für den Wertebereich.
     *
     * @param like ein schon geöffnetes Band derselben Datei, dessen Stichprobe gilt, oder {@code null}
     */
    void open(Raster like) throws IOException {
        if ((long) width * height <= SMALL_CELLS) {
            scan(1, null).run();
            return;
        }
        Level best = null;
        for (Level l : levels) {
            if (l.factor > 1 && (best == null || (long) best.width * best.height > SMALL_CELLS)) {
                best = l;
            }
        }
        if (best == null || (long) best.width * best.height > SMALL_CELLS) {
            sampling = like != null && like.sampling != null ? like.sampling : sampling(PREVIEW_POINTS);
            preview = sample(sampling);
            return;
        }
        // Eine Übersicht dieser Größe ist schnell gelesen und bleibt im Speicher: Aus ihr entsteht jedes Gesamtbild
        float[] values = new float[best.width * best.height];
        cells.read(best.fileLevel, 0, 0, best.width, best.height, values);
        estimate(values);
        display(values, values.length);
        Level kept = new Level(best.factor, best.width, best.height, best.fileLevel, new MemoryLevel(best.factor, best.width, best.height, values));
        Level was = best;
        levels = levels.stream().map(l -> l == was ? kept : l).toList();
    }

    /** Wie {@link #open}, aber ohne Vorschau: für ein Raster, das nur die Höhen für eine Auswertung liefert. */
    void openForAnalysis() throws IOException {
        if (!complete && (long) width * height <= SMALL_CELLS) {
            scan(1, null).run();
        }
    }

    private void estimate(float[] stored) {
        ValueDistribution raw = new ValueDistribution();
        raw.add(stored, stored.length);
        sentinel = noDataUnknown() ? raw.guessNoData() : null;
        if (sentinel == null && scale == 1 && offset == 0) {
            distribution = raw;
            return;
        }
        float[] shown = stored.clone();
        display(shown, shown.length);
        ValueDistribution d = new ValueDistribution();
        d.add(shown, shown.length);
        distribution = d;
    }

    private boolean noDataUnknown() {
        return !cells.isNoDataKnown();
    }

    /** Macht aus gespeicherten Werten die angezeigten: NoData leer, Skalierung angewandt. */
    private void display(float[] v, int n) {
        Float s = sentinel;
        boolean scaled = scale != 1 || offset != 0;
        for (int i = 0; i < n; i++) {
            if (s != null && v[i] == s || Float.isInfinite(v[i])) {
                v[i] = Float.NaN;
            } else if (scaled) {
                v[i] = (float) (v[i] * scale + offset);
            }
        }
    }

    // ------------------------------------------------------------------ Durchlesen

    /** {@code true}: Wertebereich und Übersichten beruhen auf allen Zellen, nicht auf einer Stichprobe. */
    public boolean isComplete() {
        return complete;
    }

    /**
     * Liest das ganze Band einmal durch und ersetzt die Stichprobe. Dauert bei 100 Millionen Zellen etwa eine Sekunde;
     * nicht im Oberflächen-Thread aufrufen. {@link #stop} und {@link #close} brechen den Vorgang ab.
     *
     * @param progress erhält Werte von 0 bis 1, oder {@code null}
     * @return {@code false}, wenn abgebrochen oder nicht nötig
     */
    public boolean complete(DoubleConsumer progress) throws IOException {
        Runnable result = readAll(progress);
        if (result != null) {
            result.run();
        }
        return result != null;
    }

    /** Wie {@link #complete}; was gelesen wurde, gilt aber erst, wenn der Aufrufer das Ergebnis laufen lässt. */
    Runnable readAll(DoubleConsumer progress) throws IOException {
        if (complete || closed) {
            return null;
        }
        stopped = false;
        // Reichen die Übersichten der Datei, oder klafft zwischen ihnen und der vollen Auflösung eine zu große Lücke?
        boolean pyramid = levels.stream().anyMatch(l -> l.factor > 1 && l.factor <= 8)
                && levels.stream().anyMatch(l -> (long) l.width * l.height <= SMALL_CELLS);
        if (pyramid && (long) width * height > SCAN_CELLS) {
            complete = true;
            return null;
        }
        int factor = 4;
        while (((long) width + factor - 1) / factor * (((long) height + factor - 1) / factor) > LEVEL_CELLS / share && factor < 128) {
            factor *= 2;
        }
        int f = pyramid ? 0 : factor;
        try {
            return call(() -> scan(f, progress));
        } catch (IOException | RuntimeException ex) {
            if (closed) {
                return null;
            }
            throw ex;
        }
    }

    /** Bricht ein laufendes {@link #complete} ab; das Raster bleibt mit der Stichprobe benutzbar. */
    public void stop() {
        stopped = true;
        stops++;
        cells.stop();
    }

    private static <T> T call(Callable<T> task) throws IOException {
        try {
            return POOL.submit(task).get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Unterbrochen", ex);
        } catch (ExecutionException ex) {
            Throwable c = ex.getCause();
            while (c instanceof RuntimeException && c.getCause() != null) {
                c = c.getCause();
            }
            if (c instanceof IOException io) {
                throw io;
            }
            throw new IOException(c.toString(), c);
        }
    }

    /**
     * @param factor Verkleinerung der ersten eigenen Übersicht, 1 = das Raster selbst, 0 = keine
     * @return setzt das Ergebnis in Kraft; {@code null}, wenn abgebrochen
     */
    private Runnable scan(int factor, DoubleConsumer progress) throws IOException {
        while (true) {
            BandScan s = new BandScan(cells, sentinel).withDistribution();
            if (factor > 0) {
                s.withReduction(factor, mix);
            }
            if (!s.run(() -> closed || stopped, progress)) {
                return null;
            }
            if (sentinel == null && noDataUnknown()) {
                Float found = s.storedDistribution().guessNoData();
                if (found != null) {
                    sentinel = found; // in der Stichprobe nicht vorgekommen: noch einmal, diesmal ohne diesen Wert
                    continue;
                }
            }
            List<Level> all = new ArrayList<>(factor == 1 ? List.of() : levels);
            if (factor > 0) {
                for (MemoryLevel m : s.levels()) {
                    if (factor > 1 || m.factor() == 1) {
                        all.add(new Level(m.factor(), m.width(), m.height(), -1, m));
                    }
                }
            }
            ValueDistribution found = s.distribution();
            return () -> {
                levels = List.copyOf(all);
                distribution = found;
                page = null;
                complete = true;
                preview = null;
            };
        }
    }

    // ------------------------------------------------------------------ Angaben

    public int getWidth() { return width; }

    public int getHeight() { return height; }

    public RasterMetadataDTO getMetadata() { return metadata; }

    /** Verteilung der Werte; bis {@link #isComplete} aus einer Stichprobe. */
    public ValueDistribution getDistribution() { return distribution; }

    /** {@code true}: Es kommen nur ganze Zahlen vor. */
    public boolean isWhole() { return cells.isWhole(); }

    /**
     * Wie {@link #getDistribution}, aber immer aus allen Zellen; dafür wird das Raster nötigenfalls durchgelesen.
     *
     * @return {@code null}, wenn abgebrochen
     */
    ValueDistribution exactDistribution(BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        if (complete) {
            return distribution;
        }
        if (!isNoDataSettled() && !settleNoData(cancelled)) {
            return null;
        }
        BandScan s = new BandScan(cells, sentinel).withDistribution();
        return s.run(cancelled, progress) ? s.distribution() : null;
    }

    /** Wert, der ohne Angabe in der Datei als „keine Daten“ erkannt wurde, so wie er dort steht, oder {@code null}. */
    public Float getGuessedNoData() { return sentinel; }

    public boolean isClosed() { return closed; }

    /** {@code true}: Jede Zelle hat einen Wert. Bis {@link #isComplete} ist das nicht sicher, dann {@code false}. */
    public boolean isGapless() {
        return complete && distribution.getCount() == (long) width * height;
    }

    /** Wert an (Spalte, Zeile); {@code NaN} = keine Daten oder nicht mehr lesbar. */
    public float getElevation(int x, int y) {
        int fx = flipX ? width - 1 - x : x;
        int fy = flipY ? height - 1 - y : y;
        Level first = levels.get(0);
        if (first.memory != null) {
            return first.memory.values()[fy * width + fx];
        }
        Page p = page;
        if (p == null || fx < p.x || fy < p.y || fx >= p.x + p.w || fy >= p.y + p.h) {
            // Am günstigsten ist ein ganzer Datenblock: Entpackt wird er ohnehin
            int[] block = cells.getBlockSize(0);
            int pw = Math.max(64, Math.min(1024, block[0]));
            int ph = Math.max(64, Math.min(1024, block[1]));
            int px = fx / pw * pw;
            int py = fy / ph * ph;
            int w = Math.min(pw, width - px);
            int h = Math.min(ph, height - py);
            float[] v = new float[w * h];
            try {
                cells.read(0, px, py, w, h, v);
            } catch (IOException ex) {
                return Float.NaN;
            }
            display(v, v.length);
            p = new Page(px, py, w, h, v);
            page = p;
        }
        return p.values[(fy - p.y) * p.w + fx - p.x];
    }

    // ------------------------------------------------------------------ Für Auswertungen

    /** {@code true}: Die Datei zählt ihre Spalten andersherum, als sie gezeigt werden. */
    boolean isFlippedX() { return flipX; }

    boolean isFlippedY() { return flipY; }

    boolean isDirect() { return levels.get(0).memory != null || cells.isDirect(); }

    int[] getBlockSize() { return cells.getBlockSize(0); }

    int rowsPerStep(int count) { return cells.rowsPerStep(count); }

    long sampleCost(int[] cols, int[] rows) {
        return levels.get(0).memory != null ? (long) cols.length * rows.length : cells.sampleCost(0, cols, rows);
    }

    /** Wie mehrere Zellen zu einer werden. */
    Mix getMix() { return mix; }

    /**
     * Ein Ausschnitt in voller Auflösung und in der Zellfolge der Datei, die Werte so, wie sie gezeigt werden. Taucht zum
     * ersten Mal ein Wert auf, der ohne Vermerk „keine Daten“ bedeuten könnte, wird das zuerst geklärt.
     */
    void readShown(int x, int y, int w, int h, float[] out) throws IOException {
        MemoryLevel m = levels.get(0).memory;
        if (m == null) {
            cells.read(0, x, y, w, h, out);
            if (!isNoDataSettled() && ValueDistribution.mayHideNoData(out, w * h)) {
                int before = stops;
                synchronized (cells) {
                    if (!isNoDataSettled()) {
                        settleNoData(() -> closed || stops != before);
                    }
                }
            }
            display(out, w * h);
            return;
        }
        for (int r = 0; r < h; r++) {
            System.arraycopy(m.values(), (y + r) * width + x, out, r * w, w);
        }
    }

    /** Wie {@link #readShown} für die Kreuzungen einzelner Spalten und Zeilen, beide aufsteigend. */
    void sampleShown(int[] cols, int[] rows, float[] out) throws IOException {
        MemoryLevel m = levels.get(0).memory;
        if (m == null) {
            cells.sample(0, cols, rows, out);
            int n = cols.length * rows.length;
            if (!isNoDataSettled() && ValueDistribution.mayHideNoData(out, n)) {
                ValueDistribution d = new ValueDistribution();
                d.add(out, n);
                sentinel = d.guessNoData();
            }
            display(out, n);
            return;
        }
        for (int r = 0, i = 0; r < rows.length; r++) {
            for (int c : cols) {
                out[i++] = m.values()[rows[r] * width + c];
            }
        }
    }

    /** Wie {@link #readShown}, aber mit Norden oben und Westen links. */
    void readUpright(int x, int y, int w, int h, float[] out) throws IOException {
        readShown(flipX ? width - x - w : x, flipY ? height - y - h : y, w, h, out);
        mirror(out, w, h);
    }

    /** Wie {@link #sampleShown}, aber mit Norden oben und Westen links. */
    void sampleUpright(int[] cols, int[] rows, float[] out) throws IOException {
        sampleShown(flipX ? mirror(cols, width) : cols, flipY ? mirror(rows, height) : rows, out);
        mirror(out, cols.length, rows.length);
    }

    private static int[] mirror(int[] at, int limit) {
        int n = at.length;
        return IntStream.range(0, n).map(i -> limit - 1 - at[n - 1 - i]).toArray();
    }

    private static void mirror(double[] at, int limit) {
        for (int a = 0, b = at.length - 1; a <= b; a++, b--) {
            double t = limit - at[a];
            at[a] = limit - at[b];
            at[b] = t;
        }
    }

    /** Bringt einen Ausschnitt aus der Zellfolge der Datei nach „Norden oben“. */
    private void mirror(float[] v, int w, int h) {
        for (int r = 0; flipX && r < h; r++) {
            for (int a = r * w, b = a + w - 1; a < b; a++, b--) {
                float t = v[a];
                v[a] = v[b];
                v[b] = t;
            }
        }
        float[] t = new float[flipY ? w : 0];
        for (int a = 0, b = h - 1; flipY && a < b; a++, b--) {
            System.arraycopy(v, a * w, t, 0, w);
            System.arraycopy(v, b * w, v, a * w, w);
            System.arraycopy(t, 0, v, b * w, w);
        }
    }

    /** {@code true}: Es steht fest, welcher Wert „keine Daten“ bedeutet, oder dass es keinen gibt. */
    boolean isNoDataSettled() {
        return settled || complete || sentinel != null || cells.isNoDataKnown();
    }

    /**
     * Sucht einmal in allen Zellen nach einem Wert, der ohne Vermerk „keine Daten“ bedeutet.
     *
     * @return {@code false}, wenn abgebrochen
     */
    boolean settleNoData(BooleanSupplier cancelled) throws IOException {
        BandScan s = new BandScan(cells, null).withDistribution();
        if (!s.run(cancelled, null)) {
            return false;
        }
        sentinel = s.storedDistribution().guessNoData();
        settled = true;
        return true;
    }

    /** Reicht alle Zellen einmal durch, so wie sie gezeigt werden; siehe {@link Cells#pass}. */
    boolean passShown(BooleanSupplier cancelled, DoubleConsumer progress, GeoTiffFile.CellRow sink) throws IOException {
        MemoryLevel m = levels.get(0).memory;
        if (m != null) {
            IntStream.range(0, height).parallel().forEach(y -> {
                double[] row = new double[width];
                for (int x = 0; x < width; x++) {
                    row[x] = m.values()[y * width + x];
                }
                sink.accept(0, y, row, width);
            });
            return true;
        }
        Float s = sentinel;
        return cells.pass(cancelled, progress, (x, y, v, n) -> {
            for (int i = 0; i < n; i++) {
                v[i] = !(Math.abs(v[i]) <= Double.MAX_VALUE) || s != null && (float) v[i] == s ? Double.NaN : v[i] * scale + offset;
            }
            sink.accept(x, y, v, n);
        });
    }

    // ------------------------------------------------------------------ Gitter

    /**
     * Das ganze Raster auf einem Gitter mit höchstens {@code budget} Punkten. Bei einer großen Datei ohne Übersichten ist
     * das bis {@link #isComplete} eine Stichprobe mit höchstens {@link #PREVIEW_POINTS} Punkten.
     */
    public RasterGrid overview(int budget) throws IOException {
        RasterGrid p = preview;
        if (!complete && p != null) {
            return p;
        }
        RasterGrid g = window(0, 0, width, height, budget);
        if (g == null) {
            throw new IOException("Das Raster wurde noch nicht durchgelesen");
        }
        return g;
    }

    /**
     * Ein Ausschnitt auf einem Gitter mit höchstens {@code budget} Punkten; passt er hinein, Zelle für Zelle. Gröbere
     * Gitter sind Mittelwerte.
     *
     * @param c0 Rand links, gezählt in Zellen; darf über das Raster hinausreichen
     * @param r0 Rand oben
     * @param c1 Rand rechts
     * @param r1 Rand unten
     * @return {@code null}, wenn dafür zu viel zu lesen wäre, weil die Übersichten noch fehlen, oder der Ausschnitt leer ist
     */
    public RasterGrid window(double c0, double r0, double c1, double r1, int budget) throws IOException {
        int x0 = (int) Math.max(0, Math.floor(flipX ? width - c1 : c0));
        int x1 = (int) Math.min(width, Math.ceil(flipX ? width - c0 : c1));
        int y0 = (int) Math.max(0, Math.floor(flipY ? height - r1 : r0));
        int y1 = (int) Math.min(height, Math.ceil(flipY ? height - r0 : r1));
        if (x1 - x0 < 1 || y1 - y0 < 1) {
            return null;
        }
        Plan plan = plan(x1 - x0, y1 - y0, budget);
        return plan == null ? null : reduce(plan, x0, y0, x1, y1);
    }

    /**
     * Wie viele Zellen je Achse bei einem Ausschnitt dieser Größe auf einen Punkt des Gitters kämen, oder {@code null},
     * wenn {@link #window} ihn noch nicht liefern kann.
     */
    public double[] steps(int w, int h, int budget) {
        Plan p = plan(w, h, budget);
        return p == null ? null : new double[] {p.level.factor * p.rx, p.level.factor * p.ry};
    }

    private record Plan(Level level, int rx, int ry) { }

    /** Wählt Stufe und Verkleinerung: so fein, wie es das Budget erlaubt, mit etwa quadratischen Maschen am Boden. */
    private Plan plan(int w, int h, int budget) {
        RasterLocation place = metadata.getLocation();
        double mesh = Math.sqrt((double) w * h / budget * place.getCellWidth() * place.getCellHeight());
        double fx = (long) w * h <= budget ? 1 : Math.max(1, mesh / place.getCellWidth());
        double fy = (long) w * h <= budget ? 1 : Math.max(1, mesh / place.getCellHeight());
        if (fx == 1 && fy > 1) {
            fy = Math.max(1, (double) w * h / budget);
        } else if (fy == 1 && fx > 1) {
            fx = Math.max(1, (double) w * h / budget);
        }
        Plan best = null;
        double finest = Double.MAX_VALUE;
        for (Level l : levels) {
            if (l.factor > Math.min(fx, fy) + 1e-9) {
                continue;
            }
            int rx = (int) Math.ceil(fx / l.factor - 1e-9);
            int ry = (int) Math.ceil(fy / l.factor - 1e-9);
            boolean cheap = l.memory != null || (double) w * h / l.factor / l.factor <= WINDOW_CELLS;
            double coarse = (double) l.factor * rx * l.factor * ry;
            if (!cheap) {
                continue;
            }
            // Was schon im Speicher steht, darf etwas gröber sein: Es kostet nichts
            double worse = best == null || (best.level.memory != null) == (l.memory != null) ? 1.0001 : l.memory != null ? 2.3 : 1 / 2.3;
            if (coarse <= finest * worse) {
                finest = coarse;
                best = new Plan(l, rx, ry);
            }
        }
        if (best == null) {
            // So fein, wie gewünscht, geht es nicht: die nächstgröbere Stufe
            for (Level l : levels) {
                if (l.factor > 1 && (best == null || l.factor < best.level.factor)
                        && (l.memory != null || (double) w * h / l.factor / l.factor <= WINDOW_CELLS)) {
                    best = new Plan(l, 1, 1);
                }
            }
        }
        return best;
    }

    /** Fasst {@code rx × ry} Zellen einer Stufe zu einem Gitterpunkt zusammen. */
    private RasterGrid reduce(Plan p, int x0, int y0, int x1, int y1) throws IOException {
        Level l = p.level;
        int cx = l.factor * p.rx;
        int cy = l.factor * p.ry;
        int i0 = x0 / cx;
        int j0 = y0 / cy;
        int nx = (x1 + cx - 1) / cx - i0;
        int ny = (y1 + cy - 1) / cy - j0;
        int lx = i0 * p.rx;
        int ly = j0 * p.ry;
        int lw = Math.min(l.width, (i0 + nx) * p.rx) - lx;
        int lh = Math.min(l.height, (j0 + ny) * p.ry) - ly;
        float[] out = new float[nx * ny];
        if (l.memory != null) {
            average(l.memory, lx, ly, lw, lh, p.rx, p.ry, nx, out);
        } else if (p.rx == 1 && p.ry == 1 || mix == Mix.NEAREST) {
            int[] cols = centres(i0, nx, p.rx, l.width);
            int[] rows = centres(j0, ny, p.ry, l.height);
            cells.sample(l.fileLevel, cols, rows, out);
            display(out, out.length);
        } else {
            average(l.fileLevel, lx, ly, lw, lh, p.rx, p.ry, nx, out);
        }
        double[] cols = new double[nx];
        double[] rows = new double[ny];
        for (int i = 0; i < nx; i++) {
            cols[i] = ((i0 + i) * (double) cx + Math.min(width, (i0 + i + 1) * (double) cx)) / 2;
        }
        for (int j = 0; j < ny; j++) {
            rows[j] = ((j0 + j) * (double) cy + Math.min(height, (j0 + j + 1) * (double) cy)) / 2;
        }
        return oriented(cols, rows, out, cx, cy);
    }

    private static int[] centres(int first, int n, int r, int limit) {
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = Math.min((first + i) * r + r / 2, limit - 1);
        }
        return out;
    }

    private void average(MemoryLevel m, int lx, int ly, int lw, int lh, int rx, int ry, int nx, float[] out) {
        int ny = out.length / nx;
        IntStream.range(0, ny).parallel().forEach(j -> {
            for (int i = 0; i < nx; i++) {
                double s = 0;
                double e = 0;
                int n = 0;
                int xe = Math.min(lw, (i + 1) * rx);
                int ye = Math.min(lh, (j + 1) * ry);
                if (mix == Mix.NEAREST) {
                    out[j * nx + i] = m.values()[(ly + Math.min(j * ry + ry / 2, lh - 1)) * m.width() + lx + Math.min(i * rx + rx / 2, lw - 1)];
                    continue;
                }
                for (int y = j * ry; y < ye; y++) {
                    int o = (ly + y) * m.width() + lx;
                    for (int x = i * rx; x < xe; x++) {
                        float v = m.values()[o + x];
                        if (v == v && mix == Mix.ANGLE) {
                            s += Mix.north(v);
                            e += Mix.east(v);
                            n++;
                        } else if (v == v) {
                            s += v;
                            n++;
                        }
                    }
                }
                out[j * nx + i] = n == 0 ? Float.NaN : mix == Mix.ANGLE ? Mix.direction(s / n, e / n) : (float) (s / n);
            }
        });
    }

    private void average(int fileLevel, int lx, int ly, int lw, int lh, int rx, int ry, int nx, float[] out) throws IOException {
        int ny = out.length / nx;
        double[] sums = new double[out.length];
        double[] easts = mix == Mix.ANGLE ? new double[out.length] : null;
        int[] counts = new int[out.length];
        Object[] locks = new Object[ny];
        Arrays.setAll(locks, i -> new Object());
        Float s = sentinel;
        cells.scan(fileLevel, lx, ly, lw, lh, (cx, cy, v, n) -> {
            int j = cy / ry;
            synchronized (locks[j]) {
                for (int i = 0; i < n; i++) {
                    double d = v[i];
                    if (Math.abs(d) <= Double.MAX_VALUE && (s == null || (float) d != s)) {
                        int at = j * nx + (cx + i) / rx;
                        sums[at] += easts == null ? d : Mix.north((float) d);
                        if (easts != null) {
                            easts[at] += Mix.east((float) d);
                        }
                        counts[at]++;
                    }
                }
            }
        });
        for (int i = 0; i < out.length; i++) {
            out[i] = counts[i] == 0 ? Float.NaN : easts != null ? Mix.direction(sums[i] / counts[i], easts[i] / counts[i])
                    : (float) (sums[i] / counts[i] * scale + offset);
        }
    }

    /**
     * Eine Stichprobe einzelner Zellen über das ganze Raster, für das erste Bild einer großen Datei ohne Übersichten. Aus
     * ihr ergibt sich auch der vorläufige Wertebereich.
     * <p>
     * Würde das zu lange dauern, bleiben Datenblöcke aus; das Gitter ist dann entsprechend gröber.
     */
    private RasterGrid sample(Sampling s) throws IOException {
        float[] out = new float[s.cols.length * s.rows.length];
        cells.sample(s.level.fileLevel, s.cols, s.rows, out);
        estimate(out);
        display(out, out.length);
        double f = s.level.factor;
        return oriented(Arrays.stream(s.cols).mapToDouble(c -> Math.min(width - 0.5, (c + 0.5) * f)).toArray(),
                Arrays.stream(s.rows).mapToDouble(r -> Math.min(height - 0.5, (r + 0.5) * f)).toArray(), out, s.rx * f, s.ry * f);
    }

    private Sampling sampling(int budget) throws IOException {
        Level l = levels.get(0);
        for (Level c : levels) {
            if (c.memory == null && (long) c.width * c.height >= budget) {
                l = c;
            }
        }
        RasterLocation place = metadata.getLocation();
        double mesh = Math.sqrt((double) l.width * l.height / budget * place.getCellWidth() * place.getCellHeight());
        int rx = Math.max(1, (int) Math.ceil(Math.min(l.width / 2.0, mesh / place.getCellWidth())));
        int ry = Math.max(1, (int) Math.ceil(Math.min(l.height / 2.0, mesh / place.getCellHeight())));
        while ((long) ((l.width + rx - 1) / rx) * ((l.height + ry - 1) / ry) > budget) {
            rx += rx <= ry ? 1 : 0;
            ry += ry < rx ? 1 : 0;
        }
        int[] cols = centres(0, (l.width + rx - 1) / rx, rx, l.width);
        int[] rows = centres(0, (l.height + ry - 1) / ry, ry, l.height);
        int[] block = cells.getBlockSize(l.fileLevel);
        int thin = cells.isDirect() ? thinning(l.fileLevel, cols, rows, block) : 1;
        if (thin > 1) {
            if (block[0] < l.width) {
                int every = (int) Math.ceil(Math.sqrt(thin));
                cols = keep(cols, block[0], every);
                rows = keep(rows, block[1], every);
            } else {
                rows = keep(rows, block[1], thin);
            }
        }
        return new Sampling(l, cols, rows, rx, ry);
    }

    /** Misst an wenigen Blöcken, wie schnell sie sich entpacken lassen; liefert, der wievielte Block höchstens drankommen darf. */
    private int thinning(int level, int[] cols, int[] rows, int[] block) throws IOException {
        long cost = cells.sampleCost(level, cols, rows);
        if (cost * share < 8_000_000) {
            return 1;
        }
        int[] someCols = Arrays.copyOf(cols, Math.max(1, Math.min(cols.length, (int) (4L * block[0] * cols.length / cells.getWidth(level)))));
        int[] someRows = Arrays.copyOf(rows, Math.max(1, Math.min(rows.length, (int) (4L * block[1] * rows.length / cells.getHeight(level)))));
        long part = cells.sampleCost(level, someCols, someRows);
        float[] trash = new float[someCols.length * someRows.length];
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 3; i++) { // der erste Durchlauf misst vor allem das Warmlaufen von Java
            long t = System.nanoTime();
            cells.sample(level, someCols, someRows, trash);
            best = Math.min(best, System.nanoTime() - t);
        }
        return (int) Math.ceil((double) cost / part * best * share / PREVIEW_NANOS);
    }

    private static int[] keep(int[] at, int block, int every) {
        int[] out = Arrays.stream(at).filter(a -> a / block % every == 0 || a == at[at.length - 1]).toArray();
        return out.length < 2 ? at : out;
    }

    /** Dreht ein Gitter aus der Zellfolge der Datei nach „Norden oben“. */
    private RasterGrid oriented(double[] cols, double[] rows, float[] values, double stepX, double stepY) {
        mirror(values, cols.length, rows.length);
        if (flipX) {
            mirror(cols, width);
        }
        if (flipY) {
            mirror(rows, height);
        }
        return new RasterGrid(cols, rows, values, stepX, stepY);
    }

    // ------------------------------------------------------------------ Ende

    /** Läuft beim Schließen, etwa um eine Zwischendatei zu löschen. */
    void onClose(Runnable task) {
        onClose = task;
    }

    /** Gibt die Quelle frei, weil schon alles im Speicher steht. */
    void release() throws IOException {
        cells.close();
    }

    /** Schließt die Datei und bricht ein laufendes {@link #complete} ab. Mehrfaches Schließen schadet nicht. */
    @Override
    public synchronized void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        try {
            cells.close();
        } finally {
            if (onClose != null) {
                onClose.run();
            }
        }
    }

    /** Meldet einen verständlichen Grund, wenn das Band nicht existiert. */
    static void checkBand(RasterSource file, int band) throws GeoTiffException {
        if (band < 0 || band >= file.getBandCount()) {
            throw new GeoTiffException("Die Datei hat nur " + file.getBandCount() + " Bänder");
        }
    }

    @Override
    public String toString() {
        return metadata + ", Werte " + distribution.getMin() + " .. " + distribution.getMax() + (complete ? "" : " (Stichprobe)");
    }
}
