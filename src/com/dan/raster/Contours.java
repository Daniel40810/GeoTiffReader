package com.dan.raster;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Höhenlinien aus einem Gitter. Zwischen zwei benachbarten Punkten liegt die
 * Linie dort, wo ein gleichmäßiger Hang ihre Höhe hätte; die Punkte sind die
 * Mitten der Zellen. Bis zum Rand des Rasters und bis zur halben Zelle neben
 * einem Loch geht es auf gleicher Höhe weiter. So rechnet auch GDAL.
 */
public final class Contours {

    /** Nimmt fertige Linien entgegen. */
    @FunctionalInterface
    public interface Sink {
        /**
         * @param level  die Linie liegt auf Höhe {@code level × step}
         * @param xy     Spalte und Zeile jedes Punktes, abwechselnd, gezählt in Zellen voller Auflösung
         * @param points Zahl der Punkte; das Feld kann länger sein
         * @param closed der letzte Punkt ist wieder der erste
         */
        void line(long level, double[] xy, int points, boolean closed);
    }

    private final double step;
    private final Sink sink;
    private final int nx;
    private final Ends ends = new Ends();

    private Contours(double step, int nx, Sink sink) {
        this.step = step;
        this.nx = nx;
        this.sink = sink;
    }

    /**
     * Zieht alle Linien, deren Höhe ein Vielfaches von {@code step} ist.
     *
     * @param width  Spalten und Zeilen des ganzen Rasters; dort enden die Linien
     */
    public static void trace(RasterGrid grid, int width, int height, double step, Sink sink) {
        if (!(step > 0)) {
            throw new IllegalArgumentException("Der Abstand der Höhenlinien muss größer als 0 sein");
        }
        // Rundherum eine Reihe ohne Daten: Dann ist der Rand des Rasters nichts Besonderes mehr
        int nx = grid.width() + 2;
        int ny = grid.height() + 2;
        double[] xs = widened(grid.cols(), grid.stepX(), width);
        double[] ys = widened(grid.rows(), grid.stepY(), height);
        float[] v = new float[Math.multiplyExact(nx, ny)];
        Arrays.fill(v, Float.NaN);
        for (int j = 0; j < grid.height(); j++) {
            System.arraycopy(grid.values(), j * grid.width(), v, (j + 1) * nx + 1, grid.width());
        }
        Contours c = new Contours(step, nx, sink);
        for (int j = 0; j < ny - 1; j++) {
            for (int i = 0; i < nx - 1; i++) {
                int at = j * nx + i;
                float ul = v[at];
                float ur = v[at + 1];
                float ll = v[at + nx];
                float lr = v[at + nx + 1];
                float sum = ul + ur + ll + lr;
                if (sum == sum) {
                    c.square(xs[i], ys[j], xs[i + 1], ys[j + 1], ul, ur, ll, lr, c.key(i, j, 0), c.key(i + 1, j, 1), c.key(i, j + 1, 0), c.key(i, j, 1));
                } else if (ul == ul || ur == ur || ll == ll || lr == lr) {
                    c.partly(i, j, xs, ys, ul, ur, ll, lr);
                }
            }
        }
        c.ends.lines().forEach(l -> l.emit(sink, false));
    }

    /** Die Lage der Punkte, davor und dahinter je einer so weit draußen, dass der Rand des Rasters in der Mitte liegt. */
    private static double[] widened(double[] at, double step, int limit) {
        int n = at.length;
        double[] out = new double[n + 2];
        System.arraycopy(at, 0, out, 1, n);
        out[0] = 2 * Math.max(0, at[0] - step / 2) - at[0];
        out[n + 1] = 2 * Math.min(limit, at[n - 1] + step / 2) - at[n - 1];
        return out;
    }

    /**
     * Nummer einer Kante, auf der eine Linie von einem Feld ins nächste wechselt.
     *
     * @param which 0 = vom Punkt nach rechts, 1 = nach unten, 2 bis 5 = im Feld rechts unter dem Punkt von der Mitte einer
     *              Seite zur Mitte des Feldes: oben, rechts, unten, links
     */
    private long key(int i, int j, int which) {
        return 6L * ((long) j * nx + i) + which;
    }

