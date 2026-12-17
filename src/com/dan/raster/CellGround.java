package com.dan.raster;

/**
 * Macht aus Steigungen je Spalte und Zeile solche nach Osten und Norden, in
 * Metern am Boden. Die Größe einer Zelle ist nicht überall gleich: In Länge und
 * Breite und in Web-Mercator schrumpft sie nach Norden hin, in UTM ändert sie
 * sich mit dem Abstand vom Mittelmeridian. Genau gerechnet wird an den Knoten
 * eines Gitters, dazwischen linear; die Maschen sind so eng wie nötig.
 */
final class CellGround {

    /** Höchster Abstand der Knoten in Zellen. */
    private static final int SPACING = 256;
    /** So genau, verglichen mit dem Wert selbst, stimmt das Maß auch zwischen den Knoten. */
    private static final double ACCURACY = 2e-6;
    private static final int MOST_NODES = 4096;

    private final RasterLocation place;
    private final boolean flipX;
    private final boolean flipY;
    private final int width;
    private final int height;
    private int nx;
    private int ny;
    /** Je Knoten vier Faktoren: Ost aus Spalte, Ost aus Zeile, Nord aus Spalte, Nord aus Zeile. */
    private double[] nodes;
    private final boolean constant;

    /**
     * @param flipX die Datei zählt ihre Spalten andersherum als {@code place}
     */
    CellGround(RasterLocation place, boolean flipX, boolean flipY) {
        this.place = place;
        this.flipX = flipX;
        this.flipY = flipY;
        width = place.getWidth();
        height = place.getHeight();
        nx = Math.max(2, (width + SPACING - 1) / SPACING + 1);
        ny = Math.max(2, (height + SPACING - 1) / SPACING + 1);
        while (true) {
            build();
            // Reicht das Raster über viele Breitengrade, ändert sich das Maß zu schnell für weite Maschen
            boolean across = nx < Math.min(MOST_NODES, width) && error(0.5, 0) > ACCURACY;
            boolean down = ny < Math.min(MOST_NODES, height) && error(0, 0.5) > ACCURACY;
            if (!across && !down) {
                break;
            }
            nx = across ? 2 * nx - 1 : nx;
            ny = down ? 2 * ny - 1 : ny;
        }
        boolean same = true;
        double size = Math.abs(nodes[0]) + Math.abs(nodes[1]) + Math.abs(nodes[2]) + Math.abs(nodes[3]);
        for (int i = 4; i < nodes.length && same; i++) {
            same = Math.abs(nodes[i] - nodes[i & 3]) < 1e-9 * size;
        }
        constant = same;
    }

    private void build() {
        nodes = new double[4 * nx * ny];
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx; i++) {
                factors((double) width * i / (nx - 1), (double) height * j / (ny - 1), nodes, 4 * (j * nx + i));
            }
        }
    }

    /** Die vier Faktoren an einer Stelle, genau gerechnet. */
    private void factors(double col, double row, double[] out, int at) {
        double[] g = place.groundAt(flipX ? width - col : col, flipY ? height - row : row);
        double ec = flipX ? -g[0] : g[0];
        double er = flipY ? -g[1] : g[1];
        double nc = flipX ? -g[2] : g[2];
        double nr = flipY ? -g[3] : g[3];
        double det = ec * nr - nc * er;
        out[at] = nr / det;
        out[at + 1] = -nc / det;
        out[at + 2] = -er / det;
        out[at + 3] = ec / det;
    }

    /** Größter Fehler in der Mitte zwischen zwei Knoten, an einer Auswahl von Stellen. */
    private double error(double right, double below) {
        double worst = 0;
        double[] exact = new double[4];
        int stepX = Math.max(1, (nx - 1) / 4);
        int stepY = Math.max(1, (ny - 1) / 16);
        for (int j = 0; j < ny - 1; j += stepY) {
            for (int i = 0; i < nx - 1; i += stepX) {
                factors(width * (i + right) / (nx - 1), height * (j + below) / (ny - 1), exact, 0);
                int a = 4 * (j * nx + i);
                int b = a + (right > 0 ? 4 : 4 * nx);
                double size = 0;
                double off = 0;
                for (int c = 0; c < 4; c++) {
                    size += Math.abs(exact[c]);
                    off += Math.abs((nodes[a + c] + nodes[b + c]) / 2 - exact[c]);
                }
                worst = Math.max(worst, off / size);
            }
        }
        return worst;
    }

    /** Werte je Zelle, um die sich der Platz in {@link #row} verschiebt: 0, wenn überall dasselbe Maß gilt. */
    int stride() {
        return constant ? 0 : 4;
    }

    /**
     * Die vier Faktoren für die Mitten der Zellen {@code x} bis {@code x + n - 1} einer Zeile.
     *
     * @param out Platz für {@code 4 × n} Werte, bei {@link #stride} 0 für vier
     */
    void row(int x, int y, int n, double[] out) {
        if (constant) {
            System.arraycopy(nodes, 0, out, 0, 4);
            return;
        }
        double fy = (y + 0.5) / height * (ny - 1);
        int j = Math.min(ny - 2, (int) fy);
        double ty = fy - j;
        double per = (double) (nx - 1) / width;
        for (int i = 0; i < n; i++) {
            double fx = (x + i + 0.5) * per;
            int k = Math.min(nx - 2, (int) fx);
            double tx = fx - k;
            int a = 4 * (j * nx + k);
            int b = a + 4 * nx;
            for (int c = 0; c < 4; c++) {
                double top = nodes[a + c] + (nodes[a + 4 + c] - nodes[a + c]) * tx;
                double bottom = nodes[b + c] + (nodes[b + 4 + c] - nodes[b + c]) * tx;
                out[4 * i + c] = top + (bottom - top) * ty;
            }
        }
    }
}
