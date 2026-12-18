package com.dan.raster;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.DoubleConsumer;

import com.dan.geotiff.RasterSource;

/**
 * Drei Bänder einer Datei als Farbbild, auf Wunsch mit einem vierten für die
 * Deckkraft. Alle werden gemeinsam geöffnet und durchgelesen, damit sie immer
 * auf demselben Gitter liegen. Dasselbe Band darf mehrfach vorkommen.
 */
public final class Picture implements Closeable {

    /**
     * Ein Ausschnitt aller Bänder auf demselben Gitter.
     *
     * @param alpha Deckkraft oder {@code null}
     */
    public record Cells(RasterGrid red, RasterGrid green, RasterGrid blue, RasterGrid alpha) { }

    /** Rot, Grün, Blau und, wenn vorhanden, Deckkraft. */
    private final Raster[] bands;
    /** Jedes geöffnete Band einmal. */
    private final List<Raster> own;
    /** Wer Zellen holt, sieht entweder bei allen Bändern die Stichprobe oder bei keinem. */
    private final ReadWriteLock state = new ReentrantReadWriteLock();
    private volatile boolean stopped;

    private Picture(Raster[] bands, List<Raster> own) {
        this.bands = bands;
        this.own = own;
    }

    /**
     * Öffnet drei Bänder.
     *
     * @param colours Bänder für Rot, Grün und Blau, ab 0
     */
    public static Picture open(Path path, int[] colours) throws IOException {
        return open(RasterSource.file(path), colours);
    }

    /** Wie {@link #open(Path, int[])} für jede Quelle, etwa ein GeoRaster. */
    public static Picture open(RasterSource.Opener opener, int[] colours) throws IOException {
        RasterSource file = opener.open();
        try {
            int alpha = Appearance.of(file).alphaBand();
            int[] wanted = Arrays.copyOf(colours, alpha < 0 ? 3 : 4);
            if (alpha >= 0) {
                wanted[3] = alpha;
            }
            int share = (int) Arrays.stream(wanted).distinct().count();
            Raster[] bands = new Raster[wanted.length];
            List<Raster> own = new ArrayList<>();
            for (int i = 0; i < wanted.length; i++) {
                for (Raster r : own) {
                    if (r.getMetadata().getBand() == wanted[i]) {
                        bands[i] = r;
                    }
                }
                if (bands[i] == null) {
                    bands[i] = RasterLoader.load(file, wanted[i], false, share, own.isEmpty() ? null : own.get(0));
                    own.add(bands[i]);
                }
            }
            Picture p = new Picture(bands, own);
            if (p.isComplete()) {
                file.close();
            }
            return p;
        } catch (IOException | RuntimeException | Error ex) {
            file.close();
            throw ex;
        }
    }

    /** Wie {@link #open(Path, int[])}, aber jedes Band geht denselben Rechenweg. */
    public static Picture open(Path path, int[] colours, List<? extends Step> steps) throws IOException {
        return open(RasterSource.file(path), colours, steps);
    }

    /** Wie {@link #open(Path, int[], List)} für jede Quelle. */
    public static Picture open(RasterSource.Opener opener, int[] colours, List<? extends Step> steps) throws IOException {
        if (steps.isEmpty()) {
            return open(opener, colours);
        }
        int alpha;
        try (RasterSource file = opener.open()) {
            alpha = Appearance.of(file).alphaBand();
        }
        int[] wanted = Arrays.copyOf(colours, alpha < 0 ? 3 : 4);
        if (alpha >= 0) {
            wanted[3] = alpha;
        }
        int share = (int) Arrays.stream(wanted).distinct().count();
        Raster[] bands = new Raster[wanted.length];
        List<Raster> own = new ArrayList<>();
        try {
            for (int i = 0; i < wanted.length; i++) {
                for (int k = 0; k < i; k++) {
                    bands[i] = wanted[k] == wanted[i] ? bands[k] : bands[i];
                }
                if (bands[i] == null) {
                    bands[i] = RasterLoader.load(opener, wanted[i], false, steps, share, own.isEmpty() ? null : own.get(0));
                    own.add(bands[i]);
                }
            }
            return new Picture(bands, own);
        } catch (IOException | RuntimeException | Error ex) {
            for (Raster r : own) {
                r.close();
            }
            throw ex;
        }
    }

    /** @param i 0 = Rot, 1 = Grün, 2 = Blau */
    public Raster getBand(int i) {
        return bands[i];
    }

    /** Die Deckkraft oder {@code null}. */
    public Raster getAlpha() {
        return bands.length > 3 ? bands[3] : null;
    }

    public boolean isComplete() {
        return own.stream().allMatch(Raster::isComplete);
    }

    /** Das ganze Bild, siehe {@link Raster#overview}. */
    public Cells overview(int budget) throws IOException {
        state.readLock().lock();
        try {
            RasterGrid[] g = new RasterGrid[bands.length];
            for (int i = 0; i < g.length; i++) {
                g[i] = again(g, i);
                if (g[i] == null) {
                    g[i] = bands[i].overview(budget);
                }
            }
            return cells(g);
        } finally {
            state.readLock().unlock();
        }
    }

    /** Ein Ausschnitt, siehe {@link Raster#window}. */
    public Cells window(double c0, double r0, double c1, double r1, int budget) throws IOException {
        state.readLock().lock();
        try {
            RasterGrid[] g = new RasterGrid[bands.length];
            for (int i = 0; i < g.length; i++) {
                g[i] = again(g, i);
                if (g[i] == null) {
                    g[i] = bands[i].window(c0, r0, c1, r1, budget);
                }
                if (g[i] == null) {
                    return null;
                }
            }
            return cells(g);
        } finally {
            state.readLock().unlock();
        }
    }

    private RasterGrid again(RasterGrid[] g, int i) {
        for (int k = 0; k < i; k++) {
            if (bands[k] == bands[i]) {
                return g[k];
            }
        }
        return null;
    }

    private static Cells cells(RasterGrid[] g) {
        return new Cells(g[0], g[1], g[2], g.length > 3 ? g[3] : null);
    }

    /** Liest alle Bänder ganz durch, siehe {@link Raster#complete}. */
    public boolean complete(DoubleConsumer progress) throws IOException {
        stopped = false;
        List<Runnable> results = new ArrayList<>();
        for (int i = 0; i < own.size(); i++) {
            int done = i;
            Runnable r = stopped ? null : own.get(i).readAll(progress == null ? null : p -> progress.accept((done + p) / own.size()));
            if (r == null) {
                return false;
            }
            results.add(r);
        }
        state.writeLock().lock();
        try {
            results.forEach(Runnable::run);
        } finally {
            state.writeLock().unlock();
        }
        return true;
    }

    /** Bricht ein laufendes {@link #complete} ab; das Bild bleibt mit der Stichprobe benutzbar. */
    public void stop() {
        stopped = true;
        own.forEach(Raster::stop);
    }

    @Override
    public void close() throws IOException {
        for (Raster r : own) {
            r.close();
        }
    }
}
