package com.dan.layer;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.PaletteDTO;
import com.dan.geotiff.GeoTiffException;
import com.dan.raster.BundledRaster;
import com.dan.raster.FileRasterTerrainDAO;
import com.dan.raster.OracleRasterTerrainDAO;
import com.dan.raster.Raster;
import com.dan.raster.RasterTerrainException;
import com.dan.raster.TerrainDevConfig;

/**
 * Öffnet die Dateien der Ebenen abseits des Oberflächen-Threads. Eine große
 * Datei steht nach einer Stichprobe bereit und wird danach ganz gelesen, eine
 * nach der anderen. Aufgerufen wird alles im Oberflächen-Thread.
 */
public final class LayerLoader {

    record Opened(Raster raster, ElevationClipRange range, File file) { }

    private static final int AT_ONCE = 4;

    private final LayerStack stack;
    private final ExecutorService openers = daemon("Datei öffnen", AT_ONCE);
    private final ExecutorService readers = daemon("Datei durchlesen", 1);
    private final ExecutorService database = daemon("Paletten", 1);
    private final Map<String, CompletableFuture<PaletteDTO>> palettes = new HashMap<>();
    private BiConsumer<Layer, String> errors = (l, m) -> { };
    private Consumer<Layer> opened = l -> { };

    public LayerLoader(LayerStack stack) {
        this.stack = stack;
    }

