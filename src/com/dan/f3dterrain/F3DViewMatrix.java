package com.dan.f3dterrain;

/**
 * Blick auf das Gelände: Drehung, Neigung, Zoom, Blickpunkt und die Abbildung
 * auf das Bild.
 * <p>
 * Gezeichnet wird ohne Perspektive: Gleiche Strecken sind vorn und hinten
 * gleich lang, wie in Karten und Schrägbildern üblich.
 * <p>
 * Ausrichtung: Modell-X = Osten, Modell-Y = Norden, Modell-Z = Höhe. Bei
 * Drehung 0 und Neigung 0 blickt die Kamera senkrecht von oben, Norden liegt
 * oben, Osten rechts (Kartenansicht). Eine größere Neigung kippt die Kamera
 * nach Süden, Erhebungen ragen dann im Bild nach oben.
 * <p>
 * Der Blickpunkt steht immer in der Bildmitte; um ihn wird gedreht.
 */
public final class F3DViewMatrix {

    private float yawDegrees = 45f;
    private float pitchDegrees = 35f;
    /** 1 = in das Fenster eingepasst, siehe {@link #fitTo}. */
    private float zoom = 1.0f;
    private float maxZoom = 50f;

    /** Bildpunkte je Modelleinheit bei Zoom 1. */
    private float fitScale = 1f;

    private int screenCenterX;
    private int screenCenterY;

    private double targetX;
    private double targetY;
    /** Höhe des Blickpunkts als Wert des Rasters, damit er bei anderer Überhöhung am Gelände bleibt; NaN = mittlere Höhe. */
    private double targetValue = Double.NaN;

    public F3DViewMatrix() { }

    /** Dieselbe Ansicht noch einmal, für das Zeichnen im Hintergrund. */
    F3DViewMatrix copy() {
        F3DViewMatrix v = new F3DViewMatrix();
        v.yawDegrees = yawDegrees;
        v.pitchDegrees = pitchDegrees;
        v.zoom = zoom;
        v.maxZoom = maxZoom;
        v.fitScale = fitScale;
        v.screenCenterX = screenCenterX;
        v.screenCenterY = screenCenterY;
        v.targetX = targetX;
        v.targetY = targetY;
        v.targetValue = targetValue;
        return v;
    }

    /** {@code true}: Beide zeigen dasselbe Bild. */
    boolean sameAs(F3DViewMatrix o) {
        return yawDegrees == o.yawDegrees && pitchDegrees == o.pitchDegrees && zoom == o.zoom && targetX == o.targetX && targetY == o.targetY
                && Double.compare(targetValue, o.targetValue) == 0;
    }

    public void setYawDegrees(float yaw) {
        float d = yaw % 360f;
        yawDegrees = d < 0 ? d + 360f : d;
    }

    public void setPitchDegrees(float pitch) {
        // 0 = Kartenansicht, 89 = flach über dem Boden; darüber hinaus hingen die Berge nach unten
        pitchDegrees = Math.max(0f, Math.min(89f, pitch));
    }

    public void rotate(float dYaw, float dPitch) {
        setYawDegrees(yawDegrees + dYaw);
        setPitchDegrees(pitchDegrees + dPitch);
    }

    public float getYawDegrees() { return yawDegrees; }

    public float getPitchDegrees() { return pitchDegrees; }

    public void setZoom(float zoom) {
        this.zoom = Math.max(0.1f, Math.min(maxZoom, zoom));
    }

    public void zoomBy(float factor) {
        setZoom(zoom * factor);
    }

    public float getZoom() { return zoom; }

    public float getMaxZoom() { return maxZoom; }

    void setMaxZoom(float max) {
        maxZoom = Math.max(10f, max);
    }

    public void setScreenCenter(int x, int y) {
        screenCenterX = x;
        screenCenterY = y;
    }

    public float getFitScale() { return fitScale; }

    public void setFitScale(float pixelsPerUnit) {
        fitScale = pixelsPerUnit;
    }

    /** Bildpunkte je Modelleinheit. */
    public float getScale() {
        return fitScale * zoom;
    }

    // ------------------------------------------------------------------ Einpassen

    /** Blickpunkt in die Mitte des Rasters, Zoom 1. */
    void centre() {
        zoom = 1f;
        targetX = 0;
        targetY = 0;
        targetValue = Double.NaN;
    }

