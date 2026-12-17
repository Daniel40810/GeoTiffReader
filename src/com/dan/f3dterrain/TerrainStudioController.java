package com.dan.f3dterrain;

import com.dan.fcombobox.FComboBox;
import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.ConnectionProvider;
import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.OracleRasterTerrainDAO;
import com.dan.raster.RasterDTO;
import com.dan.raster.RasterTerrainException;
import com.dan.raster.TerrainDevConfig;
import com.dan.ffilechooser.FFileFilter;
import com.dan.foptionpane.FOptionPane;
import com.dan.geotiff.GeoTiffException;

import javax.imageio.ImageIO;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;

/**
 * Orchestriert alle Aktionen der {@link SpatialTerrainStudio}-App:
 * Datei öffnen, Palette wechseln, Exaggeration ändern, PNG-Export.
 * <p>
 * Faustregel für die Nebenläufigkeit: Alles, was Datei-I/O oder einen
 * DB-Roundtrip braucht (Datei öffnen, Palette wechseln), läuft über einen
 * {@link SwingWorker} abseits des EDT. Reine In-Memory-Neuberechnung
 * (Mesh-Rebuild bei Exaggeration-Änderung, mit bereits geladenem Raster)
 * ist schnell genug für synchrone Ausführung auf dem EDT.
 */
public final class TerrainStudioController {

    /** Filter für den Öffnen-Dialog; „Alle Dateien“ bietet der Dialog zusätzlich an. */
    public static final FFileFilter GEOTIFF_FILES = new FFileFilter("GeoTIFF", "tif", "tiff", "gtiff", "btf", "tf8");

    private final TerrainStudioModel model;
    private final F3DTerrainCanvas canvas;
    private RasterDTO shown;

    public TerrainStudioController(TerrainStudioModel model, F3DTerrainCanvas canvas) {
        this.model = model;
        this.canvas = canvas;

        model.addPropertyChangeListener(evt -> {
            if (TerrainStudioModel.PROP_TERRAIN_READY.equals(evt.getPropertyName())) {
                canvas.setMesh(model.getMesh());
                canvas.setColorizer(model.getColorizer());
                if (model.getRaster() != shown) {
                    shown = model.getRaster();
                    canvas.fitView(); // neues Raster: ganz ins Bild, später bleibt die Ansicht
                }
            }
        });
    }

    /** Öffnet das mitgelieferte Raster ({@link com.dan.raster.BundledRaster}) - Startzustand der App. */
    public void openBundled(String paletteName) {
        openFile(null, paletteName);
    }

    /**
     * Öffnet eine neue GeoTIFF-Datei komplett neu (Datei-I/O + Palette aus DB).
     *
     * @param tiffFile Datei, oder {@code null} für das mitgelieferte Raster
     */
    public void openFile(File tiffFile, String paletteName) {
        openFile(tiffFile, 0, paletteName);
    }

    /** Zeigt ein anderes Band der geöffneten Datei. */
    public void changeBand(int band) {
        if (model.hasTerrain() && model.getSourceFile() != null && band != model.getRaster().getMetadata().getBand()) {
            openFile(model.getSourceFile(), band, model.getPaletteName());
        }
    }

