package com.dan.f3dterrain;

import java.util.stream.IntStream;

/**
 * Schummerung: wie hell das Gelände an jeder Ecke des Netzes unter einem
 * gerichteten Licht erscheint. Ein Grundanteil bleibt immer, damit abgewandte
 * Hänge nicht schwarz werden.
 * <p>
 * Die Neigung an einer Ecke ist das Mittel der angrenzenden Dreiecke, größere
 * zählen mehr. Sie hängt nicht vom Licht ab und wird nur einmal je Netz
 * gerechnet.
 */
final class HillshadeCalculator {

    /** Helligkeit von Flächen, die das Licht nicht trifft. */
    private static final float AMBIENT = 0.35f;

    private final F3DMeshNode mesh;
    /** Richtung senkrecht zum Gelände, je Ecke drei Werte der Länge 1. */
    private final float[] normals;

    HillshadeCalculator(F3DMeshNode mesh) {
        this.mesh = mesh;
        normals = new float[3 * mesh.getVertexCount()];
        int[] v = mesh.triangles();
        for (int t = 0; t < 3 * mesh.getTriangleCount(); t += 3) {
            int a = v[t];
            int b = v[t + 1];
            int c = v[t + 2];
            float ux = mesh.getX(b) - mesh.getX(a);
            float uy = mesh.getY(b) - mesh.getY(a);
            float uz = mesh.getZ(b) - mesh.getZ(a);
            float vx = mesh.getX(c) - mesh.getX(a);
            float vy = mesh.getY(c) - mesh.getY(a);
            float vz = mesh.getZ(c) - mesh.getZ(a);
            float nx = uy * vz - uz * vy;
            float ny = uz * vx - ux * vz;
            float nz = ux * vy - uy * vx;
            for (int i = t; i < t + 3; i++) {
                int at = 3 * v[i];
                normals[at] += nx;
                normals[at + 1] += ny;
                normals[at + 2] += nz;
            }
        }
        int[] hems = mesh.getHems();
        int first = mesh.getVertexCount() - hems.length;
        for (int i = 0; i < hems.length; i++) {
            System.arraycopy(normals, 3 * hems[i], normals, 3 * (first + i), 3); // Schürzen so hell wie die Kante darüber
        }
        IntStream.range(0, mesh.getVertexCount()).parallel().forEach(i -> {
            float x = normals[3 * i];
            float y = normals[3 * i + 1];
            float z = normals[3 * i + 2];
            double length = Math.sqrt((double) x * x + (double) y * y + (double) z * z);
            if (length > 0) {
                normals[3 * i] = (float) (x / length);
                normals[3 * i + 1] = (float) (y / length);
                normals[3 * i + 2] = (float) (z / length);
            }
        });
    }

    F3DMeshNode getMesh() { return mesh; }

    /**
     * Helligkeit jeder Ecke, vom Grundanteil bis 1.
     *
     * @param azimuth  Richtung, aus der das Licht kommt, 0 = Norden, 90 = Osten
     * @param altitude Höhe des Lichts über dem Horizont, 90 = senkrecht von oben
     */
    float[] brightness(float azimuth, float altitude) {
        double a = Math.toRadians(azimuth);
        double h = Math.toRadians(altitude);
        float x = (float) (Math.cos(h) * Math.sin(a));
        float y = (float) (Math.cos(h) * Math.cos(a));
        float z = (float) Math.sin(h);
        float[] out = new float[mesh.getVertexCount()];
        IntStream.range(0, out.length).parallel().forEach(i ->
                out[i] = AMBIENT + (1 - AMBIENT) * Math.max(0, normals[3 * i] * x + normals[3 * i + 1] * y + normals[3 * i + 2] * z));
        return out;
    }
}
