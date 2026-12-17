package com.dan.f3dterrain;

import java.io.IOException;
import java.util.List;

import com.dan.fdal.color.PaletteDTO;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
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
     */
    public record Part(F3DMeshNode mesh, F3DColorizer colours, SceneFrame.Placement place, Layer layer) { }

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
    private final float averageZ;
    /** Kleinste und größte Modellkoordinaten: x, y, z, x, y, z. */
    private final double[] bounds = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};

    public F3DScene(SceneFrame frame, Heights heights, List<Part> parts) {
        this.frame = frame;
        this.heights = heights;
        this.parts = List.copyOf(parts);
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
        F3DMeshNode mesh = TerrainMeshBuilder.build(raster, range, place, frame.getUnitsPerMetre(), h, base, detail, false);
        return new F3DScene(frame, h, List.of(new Part(mesh, new F3DColorizer(palette, range), place, null)));
    }

    public List<Part> getParts() { return parts; }

    public SceneFrame getFrame() { return frame; }

    public Heights getHeights() { return heights; }

    /** {@code true}: Es gibt nichts zu zeichnen, weil keine Ebene Zellen mit Daten hat. */
    public boolean isEmpty() { return bounds[0] > bounds[3]; }

    double[] getBounds() { return bounds; }

    /** Mittlere Höhe im Modell; um sie dreht sich die Ansicht zu Beginn. */
    float getAverageZ() { return averageZ; }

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
