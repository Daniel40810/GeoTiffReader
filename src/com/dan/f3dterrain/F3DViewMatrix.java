package com.dan.f3dterrain;

import java.util.List;

import com.dan.layer.SceneFrame;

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
    private float minZoom = 0.1f;

    /** Bildpunkte je Modelleinheit bei Zoom 1. */
    private float fitScale = 1f;

    private int screenCenterX;
    private int screenCenterY;

    private double targetX;
    private double targetY;
    /** Höhe des Blickpunkts in Metern, damit er bei anderer Überhöhung am Gelände bleibt; NaN = mittlere Höhe. */
    private double targetMetres = Double.NaN;

    public F3DViewMatrix() { }

    /** Dieselbe Ansicht noch einmal, für das Zeichnen im Hintergrund. */
    F3DViewMatrix copy() {
        F3DViewMatrix v = new F3DViewMatrix();
        v.yawDegrees = yawDegrees;
        v.pitchDegrees = pitchDegrees;
        v.zoom = zoom;
        v.maxZoom = maxZoom;
        v.minZoom = minZoom;
        v.fitScale = fitScale;
        v.screenCenterX = screenCenterX;
        v.screenCenterY = screenCenterY;
        v.targetX = targetX;
        v.targetY = targetY;
        v.targetMetres = targetMetres;
        return v;
    }

    /** {@code true}: Beide zeigen dasselbe Bild. */
    boolean sameAs(F3DViewMatrix o) {
        return yawDegrees == o.yawDegrees && pitchDegrees == o.pitchDegrees && zoom == o.zoom && targetX == o.targetX && targetY == o.targetY
                && Double.compare(targetMetres, o.targetMetres) == 0;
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
        this.zoom = Math.max(minZoom, Math.min(maxZoom, zoom));
    }

    public void zoomBy(float factor) {
        setZoom(zoom * factor);
    }

    public float getZoom() { return zoom; }

    public float getMaxZoom() { return maxZoom; }

    void setMinZoom(float min) {
        minZoom = Math.min(0.5f, min);
    }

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

    /** Blickpunkt in die Mitte dieser Netze, Zoom 1. */
    void centre(List<F3DMeshNode> meshes) {
        float inf = Float.POSITIVE_INFINITY;
        float[] b = {inf, inf, -inf, -inf};
        for (F3DMeshNode m : meshes) {
            if (m.getTriangleCount() > 0) {
                b[0] = Math.min(b[0], m.getBounds()[0]);
                b[1] = Math.min(b[1], m.getBounds()[1]);
                b[2] = Math.max(b[2], m.getBounds()[3]);
                b[3] = Math.max(b[3], m.getBounds()[4]);
            }
        }
        zoom = 1f;
        targetX = b[0] > b[2] ? 0 : (b[0] + b[2]) / 2;
        targetY = b[0] > b[2] ? 0 : (b[1] + b[3]) / 2;
        targetMetres = Double.NaN;
    }

    /** Wie weit die Netze mit der jetzigen Drehung und Neigung vom Blickpunkt nach der Seite und nach oben reichen, in Modelleinheiten. */
    float[] reach(List<F3DMeshNode> meshes, F3DScene scene) {
        double[] m = rotation();
        double tz = targetZ(scene);
        double across = 0;
        double up = 0;
        for (F3DMeshNode mesh : meshes) {
            for (int i = 0; i < mesh.getBaseCount(); i++) {
                float z = mesh.getZ(i);
                if (!Float.isNaN(z)) {
                    double x = mesh.getX(i) - targetX;
                    double y = mesh.getY(i) - targetY;
                    across = Math.max(across, Math.abs(x * m[0] - y * m[1]));
                    up = Math.max(up, Math.abs((x * m[1] + y * m[0]) * m[2] + (z - tz) * m[3]));
                }
            }
        }
        return new float[] {(float) across, (float) up};
    }

    /** Passt die ganze Szene mit etwas Rand in ein Bild dieser Größe ein. */
    public void fitTo(F3DScene scene, int width, int height) {
        List<F3DMeshNode> all = scene.getParts().stream().map(F3DScene.Part::mesh).toList();
        centre(all);
        fitScale = scaleFor(reach(all, scene), width, height);
    }

    static float scaleFor(float[] reach, int width, int height) {
        float s = 0.47f * Math.min(width / Math.max(1e-6f, reach[0]), height / Math.max(1e-6f, reach[1]));
        return Float.isFinite(s) && s > 0 ? s : 1f;
    }

    // ------------------------------------------------------------------ Verschieben

    /** Verschiebt das Gelände um so viele Bildpunkte. */
    void pan(double dx, double dy, F3DScene scene) {
        move(-dx / getScale(), dy / getScale(), 0, scene);
    }

    /** Zoomt so, dass die Stelle {@code (x, y)} des Bildes stehen bleibt; gezählt von der Bildmitte, y nach unten. */
    void zoomAt(float factor, double x, double y, F3DScene scene) {
        double before = 1 / getScale();
        zoomBy(factor);
        double d = before - 1 / getScale();
        move(x * d, -y * d, 0, scene);
    }

    /**
     * Setzt den Blickpunkt auf die Oberfläche, die in der Bildmitte zu sehen ist. Das Bild ändert sich dadurch nicht,
     * aber gedreht wird danach um genau diese Stelle.
     *
     * @param depth Tiefe der Oberfläche dort, wie {@link #projectAll} sie liefert
     */
    void anchor(float depth, F3DScene scene) {
        move(0, 0, depth, scene);
    }

    /** Bewegt den Blickpunkt im Bild nach rechts und nach oben und auf die Kamera zu. */
    private void move(double right, double up, double nearer, F3DScene scene) {
        double[] m = rotation();
        double z = targetZ(scene) + up * m[3] + nearer * m[2];
        double ahead = up * m[2] - nearer * m[3];
        lookAt(targetX + right * m[0] + ahead * m[1], targetY - right * m[1] + ahead * m[0], scene.metresAt(z), scene);
    }

    /** Setzt den Blickpunkt auf eine Stelle des Modells, aber nicht weit neben das Gelände. */
    void lookAt(double x, double y, double metres, F3DScene scene) {
        double[] b = scene.getBounds();
        if (!scene.isEmpty()) {
            double margin = Math.max(b[3] - b[0], b[4] - b[1]) / 4;
            targetX = Math.max(b[0] - margin, Math.min(b[3] + margin, x));
            targetY = Math.max(b[1] - margin, Math.min(b[4] + margin, y));
            targetMetres = metres;
        }
    }

    /** Rechnet Blickpunkt und Maßstab um, wenn eine andere Ebene das Maß der Szene vorgibt; das Bild bleibt stehen. */
    void transfer(SceneFrame from, F3DScene to) {
        double[] p = from.toMap(targetX, targetY);
        SceneFrame.Placement old = to.getFrame().place(from.getReference());
        double[] cell = from.getReference().toCell(p[0], p[1]);
        double[] at = new double[2];
        old.model(cell[0], cell[1], at);
        fitScale *= (float) (from.getUnitsPerMetre() / to.getFrame().getUnitsPerMetre());
        lookAt(Double.isFinite(at[0]) ? at[0] : 0, Double.isFinite(at[1]) ? at[1] : 0, targetMetres, to);
    }

    double[] getTarget() { return new double[] {targetX, targetY}; }

    double getTargetMetres() { return targetMetres; }

    private double targetZ(F3DScene scene) {
        return Double.isNaN(targetMetres) ? scene.getAverageZ() : scene.zOf(targetMetres);
    }

    // ------------------------------------------------------------------ Abbildung

    /** Kosinus und Sinus der Drehung, Kosinus und Sinus der Neigung. */
    private double[] rotation() {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        return new double[] {Math.cos(yaw), Math.sin(yaw), Math.cos(pitch), Math.sin(pitch)};
    }

    /**
     * Bildkoordinaten aller Ecken eines Netzes der Szene.
     *
     * @param sz Tiefe, größer = näher an der Kamera; 0 liegt auf der Höhe des Blickpunkts
     */
    void projectAll(F3DMeshNode mesh, F3DScene scene, float[] sx, float[] sy, float[] sz) {
        double[] m = rotation();
        double scale = getScale();
        double tz = targetZ(scene);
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

    /** Bildpunkt einer einzelnen Stelle des Modells und ihre Tiefe wie in {@link #projectAll}. */
    double[] project(double x, double y, double metres, F3DScene scene) {
        double[] m = rotation();
        double dx = x - targetX;
        double dy = y - targetY;
        double dz = scene.zOf(metres) - targetZ(scene);
        double y1 = dx * m[1] + dy * m[0];
        return new double[] {screenCenterX + (dx * m[0] - dy * m[1]) * getScale(), screenCenterY - (y1 * m[2] + dz * m[3]) * getScale(), dz * m[2] - y1 * m[3]};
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
