package com.dan.layer;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

import javax.swing.SwingUtilities;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.PaletteDTO;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffFile;
import com.dan.raster.Analysis;
import com.dan.raster.Appearance;
import com.dan.raster.BundledRaster;
import com.dan.raster.OracleRasterTerrainDAO;
import com.dan.raster.Picture;
import com.dan.raster.Raster;
import com.dan.raster.RasterLoader;
import com.dan.raster.RasterTerrainException;
import com.dan.raster.TerrainDevConfig;

/**
 * Öffnet die Dateien der Ebenen abseits des Oberflächen-Threads. Eine große
 * Datei steht nach einer Stichprobe bereit und wird danach ganz gelesen, eine
 * nach der anderen. Aufgerufen wird alles im Oberflächen-Thread.
 */
public final class LayerLoader {

    record Opened(Raster raster, Picture picture, ElevationClipRange range, File file, Style style, float[] values, String palette) { }

    /** Mehr einzelne Werte hat keine sinnvolle Klasseneinteilung. */
    private static final int MAX_VALUES = 256;

    private static final int AT_ONCE = 4;

    private final LayerStack stack;
    private final ExecutorService openers = daemon("Datei öffnen", AT_ONCE);
    private final ExecutorService readers = daemon("Datei durchlesen", 1);
    private final ExecutorService database = daemon("Paletten", 1);
    private final Map<String, CompletableFuture<PaletteDTO>> palettes = new HashMap<>();
    private BiConsumer<Layer, String> errors = (l, m) -> { };
    private Consumer<Layer> opened = l -> { };
    private String defaultPalette = Palettes.BUILT_IN_NAME;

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
        Style style = layer.style;
        Analysis analysis = layer.analysis;
        boolean first = layer.raster == null;
        if (first) {
            layer.state = Layer.State.LOADING;
            layer.error = "";
        }
        stack.fire(layer, LayerStack.Change.PROGRESS);
        if (layer.paletteName != null) {
            loadPalette(layer);
        }
        openers.execute(() -> {
            try {
                Opened o = open(source, band, style, analysis);
                SwingUtilities.invokeLater(() -> {
                    if (number != layer.request || !stack.contains(layer)) {
                        LayerStack.close(o.raster);
                        LayerStack.close(o.picture);
                        return;
                    }
                    if (layer.paletteName == null) {
                        layer.paletteName = o.palette != null ? o.palette : defaultPalette;
                        loadPalette(layer);
                    }
                    if (layer.style != null && layer.style.needsOtherCells(o.style)) {
                        layer.style = null; // die Datei hat die gewünschten Bänder nicht
                    }
                    layer.answered = number;
                    stack.opened(layer, o, first ? opened : l -> { });
                    if (!o.raster.isComplete()) {
                        complete(layer, number);
                    }
                });
            } catch (Exception | OutOfMemoryError ex) {
                SwingUtilities.invokeLater(() -> {
                    if (number == layer.request && stack.contains(layer)) {
                        String reason = reason(ex);
                        layer.answered = number;
                        stack.failed(layer, reason);
                        errors.accept(layer, reason);
                    }
                });
            }
        });
    }

    private static Opened open(Layer.Source source, int band, Style wanted, Analysis analysis) throws Exception {
        File file = switch (source.kind()) {
            case FILE -> source.file();
            case BUNDLED -> BundledRaster.asFile();
            case ORACLE -> null;
        };
        if (file != null && !file.isFile()) {
            throw new IOException("Die Datei gibt es nicht: " + file);
        }
        Raster raster = null;
        Picture picture = null;
        Style style = wanted;
        if (analysis != null) {
            if (style == null || style.mode() == Style.Mode.PICTURE || style.mode() == Style.Mode.TABLE) {
                style = keep(Style.PLAIN, wanted);
            }
            raster = file != null ? RasterLoader.load(file.toPath(), Math.min(band, bandCount(file) - 1), analysis)
                    : RasterLoader.analyse(new OracleRasterTerrainDAO(TerrainDevConfig::openConnection).loadFromOracle(source.id()), analysis);
            return new Opened(raster, null, ElevationClipRange.forDisplay(raster), file, style, values(raster, style), Palettes.nameFor(analysis));
        }
        if (file != null) {
            Appearance look;
            int bands;
            try (GeoTiffFile f = GeoTiffFile.open(file.toPath())) {
                look = Appearance.of(f);
                bands = f.getBandCount();
            }
            if (style == null || style.mode() == Style.Mode.PICTURE && Math.max(style.red(), Math.max(style.green(), style.blue())) >= bands
                    || style.mode() == Style.Mode.TABLE && look.colourTable() == null) {
                style = keep(Style.suggest(look), wanted);
            }
            if (style.mode() == Style.Mode.PICTURE) {
                picture = Picture.open(file.toPath(), style.bands());
                raster = picture.getBand(0);
            } else {
                raster = RasterLoader.load(file.toPath(), Math.min(band, bands - 1), style.isCategories());
            }
        } else {
            raster = new OracleRasterTerrainDAO(TerrainDevConfig::openConnection).loadFromOracle(source.id());
            if (style == null || style.mode() == Style.Mode.PICTURE || style.isCategories()) {
                style = keep(Style.PLAIN, wanted);
            }
        }
        boolean grey = raster.getMetadata().getAppearance().greyImage();
        return new Opened(raster, picture, ElevationClipRange.forDisplay(raster), file, style, values(raster, style), grey ? Palettes.GREY_NAME : null);
    }

    private static int bandCount(File file) throws IOException {
        try (GeoTiffFile f = GeoTiffFile.open(file.toPath())) {
            return f.getBandCount();
        }
    }

    /** Eine andere Art der Darstellung, aber mit der gewählten Deckkraft. */
    private static Style keep(Style s, Style wanted) {
        return wanted == null ? s : s.withOpacity(wanted.opacity());
    }

    /** Die vorkommenden Werte, wenn jeder für sich steht, aus der Übersicht. */
    private static float[] values(Raster raster, Style style) throws IOException {
        if (!style.isCategories()) {
            return new float[0];
        }
        TreeSet<Float> found = new TreeSet<>();
        for (float v : raster.overview(1 << 20).values()) {
            if (v == v && found.add(v) && found.size() >= MAX_VALUES) {
                break;
            }
        }
        float[] out = new float[found.size()];
        int i = 0;
        for (float v : found) {
            out[i++] = v;
        }
        return out;
    }

    private void complete(Layer layer, int number) {
        Raster raster = layer.raster;
        Picture picture = layer.picture;
        Style style = layer.getStyle();
        stack.progress(layer, 0);
        readers.execute(() -> {
            double[] shown = {0};
            try {
                DoubleConsumer progress = p -> {
                    if (p - shown[0] >= 0.01 && p < 1) {
                        shown[0] = p;
                        SwingUtilities.invokeLater(() -> {
                            if (layer.raster == raster && layer.progress < 1) {
                                stack.progress(layer, p);
                            }
                        });
                    }
                };
                boolean done = picture != null ? picture.complete(progress) : raster.complete(progress);
                float[] values = values(raster, style);
                SwingUtilities.invokeLater(() -> {
                    if (number != layer.request || layer.raster != raster) {
                        return;
                    }
                    if (done) {
                        stack.refined(layer, values);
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
                if (l.picture != null) {
                    l.picture.stop();
                } else {
                    l.raster.stop();
                }
                stack.progress(l, 1);
            }
        }
    }

    /** Ändert das Aussehen; gelesen wird nur neu, wenn dafür andere Bänder nötig sind. */
    public void setStyle(Layer layer, Style style) {
        Style before = layer.getStyle();
        stack.style(layer, style);
        if (style.needsOtherCells(before)) {
            load(layer);
        }
    }

    /** Palette für Ebenen, denen weder der Benutzer noch die Datei eine zuweist. */
    public void setDefaultPalette(String name) {
        defaultPalette = name;
    }

    /** Zeigt ein anderes Band; das bisherige bleibt stehen, bis das neue gelesen ist. */
    public void setBand(Layer layer, int band) {
        if (band != layer.band) {
            layer.band = band;
            load(layer);
        }
    }

    /** Rechnet die Auswertung anders; das bisherige Ergebnis bleibt stehen, bis das neue da ist. */
    public void setAnalysis(Layer layer, Analysis analysis) {
        if (layer.analysis == null || analysis == null || layer.analysis.equals(analysis)) {
            return; // aus Werten wird keine Auswertung und umgekehrt, dafür gibt es eine eigene Ebene
        }
        boolean other = layer.analysis.variant() != analysis.variant();
        layer.analysis = analysis;
        if (other && layer.getStyle().stretch() == Style.Stretch.MANUAL) {
            layer.style = layer.style.withStretch(Style.Stretch.AUTO); // Grenzen in Grad sagen in Prozent nichts
        }
        load(layer);
    }

    /** Ordnet der Ebene eine andere Datei zu. */
    public void setSource(Layer layer, Layer.Source source) {
        boolean plainName = layer.name.equals(layer.title());
        layer.source = source;
        layer.band = 0;
        if (plainName) {
            layer.name = layer.title();
        }
        layer.drop();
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
