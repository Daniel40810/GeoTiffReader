package com.dan.f3dterrain;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.File;

/**
 * Zentraler Zustand der {@link SpatialTerrainStudio}-App.
 * <p>
 * Hält die aktuell geladenen Daten (Raster, Clip-Range, Mesh, Palette,
 * Colorizer). Änderungen
 * werden über {@link PropertyChangeSupport} propagiert, damit UI-Teile
 * (Panel, Canvas) unabhängig voneinander reagieren können - Konvention aus
 * dem F-Style-Skill (Model/Enum/Styler-Trennung).
 * <p>
 * Das Model selbst führt keine Datei-/DB-Zugriffe aus - das übernimmt
 * {@link TerrainStudioController} (ggf. über {@link RasterLoaderWorker}).
 */
public final class TerrainStudioModel {

    public static final String PROP_TERRAIN_READY = "terrainReady";
    /** Nur das Netz ist feiner oder gröber geworden. */
    public static final String PROP_DETAIL = "detail";
    /** Fortschritt beim Durchlesen einer großen Datei, 0 bis 1; danach 1. */
    public static final String PROP_PROGRESS = "progress";
    public static final String PROP_LOADING = "loading";
    public static final String PROP_ERROR = "error";

    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);

    private Raster raster;
    private ElevationClipRange clipRange;
    /** Gitter über das ganze Raster und, beim Heranzoomen, ein feineres über den sichtbaren Ausschnitt. */
    private RasterGrid baseGrid;
    private RasterGrid detailGrid;
    private TerrainDetail.Window detailWindow;
    private F3DMeshNode mesh;
    private double progress = 1;
    private PaletteDTO palette;
    private F3DColorizer colorizer;

    private String sourceFileName = "";
    private File sourceFile;
    private String paletteName = "";
    private float suggestedExaggeration = 1.0f;
    private boolean loading = false;
    private String lastError;

    public void addPropertyChangeListener(PropertyChangeListener l) {
        pcs.addPropertyChangeListener(l);
    }

    public void removePropertyChangeListener(PropertyChangeListener l) {
        pcs.removePropertyChangeListener(l);
    }

    /**
     * Setzt alle Terrain-Daten auf einmal (nach vollständigem Laden) und feuert genau ein Event.
     *
     * @param sourceFile Ursprungsdatei, falls per {@code FFileChooser} geladen ({@code null}
     *                   bei Laden aus Oracle) - Basis für "In Oracle speichern"
     *                   ({@link TerrainStudioController#saveToOracle}), da nur lokal
     *                   geladene TIFFs 1:1 als Datei re-hochgeladen werden können.
     */
    public void setTerrainData(Raster raster, ElevationClipRange clipRange, RasterGrid baseGrid, F3DMeshNode mesh,
                                PaletteDTO palette, F3DColorizer colorizer,
                                String sourceFileName, File sourceFile, String paletteName) {
        this.raster = raster;
        this.clipRange = clipRange;
        this.baseGrid = baseGrid;
        this.detailGrid = null;
        this.detailWindow = null;
        this.progress = 1;
        this.mesh = mesh;
        this.palette = palette;
        this.colorizer = colorizer;
        this.sourceFileName = sourceFileName;
        this.sourceFile = sourceFile;
        this.paletteName = paletteName;
        this.suggestedExaggeration = Exaggeration.suggest(raster, clipRange);
        pcs.firePropertyChange(PROP_TERRAIN_READY, null, this);
    }

    /** Dasselbe Raster, jetzt vollständig gelesen: genauer Wertebereich, gemitteltes Gitter. */
    void refineTerrain(ElevationClipRange clipRange, RasterGrid baseGrid, F3DMeshNode mesh, F3DColorizer colorizer) {
        this.clipRange = clipRange;
        this.baseGrid = baseGrid;
        this.detailGrid = null;
        this.detailWindow = null;
        this.mesh = mesh;
        this.colorizer = colorizer;
        this.suggestedExaggeration = Exaggeration.suggest(raster, clipRange);
        pcs.firePropertyChange(PROP_TERRAIN_READY, null, this);
    }

    /** Netz mit dem feineren Gitter des sichtbaren Ausschnitts, oder ohne ({@code null}). */
    void setDetail(RasterGrid grid, TerrainDetail.Window window, F3DMeshNode mesh) {
        this.detailGrid = grid;
        this.detailWindow = window;
        this.mesh = mesh;
        pcs.firePropertyChange(PROP_DETAIL, null, this);
    }

    void setProgress(double value) {
        double old = progress;
        progress = value;
        pcs.firePropertyChange(PROP_PROGRESS, old, value);
    }

    /** 1, wenn nichts mehr im Hintergrund gelesen wird. */
    public double getProgress() { return progress; }

    RasterGrid getBaseGrid() { return baseGrid; }

    RasterGrid getDetailGrid() { return detailGrid; }

    TerrainDetail.Window getDetailWindow() { return detailWindow; }

    /** Neues Netz zum selben Raster, etwa mit anderer Überhöhung. */
    public void updateMesh(F3DMeshNode mesh) {
        this.mesh = mesh;
        pcs.firePropertyChange(PROP_TERRAIN_READY, null, this);
    }

    /** Nach einem Paletten-Wechsel - Mesh bleibt unverändert, nur Colorizer/Palette wechseln. */
    public void updatePalette(PaletteDTO palette, F3DColorizer colorizer, String paletteName) {
        this.palette = palette;
        this.colorizer = colorizer;
        this.paletteName = paletteName;
        pcs.firePropertyChange(PROP_TERRAIN_READY, null, this);
    }

    public void setLoading(boolean loading) {
        boolean old = this.loading;
        this.loading = loading;
        pcs.firePropertyChange(PROP_LOADING, old, loading);
    }

    public boolean isLoading() {
        return loading;
    }

    public void setError(String message) {
        this.lastError = message;
        pcs.firePropertyChange(PROP_ERROR, null, message);
    }

    public String getLastError() {
        return lastError;
    }

    public Raster getRaster() {
        return raster;
    }

    public ElevationClipRange getClipRange() {
        return clipRange;
    }

    public F3DMeshNode getMesh() {
        return mesh;
    }

    public PaletteDTO getPalette() {
        return palette;
    }

    public F3DColorizer getColorizer() {
        return colorizer;
    }

    public String getSourceFileName() {
        return sourceFileName;
    }

    /** Ursprungsdatei des aktuell geladenen Rasters, oder {@code null} falls aus Oracle geladen. */
    public File getSourceFile() {
        return sourceFile;
    }

    public String getPaletteName() {
        return paletteName;
    }

    /** Überhöhung des gezeigten Netzes; 1 = maßstäblich. */
    public float getExaggeration() {
        return mesh == null ? 1 : mesh.getExaggeration();
    }

    /** Überhöhung, die zum geladenen Raster passt. */
    public float getSuggestedExaggeration() {
        return suggestedExaggeration;
    }

    public boolean hasTerrain() {
        return raster != null && mesh != null && colorizer != null;
    }
}