    /** Wie weit das Netz mit der jetzigen Drehung und Neigung von der Mitte nach der Seite und nach oben reicht, in Modelleinheiten. */
    float[] reach(F3DMeshNode mesh) {
        double[] m = rotation();
        double x = 0;
        double y = 0;
        for (int i = 0; i < mesh.getBaseCount(); i++) {
            float z = mesh.getZ(i);
            if (!Float.isNaN(z)) {
                double y1 = mesh.getX(i) * m[1] + mesh.getY(i) * m[0];
                x = Math.max(x, Math.abs(mesh.getX(i) * m[0] - mesh.getY(i) * m[1]));
                y = Math.max(y, Math.abs(y1 * m[2] + (z - mesh.getAverageZ()) * m[3]));
            }
        }
        return new float[] {(float) x, (float) y};
    }

    /** Passt das Netz mit etwas Rand in ein Bild dieser Größe ein. */
    public void fitTo(F3DMeshNode mesh, int width, int height) {
        centre();
        fitScale = scaleFor(reach(mesh), width, height);
    }

    static float scaleFor(float[] reach, int width, int height) {
        float s = 0.47f * Math.min(width / Math.max(1e-6f, reach[0]), height / Math.max(1e-6f, reach[1]));
        return Float.isFinite(s) && s > 0 ? s : 1f;
    }

    // ------------------------------------------------------------------ Verschieben

    /** Verschiebt das Gelände um so viele Bildpunkte. */
    void pan(double dx, double dy, F3DMeshNode mesh) {
        move(-dx / getScale(), dy / getScale(), 0, mesh);
    }

    /** Zoomt so, dass die Stelle {@code (x, y)} des Bildes stehen bleibt; gezählt von der Bildmitte, y nach unten. */
    void zoomAt(float factor, double x, double y, F3DMeshNode mesh) {
        double before = 1 / getScale();
        zoomBy(factor);
        double d = before - 1 / getScale();
        move(x * d, -y * d, 0, mesh);
    }

    /**
     * Setzt den Blickpunkt auf die Oberfläche, die in der Bildmitte zu sehen ist. Das Bild ändert sich dadurch nicht,
     * aber gedreht wird danach um genau diese Stelle.
     *
     * @param depth Tiefe der Oberfläche dort, wie {@link #projectAll} sie liefert
     */
    void anchor(float depth, F3DMeshNode mesh) {
        move(0, 0, depth, mesh);
    }

    /** Bewegt den Blickpunkt im Bild nach rechts und nach oben und auf die Kamera zu. */
    private void move(double right, double up, double nearer, F3DMeshNode mesh) {
        double[] m = rotation();
        double z = targetZ(mesh) + up * m[3] + nearer * m[2];
        double ahead = up * m[2] - nearer * m[3];
        targetX += right * m[0] + ahead * m[1];
        targetY += -right * m[1] + ahead * m[0];
        double limit = TerrainMeshBuilder.MODEL_SIZE * 0.75;
        targetX = Math.max(-limit, Math.min(limit, targetX));
        targetY = Math.max(-limit, Math.min(limit, targetY));
        targetValue = mesh.valueAt(z);
    }

    private double targetZ(F3DMeshNode mesh) {
        return Double.isNaN(targetValue) ? mesh.getAverageZ() : mesh.zOf(targetValue);
    }

    // ------------------------------------------------------------------ Abbildung

    /** Kosinus und Sinus der Drehung, Kosinus und Sinus der Neigung. */
    private double[] rotation() {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        return new double[] {Math.cos(yaw), Math.sin(yaw), Math.cos(pitch), Math.sin(pitch)};
    }

    /**
     * Bildkoordinaten aller Ecken.
     *
     * @param sz Tiefe, größer = näher an der Kamera; 0 liegt auf der Höhe des Blickpunkts
     */
    void projectAll(F3DMeshNode mesh, float[] sx, float[] sy, float[] sz) {
        double[] m = rotation();
        double scale = getScale();
        double tz = targetZ(mesh);
        int n = mesh.getVertexCount();
        for (int i = 0; i < n; i++) {
            double x = mesh.getX(i) - targetX;
            double y = mesh.getY(i) - targetY;
            double z = mesh.getZ(i) - tz;
            double y1 = x * m[1] + y * m[0];
            sx[i] = (float) (screenCenterX + (x * m[0] - y * m[1]) * scale);
            sy[i] = (float) (screenCenterY - (y1 * m[2] + z * m[3]) * scale);
            sz[i] = (float) (z * m[2] - y1 * m[3]);
        }
    }

    /**
     * Umkehrung von {@link #projectAll} ohne die Höhe.
     *
     * @param out Modell-X und Modell-Y der Stelle
     */
    void unproject(double sx, double sy, double depth, double[] out) {
        double[] m = rotation();
        double across = (sx - screenCenterX) / getScale();
        double ahead = (screenCenterY - sy) / getScale() * m[2] - depth * m[3];
        out[0] = targetX + across * m[0] + ahead * m[1];
        out[1] = targetY - across * m[1] + ahead * m[0];
    }
}
