package com.dan.raster;

import java.util.Arrays;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;

/**
 * Ein Zuschnitt: Es bleiben die Zellen, deren Mitte innerhalb eines Umrisses
 * liegt. Er ist als Koordinaten gemerkt, nicht als Zellen; dieselbe Gegend lässt
 * sich so auch aus einem anderen Raster schneiden.
 *
 * @param epsg    System der Koordinaten, 0 = das des Rasters
 * @param outline Eckpunkte, abwechselnd x und y
 * @param box     es zählt nur das umschließende Rechteck, sonst werden Zellen außerhalb des Umrisses leer
 */
public record Crop(int epsg, double[] outline, boolean box) implements Step {

    /** Der Teil eines Rasters, der übrig bleibt: Spalte, Zeile, Breite, Höhe und der Umriss in Zellen ({@code null} = alles darin). */
    record Window(int[] cells, Outline outline) { }

    public Crop {
        if (outline.length < 6 || outline.length % 2 != 0) {
            throw new IllegalArgumentException("Ein Zuschnitt braucht wenigstens drei Punkte");
        }
        outline = outline.clone();
    }

    @Override
    public double[] outline() { return outline.clone(); }

    /** @throws IllegalArgumentException mit einem verständlichen Grund, wenn von diesem Raster nichts übrig bliebe */
    public void check(RasterLocation place) {
        window(place);
    }

    Window window(RasterLocation place) {
        double[] cells = new double[outline.length];
        Crs own = place.getCrs();
        CrsTransform t = null;
        if (epsg > 0 && (own == null || own.getCode() != epsg)) {
            Crs crs = CrsRegistry.find(epsg);
            if (crs == null || !crs.isComputable() || !place.isConvertible()) {
                throw new IllegalArgumentException("Der Zuschnitt in EPSG:" + epsg + " lässt sich nicht in das System des Rasters umrechnen");
            }
            t = CrsTransform.between(crs, own, outline[0], outline[1]);
        }
        for (int i = 0; i < outline.length; i += 2) {
            double[] p = t == null ? new double[] {outline[i], outline[i + 1]} : t.apply(outline[i], outline[i + 1]);
            double[] c = place.toCell(p[0], p[1]);
            if (!Double.isFinite(c[0] + c[1])) {
                throw new IllegalArgumentException("Der Zuschnitt liegt außerhalb des Koordinatensystems des Rasters");
            }
            cells[i] = c[0];
            cells[i + 1] = c[1];
        }
        Outline o = new Outline(cells);
        int[] w = o.centres(place.getWidth(), place.getHeight());
        if (w[2] == 0 || w[3] == 0) {
            int[] near = o.touched(place.getWidth(), place.getHeight());
            throw new IllegalArgumentException(near[2] == 0 || near[3] == 0 ? "Der Zuschnitt liegt neben dem Raster" : "Der Zuschnitt ist kleiner als eine Zelle");
        }
        return new Window(w, box ? null : o);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Crop c && c.epsg == epsg && c.box == box && Arrays.equals(c.outline, outline);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(outline) * 31 + epsg;
    }

    @Override
    public String toString() {
        return "Crop[" + outline.length / 2 + " Punkte, EPSG:" + epsg + (box ? ", Rechteck]" : "]");
    }
}