    /** Ein Feld, dem Ecken fehlen: Um jede vorhandene liegt ein Viertel, darin gehen die Höhen zu den Seitenmitten über. */
    private void partly(int i, int j, double[] xs, double[] ys, float ul, float ur, float ll, float lr) {
        double x0 = xs[i];
        double x2 = xs[i + 1];
        double y0 = ys[j];
        double y2 = ys[j + 1];
        double x1 = (x0 + x2) / 2;
        double y1 = (y0 + y2) / 2;
        double top = middle(ul, ur);
        double right = middle(ur, lr);
        double bottom = middle(ll, lr);
        double left = middle(ul, ll);
        double sum = 0;
        int n = 0;
        for (float c : new float[] {ul, ur, ll, lr}) {
            if (c == c) {
                sum += c;
                n++;
            }
        }
        double centre = sum / n;
        long t = key(i, j, 2);
        long r = key(i, j, 3);
        long b = key(i, j, 4);
        long l = key(i, j, 5);
        if (ul == ul) {
            square(x0, y0, x1, y1, ul, top, left, centre, key(i, j, 0), t, l, key(i, j, 1));
        }
        if (ur == ur) {
            square(x1, y0, x2, y1, top, ur, centre, right, key(i, j, 0), key(i + 1, j, 1), r, t);
        }
        if (ll == ll) {
            square(x0, y1, x1, y2, left, centre, ll, bottom, l, b, key(i, j + 1, 0), key(i, j, 1));
        }
        if (lr == lr) {
            square(x1, y1, x2, y2, centre, right, bottom, lr, r, key(i + 1, j, 1), key(i, j + 1, 0), b);
        }
    }

    private static double middle(float a, float b) {
        return a != a ? b : b != b ? a : ((double) a + b) / 2;
    }

