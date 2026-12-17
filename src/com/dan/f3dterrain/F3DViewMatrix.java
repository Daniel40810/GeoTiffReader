package com.dan.f3dterrain;

/**
 * Kamera-Zustand und Projektion für den {@link F3DRenderer}.
 * <p>
 * Bewusst einfach gehalten (Phase 2): Rotation um X (Pitch) und Y (Yaw),
 * anschließend orthographische (nicht perspektivische) Projektion mit
 * Zoom-Skalierung. Das entspricht der klassischen isometrischen GIS-Optik
 * und kommt ohne Perspektiventeilung/Frustum aus - ausreichend für einen
 * Terrain-Viewer, bei dem Verzerrung durch Perspektive eher stört als hilft.
 * <p>
 * Ausrichtung: Modell-X = Osten, Modell-Y = Norden, Modell-Z = Höhe. Bei
 * Yaw 0 und Pitch 0 blickt die Kamera senkrecht von oben, Norden liegt oben,
 * Osten rechts (Kartenansicht). Positiver Pitch kippt die Kamera nach Süden,
 * Erhebungen ragen dann im Bild nach oben.
 */
public final class F3DViewMatrix {

    private float yawDegrees = 45f;
    private float pitchDegrees = 35f;
    private float zoom = 1.0f;

    // Bildschirm-Mittelpunkt (wird vom Canvas bei jedem Resize gesetzt)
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

    /**
     * Projiziert einen Modell-Punkt (x, y, z) auf Bildschirmkoordinaten.
     * Liefert zusätzlich eine "Pseudo-Tiefe" für den Z-Buffer im dritten
     * Element (größer = näher an der Kamera).
     *
     * @param x       Modell-X
     * @param y       Modell-Y
     * @param z       Modell-Z (Höhe)
     * @param outX    Ausgabe: Bildschirm-X
     * @param outY    Ausgabe: Bildschirm-Y
     * @return Pseudo-Tiefe (für Z-Buffer-Vergleich; keine echte Kamera-Distanz)
     */
    public float project(float x, float y, float z, float[] outXY) {
        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);

        // Zentrieren um Ursprung ist Aufgabe des Aufrufers (Mesh-Koordinaten
        // sollten bereits grob um (0,0) zentriert übergeben werden, siehe
        // F3DRenderer, das den Mesh-Mittelpunkt vorab abzieht).

        // Rotation um Y-Achse (Yaw)
        double cosYaw = Math.cos(yaw);
        double sinYaw = Math.sin(yaw);
        double x1 = x * cosYaw - y * sinYaw;
        double y1 = x * sinYaw + y * cosYaw;
        double z1 = z;

        // Rotation um X-Achse (Pitch)
        double cosPitch = Math.cos(pitch);
        double sinPitch = Math.sin(pitch);
        double y2 = y1 * cosPitch + z1 * sinPitch;
        double z2 = z1 * cosPitch - y1 * sinPitch;
        double x2 = x1;

        // Orthographische Projektion (x2, y2 sind die Bildebene; z2 = Tiefe)
        outXY[0] = (float) (screenCenterX + x2 * zoom);
        outXY[1] = (float) (screenCenterY - y2 * zoom); // Y invertiert (Screen-Y wächst nach unten)

        return (float) z2; // größer = näher an der "Kamera" (vereinfachtes Tiefenmaß)
    }

    private static float normalizeAngle(float degrees) {
        float d = degrees % 360f;
        if (d < 0) d += 360f;
        return d;
    }
}
