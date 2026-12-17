package com.dan.f3dterrain;

import java.io.IOException;

import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLocation;

/**
 * Bestimmt, welcher Teil des Rasters im Fenster zu sehen ist, und holt ihn in
 * der Auflösung, die dafür lohnt. Beim Heranzoomen wird das Gelände so immer
 * feiner, bis jede Zelle eine eigene Ecke hat.
 */
final class TerrainDetail {

    /** So viel mehr als der sichtbare Ausschnitt wird geladen, damit kleine Bewegungen nichts kosten. */
    private static final double MARGIN = 0.15;
    /** Ein feineres Gitter lohnt erst, wenn seine Maschen um diesen Faktor kleiner sind. */
    private static final double WORTH = 1.3;

    /** Ein Ausschnitt des Rasters in Zellen: links, oben, rechts, unten. */
    record Window(double c0, double r0, double c1, double r1) {
        boolean covers(Window o) {
            return c0 <= o.c0 + 1 && r0 <= o.r0 + 1 && c1 >= o.c1 - 1 && r1 >= o.r1 - 1;
        }
    }

    private TerrainDetail() { }

    /**
     * Der Teil des Rasters, der zu sehen ist, oder {@code null}, wenn keiner.
     *
     * @param points Modell-X und Modell-Y sichtbarer Stellen, wie {@link F3DRenderer} sie liefert
     */
    static Window visible(float[] points, F3DMeshNode mesh, Raster raster) {
        RasterLocation place = raster.getMetadata().getLocation();
        double scale = mesh.getUnitsPerMetre();
        double a = place.getEastPerColumn() * scale;
        double b = place.getEastPerRow() * scale;
        double c = place.getNorthPerColumn() * scale;
        double d = place.getNorthPerRow() * scale;
        double det = a * d - b * c;
        double c0 = Double.MAX_VALUE;
        double r0 = Double.MAX_VALUE;
        double c1 = -Double.MAX_VALUE;
        double r1 = -Double.MAX_VALUE;
        for (int i = 0; i < points.length; i += 2) {
            double col = (points[i] * d - points[i + 1] * b) / det;
            double row = (points[i + 1] * a - points[i] * c) / det;
            c0 = Math.min(c0, col);
            r0 = Math.min(r0, row);
            c1 = Math.max(c1, col);
            r1 = Math.max(r1, row);
        }
        double w = raster.getWidth() / 2.0;
        double h = raster.getHeight() / 2.0;
        return clip(c0 + w, r0 + h, c1 + w, r1 + h, raster);
    }

    private static Window clip(double c0, double r0, double c1, double r1, Raster raster) {
        Window w = new Window(Math.max(0, c0), Math.max(0, r0), Math.min(raster.getWidth(), c1), Math.min(raster.getHeight(), r1));
        return w.c1 - w.c0 < 1 || w.r1 - w.r0 < 1 ? null : w;
    }

    /** Der Ausschnitt mit Rand, so wie er geladen wird; ein kleiner bekommt so viel mehr, wie das Budget Zelle für Zelle hergibt. */
    static Window withMargin(Window w, Raster raster, int budget) {
        double x = w.c1 - w.c0;
        double y = w.r1 - w.r0;
        double spare = budget / 2.0 - x * y;
        double all = spare <= 0 ? 0 : (Math.sqrt((x + y) * (x + y) + 4 * spare) - x - y) / 4;
        double mx = Math.max(x * MARGIN, all);
        double my = Math.max(y * MARGIN, all);
        return clip(w.c0 - mx, w.r0 - my, w.c1 + mx, w.r1 + my, raster);
    }

    /** {@code true}: Das vorhandene feine Gitter genügt für diesen Ausschnitt. */
    static boolean suffices(RasterGrid have, Window loaded, Window wanted, Raster raster, int budget) {
        return have != null && loaded != null && loaded.covers(wanted) && !worthIt(have, withMargin(wanted, raster, budget), raster, budget);
    }

    /** Lädt den Ausschnitt, oder {@code null}, wenn er nicht merklich feiner wäre als das Gitter über das ganze Raster. */
    static RasterGrid load(Raster raster, RasterGrid base, Window w, int budget) throws IOException {
        if (!worthIt(base, w, raster, budget)) {
            return null;
        }
        RasterGrid g = raster.window(w.c0, w.r0, w.c1, w.r1, budget);
        return g == null || g.width() < 2 || g.height() < 2 ? null : g;
    }

    private static boolean worthIt(RasterGrid have, Window w, Raster raster, int budget) {
        if (have.isFullResolution()) {
            return false;
        }
        double[] steps = raster.steps((int) Math.ceil(w.c1 - w.c0), (int) Math.ceil(w.r1 - w.r0), budget);
        return steps != null && steps[0] * steps[1] * WORTH * WORTH <= have.stepX() * have.stepY();
    }
}
