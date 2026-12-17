package com.dan.map;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

import com.dan.layer.Colouring;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.SceneFrame;
import com.dan.layer.Stage;
import com.dan.raster.Picture;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;

/**
 * Zeichnet Ebenen als Karte: senkrecht von oben, die oberste zuletzt. Raster in
 * anderen Koordinatensystemen werden dabei umgerechnet, Höhen auf Wunsch
 * schattiert. Gelesen wird nur, was im Bild liegt, so fein wie nötig.
 */
public final class MapRenderer {

    /** Der Anteil, den Schatten übrig lassen; wie im 3D-Bild. */
    private static final float AMBIENT = 0.35f;
    /** Ab so vielen Bildpunkten je Zelle sind die Zellen als Flächen zu sehen, darunter gehen sie ineinander über. */
    private static final double CELLS_FROM = 3;
    private static final int MAX_POINTS = 8 << 20;
    private static final long PATIENCE = 1_000_000_000;

    /**
     * Ein Ausschnitt des Modells ({@link SceneFrame}), Norden oben.
     *
     * @param left linker Rand, Modell-X
     * @param top  oberer Rand, Modell-Y
     * @param step Modelleinheiten je Bildpunkt
     */
    public record Region(double left, double top, double step, int width, int height) {

        /** Ein Ausschnitt um eine Stelle herum. */
        public static Region around(double x, double y, double step, int width, int height) {
            return new Region(x - step * width / 2, y + step * height / 2, step, width, height);
        }

        public double right() { return left + step * width; }

        public double bottom() { return top - step * height; }

        boolean covers(Region o) {
            double e = step * 0.01;
            return left <= o.left + e && top >= o.top - e && right() >= o.right() - e && bottom() <= o.bottom() + e;
        }
    }

    /**
     * Eine Ebene, so wie sie gerade aussieht.
     *
     * @param zScale Modelleinheiten je Wert für die Schattierung, 0 = keine Höhen
     */
    public record Item(Layer layer, Raster raster, Picture picture, Colouring colours, SceneFrame.Placement place, float opacity, double zScale) { }

    /** @param azimuth Richtung, aus der das Licht kommt; {@code altitude} über dem Horizont */
    public record Light(float azimuth, float altitude) { }

    private MapRenderer() { }

    /** Alle sichtbaren Ebenen, die oberste zuerst; leer, wenn nichts zu sehen ist. */
    public static List<Item> items(Stage stage) {
        List<Item> out = new ArrayList<>();
        SceneFrame f = stage.getFrame();
        if (f != null) {
            for (Layer l : stage.getStack().getVisible()) {
                Raster r = l.getRaster();
                double z = !l.isRelief() ? 0 : f.getUnitsPerMetre() * stage.getExaggeration() * ElevationClipRange.metresPerValue(r.getMetadata());
                out.add(new Item(l, r, l.getPicture(), stage.getColouring(l), f.place(r.getMetadata().getLocation()), l.getStyle().opacity(), z));
            }
        }
        return out;
    }

    /** Wie die folgende Methode, Höhenlinien in gewöhnlicher Stärke und mit Beschriftung. */
    public static BufferedImage render(Region region, List<Item> items, Light light, BooleanSupplier cancelled) throws IOException {
        return render(region, items, light, 1, true, cancelled);
    }

