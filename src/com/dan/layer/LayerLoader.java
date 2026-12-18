package com.dan.layer;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.sql.SQLException;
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
import com.dan.fdal.color.ConnectionProvider;
import com.dan.fdal.color.PaletteDTO;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.RasterSource;
import com.dan.georaster.Connector;
import com.dan.georaster.GeoRasterKey;
import com.dan.georaster.GeoRasterSource;
import com.dan.raster.Analysis;
import com.dan.raster.Appearance;
import com.dan.raster.BundledRaster;
import com.dan.raster.Formula;
import com.dan.raster.Picture;
import com.dan.raster.Raster;
import com.dan.raster.RasterLoader;
import com.dan.raster.RasterTerrainException;
import com.dan.raster.Step;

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
    private volatile Connector connector = Connector.NONE;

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

    /** Woher Verbindungen zu Oracle kommen, für GeoRaster und Paletten. */
    public void setConnector(Connector c) {
        connector = c == null ? Connector.NONE : c;
    }

    /**
     * Seit eben gibt es eine Verbindung zu Oracle: Paletten, die vorher nicht zu haben waren, werden neu geholt.
     * Im Oberflächen-Thread aufrufen.
     */
    public void databaseChanged() {
        palettes.clear();
        for (Layer l : stack.getLayers()) {
            if (l.paletteName != null && !Palettes.builtInNames().contains(l.paletteName)) {
                loadPalette(l);
            }
        }
    }

    /**
     * Öffnet die Quelle einer Ebene, so oft wie nötig: eine Datei oder ein GeoRaster; {@code null} bei einer Formel.
     * Ein GeoRaster bekommt bei jedem Öffnen eine eigene Verbindung.
     */
    public RasterSource.Opener opener(Layer.Source source) throws IOException {
        return switch (source.kind()) {
            case FILE, BUNDLED -> {
                try {
                    yield RasterSource.file(file(source).toPath());
                } catch (RasterTerrainException ex) {
                    throw new IOException(ex.getMessage(), ex);
                }
            }
            case ORACLE -> {
                GeoRasterKey key;
                try {
                    key = GeoRasterKey.parse(source.id());
                } catch (IllegalArgumentException ex) {
                    throw new GeoTiffException(ex.getMessage());
                }
                Connector c = connector;
                yield () -> {
                    try {
                        return GeoRasterSource.open(c.connect(key.profile()), key);
                    } catch (SQLException ex) {
                        throw new GeoTiffException("Keine Verbindung zu Oracle: " + ex.getMessage().strip(), ex);
                    }
                };
            }
            case FORMULA -> null;
        };
    }

    /** Die Verbindung für Paletten aus COLOR_ADMIN, nur wenn sie ohne Rückfrage zu haben ist. */
    private ConnectionProvider quiet() {
        Connector c = connector;
        return () -> {
            java.sql.Connection con = c.connectQuietly();
            if (con == null) {
                throw new SQLException("Noch nicht mit Oracle verbunden");
            }
            return con;
        };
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
        List<Step> steps = layer.steps;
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
                Opened o = open(opener(source), source, band, style, steps);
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

    private Opened open(RasterSource.Opener opener, Layer.Source source, int band, Style wanted, List<Step> steps) throws Exception {
        File file = source.kind() == Layer.Kind.ORACLE || source.kind() == Layer.Kind.FORMULA ? null : file(source);
        Analysis analysis = steps.stream().filter(Analysis.class::isInstance).map(Analysis.class::cast).findFirst().orElse(null);
        Raster raster;
        Picture picture = null;
        Style style = wanted;
        if (analysis != null || opener == null) {
            if (style == null || style.mode() == Style.Mode.PICTURE || style.mode() == Style.Mode.TABLE || analysis == null && style.isCategories()) {
                style = keep(Style.PLAIN, wanted);
            }
            raster = opener != null ? RasterLoader.load(opener, Math.min(band, bandCount(opener) - 1), false, steps) : raster(source, band, false, steps);
            return new Opened(raster, null, ElevationClipRange.forDisplay(raster), file, style, values(raster, style),
                    analysis != null ? Palettes.nameFor(analysis) : Palettes.nameFor(raster));
        }
        Appearance look;
        int bands;
        try (RasterSource f = opener.open()) {
            look = Appearance.of(f);
            bands = f.getBandCount();
        }
        if (style == null || style.mode() == Style.Mode.PICTURE && Math.max(style.red(), Math.max(style.green(), style.blue())) >= bands
                || style.mode() == Style.Mode.TABLE && look.colourTable() == null) {
            style = keep(Style.suggest(look), wanted);
        }
        if (style.mode() == Style.Mode.PICTURE) {
            picture = Picture.open(opener, style.bands(), steps);
            raster = picture.getBand(0);
        } else {
            raster = RasterLoader.load(opener, Math.min(band, bands - 1), style.isCategories(), steps);
        }
        return new Opened(raster, picture, ElevationClipRange.forDisplay(raster), file, style, values(raster, style), Palettes.nameFor(raster));
    }

    /** Die Datei, aus der gelesen wird, oder {@code null}, wenn es keine gibt. */
    private static File file(Layer.Source source) throws RasterTerrainException, IOException {
        File file = switch (source.kind()) {
            case FILE -> source.file();
            case BUNDLED -> BundledRaster.asFile();
            case ORACLE, FORMULA -> null;
        };
        if (file != null && !file.isFile()) {
            throw new IOException("Die Datei gibt es nicht: " + file);
        }
        return file;
    }

    /** Ein einzelnes Raster, am Ende seines Rechenwegs; eines aus einer Datei ist nur dazu da, dass aus ihm gerechnet wird. */
    private Raster raster(Layer.Source source, int band, boolean categories, List<Step> steps) throws RasterTerrainException, IOException {
        RasterSource.Opener opener = opener(source);
        if (opener != null) {
            return RasterLoader.source(opener, Math.min(band, bandCount(opener) - 1), categories, steps);
        }
        Calculation c = source.calculation();
        Formula formula = Formula.parse(c.formula());
        List<String> given = c.operands().stream().map(Calculation.Operand::name).toList();
        if (given.size() < formula.getNames().size() || !given.subList(0, formula.getNames().size()).equals(formula.getNames())) {
            throw new IOException("Zur Formel „" + formula + "“ fehlen Raster");
        }
        List<Raster> in = new ArrayList<>();
        try {
            for (Calculation.Operand o : c.operands()) {
                in.add(raster(o.source(), o.band(), categories(o), o.steps()));
            }
        } catch (RasterTerrainException | IOException | RuntimeException | Error ex) {
            in.forEach(LayerStack::close);
            throw ex;
        }
        return RasterLoader.derive(RasterLoader.calculate(formula, in, c.grid(), c.unit()), steps);
    }

    /** {@code true}: Zwischen den Werten gibt es keine Mittelwerte, weil es Farbnummern sind. */
    private boolean categories(Calculation.Operand o) throws IOException {
        RasterSource.Opener opener = opener(o.source());
        if (opener == null) {
            return false;
        }
        try (RasterSource f = opener.open()) {
            return Appearance.of(f).colourTable() != null;
        }
    }

    private static int bandCount(RasterSource.Opener opener) throws IOException {
        try (RasterSource f = opener.open()) {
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
        Analysis before = layer.getAnalysis();
        if (before == null || analysis == null || before.equals(analysis)) {
            return; // aus Werten wird keine Auswertung und umgekehrt, dafür gibt es eine eigene Ebene
        }
        boolean other = before.variant() != analysis.variant();
        layer.steps = layer.steps.stream().map(s -> s == before ? analysis : s).toList();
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
                : CompletableFuture.supplyAsync(() -> Palettes.loadOrBuiltIn(new ColorAdminDAO(quiet()), n), database))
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
                all.addAll(Palettes.names(quiet()));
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
