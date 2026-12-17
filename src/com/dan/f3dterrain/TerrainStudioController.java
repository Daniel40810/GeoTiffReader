package com.dan.f3dterrain;

import com.dan.fcombobox.FComboBox;
import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.OracleRasterTerrainDAO;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterTerrainException;
import com.dan.raster.TerrainDevConfig;
import com.dan.ffilechooser.FFileFilter;
import com.dan.foptionpane.FOptionPane;
import com.dan.geotiff.GeoTiffException;

import javax.imageio.ImageIO;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Führt aus, was in {@link SpatialTerrainStudio} ausgelöst wird: Dateien
 * öffnen, Palette und Überhöhung ändern, Bild sichern, Oracle.
 * <p>
 * Datei- und Datenbankzugriffe laufen abseits des Oberflächen-Threads. Eine
 * große Datei erscheint sofort als Vorschau und wird danach im Hintergrund
 * ganz gelesen; ruht die Ansicht, kommt der sichtbare Ausschnitt feiner nach.
 */
public final class TerrainStudioController {

    /** Filter für den Öffnen-Dialog; „Alle Dateien“ bietet der Dialog zusätzlich an. */
    public static final FFileFilter GEOTIFF_FILES = new FFileFilter("GeoTIFF", "tif", "tiff", "gtiff", "btf", "tf8");

    private final TerrainStudioModel model;
    private final F3DTerrainCanvas canvas;
    private Raster shown;
    /** Zählt die Ladevorgänge; nur der letzte darf sein Ergebnis zeigen. */
    private int request;
    private volatile int detailRequest;
    private Raster unreadable;