    /**
     * Zeichnet den Ausschnitt.
     *
     * @param light     {@code null} = ohne Schattierung
     * @param stroke    Faktor für die Stärke der Höhenlinien
     * @param labels    {@code false}: Höhenlinien bleiben ohne Beschriftung, auch wenn die Ebene sie vorsieht
     * @param cancelled wird zwischendurch gefragt; bei {@code true} ist das Ergebnis {@code null}
     * @return durchsichtig, wo keine Ebene Daten hat
     */
    public static BufferedImage render(Region region, List<Item> items, Light light, double stroke, boolean labels, BooleanSupplier cancelled)
            throws IOException {
        BufferedImage image = new BufferedImage(region.width, region.height, BufferedImage.TYPE_INT_ARGB_PRE);
        int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int i = items.size() - 1; i >= 0; i--) {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            Item item = items.get(i);
            if (isHidden(item, items.subList(0, i))) {
                continue;
            }
            if (item.colours.getContour() != null) {
                ContourPainter.draw(image, region, item, stroke, labels, cancelled);
            } else {
                draw(region, item, light, pixels, cancelled);
            }
        }
        return cancelled.getAsBoolean() ? null : image;
    }

    /** {@code true}: Eine Ebene darüber verdeckt diese ganz, etwa eine Auswertung die Höhen, aus denen sie stammt. */
    private static boolean isHidden(Item item, List<Item> above) {
        for (Item o : above) {
            if (o.opacity >= 1 && o.colours.isFilling() && o.raster.isGapless() && o.raster.getMetadata().getLocation().isSameAs(item.raster.getMetadata().getLocation())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Bricht eine überholte Arbeit erst ab, wenn sie schon eine Weile dauert. Sonst bliebe das Bild stehen, solange
     * jemand an einem Regler zieht, weil jeder Schritt den vorigen verwirft.
     *
     * @param newer ob schon etwas Neueres bestellt ist
     */
    public static BooleanSupplier outdated(BooleanSupplier newer) {
        long start = System.nanoTime();
        return () -> newer.getAsBoolean() && System.nanoTime() - start > PATIENCE;
    }

    private static void draw(Region region, Item item, Light light, int[] pixels, BooleanSupplier cancelled) throws IOException {
        if (item.opacity <= 0) {
            return;
        }
        Warp warp = new Warp(region, item.place);
        Raster raster = item.raster;
        double[] b = warp.bounds(raster.getWidth(), raster.getHeight());
        if (b == null) {
            return;
        }
        double across = warp.cellsPerPixelX();
        double down = warp.cellsPerPixelY();
        // Ein Punkt je Bildpunkt genügt; beim Vergrößern sind es so viele, wie es Zellen gibt
        double points = (b[2] - b[0] + 4) / Math.max(1, across) * ((b[3] - b[1] + 4) / Math.max(1, down)) * 1.25;
        int budget = (int) Math.min(MAX_POINTS, Math.max(4096, points));
        boolean picture = item.colours.isPicture() && item.picture != null;
        RasterGrid[] g;
        if (picture) {
            Picture.Cells c = item.picture.window(b[0] - 2, b[1] - 2, b[2] + 2, b[3] + 2, budget);
            if (c == null) {
                c = item.picture.overview(budget);
            }
            g = new RasterGrid[] {c.red(), c.green(), c.blue(), c.alpha()};
        } else {
            RasterGrid one = raster.window(b[0] - 2, b[1] - 2, b[2] + 2, b[3] + 2, budget);
            g = new RasterGrid[] {one != null ? one : raster.overview(budget)};
        }
        if (cancelled.getAsBoolean()) {
            return;
        }
        RasterGrid grid = g[0];
        boolean cells = grid.isFullResolution() && Math.min(1 / across, 1 / down) >= CELLS_FROM;
        boolean smooth = !cells && !item.colours.isDiscrete();
        boolean angles = raster.getMetadata().getAnalysis() != null && raster.getMetadata().getAnalysis().isAngle();
        float[] shade = light != null && item.zScale != 0 && grid.width() > 1 && grid.height() > 1 ? shade(grid, item, light) : null;
        Axis cols = new Axis(grid.cols(), grid.stepX());
        Axis rows = new Axis(grid.rows(), grid.stepY());
        int w = region.width;
        int alpha = Math.round(item.opacity * 255);
        IntStream.range(0, region.height).parallel().forEach(y -> {
            double[] c = new double[w];
            double[] r = new double[w];
            if (!warp.row(y, c, r)) {
                return;
            }
            float[] v = new float[4];
            int nx = grid.width();
            for (int x = 0; x < w; x++) {
                double col = c[x];
                double row = r[x];
                if (!(col >= 0 && row >= 0 && col < raster.getWidth() && row < raster.getHeight())) {
                    continue;
                }
                int argb;
                float lit = 1;
                if (smooth) {
                    double fc = cols.position(col);
                    double fr = rows.position(row);
                    int i = Math.min((int) fc, Math.max(0, nx - 2));
                    int j = Math.min((int) fr, Math.max(0, grid.height() - 2));
                    int at = j * nx + i;
                    int right = nx > 1 ? 1 : 0;
                    int below = grid.height() > 1 ? nx : 0;
                    float tx = (float) (fc - i);
                    float ty = (float) (fr - j);
                    if (picture) {
                        for (int k = 0; k < 4; k++) {
                            v[k] = g[k] == null ? Float.POSITIVE_INFINITY : between(g[k].values(), at, right, below, tx, ty);
                        }
                        argb = item.colours.argb(v[0], v[1], v[2], v[3]);
                    } else {
                        argb = item.colours.argb(angles ? betweenAngles(grid.values(), at, right, below, tx, ty) : between(grid.values(), at, right, below, tx, ty));
                    }
                    if (shade != null) {
                        lit = between(shade, at, right, below, tx, ty);
                    }
                } else {
                    int at = rows.nearest(row) * nx + cols.nearest(col);
                    argb = picture ? item.colours.argb(g[0].values()[at], g[1].values()[at], g[2].values()[at], g[3] == null ? Float.POSITIVE_INFINITY : g[3].values()[at])
                            : item.colours.argb(grid.values()[at]);
                    if (shade != null) {
                        lit = shade[at];
                    }
                }
                if (argb != 0) {
                    int p = y * w + x;
                    pixels[p] = over(argb, alpha, lit == lit ? lit : 1, pixels[p]);
                }
            }
        });
    }

    /** Wert zwischen vier Punkten des Gitters; wo einer fehlt, gilt der nächste. */
    private static float between(float[] v, int at, int right, int below, float tx, float ty) {
        float a = v[at];
        float b = v[at + right];
        float c = v[at + below];
        float d = v[at + right + below];
        float m = (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty;
        return m == m ? m : tx < 0.5f ? ty < 0.5f ? a : c : ty < 0.5f ? b : d;
    }

    /** Wie {@link #between} für Richtungen: Zwischen 350 und 10 Grad geht es über Norden. */
    private static float betweenAngles(float[] v, int at, int right, int below, float tx, float ty) {
        float a = v[at];
        float b = a + turn(a, v[at + right]);
        float c = a + turn(a, v[at + below]);
        float d = a + turn(a, v[at + right + below]);
        float m = (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty;
        if (m != m) {
            return between(v, at, right, below, tx < 0.5f ? 0 : 1, ty < 0.5f ? 0 : 1);
        }
        return m < 0 ? m + 360 : m >= 360 ? m - 360 : m;
    }

    /** Drehung von einer Richtung zur anderen auf dem kürzeren Weg. */
    private static float turn(float from, float to) {
        float d = to - from;
        return d > 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /** Legt eine Farbe über die vorhandene; beide Ergebnisse tragen ihre Deckkraft schon in sich. */
    private static int over(int argb, int opacity, float lit, int under) {
        int a = (argb >>> 24) * opacity;
        a = (a + 127) / 255;
        int r = channel(argb >> 16 & 0xFF, lit, a);
        int g = channel(argb >> 8 & 0xFF, lit, a);
        int b = channel(argb & 0xFF, lit, a);
        if (a < 255 && under != 0) {
            int rest = 255 - a;
            a += ((under >>> 24) * rest + 127) / 255;
            r += ((under >> 16 & 0xFF) * rest + 127) / 255;
            g += ((under >> 8 & 0xFF) * rest + 127) / 255;
            b += ((under & 0xFF) * rest + 127) / 255;
        }
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int channel(int c, float lit, int a) {
        int v = lit == 1 ? c : (int) (c * lit);
        return a == 255 ? v : (v * a + 127) / 255;
    }

    /** Helligkeit je Gitterpunkt, gerechnet wie im 3D-Bild: aus der Neigung im gemeinsamen Maß, mit Überhöhung. */
    private static float[] shade(RasterGrid g, Item item, Light light) {
        double a = Math.toRadians(light.azimuth);
        double h = Math.toRadians(light.altitude);
        double lx = Math.cos(h) * Math.sin(a);
        double ly = Math.cos(h) * Math.cos(a);
        double lz = Math.sin(h);
        int nx = g.width();
        int ny = g.height();
        // Wohin ein Schritt um eine Spalte und um eine Zeile im Modell führt; innerhalb des Ausschnitts ändert sich das kaum
        double c = g.cols()[nx / 2];
        double r = g.rows()[ny / 2];
        double[] p = new double[2];
        double[] q = new double[2];
        item.place.model(c - 0.5, r, p);
        item.place.model(c + 0.5, r, q);
        double xc = q[0] - p[0];
        double yc = q[1] - p[1];
        item.place.model(c, r - 0.5, p);
        item.place.model(c, r + 0.5, q);
        double xr = q[0] - p[0];
        double yr = q[1] - p[1];
        double det = xc * yr - yc * xr;
        float[] v = g.values();
        float[] out = new float[v.length];
        ElevationClipRange range = item.layer.getRange();
        IntStream.range(0, ny).parallel().forEach(j -> {
            int up = Math.max(0, j - 1);
            int down = Math.min(ny - 1, j + 1);
            for (int i = 0; i < nx; i++) {
                int left = Math.max(0, i - 1);
                int right = Math.min(nx - 1, i + 1);
                int at = j * nx + i;
                if (v[at] != v[at]) {
                    out[at] = Float.NaN;
                    continue;
                }
                double dc = slope(v, at, j * nx + left, j * nx + right, g.cols()[i], g.cols()[left], g.cols()[right], range) * item.zScale;
                double dr = slope(v, at, up * nx + i, down * nx + i, g.rows()[j], g.rows()[up], g.rows()[down], range) * item.zScale;
                // Aus den Steigungen je Spalte und Zeile die nach Osten und Norden
                double zx = (dc * yr - dr * yc) / det;
                double zy = (dr * xc - dc * xr) / det;
                double dot = (-zx * lx - zy * ly + lz) / Math.sqrt(zx * zx + zy * zy + 1);
                out[at] = (float) (AMBIENT + (1 - AMBIENT) * Math.max(0, dot));
            }
        });
        return out;
    }

    /** Steigung zwischen den Nachbarn; fehlt einer, zählt der Punkt selbst. */
    private static double slope(float[] v, int at, int before, int after, double here, double from, double to, ElevationClipRange range) {
        float a = v[before];
        float b = v[after];
        if (a != a) {
            a = v[at];
            from = here;
        }
        if (b != b) {
            b = v[at];
            to = here;
        }
        return to > from ? (range.clampHeight(b) - range.clampHeight(a)) / (to - from) : 0;
    }

    /** Findet zu einer Zelle den Punkt des Gitters; die Abstände der Punkte dürfen ungleich sein. */
    private static final class Axis {
        private final double[] at;
        private final double step;
        private final boolean even;

        Axis(double[] at, double step) {
            this.at = at;
            boolean e = at.length > 1;
            double s = at.length > 2 ? (at[at.length - 2] - at[1]) / Math.max(1, at.length - 3) : at.length > 1 ? at[1] - at[0] : step;
            for (int i = 2; i < at.length - 1 && e; i++) {
                e = Math.abs(at[i] - at[i - 1] - s) < 1e-6 * s;
            }
            this.step = s > 0 ? s : step;
            even = e && at.length > 3;
        }

        /** Stelle zwischen den Punkten, 0 = der erste; begrenzt auf das Gitter. */
        double position(double v) {
            int n = at.length;
            if (n < 2 || v <= at[0]) {
                return 0;
            }
            if (v >= at[n - 1]) {
                return n - 1;
            }
            int i = find(v);
            return i + (v - at[i]) / (at[i + 1] - at[i]);
        }

        /** Letzter Punkt, der nicht hinter {@code v} liegt. */
        private int find(double v) {
            int n = at.length;
            if (even) {
                // Nur der erste und der letzte Abstand können kürzer sein: Dort endet das Raster
                return v < at[1] ? 0 : v >= at[n - 2] ? n - 2 : Math.min(n - 3, 1 + (int) ((v - at[1]) / step));
            }
            int lo = 0;
            int hi = n - 1;
            while (hi - lo > 1) {
                int m = lo + hi >>> 1;
                if (at[m] <= v) {
                    lo = m;
                } else {
                    hi = m;
                }
            }
            return lo;
        }

        int nearest(double v) {
            return at.length < 2 ? 0 : (int) (position(v) + 0.5);
        }
    }
}
