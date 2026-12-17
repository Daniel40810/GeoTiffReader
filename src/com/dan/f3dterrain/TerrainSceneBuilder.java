package com.dan.f3dterrain;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import com.dan.fdal.color.PaletteDTO;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.layer.LayerStack;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLocation;

/**
 * Hält das 3D-Bild auf dem Stand der Ebenen. Netze entstehen im Hintergrund;
 * ruht die Ansicht, kommt der sichtbare Teil jeder Ebene feiner nach. Benutzt
 * wird die Klasse im Oberflächen-Thread.
 */
public final class TerrainSceneBuilder {

    /** Ecken der feineren Gitter zusammen; auf schnellen Rechnern bis zum Dreifachen. */
    private static final int DETAIL_BUDGET = 200_000;

    /**
     * Was unter dem Mauszeiger liegt.
     *
     * @param column Spalte, ab 0
     * @param x      Koordinate im System der Datei
     * @param value  Wert der Zelle, {@code NaN} = keine Daten
     */
    public record Probe(Layer layer, int column, int row, double x, double y, float value) { }

    /**
     * Eine gemerkte Ansicht.
     *
     * @param reference Ebene, in deren Koordinatensystem der Blickpunkt steht
     * @param metres    Höhe des Blickpunkts
     * @param across    Breite des Bildes in Metern am Boden
     */
    public record ViewState(Layer reference, float yaw, float pitch, double x, double y, double metres, double across, float exaggeration) { }

    /** Was für eine Ebene schon gelesen und gebaut ist. */
    private record Built(Raster raster, boolean complete, int budget, boolean skirts, RasterGrid base, RasterGrid detail, TerrainDetail.Window window,
                         ElevationClipRange range, SceneFrame frame, F3DScene.Heights heights, F3DMeshNode mesh) { }

    private record Input(Layer layer, Raster raster, boolean complete, ElevationClipRange range, ElevationClipRange colours, PaletteDTO palette,
                         Built have, float[] seen, int detailBudget) { }

    private final LayerStack stack;
    private final F3DTerrainCanvas canvas;
    private final Map<Layer, Built> built = new HashMap<>();
    private final ExecutorService background = daemon("3D-Szene");
    private final ExecutorService probing = daemon("Wert unter der Maus");
    private volatile int requested;
    private int applied;
    private volatile int probed;
    private boolean queued;
    private boolean onlyRefine;

    private Layer frameLayer;
    private SceneFrame frame;
    private float exaggeration = 1;
    private float suggested = 1;
    private boolean commonRange = true;
    /** Das Bild folgt den Ebenen, bis alle geöffnet sind. */
    private boolean fitting;
    private ViewState pending;
    private Raster unreadable;

    private Runnable sceneListener = () -> { };
    private Consumer<Probe> probeListener = p -> { };
    private BiConsumer<Layer, String> errors = (l, m) -> { };

    public TerrainSceneBuilder(LayerStack stack, F3DTerrainCanvas canvas) {
        this.stack = stack;
        this.canvas = canvas;
        stack.addListener((layer, change) -> {
            switch (change) {
                case LIST, VISIBLE, COLOURS -> schedule(false);
                case DATA -> {
                    adjust();
                    schedule(false);
                }
                default -> { }
            }
        });
        canvas.setViewListener(() -> schedule(true));
        canvas.setPointerListener(this::probe);
    }