    /** Ecken des feineren Gitters; auf schnellen Rechnern bis zum Dreifachen. */
    private static final int DETAIL_BUDGET = 200_000;

    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Terrain-Feinheiten");
        t.setDaemon(true);
        return t;
    });

    public TerrainStudioController(TerrainStudioModel model, F3DTerrainCanvas canvas) {
        this.model = model;
        this.canvas = canvas;

        model.addPropertyChangeListener(evt -> {
            if (TerrainStudioModel.PROP_TERRAIN_READY.equals(evt.getPropertyName())) {
                canvas.setMesh(model.getMesh());
                canvas.setColorizer(model.getColorizer());
                if (model.getRaster() != shown) {
                    shown = model.getRaster();
                    RasterLocation place = shown.getMetadata().getLocation();
                    canvas.setCellSize(Math.min(place.getCellWidth(), place.getCellHeight()) * model.getMesh().getUnitsPerMetre());
                    canvas.fitView(); // neues Raster: ganz ins Bild, später bleibt die Ansicht
                }
            } else if (TerrainStudioModel.PROP_DETAIL.equals(evt.getPropertyName())) {
                canvas.setMesh(model.getMesh());
            }
        });
        canvas.setViewListener(this::refine);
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
        int number = ++request;
        model.setLoading(true);
        new RasterLoaderWorker(tiffFile, band, paletteName, model.getPalette()) {
            @Override
            protected void done() {
                try {
                    show(get(), number);
                } catch (Exception ex) {
                    failed("Laden fehlgeschlagen: ", ex, number);
                }
            }
        }.execute();
    }

    // ------------------------------------------------------------------ Anzeigen, durchlesen, verfeinern

    private void failed(String what, Exception ex, int number) {
        if (number == request) {
            model.setLoading(false);
            model.setError(what + rootMessage(ex));
        }
    }

    /** Übernimmt ein frisch geöffnetes Raster und liest es im Hintergrund zu Ende. */
    private void show(RasterLoaderWorker.Result r, int number) {
        if (number != request) {
            close(r.raster()); // inzwischen wurde schon die nächste Datei gewählt
            return;
        }
        model.setLoading(false);
        Raster before = model.getRaster();
        model.setTerrainData(r.raster(), r.clipRange(), r.grid(), r.mesh(), r.palette(), r.colorizer(), r.sourceName(), r.sourceFile(),
                r.palette().getPaletteName());
        if (before != null) {
            close(before);
        }
        if (r.latePalette() != null) {
            r.latePalette().thenAccept(p -> SwingUtilities.invokeLater(() -> {
                if (model.getRaster() == r.raster() && model.getPalette() == r.palette()) {
                    model.updatePalette(p, new F3DColorizer(p, model.getClipRange()), p.getPaletteName());
                }
            }));
        }
        if (!r.raster().isComplete()) {
            complete(r.raster());
        }
    }

    private void close(Raster raster) {
        background.execute(() -> {
            try {
                raster.close();
            } catch (IOException ex) {
                // beim Schließen nach dem Lesen ist nichts mehr zu retten
            }
        });
    }

    /** Liest ein großes Raster ganz durch und ersetzt danach die Stichprobe. */
    private void complete(Raster raster) {
        model.setProgress(0);
        new SwingWorker<RasterGrid, Double>() {
            @Override
            protected RasterGrid doInBackground() throws Exception {
                raster.complete(this::publish);
                return raster.isClosed() ? null : raster.overview(TerrainMeshBuilder.DEFAULT_VERTEX_BUDGET);
            }

            @Override
            protected void process(List<Double> parts) {
                if (model.getRaster() == raster) {
                    model.setProgress(parts.get(parts.size() - 1));
                }
            }

            @Override
            protected void done() {
                if (model.getRaster() != raster) {
                    return;
                }
                model.setProgress(1);
                try {
                    RasterGrid grid = get();
                    if (grid != null) {
                        settle(raster, grid);
                    }
                } catch (Exception ex) {
                    model.setError("Die Datei ließ sich nicht ganz lesen: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    private void settle(Raster raster, RasterGrid grid) {
        ElevationClipRange clip = ElevationClipRange.forDisplay(raster);
        float now = model.getExaggeration();
        float better = Exaggeration.suggest(raster, clip);
        // Die Stichprobe trifft den Faktor fast immer; nur wenn sie weit danebenlag, ändert sich das Bild noch einmal
        boolean keep = now != model.getSuggestedExaggeration() || Math.abs(Math.log(better / now)) < 0.65;
        F3DMeshNode mesh = TerrainMeshBuilder.build(raster, clip, keep ? now : better, grid, null);
        model.refineTerrain(clip, grid, mesh, new F3DColorizer(model.getPalette(), clip));
        refine();
    }

    /** Holt den sichtbaren Ausschnitt feiner, wenn es dort mehr zu sehen gibt. Läuft, sobald die Ansicht ruht. */
    private void refine() {
        if (!model.hasTerrain() || canvas.getWidth() <= 0) {
            return;
        }
        Raster raster = model.getRaster();
        RasterGrid base = model.getBaseGrid();
        if (base.isFullResolution()) {
            return;
        }
        long millis = canvas.getFullRenderMillis();
        int budget = DETAIL_BUDGET * (millis < 15 ? 3 : millis < 30 ? 2 : 1);
        TerrainDetail.Window seen = TerrainDetail.visible(canvas.getVisiblePoints(), model.getMesh(), raster);
        if (seen == null || TerrainDetail.suffices(model.getDetailGrid(), model.getDetailWindow(), seen, raster, budget)) {
            return;
        }
        TerrainDetail.Window wanted = TerrainDetail.withMargin(seen, raster, budget);
        int number = ++detailRequest;
        ElevationClipRange clip = model.getClipRange();
        float factor = model.getExaggeration();
        background.execute(() -> {
            if (number != detailRequest || raster.isClosed()) {
                return; // überholt
            }
            RasterGrid detail;
            try {
                detail = TerrainDetail.load(raster, base, wanted, budget);
            } catch (IOException | RuntimeException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (model.getRaster() == raster && unreadable != raster) {
                        unreadable = raster; // einmal melden genügt, versucht wird es bei jeder Bewegung wieder
                        model.setError("Der Ausschnitt ließ sich nicht lesen: " + rootMessage(ex));
                    }
                });
                return;
            }
            F3DMeshNode mesh = TerrainMeshBuilder.build(raster, clip, factor, base, detail);
            SwingUtilities.invokeLater(() -> {
                if (number != detailRequest || model.getRaster() != raster || model.getBaseGrid() != base) {
                    return;
                }
                if (detail == null && model.getDetailGrid() == null) {
                    return;
                }
                boolean current = model.getClipRange() == clip && model.getExaggeration() == factor;
                model.setDetail(detail, wanted, current ? mesh
                        : TerrainMeshBuilder.build(raster, model.getClipRange(), model.getExaggeration(), base, detail));
            });
        });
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
        int number = ++request;
        model.setLoading(true);
        new SwingWorker<RasterLoaderWorker.Result, Void>() {
            @Override
            protected RasterLoaderWorker.Result doInBackground() throws Exception {
                Raster raster = new OracleRasterTerrainDAO(TerrainDevConfig::openConnection).loadFromOracle(rasterId);
                PaletteDTO palette;
                try {
                    palette = TerrainPalettes.load(new ColorAdminDAO(TerrainDevConfig::openConnection), paletteName);
                } catch (RuntimeException ex) {
                    raster.close();
                    throw ex;
                }
                // Ohne Ursprungsdatei bleiben „Dateiauskunft“ und „In Oracle speichern“ für dieses Raster gesperrt
                return RasterLoaderWorker.Result.of(raster, CompletableFuture.completedFuture(palette), "Oracle: RID=" + rasterId, null);
            }

            @Override
            protected void done() {
                try {
                    show(get(), number);
                } catch (Exception ex) {
                    failed("Oracle-Laden fehlgeschlagen: ", ex, number);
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
        model.setLoading(true);
        new SwingWorker<PaletteDTO, Void>() {
            @Override
            protected PaletteDTO doInBackground() throws Exception {
                return TerrainPalettes.load(new ColorAdminDAO(TerrainDevConfig::openConnection), newPaletteName);
            }

            @Override
            protected void done() {
                model.setLoading(false);
                try {
                    PaletteDTO palette = get();
                    // Die Grenzen können sich inzwischen geändert haben, wenn eine große Datei fertig gelesen ist
                    model.updatePalette(palette, new F3DColorizer(palette, model.getClipRange()), newPaletteName);
                } catch (Exception ex) {
                    model.setError("Palette '" + newPaletteName + "' konnte nicht geladen werden: " + rootMessage(ex));
                }
            }
        }.execute();
    }

    /** Überhöht das Gelände neu; rechnet nur im Speicher und ist schnell genug für jede Bewegung des Reglers. */
    public void changeExaggeration(float exaggeration) {
        if (model.hasTerrain() && exaggeration != model.getExaggeration()) {
            model.updateMesh(TerrainMeshBuilder.build(model.getRaster(), model.getClipRange(), exaggeration, model.getBaseGrid(),
                    model.getDetailGrid()));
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
