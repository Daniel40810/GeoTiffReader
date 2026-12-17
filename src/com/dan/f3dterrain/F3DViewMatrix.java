package com.dan.f3dterrain;

/**
 * Blick auf das Gelände: Drehung, Neigung, Zoom und die Abbildung auf das Bild.
 * <p>
 * Gezeichnet wird ohne Perspektive: Gleiche Strecken sind vorn und hinten
 * gleich lang, wie in Karten und Schrägbildern üblich.
 * <p>
 * Ausrichtung: Modell-X = Osten, Modell-Y = Norden, Modell-Z = Höhe. Bei
 * Drehung 0 und Neigung 0 blickt die Kamera senkrecht von oben, Norden liegt
 * oben, Osten rechts (Kartenansicht). Eine größere Neigung kippt die Kamera
 * nach Süden, Erhebungen ragen dann im Bild nach oben.
 */
public final class F3DViewMatrix {

    private float yawDegrees = 45f;
    private float pitchDegrees = 35f;
    /** 1 = in das Fenster eingepasst, siehe {@link #fitTo}. */
    private float zoom = 1.0f;

    /** Bildpunkte je Modelleinheit bei Zoom 1. */
    private float fitScale = 1f;

    private int screenCenterX = 0;
    private int screenCenterY = 0;

    public void setYawDegrees(float yaw) {
        this.yawDegrees = normalizeAngle(yaw);
    }

    public void setPitchDegrees(float pitch) {
        // Pitch begrenzen, damit die Kamera nicht "durchs Terrain durchdreht":
        // 0 = Kartenansicht von oben, 89 = flach über dem Boden. Negative Werte
        // würden die Ansicht über den Zenit kippen (Berge hängen nach unten).
        this.pitchDegrees = Math.max(0f, Math.min(89f, pitch));
    }

    public void rotate(float dYaw, float dPitch) {
        setYawDegrees(this.yawDegrees + dYaw);
        setPitchDegrees(this.pitchDegrees + dPitch);
    }

    public float getYawDegrees() {
        return yawDegrees;
    }

    public float getPitchDegrees() {
        return pitchDegrees;
    }

    public void setZoom(float zoom) {
        this.zoom = Math.max(0.05f, Math.min(50f, zoom));
    }

    public void zoomBy(float factor) {
        setZoom(this.zoom * factor);
    }

    public float getZoom() {
        return zoom;
    }

    public void setScreenCenter(int x, int y) {
        this.screenCenterX = x;
        this.screenCenterY = y;
    }

    public float getFitScale() { return fitScale; }

    public void setFitScale(float pixelsPerUnit) {
        this.fitScale = pixelsPerUnit;
    }

    /** Bildpunkte je Modelleinheit. */
    public float getScale() {
        return fitScale * zoom;
    }

    /** Wie weit das Netz mit der jetzigen Drehung und Neigung von der Bildmitte nach der Seite und nach oben reicht, in Modelleinheiten. */
    float[] reach(F3DMeshNode mesh) {
        double[] m = rotation();
        double x = 0;
        double y = 0;
        for (int i = 0; i < mesh.getVertexCount(); i++) {
            float z = mesh.getZ(i);
            if (!Float.isNaN(z)) {
                double y1 = mesh.getX(i) * m[1] + mesh.getY(i) * m[0];
                x = Math.max(x, Math.abs(mesh.getX(i) * m[0] - mesh.getY(i) * m[1]));
                y = Math.max(y, Math.abs(y1 * m[2] + (z - mesh.getAverageZ()) * m[3]));
            }
        }
        return new float[] {(float) x, (float) y};
    }

    /** Passt das Netz mit etwas Rand in ein Bild dieser Größe ein; der Zoom wird 1. */
    public void fitTo(F3DMeshNode mesh, int width, int height) {
        zoom = 1f;
        fitScale = scaleFor(reach(mesh), width, height);
    }

    static float scaleFor(float[] reach, int width, int height) {
        float s = 0.47f * Math.min(width / Math.max(1e-6f, reach[0]), height / Math.max(1e-6f, reach[1]));
        return Float.isFinite(s) && s > 0 ? s : 1f;
    }

    /** Kosinus und Sinus der Drehung, Kosinus und Sinus der Neigung. */
    private double[] rotation() {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        return new double[] {Math.cos(yaw), Math.sin(yaw), Math.cos(pitch), Math.sin(pitch)};
    }

    /**
     * Bildkoordinaten aller Ecken. Gedreht wird um die Mitte des Rasters in mittlerer Höhe.
     *
     * @param sz Tiefe, größer = näher an der Kamera
     */
    void projectAll(F3DMeshNode mesh, float[] sx, float[] sy, float[] sz) {
        double[] m = rotation();
        float scale = getScale();
        float middle = mesh.getAverageZ();
        for (int i = 0; i < sx.length; i++) {
            float x = mesh.getX(i);
            float y = mesh.getY(i);
            float z = mesh.getZ(i) - middle;
            double y1 = x * m[1] + y * m[0];
            sx[i] = (float) (screenCenterX + (x * m[0] - y * m[1]) * scale);
            sy[i] = (float) (screenCenterY - (y1 * m[2] + z * m[3]) * scale);
            sz[i] = (float) (z * m[2] - y1 * m[3]);
        }
    }

    /**
     * Bildkoordinaten eines Punktes.
     *
     * @param z     Höhe über der mittleren Höhe des Netzes
     * @param outXY Ausgabe: Spalte und Zeile im Bild
     * @return Tiefe, größer = näher an der Kamera
     */
    public float project(float x, float y, float z, float[] outXY) {
        double[] m = rotation();
        double y1 = x * m[1] + y * m[0];
        outXY[0] = (float) (screenCenterX + (x * m[0] - y * m[1]) * getScale());
        outXY[1] = (float) (screenCenterY - (y1 * m[2] + z * m[3]) * getScale());
        return (float) (z * m[2] - y1 * m[3]);
    }

    private static float normalizeAngle(float degrees) {
        float d = degrees % 360f;
        if (d < 0) d += 360f;
        return d;
    }
}