    private static ExecutorService daemon(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    /** Wird gerufen, wenn eine neue Szene steht oder sich Überhöhung und Vorschlag geändert haben. */
    public void setSceneListener(Runnable l) {
        sceneListener = l;
    }

    /** Bekommt, was unter dem Mauszeiger liegt, oder {@code null}. */
    public void setProbeListener(Consumer<Probe> l) {
        probeListener = l;
    }

    public void setErrorListener(BiConsumer<Layer, String> l) {
        errors = l;
    }

    // ------------------------------------------------------------------ Überhöhung und Farbskala

    public float getExaggeration() { return exaggeration; }

    /** Der Faktor, mit dem die sichtbaren Ebenen gut zu erkennen sind. */
    public float getSuggestedExaggeration() { return suggested; }

    public void setExaggeration(float value) {
        if (value != exaggeration && value > 0) {
            exaggeration = value;
            schedule(false);
            sceneListener.run();
        }
    }

    /** {@code false}: Die Werte sind keine Höhen, oder die Größe der Zellen ist unbekannt. */
    public boolean isScaled() {
        List<Layer> v = stack.getVisible();
        return !v.isEmpty() && v.stream().allMatch(Layer::hasScale);
    }

    /** {@code true}: Alle sichtbaren Ebenen teilen sich eine Farbskala, gleiche Höhen haben dann dieselbe Farbe. */
    public boolean isCommonRange() { return commonRange; }

    public void setCommonRange(boolean common) {
        if (common != commonRange) {
            commonRange = common;
            schedule(false);
            sceneListener.run();
        }
    }

    /** Die Grenzen, mit denen eine Ebene gerade gefärbt ist. */
    public ElevationClipRange getColourRange(Layer layer) {
        return coloursOf(layer, stack.getVisible());
    }

    private ElevationClipRange coloursOf(Layer layer, List<Layer> visible) {
        ElevationClipRange r = layer.getRange();
        if (commonRange && layer.isVisible()) {
            for (Layer o : visible) {
                if (o != layer && o.getRaster().getMetadata().getUnit().equals(layer.getRaster().getMetadata().getUnit())) {
                    r = r.union(o.getRange());
                }
            }
        }
        return r;
    }

    private float suggest(List<Layer> visible) {
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        double[] at = new double[2];
        boolean flat = true;
        for (Layer l : visible) {
            double m = ElevationClipRange.metresPerValue(l.getRaster().getMetadata());
            low = Math.min(low, l.getRange().getClipMin() * m);
            high = Math.max(high, l.getRange().getClipMax() * m);
            flat &= l.getRange().getRawMax() <= l.getRange().getRawMin();
            RasterLocation place = l.getRaster().getMetadata().getLocation();
            SceneFrame.Placement p = frame.place(place);
            for (int i = 0; i < 4; i++) {
                p.model((i & 1) * (double) place.getWidth(), (i >> 1) * (double) place.getHeight(), at);
                b[0] = Math.min(b[0], at[0]);
                b[1] = Math.min(b[1], at[1]);
                b[2] = Math.max(b[2], at[0]);
                b[3] = Math.max(b[3], at[1]);
            }
        }
        double length = visible.size() == 1 ? SceneFrame.MODEL_SIZE : Math.max(b[2] - b[0], b[3] - b[1]);
        return flat ? 1 : Exaggeration.suggest((high - low) * frame.getUnitsPerMetre() / length, isScaled());
    }

    // ------------------------------------------------------------------ Szene bauen

    private static int budget(int layers) {
        return layers == 1 ? TerrainMeshBuilder.DEFAULT_VERTEX_BUDGET : layers <= 4 ? 80_000 : layers <= 16 ? 40_000 : 15_000;
    }

    /** Wählt die Ebene, die das Maß vorgibt; sie wechselt nur, wenn die bisherige nicht mehr zu sehen ist. */
    private void chooseFrame(List<Layer> visible) {
        Layer wanted = pending != null && visible.contains(pending.reference) ? pending.reference : frameLayer;
        if (wanted == null || !visible.contains(wanted)) {
            wanted = visible.contains(stack.getActive()) ? stack.getActive() : visible.get(0);
        }
        RasterLocation place = wanted.getRaster().getMetadata().getLocation();
        if (wanted == frameLayer && frame.getReference().isSameAs(place)) {
            return;
        }
        F3DScene before = canvas.getScene();
        boolean goesOn = before != null && before.getHeights().scaled() == isScaled() && before.getParts().stream()
                .anyMatch(p -> visible.contains(p.layer()) && built.get(p.layer()) != null && built.get(p.layer()).raster == p.layer().getRaster());
        frameLayer = wanted;
        frame = new SceneFrame(place);
        suggested = suggest(visible);
        if (!goesOn) {
            exaggeration = suggested; // etwas ganz anderes als bisher: mit seinem eigenen Vorschlag und ganz im Bild beginnen
            fitting = true;
        }
    }

    /**
     * Nach dem vollständigen Lesen kann der Vorschlag anders ausfallen. Die Stichprobe trifft ihn fast immer; nur wenn sie
     * weit danebenlag und der Regler nicht berührt wurde, ändert sich das Bild noch einmal.
     */
    private void adjust() {
        List<Layer> visible = stack.getVisible();
        if (frame != null && visible.contains(frameLayer) && frame.getReference().isSameAs(frameLayer.getRaster().getMetadata().getLocation())) {
            float before = suggested;
            suggested = suggest(visible);
            if (exaggeration == before && Math.abs(Math.log(suggested / before)) > 0.65) {
                exaggeration = suggested;
            }
        }
    }

    /**
     * Stellt eine neue Szene in Auftrag. Was in einem Zug zusammen geschieht, etwa eine Ebene zeigen und fünf ausblenden,
     * ergibt nur eine; die Zwischenstände wären sonst kurz zu sehen und das Bild würde auf sie eingepasst.
     *
     * @param refine nur prüfen, ob der sichtbare Ausschnitt feiner gelesen werden sollte
     */
    private void schedule(boolean refine) {
        onlyRefine = (!queued || onlyRefine) && refine;
        if (!queued) {
            queued = true;
            SwingUtilities.invokeLater(() -> {
                queued = false;
                order(onlyRefine);
            });
        }
    }

    private void order(boolean refine) {
        List<Layer> visible = stack.getVisible();
        int number = ++requested;
        if (visible.isEmpty()) {
            if (stack.getLayers().stream().anyMatch(l -> l.isVisible() && l.getState() == Layer.State.LOADING)) {
                return; // gleich gibt es wieder etwas zu sehen, so lange bleibt das alte Bild
            }
            applied = number;
            built.clear();
            frameLayer = null;
            frame = null;
            canvas.setScene(null);
            probeListener.accept(null);
            sceneListener.run();
            return;
        }
        chooseFrame(visible);
        if (!refine) {
            suggested = suggest(visible);
        }
        F3DFrame shown = canvas.getFrame();
        float[][] seen = refine && shown != null && shown.scene == canvas.getScene() ? shown.visible() : null;
        Map<Layer, float[]> points = new HashMap<>();
        int all = 1;
        if (seen != null) {
            for (int i = 0; i < seen.length; i++) {
                points.put(shown.scene.getParts().get(i).layer(), seen[i]);
                all += seen[i].length;
            }
        } else if (refine) {
            return;
        }
        long millis = canvas.getFullRenderMillis();
        long detail = (long) DETAIL_BUDGET * (millis < 15 ? 3 : millis < 30 ? 2 : 1);
        double zero = Double.MAX_VALUE;
        List<Input> in = new ArrayList<>();
        for (Layer l : visible) {
            Raster r = l.getRaster();
            zero = Math.min(zero, l.getRange().getClipMin() * ElevationClipRange.metresPerValue(r.getMetadata()));
            float[] p = points.get(l);
            in.add(new Input(l, r, r.isComplete(), l.getRange(), coloursOf(l, visible), l.getPalette(), built.get(l), p,
                    p == null ? 0 : (int) Math.max(10_000, detail * p.length / all)));
        }
        SceneFrame f = frame;
        F3DScene.Heights heights = new F3DScene.Heights(zero, exaggeration, isScaled());
        background.execute(() -> {
            if (number == requested) { // sonst ist ein neuerer Auftrag schon unterwegs, der alles Nötige umfasst
                build(number, in, f, heights);
            }
        });
    }

    private void build(int number, List<Input> in, SceneFrame f, F3DScene.Heights heights) {
        List<Built> out = new ArrayList<>();
        List<F3DScene.Part> parts = new ArrayList<>();
        boolean changed = false;
        for (Input i : in) {
            try {
                Built b = build(i, f, heights, budget(in.size()), in.size() > 1);
                changed |= b != i.have;
                out.add(b);
                SceneFrame.Placement place = f.place(i.raster.getMetadata().getLocation());
                parts.add(new F3DScene.Part(b.mesh, new F3DColorizer(i.palette, i.colours), place, i.layer));
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                if (!i.raster.isClosed()) {
                    SwingUtilities.invokeLater(() -> report(i, ex));
                }
                return;
            }
        }
        boolean refined = in.stream().anyMatch(i -> i.seen != null);
        if (refined && !changed) {
            return;
        }
        F3DScene scene = new F3DScene(f, heights, parts);
        SwingUtilities.invokeLater(() -> apply(number, in, out, scene));
    }

    private void report(Input i, Throwable ex) {
        if (i.layer.getRaster() == i.raster && unreadable != i.raster) {
            unreadable = i.raster; // einmal melden genügt, versucht wird es bei jeder Bewegung wieder
            errors.accept(i.layer, "Der Ausschnitt ließ sich nicht lesen: " + LayerLoader.reason(ex));
        }
    }

    private static Built build(Input i, SceneFrame f, F3DScene.Heights heights, int budget, boolean skirts) throws IOException {
        Built have = i.have;
        boolean same = have != null && have.raster == i.raster && have.complete == i.complete && have.budget == budget;
        RasterGrid base = same ? have.base : i.raster.overview(budget);
        RasterGrid detail = same ? have.detail : null;
        TerrainDetail.Window window = same ? have.window : null;
        SceneFrame.Placement place = f.place(i.raster.getMetadata().getLocation());
        if (i.seen != null && !base.isFullResolution()) {
            TerrainDetail.Window seen = TerrainDetail.visible(i.seen, place, i.raster);
            if (seen != null && !TerrainDetail.suffices(detail, window, seen, i.raster, i.detailBudget)) {
                TerrainDetail.Window wanted = TerrainDetail.withMargin(seen, i.raster, i.detailBudget);
                detail = TerrainDetail.load(i.raster, base, wanted, i.detailBudget);
                window = detail == null ? null : wanted;
            }
        }
        if (same && have.skirts == skirts && detail == have.detail && have.range == i.range && have.frame == f && have.heights.equals(heights)) {
            return have;
        }
        F3DMeshNode mesh = TerrainMeshBuilder.build(i.raster, i.range, place, f.getUnitsPerMetre(), heights, base, detail, skirts);
        return new Built(i.raster, i.complete, budget, skirts, base, detail, window, i.range, f, heights, mesh);
    }

    private void apply(int number, List<Input> in, List<Built> out, F3DScene scene) {
        if (number <= applied || in.stream().anyMatch(i -> i.layer.getRaster() != i.raster)) {
            return;
        }
        applied = number;
        built.keySet().retainAll(stack.getLayers());
        for (int i = 0; i < in.size(); i++) {
            built.put(in.get(i).layer, out.get(i));
        }
        canvas.setScene(scene);
        // Solange geöffnet wird oder inzwischen andere Ebenen sichtbar sind, folgt noch eine Szene
        boolean loading = !in.stream().map(i -> i.layer).toList().equals(stack.getVisible()) || stack.getLayers().stream().anyMatch(l -> l.getState() == Layer.State.LOADING);
        if (pending != null && !loading) {
            ViewState v = pending;
            pending = null;
            if (frameLayer == v.reference) {
                setExaggeration(v.exaggeration);
                canvas.restore(v.yaw, v.pitch, v.x, v.y, v.metres, v.across);
            } else {
                canvas.fitView(); // ihre Datei fehlt, der Blickpunkt ist unbekannt
            }
        } else if (fitting) {
            canvas.fitView();
        }
        fitting &= loading;
        sceneListener.run();
    }

    // ------------------------------------------------------------------ Blick

    /** Passt das Bild an die sichtbaren Ebenen an, bis alle geöffnet sind. */
    public void fitWhenShown() {
        fitting = true;
    }

    /** Passt eine Ebene ins Bild ein. */
    public void zoomTo(Layer layer) {
        F3DScene s = canvas.getScene();
        if (s != null) {
            List<F3DMeshNode> meshes = s.getParts().stream().filter(p -> p.layer() == layer).map(F3DScene.Part::mesh).toList();
            if (!meshes.isEmpty()) {
                canvas.fitTo(meshes);
            }
        }
    }

    /**
     * Zeigt eine Koordinate aus dem System der Ebene in der Bildmitte und markiert sie.
     *
     * @return {@code false}, wenn die Ebene nicht im Bild ist oder die Stelle außerhalb liegt
     */
    public boolean show(Layer layer, double x, double y) {
        F3DScene s = canvas.getScene();
        F3DScene.Part part = s == null ? null : s.getParts().stream().filter(p -> p.layer() == layer).findFirst().orElse(null);
        if (part == null) {
            return false;
        }
        RasterLocation place = part.place().getLocation();
        double[] cell = place.toCell(x, y);
        int col = (int) Math.floor(cell[0]);
        int row = (int) Math.floor(cell[1]);
        if (!(col >= 0 && row >= 0 && col < place.getWidth() && row < place.getHeight())) {
            return false;
        }
        double[] at = new double[2];
        part.place().model(cell[0], cell[1], at);
        Raster r = layer.getRaster();
        double across = 400 * Math.max(place.getCellWidth(), place.getCellHeight());
        probing.execute(() -> {
            float v = r.getElevation(col, row);
            double metres = v * ElevationClipRange.metresPerValue(r.getMetadata());
            SwingUtilities.invokeLater(() -> {
                if (canvas.getScene() != null) {
                    canvas.show(at[0], at[1], Double.isNaN(metres) ? s.getHeights().zeroMetres() : metres, across);
                }
            });
        });
        return true;
    }

    public ViewState getView() {
        double[] at = canvas.getLookAt();
        F3DViewMatrix v = canvas.getViewMatrix();
        return at == null ? null : new ViewState(frameLayer, v.getYawDegrees(), v.getPitchDegrees(), at[0], at[1], at[2], canvas.getMetresAcross(), exaggeration);
    }

    /** Stellt eine Ansicht wieder her, sobald alle Ebenen geöffnet sind. */
    public void setView(ViewState view) {
        pending = view;
    }

    // ------------------------------------------------------------------ Wert unter der Maus

    private void probe(F3DFrame.Hit hit) {
        int number = ++probed;
        F3DFrame f = canvas.getFrame();
        if (hit == null || f == null) {
            probeListener.accept(null);
            return;
        }
        F3DScene.Part part = f.scene.getParts().get(hit.part());
        Layer layer = part.layer();
        Raster r = layer == null ? null : layer.getRaster();
        if (r == null) {
            probeListener.accept(null);
            return;
        }
        RasterLocation place = part.place().getLocation();
        double[] cell = part.place().cell(hit.x(), hit.y());
        int col = Math.max(0, Math.min(place.getWidth() - 1, (int) Math.floor(cell[0])));
        int row = Math.max(0, Math.min(place.getHeight() - 1, (int) Math.floor(cell[1])));
        double[] map = place.toMap(cell[0], cell[1]);
        // Bei einer großen Datei kann die Zelle erst zu entpacken sein
        probing.execute(() -> {
            if (number != probed) {
                return;
            }
            float v = r.getElevation(col, row);
            SwingUtilities.invokeLater(() -> {
                if (number == probed) {
                    probeListener.accept(new Probe(layer, col, row, map[0], map[1], v));
                }
            });
        });
    }
}
