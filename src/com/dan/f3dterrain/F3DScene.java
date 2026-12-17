package com.dan.f3dterrain;

import java.io.IOException;
import java.util.List;

import com.dan.fdal.color.PaletteDTO;
import com.dan.layer.Colouring;
import com.dan.layer.Exaggeration;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.SceneFrame;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;

/**
 * Alles, was im 3D-Bild steht: die Netze der sichtbaren Ebenen, die oberste
 * zuerst, in einem gemeinsamen Maßstab. Unveränderlich.
 */
public final class F3DScene {

    /**
     * Eine Ebene im Bild.
     *
     * @param place Lage der Zellen im Modell
     * @param layer die Ebene, oder {@code null} bei einem einzeln gezeigten Raster
     * @param flat  ein glattes Bild ohne Relief; es wird nicht schattiert
     */
    public record Part(F3DMeshNode mesh, Colouring colours, SceneFrame.Placement place, Layer layer, boolean flat) { }

    /**
     * Wie aus Höhen Modell-Z wird.
     *
     * @param zeroMetres   Höhe, die bei Z = 0 liegt
     * @param exaggeration 1 = maßstäblich
     * @param scaled       {@code false}: Die Werte sind keine Höhen, der Faktor sagt dann nichts
     */
    public record Heights(double zeroMetres, float exaggeration, boolean scaled) { }

    private final SceneFrame frame;
    private final Heights heights;
    private final double zScale;
    private final List<Part> parts;
    private final List<Drape> drapes;
    private final float averageZ;
    /** Kleinste und größte Modellkoordinaten: x, y, z, x, y, z. */
    private final double[] bounds = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};

    /** @param drapes Kartenbilder auf dem Gelände, das genaueste zuerst; leer: Die Farben kommen aus den Werten der Netze */
    F3DScene(SceneFrame frame, Heights heights, List<Part> parts, List<Drape> drapes) {
        this.frame = frame;
        this.heights = heights;
        this.parts = List.copyOf(parts);
        this.drapes = List.copyOf(drapes);
        zScale = frame.getUnitsPerMetre() * heights.exaggeration;
        double sum = 0;
        long n = 0;
        for (Part p : parts) {
            F3DMeshNode m = p.mesh;
            if (m.getTriangleCount() > 0) {
                for (int i = 0; i < 6; i++) {
                    bounds[i] = i < 3 ? Math.min(bounds[i], m.getBounds()[i]) : Math.max(bounds[i], m.getBounds()[i]);
                }
                sum += (double) m.getAverageZ() * m.getBaseCount();
                n += m.getBaseCount();
            }
        }
        averageZ = n == 0 ? 0 : (float) (sum / n);
    }

    /** Ein einzelnes Raster, ganz gezeigt. */
    public static F3DScene of(Raster raster, ElevationClipRange range, PaletteDTO palette, float exaggeration) throws IOException {
        return of(raster, range, palette, exaggeration, raster.overview(TerrainMeshBuilder.DEFAULT_VERTEX_BUDGET), null);
    }

    static F3DScene of(Raster raster, ElevationClipRange range, PaletteDTO palette, float exaggeration, RasterGrid base, RasterGrid detail) {
        SceneFrame frame = new SceneFrame(raster.getMetadata().getLocation());
        SceneFrame.Placement place = frame.place(frame.getReference());
        Heights h = new Heights(range.getClipMin() * ElevationClipRange.metresPerValue(raster.getMetadata()), exaggeration, range.hasScale(raster));
        F3DMeshNode mesh = TerrainMeshBuilder.build(raster, range, place, frame.getUnitsPerMetre(), h, base, detail, false, false);
        return new F3DScene(frame, h, List.of(new Part(mesh, Colouring.ramp(palette, range), place, null, false)), List.of());
    }

    public List<Part> getParts() { return parts; }

    List<Drape> getDrapes() { return drapes; }

    /** {@code true}: Auf dem Gelände liegt ein Kartenbild, etwa ein Luftbild. */
    public boolean isDraped() { return !drapes.isEmpty(); }

    public SceneFrame getFrame() { return frame; }

    public Heights getHeights() { return heights; }

    /** {@code true}: Es gibt nichts zu zeichnen, weil keine Ebene Zellen mit Daten hat. */
    public boolean isEmpty() { return bounds[0] > bounds[3]; }

    double[] getBounds() { return bounds; }

    /** Mittlere Höhe im Modell; um sie dreht sich die Ansicht zu Beginn. */
    float getAverageZ() { return averageZ; }

    /** Höhe des Geländes an einer Stelle des Modells in Metern, aus dem Gitter über das ganze Raster; {@code NaN}, wo keines ist. */
    double groundAt(double x, double y) {
        for (Part p : parts) {
            double[] c = p.place.cell(x, y);
            double u = c[0] / p.place.getLocation().getWidth();
            double v = c[1] / p.place.getLocation().getHeight();
            if (u >= 0 && v >= 0 && u <= 1 && v <= 1) {
                float z = p.mesh.getZ(p.mesh.gridIndex((int) Math.round(u * (p.mesh.getGridWidth() - 1)), (int) Math.round(v * (p.mesh.getGridHeight() - 1))));
                if (z == z) {
                    return metresAt(z);
                }
            }
        }
        return Double.NaN;
    }

    /** Wie {@link #groundAt}, aber zwischen den Gitterpunkten gerechnet, damit eine Linie dem Gelände ohne Stufen folgt. */
    double surfaceAt(double x, double y) {
        for (Part p : parts) {
            double[] c = p.place.cell(x, y);
            double u = c[0] / p.place.getLocation().getWidth() * (p.mesh.getGridWidth() - 1);
            double v = c[1] / p.place.getLocation().getHeight() * (p.mesh.getGridHeight() - 1);
            if (u >= 0 && v >= 0 && u <= p.mesh.getGridWidth() - 1 && v <= p.mesh.getGridHeight() - 1) {
                int i = (int) Math.min(p.mesh.getGridWidth() - 2, u);
                int j = (int) Math.min(p.mesh.getGridHeight() - 2, v);
                double sum = 0;
                double weight = 0;
                for (int k = 0; k < 4 && i >= 0 && j >= 0; k++) {
                    float z = p.mesh.getZ(p.mesh.gridIndex(i + (k & 1), j + (k >> 1)));
                    double g = ((k & 1) == 0 ? 1 - u + i : u - i) * ((k >> 1) == 0 ? 1 - v + j : v - j);
                    if (z == z) {
                        sum += g * z;
                        weight += g;
                    }
                }
                if (weight > 1e-6) {
                    return metresAt(sum / weight);
                }
            }
        }
        return Double.NaN;
    }

    double zOf(double metres) { return (metres - heights.zeroMetres) * zScale; }

    double metresAt(double z) { return heights.zeroMetres + z / zScale; }

    /** Die feinste Masche im Bild, in Zellen. */
    double[] getFinestStep() {
        double[] best = {Double.MAX_VALUE, Double.MAX_VALUE};
        for (Part p : parts) {
            if (p.mesh.getStepX() * p.mesh.getStepY() < best[0] * best[1]) {
                best = new double[] {p.mesh.getStepX(), p.mesh.getStepY()};
            }
        }
        return best;
    }

    @Override
    public String toString() {
        return "F3DScene" + parts.stream().map(Part::mesh).toList() + ", Höhen " + Exaggeration.format(heights.exaggeration);
    }
}
