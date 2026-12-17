package com.dan.raster;

import java.util.Locale;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;
import com.dan.crs.GroundScale;

/**
 * Ein neues Gitter für dieselben Werte: in einem anderen Koordinatensystem, mit
 * anderer Zellgröße oder beidem. Norden ist im Ergebnis immer oben.
 *
 * @param epsg       das Koordinatensystem, 0 = das bisherige
 * @param cellWidth  Breite einer Zelle in den Einheiten dieses Systems, 0 = so groß wie bisher
 * @param cellHeight Höhe einer Zelle, 0 = so hoch wie breit
 */
public record Resampling(int epsg, double cellWidth, double cellHeight, Method method) implements Step {

    /** Wie aus den alten Zellen der Wert einer neuen wird. */
    public enum Method {
        NEAREST("Nächste Zelle", "Übernimmt Werte unverändert; das Richtige für Klassen und Farbnummern"),
        BILINEAR("Bilinear", "Zwischen den vier nächsten Zellen gerechnet; gut für Höhen und Bilder"),
        CUBIC("Kubisch", "Aus 16 Zellen, schärfer als bilinear; kann über den höchsten Wert hinausschießen"),
        MEAN("Mittelwert", "Mittel aller Zellen unter der neuen; das Richtige, wenn die Zellen größer werden");

        private final String title;
        private final String hint;

        Method(String title, String hint) {
            this.title = title;
            this.hint = hint;
        }

        public String hint() { return hint; }

        @Override
        public String toString() { return title; }
    }

    /** Mehr Zellen ergeben als Raster keinen Sinn. */
    private static final double MOST_CELLS = 20e9;
    private static final int MOST_SIDE = 4_000_000;
    /** Stützstellen je Rand, um die Ausdehnung im neuen System zu finden. */
    private static final int EDGE = 128;

    public Resampling {
        method = method == null ? Method.BILINEAR : method;
        epsg = Math.max(0, epsg);
        cellWidth = cellWidth > 0 && cellWidth < Double.MAX_VALUE ? cellWidth : 0;
        cellHeight = cellHeight > 0 && cellHeight < Double.MAX_VALUE ? cellHeight : 0;
    }

    private Crs target(RasterLocation source) {
        Crs own = source.getCrs();
        if (epsg == 0 || own != null && own.getCode() == epsg) {
            return own;
        }
        Crs crs = CrsRegistry.find(epsg);
        if (crs == null || !crs.isComputable()) {
            throw new IllegalArgumentException("EPSG:" + epsg + " ist nicht eingebaut");
        }
        if (!source.isConvertible()) {
            throw new IllegalArgumentException("Das Raster nennt kein Koordinatensystem, aus dem sich umrechnen ließe");
        }
        return crs;
    }

    /** Die Größe, bei der eine Zelle am Boden so viel Fläche hat wie bisher, auf drei Stellen gerundet. */
    public static double suggestCell(RasterLocation source, Crs target) {
        double[] c = source.toMap(source.getWidth() / 2.0, source.getHeight() / 2.0);
        double ground = Math.sqrt(source.getCellWidth() * source.getCellHeight());
        double[] p = source.to(target).apply(c[0], c[1]);
        GroundScale s = target.groundScale(p[0], p[1]);
        double cell = ground / Math.sqrt(s.alongX() * s.alongY());
        if (!Double.isFinite(cell) || cell <= 0) {
            throw outside(target);
        }
        double unit = Math.pow(10, Math.floor(Math.log10(cell)) - 2);
        double per = Math.rint(1 / unit);
        return per >= 1 ? Math.rint(cell * per) / per : Math.rint(cell / unit) * unit;
    }

    private static IllegalArgumentException outside(Crs target) {
        return new IllegalArgumentException("Das Raster liegt außerhalb dessen, was sich in „" + target + "“ abbilden lässt");
    }

    /**
     * Das neue Gitter. Im selben System beginnt es an derselben Ecke wie das alte; in einem anderen liegen seine Linien auf
     * Vielfachen der Zellgröße, damit zwei so umgerechnete Raster Zelle auf Zelle passen.
     *
     * @throws IllegalArgumentException mit einem verständlichen Grund, wenn es keines gibt
     */
    public RasterLocation grid(RasterLocation source) {
        Crs crs = target(source);
        boolean same = crs == source.getCrs();
        double[] e = same ? source.getExtent() : extent(source, crs);
        double cw = cellWidth;
        double ch = cellHeight > 0 ? cellHeight : cellWidth;
        if (cw == 0) {
            double[] a = source.toMap(0, 0);
            double[] b = source.toMap(1, 0);
            double[] d = source.toMap(0, 1);
            cw = same ? Math.hypot(b[0] - a[0], b[1] - a[1]) : suggestCell(source, crs);
            ch = cellHeight > 0 ? cellHeight : same ? Math.hypot(d[0] - a[0], d[1] - a[1]) : cw;
        }
        double x0 = same ? e[0] : Math.floor(e[0] / cw + 1e-6) * cw;
        double y1 = same ? e[3] : Math.ceil(e[3] / ch - 1e-6) * ch;
        double w = same ? Math.max(1, Math.rint((e[2] - e[0]) / cw)) : Math.max(1, Math.ceil((e[2] - x0) / cw - 1e-6));
        double h = same ? Math.max(1, Math.rint((e[3] - e[1]) / ch)) : Math.max(1, Math.ceil((y1 - e[1]) / ch - 1e-6));
        if (w * h > MOST_CELLS || w > MOST_SIDE || h > MOST_SIDE) {
            throw new IllegalArgumentException(String.format(Locale.GERMANY, "Das wären %,.0f × %,.0f Zellen; bitte eine größere Zelle wählen", w, h));
        }
        return RasterLocation.grid(crs, source.getBasis(), x0, y1, cw, ch, (int) w, (int) h);
    }

    /** Umschließendes Rechteck im neuen System, aus Stellen am Rand und im Inneren. */
    private static double[] extent(RasterLocation source, Crs target) {
        CrsTransform t = source.to(target);
        double[] e = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int j = 0; j <= EDGE; j++) {
            for (int i = 0; i <= EDGE; i++) {
                if (j % EDGE == 0 || i % EDGE == 0 || i % 8 == 0 && j % 8 == 0) {
                    double[] m = source.toMap((double) source.getWidth() * i / EDGE, (double) source.getHeight() * j / EDGE);
                    double[] p = t.apply(m[0], m[1]);
                    if (Double.isFinite(p[0] + p[1])) {
                        e[0] = Math.min(e[0], p[0]);
                        e[1] = Math.min(e[1], p[1]);
                        e[2] = Math.max(e[2], p[0]);
                        e[3] = Math.max(e[3], p[1]);
                    }
                }
            }
        }
        if (!(e[2] > e[0]) || !(e[3] > e[1])) {
            throw outside(target);
        }
        return e;
    }
}