    private void openFile(File tiffFile, int band, String paletteName) {
        model.setLoading(true);
        new RasterLoaderWorker(tiffFile, band, paletteName) {
            @Override
            protected void done() {
                model.setLoading(false);
                try {
                    RasterLoaderWorker.Result r = get();
                    model.setTerrainData(r.raster, r.clipRange, r.mesh, r.palette, r.colorizer,
                            r.sourceFileName, r.sourceFile, r.paletteName);
                } catch (Exception ex) {
                    model.setError("Laden fehlgeschlagen: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    /**
     * Lädt ein Höhenraster direkt aus Oracle GeoRaster (Phase 5), statt aus
     * einer lokalen Datei. Nutzt {@link OracleRasterTerrainDAO}, das intern
     * über {@code SDO_GEOR.exportTo} nach TIFF exportiert und den bereits
     * verifizierten {@code GeoTIFFReader} wiederverwendet.
     *
     * @param rasterId    RID (numerisch) aus {@link TerrainDevConfig#GEORASTER_TABLE}
     * @param paletteName Palette aus COLOR_ADMIN
     */
    public void openFromOracle(String rasterId, String paletteName) {
        model.setLoading(true);
        new SwingWorker<RasterLoaderWorker.Result, Void>() {
            @Override
            protected RasterLoaderWorker.Result doInBackground() throws Exception {
                OracleRasterTerrainDAO.ConnectionProviderForRaster rasterProvider =
                        TerrainDevConfig::openConnection;
                OracleRasterTerrainDAO rasterDao = new OracleRasterTerrainDAO(rasterProvider);

                RasterDTO raster;
                try {
                    raster = rasterDao.loadFromOracle(rasterId);
                } catch (RasterTerrainException e) {
                    throw new IOException(e.getMessage(), e); // SwingWorker.get() wraps in ExecutionException ohnehin
                }

                ElevationClipRange clipRange = ElevationClipRange.forDisplay(raster);

                ConnectionProvider colorProvider = new ConnectionProvider() {
                    @Override
                    public Connection getConnection() throws java.sql.SQLException {
                        return TerrainDevConfig.openConnection();
                    }
                };
                ColorAdminDAO colorDao = new ColorAdminDAO(colorProvider);
                PaletteDTO palette = TerrainPalettes.load(colorDao, paletteName);

                F3DMeshNode mesh = TerrainMeshBuilder.build(raster, clipRange);
                F3DColorizer colorizer = new F3DColorizer(palette, clipRange);

                // sourceFile = null: aus Oracle geladen, keine lokale Datei -
                // "In Oracle speichern" bleibt für dieses Raster deaktiviert
                // (Re-Export->Re-Import wäre unnötig und verlustbehaftet).
                return new RasterLoaderWorker.Result(raster, clipRange, mesh, palette, colorizer,
                        "Oracle: RID=" + rasterId, null, paletteName);
            }

            @Override
            protected void done() {
                model.setLoading(false);
                try {
                    RasterLoaderWorker.Result r = get();
                    model.setTerrainData(r.raster, r.clipRange, r.mesh, r.palette, r.colorizer,
                            r.sourceFileName, r.sourceFile, r.paletteName);
                } catch (Exception ex) {
                    model.setError("Oracle-Laden fehlgeschlagen: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    /**
     * Lädt die verfügbaren GeoRaster-RIDs aus {@link TerrainDevConfig#GEORASTER_TABLE}
     * und zeigt danach einen Auswahl-Dialog mit {@link FComboBox} (statt
     * Freitext-Eingabe der RID). Nach Bestätigung wird ganz normal
     * {@link #openFromOracle(String, String)} angestoßen.
     * <p>
     * Die RID-Liste ist selbst ein DB-Zugriff, läuft also - wie alles
     * DB-/Datei-I/O in dieser Klasse - über einen {@link SwingWorker} abseits
     * des EDT; nur der Dialog selbst (kein I/O mehr) läuft synchron in
     * {@code done()}.
     *
     * @param owner Fenster, über dem der Auswahl-Dialog zentriert wird
     */
    public void promptAndOpenFromOracle(Window owner) {
        model.setLoading(true);
        new SwingWorker<List<Long>, Void>() {
            @Override
            protected List<Long> doInBackground() throws Exception {
                OracleRasterTerrainDAO.ConnectionProviderForRaster rasterProvider =
                        TerrainDevConfig::openConnection;
                OracleRasterTerrainDAO rasterDao = new OracleRasterTerrainDAO(rasterProvider);
                try {
                    return rasterDao.listRasterIds();
                } catch (RasterTerrainException e) {
                    throw new IOException(e.getMessage(), e);
                }
            }

            @Override
            protected void done() {
                model.setLoading(false);
                List<Long> rids;
                try {
                    rids = get();
                } catch (Exception ex) {
                    model.setError("RID-Liste konnte nicht geladen werden: " + rootMessage(ex));
                    return;
                }
                if (rids.isEmpty()) {
                    model.setError("Keine GeoRaster-Einträge in " + TerrainDevConfig.GEORASTER_TABLE + " gefunden.");
                    return;
                }

                FComboBox ridCombo = new FComboBox(rids.toArray());
                ridCombo.setSelectedIndex(0);

                JPanel panel = new JPanel(new BorderLayout(0, 8));
                panel.setOpaque(false);
                panel.add(new JLabel("RID (Spalte " + TerrainDevConfig.GEORASTER_ID_COLUMN
                        + " in " + TerrainDevConfig.GEORASTER_TABLE + "):"), BorderLayout.NORTH);
                panel.add(ridCombo, BorderLayout.CENTER);

                // FOptionPane kennt kein echtes OK/Abbrechen-Layout, nur
                // Ja/Nein (siehe FOptionPane#showConfirmDialog) - deshalb
                // hier explizit auf YES_OPTION prüfen statt auf OK_OPTION,
                // das rein zufällig denselben int-Wert (0) hat.
                int result = FOptionPane.showConfirmDialog(owner, panel,
                        "Aus Oracle GeoRaster laden", FOptionPane.YES_NO_OPTION);
                if (result != FOptionPane.YES_OPTION) {
                    return;
                }

                Long selectedRid = (Long) ridCombo.getSelectedItem();
                String paletteName = model.hasTerrain() ? model.getPaletteName() : TerrainDevConfig.DEFAULT_PALETTE_NAME;
                openFromOracle(String.valueOf(selectedRid), paletteName);
            }
        }.execute();
    }

    /**
     * Lädt die aktuelle Ursprungsdatei ({@link TerrainStudioModel#getSourceFile()})
     * als neues GeoRaster nach Oracle hoch (Gegenstück zu
     * {@link #openFromOracle}). Nur sinnvoll für Raster, die per
     * {@link #openFile} (also {@code FFileChooser}) geladen wurden - bei aus
     * Oracle geladenen Rastern ist {@code sourceFile == null} und der Aufruf
     * meldet einen Fehler über das Model statt eines NPEs.
     *
     * @param owner Fenster, über dem die Erfolgsmeldung zentriert wird
     */
    public void saveToOracle(Window owner) {
        File sourceFile = model.getSourceFile();
        if (sourceFile == null) {
            model.setError("Kein lokal geladenes Raster vorhanden - nur per \"Datei öffnen\" "
                    + "geladene TIFFs können hochgeladen werden.");
            return;
        }

        model.setLoading(true);
        new SwingWorker<Long, Void>() {
            @Override
            protected Long doInBackground() throws Exception {
                OracleRasterTerrainDAO.ConnectionProviderForRaster rasterProvider =
                        TerrainDevConfig::openConnection;
                OracleRasterTerrainDAO rasterDao = new OracleRasterTerrainDAO(rasterProvider);
                try {
                    return rasterDao.importToOracle(sourceFile);
                } catch (RasterTerrainException e) {
                    throw new IOException(e.getMessage(), e);
                }
            }

            @Override
            protected void done() {
                model.setLoading(false);
                try {
                    long rid = get();
                    FOptionPane.showMessageDialog(owner,
                            "Raster '" + sourceFile.getName() + "' gespeichert als RID=" + rid
                                    + " in " + TerrainDevConfig.GEORASTER_TABLE + ".",
                            "In Oracle gespeichert", FOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    model.setError("Speichern in Oracle fehlgeschlagen: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    /**
     * Wechselt die Palette, ohne die Datei neu zu lesen (Raster ist schon im Speicher).
     * Der DB-Zugriff für die neue Palette läuft trotzdem über einen Worker.
     */
    public void changePalette(String newPaletteName) {
        if (!model.hasTerrain()) {
            return; // noch keine Datei geladen - nichts zu tun
        }
        ElevationClipRange clipRange = model.getClipRange();

        model.setLoading(true);
        new SwingWorker<PaletteDTO, Void>() {
            @Override
            protected PaletteDTO doInBackground() throws Exception {
                ConnectionProvider provider = new ConnectionProvider() {
                    @Override
                    public Connection getConnection() throws java.sql.SQLException {
                        return TerrainDevConfig.openConnection();
                    }
                };
                ColorAdminDAO colorDao = new ColorAdminDAO(provider);
                return TerrainPalettes.load(colorDao, newPaletteName);
            }

            @Override
            protected void done() {
                model.setLoading(false);
                try {
                    PaletteDTO palette = get();
                    F3DColorizer colorizer = new F3DColorizer(palette, clipRange);
                    model.updatePalette(palette, colorizer, newPaletteName);
                } catch (Exception ex) {
                    model.setError("Palette '" + newPaletteName + "' konnte nicht geladen werden: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    /** Überhöht das Gelände neu; rechnet nur im Speicher und ist schnell genug für jede Bewegung des Reglers. */
    public void changeExaggeration(float exaggeration) {
        if (model.hasTerrain() && exaggeration != model.getExaggeration()) {
            model.updateMesh(TerrainMeshBuilder.build(model.getRaster(), model.getClipRange(), exaggeration));
        }
    }

    /** Zurück zu der Überhöhung, die zum Gelände passt. */
    public void suggestExaggeration() {
        changeExaggeration(model.getSuggestedExaggeration());
    }

    /**
     * Exportiert den aktuellen Canvas-Inhalt als PNG. Läuft über einen
     * {@link SwingWorker}, da der zugrunde liegende Render-Call denselben
     * rechenintensiven Rasterizer nutzt wie die interaktive Canvas - siehe
     * Bugfix-Hinweis in {@link F3DTerrainCanvas} (nie synchron auf dem EDT).
     *
     * @param targetFile Zieldatei
     * @param onError    wird auf dem EDT aufgerufen, falls der Export fehlschlägt (Fehlermeldung als Parameter)
     * @param onSuccess  wird auf dem EDT aufgerufen, wenn der Export erfolgreich war
     */
    public void exportPng(File targetFile, java.util.function.Consumer<String> onError, Runnable onSuccess) {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                BufferedImage snapshot = canvas.renderSnapshot();
                ImageIO.write(snapshot, "png", targetFile);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    onSuccess.run();
                } catch (Exception ex) {
                    onError.accept(rootMessage(ex));
                }
            }
        }.execute();
    }

    /** Die verständlichste Meldung der Ursachenkette: die eigene, wenn es eine gibt, sonst die innerste. */
    private static String rootMessage(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null) {
            if (cause instanceof GeoTiffException || cause instanceof RasterTerrainException) {
                break;
            }
            cause = cause.getCause();
        }
        return cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }
}
