package com.dan.raster;

/**
 * Fläche der Zellen in einem Ausschnitt eines Rasters. Genau gerechnet wird an
 * den Knoten eines Netzes, dazwischen linear; die Maschen sind so eng wie nötig.
 */
final class CellArea {

    /** So genau, verglichen mit dem Wert selbst, stimmt die Fläche auch zwischen den Knoten. */
    private static final double ACCURACY = 1e-7;
    private static final int MOST_NODES = 4096;

    private final RasterLocation place;
    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private int nx = 2;
    private int ny = 2;
    private double[] nodes;

    CellArea(RasterLocation place, int x, int y, int width, int height) {
        this.place = place;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        while (true) {
            nodes = new double[nx * ny];
            for (int i = 0; i < nodes.length; i++) {
                nodes[i] = place.cellArea(x + (double) width * (i % nx) / (nx - 1), y + (double) height * (i / nx) / (ny - 1));
            }
            boolean across = nx < Math.min(MOST_NODES, width) && error(0.5, 0) > ACCURACY;
            boolean down = ny < Math.min(MOST_NODES, height) && error(0, 0.5) > ACCURACY;
            if (!across && !down) {
                break;
            }
            nx = across ? 2 * nx - 1 : nx;
            ny = down ? 2 * ny - 1 : ny;
        }
    }

    private double error(double right, double below) {
        double worst = 0;
        int stepX = Math.max(1, (nx - 1) / 8);
        int stepY = Math.max(1, (ny - 1) / 16);
        for (int j = 0; j < ny - 1; j += stepY) {
            for (int i = 0; i < nx - 1; i += stepX) {
                double exact = place.cellArea(x + width * (i + right) / (nx - 1), y + height * (j + below) / (ny - 1));
                int a = j * nx + i;
                double off = Math.abs((nodes[a] + nodes[a + (right > 0 ? 1 : nx)]) / 2 - exact) / exact;
                worst = off > worst ? off : worst;
            }
        }
        return worst;
    }

    /** Flächen der Zellen einer Zeile des Ausschnitts in Quadratmetern. */
    void row(int r, double[] out) {
        double fy = (r + 0.5) / height * (ny - 1);
        int j = Math.min(ny - 2, (int) fy);
        double ty = fy - j;
        for (int i = 0; i < out.length; i++) {
            double fx = (i + 0.5) / width * (nx - 1);
            int k = Math.min(nx - 2, (int) fx);
            double tx = fx - k;
            int a = j * nx + k;
            double top = nodes[a] + (nodes[a + 1] - nodes[a]) * tx;
            double bottom = nodes[a + nx] + (nodes[a + nx + 1] - nodes[a + nx]) * tx;
            out[i] = top + (bottom - top) * ty;
        }
    }
}
