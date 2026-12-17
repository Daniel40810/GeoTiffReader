package com.dan.f3dterrain;

/**
 * Berechnet eine einfache Flat-Shading-Beleuchtung pro Dreieck
 * ("Hillshade") auf Basis eines gerichteten Lichts (Azimuth/Altitude,
 * wie in GIS-Tools üblich).
 * <p>
 * Ergebnis ist ein Schattierungsfaktor je Dreieck in [0, 1] (0 = komplett
 * abgewandt vom Licht, 1 = direkt zum Licht ausgerichtet), inkl. eines
 * Ambient-Anteils, damit abgewandte Flächen nicht komplett schwarz werden.
 * Der {@link F3DRenderer} multipliziert die Palette-Farbe mit diesem Faktor.
 */
public final class HillshadeCalculator {

    /** Ambient-Anteil, der auch bei voller Abwendung vom Licht erhalten bleibt (0..1). */
    private static final float AMBIENT = 0.35f;

    private HillshadeCalculator() {
        // Utility-Klasse
    }

    /**
     * Berechnet den Schattierungsfaktor für jedes Dreieck im Mesh.
     *
     * @param mesh            Quelle
     * @param azimuthDegrees  Lichtrichtung, 0 = Norden, 90 = Osten (im Uhrzeigersinn, GIS-Konvention)
     * @param altitudeDegrees Lichthöhe über dem Horizont, 0 = Horizont, 90 = Zenit
     * @return Array der Länge {@code mesh.getTriangleCount()} mit Faktoren in [AMBIENT, 1.0]
     */
    public static float[] computeTriangleShading(F3DMeshNode mesh, float azimuthDegrees, float altitudeDegrees) {
        double azimuthRad = Math.toRadians(azimuthDegrees);
        double altitudeRad = Math.toRadians(altitudeDegrees);

        float lightX = (float) (Math.cos(altitudeRad) * Math.sin(azimuthRad));
        float lightY = (float) (Math.cos(altitudeRad) * Math.cos(azimuthRad));
        float lightZ = (float) Math.sin(altitudeRad);

        int triangleCount = mesh.getTriangleCount();
        float[] shading = new float[triangleCount];
        int[] idx = new int[3];

        for (int t = 0; t < triangleCount; t++) {
            mesh.getTriangleVertices(t, idx);

            float ax = mesh.getX(idx[0]), ay = mesh.getY(idx[0]), az = mesh.getZ(idx[0]);
            float bx = mesh.getX(idx[1]), by = mesh.getY(idx[1]), bz = mesh.getZ(idx[1]);
            float cx = mesh.getX(idx[2]), cy = mesh.getY(idx[2]), cz = mesh.getZ(idx[2]);

            // Zwei Kantenvektoren
            float e1x = bx - ax, e1y = by - ay, e1z = bz - az;
            float e2x = cx - ax, e2y = cy - ay, e2z = cz - az;

            // Normale via Kreuzprodukt
            float nx = e1y * e2z - e1z * e2y;
            float ny = e1z * e2x - e1x * e2z;
            float nz = e1x * e2y - e1y * e2x;

            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (!(len > 1e-12f)) {
                shading[t] = AMBIENT;
                continue;
            }
            nx /= len;
            ny /= len;
            nz /= len;

            float dot = nx * lightX + ny * lightY + nz * lightZ;
            float diffuse = Math.max(0f, dot);

            shading[t] = AMBIENT + (1f - AMBIENT) * diffuse;
        }

        return shading;
    }
}