    private static ExecutorService daemon(String name, int threads) {
        return Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    /** Bekommt jede Ebene, die sich nicht öffnen oder nicht zu Ende lesen ließ, mit dem Grund. */
    public void setErrorListener(BiConsumer<Layer, String> l) {
        errors = l;
    }

    /** Bekommt jede Ebene, deren Raster zum ersten Mal bereitsteht, bevor die Ansichten davon erfahren. */
    public void setOpenedListener(Consumer<Layer> l) {
        opened = l;
    }

    /** Öffnet das Raster der Ebene, auch noch einmal. */
    public void load(Layer layer) {
        int number = ++layer.request;
        Layer.Source source = layer.source;
        int band = layer.band;
        boolean first = layer.raster == null;
        if (first) {
            layer.state = Layer.State.LOADING;
            layer.error = "";
        }
        stack.fire(layer, LayerStack.Change.PROGRESS);
        loadPalette(layer);
        openers.execute(() -> {
            try {
                Opened o = open(source, band);
                SwingUtilities.invokeLater(() -> {
                    if (number != layer.request || !stack.contains(layer)) {
                        LayerStack.close(o.raster);
                        return;
                    }
                    stack.opened(layer, o, first ? opened : l -> { });
                    if (!o.raster.isComplete()) {
                        complete(layer, number);
                    }
                });
            } catch (Exception | OutOfMemoryError ex) {
                SwingUtilities.invokeLater(() -> {
                    if (number == layer.request && stack.contains(layer)) {
                        String reason = reason(ex);
                        stack.failed(layer, reason);
                        errors.accept(layer, reason);
                    }
                });
            }
        });
    }

    private static Opened open(Layer.Source source, int band) throws Exception {
        File file = switch (source.kind()) {
            case FILE -> source.file();
            case BUNDLED -> BundledRaster.asFile();
            case ORACLE -> null;
        };
        if (file != null && !file.isFile()) {
            throw new IOException("Die Datei gibt es nicht: " + file);
        }
        Raster raster = file != null ? new FileRasterTerrainDAO().loadFromFile(file, band)
                : new OracleRasterTerrainDAO(TerrainDevConfig::openConnection).loadFromOracle(source.id());
        return new Opened(raster, ElevationClipRange.forDisplay(raster), file);
    }

    private void complete(Layer layer, int number) {
        Raster raster = layer.raster;
        stack.progress(layer, 0);
        readers.execute(() -> {
            double[] shown = {0};
            try {
                boolean done = raster.complete(p -> {
                    if (p - shown[0] >= 0.01 && p < 1) {
                        shown[0] = p;
                        SwingUtilities.invokeLater(() -> {
                            if (layer.raster == raster && layer.progress < 1) {
                                stack.progress(layer, p);
                            }
                        });
                    }
                });
                SwingUtilities.invokeLater(() -> {
                    if (number != layer.request || layer.raster != raster) {
                        return;
                    }
                    if (done) {
                        stack.refined(layer);
                    } else {
                        stack.progress(layer, 1);
                    }
                });
            } catch (IOException | RuntimeException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (layer.raster == raster) {
                        stack.progress(layer, 1);
                        errors.accept(layer, "ließ sich nicht ganz lesen: " + reason(ex));
                    }
                });
            }
        });
    }

    /** {@code true}: Eine große Datei wird gerade durchgelesen. */
    public boolean isReading() {
        return stack.getLayers().stream().anyMatch(l -> l.progress < 1);
    }

    /** Hält das Durchlesen aller Ebenen an; sie bleiben mit der Stichprobe benutzbar. */
    public void stop() {
        for (Layer l : stack.getLayers()) {
            if (l.progress < 1) {
                l.raster.stop();
                stack.progress(l, 1);
            }
        }
    }

    /** Zeigt ein anderes Band; das bisherige bleibt stehen, bis das neue gelesen ist. */
    public void setBand(Layer layer, int band) {
        if (band != layer.band) {
            layer.band = band;
            load(layer);
        }
    }

    /** Ordnet der Ebene eine andere Datei zu. */
    public void setSource(Layer layer, Layer.Source source) {
        boolean plainName = layer.name.equals(layer.source.title());
        layer.source = source;
        layer.band = 0;
        if (plainName) {
            layer.name = source.title();
        }
        LayerStack.close(layer.raster);
        layer.raster = null;
        load(layer);
        stack.fire(layer, LayerStack.Change.DATA);
    }

    // ------------------------------------------------------------------ Paletten

    public void setPalette(Layer layer, String name) {
        layer.paletteName = name;
        loadPalette(layer);
    }

    private void loadPalette(Layer layer) {
        String name = layer.paletteName;
        // Ein Fehlschlag bleibt gemerkt, sonst wartete jede Ebene von Neuem auf eine Datenbank, die es nicht gibt
        palettes.computeIfAbsent(name, n -> Palettes.builtInNames().contains(n) ? CompletableFuture.completedFuture(Palettes.load(null, n))
                : CompletableFuture.supplyAsync(() -> Palettes.loadOrBuiltIn(new ColorAdminDAO(TerrainDevConfig::openConnection), n), database))
                .thenAccept(p -> {
                    Runnable r = () -> {
                        if (name.equals(layer.paletteName)) {
                            stack.palette(layer, p);
                        }
                    };
                    if (SwingUtilities.isEventDispatchThread()) {
                        r.run();
                    } else {
                        SwingUtilities.invokeLater(r);
                    }
                });
    }

    /** Alle Paletten: die eingebauten sofort, die aus Oracle kommen nach, wenn die Datenbank antwortet. */
    public void listPalettes(Consumer<List<String>> sink) {
        sink.accept(Palettes.builtInNames());
        database.execute(() -> {
            try {
                List<String> all = new ArrayList<>(Palettes.builtInNames());
                all.addAll(Palettes.names(TerrainDevConfig::openConnection));
                SwingUtilities.invokeLater(() -> sink.accept(all));
            } catch (RuntimeException ex) {
                // ohne Datenbank bleibt es bei den eingebauten
            }
        });
    }

    /** Die verständlichste Meldung der Ursachenkette: die eigene, wenn es eine gibt, sonst die innerste. */
    public static String reason(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null && !(cause instanceof GeoTiffException || cause instanceof RasterTerrainException)) {
            cause = cause.getCause();
        }
        return cause instanceof OutOfMemoryError ? "Der Arbeitsspeicher reicht dafür nicht"
                : cause instanceof InvalidPathException p ? "Der Dateiname enthält ein unzulässiges Zeichen: " + p.getInput()
                : cause.getMessage() != null ? cause.getMessage() : cause.toString();
    }
}
