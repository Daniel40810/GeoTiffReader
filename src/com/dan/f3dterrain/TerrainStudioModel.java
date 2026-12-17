package com.dan.f3dterrain;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.RasterDTO;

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
    public static final String PROP_LOADING = "loading";
    public static final String PROP_ERROR = "error";

    private final PropertyChangeSupport pcs = new PropertyChangeSupport(this);

    private RasterDTO raster;
    private ElevationClipRange clipRange;
    private F3DMeshNode mesh;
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
    public void setTerrainData(RasterDTO raster, ElevationClipRange clipRange, F3DMeshNode mesh,
                                PaletteDTO palette, F3DColorizer colorizer,
                                String sourceFileName, File sourceFile, String paletteName) {
        this.raster = raster;
        this.clipRange = clipRange;
        this.mesh = mesh;
        this.palette = palette;
        this.colorizer = colorizer;
        this.sourceFileName = sourceFileName;
        this.sourceFile = sourceFile;
        this.paletteName = paletteName;
        this.suggestedExaggeration = Exaggeration.suggest(raster, clipRange);
        pcs.firePropertyChange(PROP_TERRAIN_READY, null, this);
    }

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

    public RasterDTO getRaster() {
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