    /** Die Linien durch ein Feld mit vier Ecken; {@code top} bis {@code left} sind die Nummern seiner Kanten. */
    private void square(double x0, double y0, double x1, double y1, double ul, double ur, double ll, double lr, long top, long right, long bottom, long left) {
        double lo = Math.min(Math.min(ul, ur), Math.min(ll, lr));
        double hi = Math.max(Math.max(ul, ur), Math.max(ll, lr));
        // Eine Ecke genau auf der Linie zählt zur oberen Seite
        long first = (long) Math.floor(lo / step);
        while (first * step > lo) {
            first--;
        }
        for (long k = first; k * step <= hi; k++) {
            double level = k * step;
            if (level <= lo) {
                continue;
            }
            int corners = (ul >= level ? 1 : 0) | (ur >= level ? 2 : 0) | (lr >= level ? 4 : 0) | (ll >= level ? 8 : 0);
            switch (corners > 7 ? 15 - corners : corners) {
                case 1 -> segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, left, 3, top, 0);
                case 2 -> segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, top, 0, right, 1);
                case 3 -> segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, left, 3, right, 1);
                case 4 -> segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, right, 1, bottom, 2);
                case 6 -> segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, top, 0, bottom, 2);
                case 7 -> segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, left, 3, bottom, 2);
                case 5 -> {
                    // Sattel: Die Mitte entscheidet, welche Ecken zusammenhängen. GDAL verbindet hier immer gleich
                    boolean high = (ul + ur + ll + lr) / 4 >= level;
                    if (high == (corners == 5)) {
                        segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, top, 0, right, 1);
                        segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, left, 3, bottom, 2);
                    } else {
                        segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, left, 3, top, 0);
                        segment(k, level, x0, y0, x1, y1, ul, ur, ll, lr, right, 1, bottom, 2);
                    }
                }
                default -> { }
            }
        }
    }

    private void segment(long k, double level, double x0, double y0, double x1, double y1, double ul, double ur, double ll, double lr,
                         long keyA, int sideA, long keyB, int sideB) {
        double ax = x(sideA, level, x0, x1, ul, ur, ll, lr);
        double ay = y(sideA, level, y0, y1, ul, ur, ll, lr);
        double bx = x(sideB, level, x0, x1, ul, ur, ll, lr);
        double by = y(sideB, level, y0, y1, ul, ur, ll, lr);
        Line a = ends.take(k, keyA);
        Line b = ends.take(k, keyB);
        if (a == null && b == null) {
            Line n = new Line(k);
            n.add(true, ax, ay);
            n.add(false, bx, by);
            n.head = keyA;
            n.tail = keyB;
            ends.put(k, keyA, n);
            ends.put(k, keyB, n);
        } else if (a == null || b == null) {
            Line l = a == null ? b : a;
            long from = a == null ? keyB : keyA;
            long to = a == null ? keyA : keyB;
            boolean atHead = l.head == from;
            l.add(atHead, a == null ? ax : bx, a == null ? ay : by);
            if (atHead) {
                l.head = to;
            } else {
                l.tail = to;
            }
            ends.put(k, to, l);
        } else if (a == b) {
            a.close();
            a.emit(sink, true);
        } else {
            Line big = a.size() >= b.size() ? a : b;
            Line small = big == a ? b : a;
            long bigKey = big == a ? keyA : keyB;
            long smallKey = big == a ? keyB : keyA;
            boolean atHead = big.head == bigKey;
            boolean fromHead = small.head == smallKey;
            long far = fromHead ? small.tail : small.head;
            big.join(atHead, small, fromHead);
            if (atHead) {
                big.head = far;
            } else {
                big.tail = far;
            }
            ends.replace(k, far, big);
        }
    }

    private static double part(double level, double a, double b) {
        return (level - a) / (b - a);
    }

    private static double x(int side, double level, double x0, double x1, double ul, double ur, double ll, double lr) {
        return switch (side) {
            case 0 -> x0 + (x1 - x0) * part(level, ul, ur);
            case 1 -> x1;
            case 2 -> x0 + (x1 - x0) * part(level, ll, lr);
            default -> x0;
        };
    }

    private static double y(int side, double level, double y0, double y1, double ul, double ur, double ll, double lr) {
        return switch (side) {
            case 0 -> y0;
            case 1 -> y0 + (y1 - y0) * part(level, ur, lr);
            case 2 -> y1;
            default -> y0 + (y1 - y0) * part(level, ul, ll);
        };
    }

    // ------------------------------------------------------------------ Linien zusammensetzen

    /** Eine Linie, die an beiden Enden wachsen kann. */
    private static final class Line {
        private final long level;
        private double[] xy = new double[16];
        /** Erster Punkt und Ende dahinter, gezählt in Zahlen. */
        private int from = 8;
        private int to = 8;
        /** Kanten, auf denen die beiden Enden liegen. */
        private long head;
        private long tail;

        Line(long level) {
            this.level = level;
        }

        int size() { return to - from; }

        private void room(int before, int after) {
            if (from >= before && xy.length - to >= after) {
                return;
            }
            int n = size();
            double[] next = new double[2 * (n + before + after) + 16];
            int start = (next.length - n) / 2 + (before > 0 ? before / 2 : -after / 2) & ~1;
            System.arraycopy(xy, from, next, start, n);
            xy = next;
            from = start;
            to = start + n;
        }

        void add(boolean atHead, double x, double y) {
            if (atHead) {
                room(2, 0);
                from -= 2;
                xy[from] = x;
                xy[from + 1] = y;
            } else {
                room(0, 2);
                xy[to] = x;
                xy[to + 1] = y;
                to += 2;
            }
        }

        /** Hängt {@code o} an, dessen Anfang oder Ende auf derselben Kante liegt wie das Ende hier; der Punkt dort zählt einmal. */
        void join(boolean atHead, Line o, boolean fromHead) {
            int n = o.size() / 2;
            room(atHead ? 2 * n : 0, atHead ? 0 : 2 * n);
            for (int i = 0; i < n; i++) {
                int p = fromHead ? o.from + 2 * i : o.to - 2 - 2 * i;
                add(atHead, o.xy[p], o.xy[p + 1]);
            }
        }

        void close() {
            add(false, xy[from], xy[from + 1]);
        }

        void emit(Sink sink, boolean closed) {
            sink.line(level, from == 0 ? xy : Arrays.copyOfRange(xy, from, to), size() / 2, closed);
        }
    }

    /** Findet zu Kante und Höhe die Linie, die dort endet. Eine Streutabelle mit offener Adressierung. */
    private static final class Ends {
        private long[] keys = new long[1 << 10];
        private long[] levels = new long[1 << 10];
        private Line[] lines = new Line[1 << 10];
        private int count;

        private int slot(long level, long key) {
            long h = (key * 0x9E3779B97F4A7C15L ^ level) * 0xBF58476D1CE4E5B9L;
            return (int) (h >>> 32) & lines.length - 1;
        }

        private int find(long level, long key) {
            int i = slot(level, key);
            while (lines[i] != null && (keys[i] != key || levels[i] != level)) {
                i = i + 1 & lines.length - 1;
            }
            return i;
        }

        void put(long level, long key, Line line) {
            if (2 * ++count > lines.length) {
                long[] k = keys;
                long[] v = levels;
                Line[] l = lines;
                keys = new long[2 * k.length];
                levels = new long[2 * k.length];
                lines = new Line[2 * k.length];
                for (int i = 0; i < k.length; i++) {
                    if (l[i] != null) {
                        store(v[i], k[i], l[i]);
                    }
                }
            }
            store(level, key, line);
        }

        private void store(long level, long key, Line line) {
            int i = find(level, key);
            keys[i] = key;
            levels[i] = level;
            lines[i] = line;
        }

        void replace(long level, long key, Line line) {
            lines[find(level, key)] = line;
        }

        /** Nimmt die Linie heraus; {@code null}, wenn dort keine endet. */
        Line take(long level, long key) {
            int i = find(level, key);
            Line out = lines[i];
            if (out == null) {
                return null;
            }
            count--;
            int mask = lines.length - 1;
            for (int j = i + 1 & mask; lines[j] != null; j = j + 1 & mask) {
                int home = slot(levels[j], keys[j]);
                if ((j - home & mask) >= (j - i & mask)) { // darf nach vorn rücken
                    keys[i] = keys[j];
                    levels[i] = levels[j];
                    lines[i] = lines[j];
                    i = j;
                }
            }
            lines[i] = null;
            return out;
        }

        /** Alle Linien, die offen geblieben sind, jede einmal. */
        List<Line> lines() {
            List<Line> out = new ArrayList<>();
            for (int i = 0; i < lines.length; i++) {
                if (lines[i] != null && keys[i] == lines[i].head) {
                    out.add(lines[i]);
                }
            }
            return out;
        }
    }
}
