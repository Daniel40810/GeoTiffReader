package com.dan.f3dterrain;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

import javax.swing.SwingUtilities;

import com.dan.layer.Colouring;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.layer.LayerStack;
import com.dan.layer.Prober;
import com.dan.layer.SceneFrame;
import com.dan.layer.Stage;
import com.dan.layer.Stage.ViewState;
import com.dan.map.MapRenderer;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLocation;

/**
 * Hält das 3D-Bild auf dem Stand der Ebenen. Netze entstehen im Hintergrund;
 * ruht die Ansicht, kommt der sichtbare Teil jeder Ebene feiner nach.
 * <p>
 * Höhen formen das Gelände. Alles andere, etwa ein Luftbild, legt sich als
 * Kartenbild darauf. Benutzt wird die Klasse im Oberflächen-Thread.
 */
public final class TerrainSceneBuilder implements Stage.View {

    /** Ecken der feineren Gitter zusammen; auf schnellen Rechnern bis zum Dreifachen. */
    private static final int DETAIL_BUDGET = 200_000;
    /** Längere Seite des Kartenbildes über die ganze Szene und des feineren über den sichtbaren Teil. */
    private static final int DRAPE_SIZE = 2048;
    private static final int DRAPE_DETAIL = 2400;
    /** Das Bild über die ganze Szene ist etwa doppelt so fein wie der Bildschirm. */
    private static final double BASE_STROKE = 1.8;

    /** Was für eine Ebene schon gelesen und gebaut ist. */
    private record Built(Raster raster, boolean complete, int budget, boolean skirts, boolean flat, RasterGrid base, RasterGrid detail,
                         TerrainDetail.Window window, ElevationClipRange range, SceneFrame frame, F3DScene.Heights heights, F3DMeshNode mesh) { }

    private record Input(Layer layer, Raster raster, boolean complete, ElevationClipRange range, Colouring colours, boolean flat,
                         Built have, float[] seen, int detailBudget) { }

    /** Kartenbilder und wofür sie gezeichnet wurden. */
    private record Draped(List<Object> key, Drape base, Drape detail) { }

    private final Stage stage;
    private final LayerStack stack;
    private final F3DTerrainCanvas canvas;
    private final Map<Layer, Built> built = new HashMap<>();
    private Draped draped;
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "3D-Szene");
        t.setDaemon(true);
        return t;
    });
    private volatile int requested;
    private int applied;
    private int finished;
    private boolean active = true;
    private boolean queued;
    private boolean onlyRefine;

    /** Das Bild folgt den Ebenen, bis alle geöffnet sind. */
    private boolean fitting;
    private ViewState pending;
    private Raster unreadable;

    private Runnable sceneListener = () -> { };
    private BiConsumer<Layer, String> errors = (l, m) -> { };

    public TerrainSceneBuilder(Stage stage, F3DTerrainCanvas canvas) {
        this.stage = stage;
        this.stack = stage.getStack();
        this.canvas = canvas;
        stage.add(this);
        canvas.setViewListener(() -> schedule(true));
    }

    /** Meldet dem Nachschlager, was unter dem Mauszeiger liegt. */
    public void setProber(Prober prober) {
        canvas.setPointerListener(hit -> {
            if (hit == null) {
                prober.clear();
            } else {
                prober.ask(hit.x(), hit.y());
            }
        });
    }

    /** Wird gerufen, wenn eine neue Szene steht. */
    public void setSceneListener(Runnable l) {
        sceneListener = l;
    }

    public void setErrorListener(BiConsumer<Layer, String> l) {
        errors = l;
    }

    /** Ohne 3D-Ansicht im Fenster entstehen auch keine Netze; beim Einschalten wird nachgeholt, was fehlt. */
    public void setActive(boolean on) {
        if (on != active) {
            active = on;
            if (on) {
                schedule(false);
            }
        }
    }

    public boolean isActive() { return active; }

    @Override
    public void changed() {
        F3DRenderer r = canvas.getRenderer();
        r.setHillshadeEnabled(stage.isLight());
        r.setHillshadeAzimuth(stage.getAzimuth());
        r.setHillshadeAltitude(stage.getAltitude());
        canvas.markDirty();
        schedule(false);
    }

    // ------------------------------------------------------------------ Szene bauen

    private static int budget(int layers) {
        return layers == 1 ? TerrainMeshBuilder.DEFAULT_VERTEX_BUDGET : layers <= 4 ? 80_000 : layers <= 16 ? 40_000 : 15_000;
    }

    /**
     * Stellt eine neue Szene in Auftrag, mehrere Aufträge in einem Zug nur einmal.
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

    /** {@code true}: Nichts ist mehr in Arbeit, die Szene entspricht dem jetzigen Stand. */
    public boolean isUpToDate() {
        return !queued && finished == requested;
    }

    private void order(boolean refine) {
        if (!active) {
            return;
        }
        int number = ++requested;
        finished = number;
        SceneFrame f = stage.getFrame();
        List<Layer> carriers = stage.getCarriers();
        if (f == null || carriers.isEmpty()) {
            if (stage.isLoading()) {
                return; // gleich gibt es wieder etwas zu sehen, so lange bleibt das alte Bild
            }
            applied = number;
            built.clear();
            draped = null;
            canvas.setScene(null);
            sceneListener.run();
            return;
        }
        F3DFrame shown = canvas.getFrame();
        F3DScene now = canvas.getScene();
        float[][] seen = refine && shown != null && shown.scene == now ? shown.visible() : null;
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
        for (Layer l : carriers) {
            Raster r = l.getRaster();
            zero = Math.min(zero, l.getRange().getClipMin() * ElevationClipRange.metresPerValue(r.getMetadata()));
            float[] p = points.get(l);
            in.add(new Input(l, r, r.isComplete(), l.getRange(), stage.getColouring(l), Stage.isFlat(l), built.get(l), p,
                    p == null ? 0 : (int) Math.max(10_000, detail * p.length / all)));
        }
        F3DScene.Heights heights = new F3DScene.Heights(zero, stage.getExaggeration(), stage.isScaled());
        List<MapRenderer.Item> map = needsMap(carriers) ? MapRenderer.items(stage) : List.of();
        Draped have = draped;
        double pixel = 1 / canvas.getViewMatrix().getScale();
        finished = number - 1;
        background.execute(() -> {
            if (number == requested) { // sonst ist ein neuerer Auftrag schon unterwegs, der alles Nötige umfasst
                build(number, in, f, heights, map, have, pixel);
            }
            SwingUtilities.invokeLater(() -> finished = Math.max(finished, number));
        });
    }

    /** {@code true}: Die Farben lassen sich nicht allein aus den Höhen an den Ecken des Netzes bestimmen. */
    private boolean needsMap(List<Layer> carriers) {
        return stack.getVisible().size() > carriers.size()
                || carriers.stream().anyMatch(l -> Stage.isFlat(l) || !stage.getColouring(l).isRamp() || l.getStyle().opacity() < 1);
    }

    private void build(int number, List<Input> in, SceneFrame f, F3DScene.Heights heights, List<MapRenderer.Item> map, Draped have, double pixel) {
        List<Built> out = new ArrayList<>();
        List<F3DScene.Part> parts = new ArrayList<>();
        boolean changed = false;
        for (Input i : in) {
            try {
                Built b = build(i, f, heights, budget(in.size()), in.size() > 1);
                changed |= b != i.have;
                out.add(b);
                SceneFrame.Placement place = f.place(i.raster.getMetadata().getLocation());
                parts.add(new F3DScene.Part(b.mesh, i.colours, place, i.layer, i.flat));
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                if (!i.raster.isClosed()) {
                    SwingUtilities.invokeLater(() -> report(i.layer, i.raster, ex));
                }
                return;
            }
        }
        Draped d = null;
        if (!map.isEmpty()) {
            try {
                d = drape(number, in, parts, map, have, pixel);
            } catch (IOException | RuntimeException | OutOfMemoryError ex) {
                if (map.stream().noneMatch(i -> i.raster().isClosed())) {
                    SwingUtilities.invokeLater(() -> report(map.get(0).layer(), map.get(0).raster(), ex));
                }
                return;
            }
            if (d == null) {
                return; // ein neuerer Auftrag hat das Zeichnen abgebrochen
            }
        }
        boolean refined = in.stream().anyMatch(i -> i.seen != null);
        if (refined && !changed && d == have) {
            return;
        }
        Draped drapes = d;
        List<Drape> shown = d == null ? List.of() : d.detail == null ? List.of(d.base) : List.of(d.detail, d.base);
        F3DScene scene = new F3DScene(f, heights, parts, shown);
        SwingUtilities.invokeLater(() -> apply(number, in, out, drapes, scene));
    }

    // ------------------------------------------------------------------ Kartenbild auf dem Gelände

    private Draped drape(int number, List<Input> in, List<F3DScene.Part> parts, List<MapRenderer.Item> map, Draped have, double pixel) throws IOException {
        List<Object> key = new ArrayList<>();
        key.add(parts.get(0).place().getFrame());
        for (MapRenderer.Item i : map) {
            key.addAll(Arrays.asList(i.layer(), i.raster(), i.raster().isComplete(), i.colours(), i.opacity()));
        }
        boolean same = have != null && have.key.equals(key);
        Drape base = same ? have.base : null;
        if (base == null) {
            double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            for (F3DScene.Part p : parts) {
                float[] m = p.mesh().getBounds();
                grow(b, m[0], m[1]);
                grow(b, m[3], m[4]);
            }
            base = paint(number, b, Math.max(b[2] - b[0], b[3] - b[1]) / DRAPE_SIZE, DRAPE_SIZE, map, BASE_STROKE);
            if (base == null) {
                return null;
            }
        }
        Drape detail = same ? have.detail : null;
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (Input i : in) {
            for (int k = 0; i.seen != null && k < i.seen.length; k += 2) {
                grow(b, i.seen[k], i.seen[k + 1]);
            }
        }
        if (b[0] < b[2] && b[1] < b[3]) {
            double wanted = Math.max(pixel, Math.max(b[2] - b[0], b[3] - b[1]) * 1.3 / DRAPE_DETAIL);
            boolean enough = detail != null && detail.getRegion().step() <= wanted * 1.3 && detail.getRegion().left() <= b[0] && detail.getRegion().right() >= b[2]
                    && detail.getRegion().top() >= b[3] && detail.getRegion().bottom() <= b[1];
            if (wanted * 1.3 >= base.getRegion().step()) {
                detail = null;
            } else if (!enough) {
                double mx = (b[2] - b[0]) * 0.15;
                double my = (b[3] - b[1]) * 0.15;
                detail = paint(number, new double[] {b[0] - mx, b[1] - my, b[2] + mx, b[3] + my}, wanted, DRAPE_DETAIL, map, Math.max(1, pixel / wanted));
                if (detail == null) {
                    return null;
                }
            }
        }
        return same && base == have.base && detail == have.detail ? have : new Draped(key, base, detail);
    }

    private static void grow(double[] b, double x, double y) {
        b[0] = Math.min(b[0], x);
        b[1] = Math.min(b[1], y);
        b[2] = Math.max(b[2], x);
        b[3] = Math.max(b[3], y);
    }

    /** @param stroke Faktor für die Höhenlinien, damit sie im 3D-Bild so stark sind wie auf der Karte */
    private Drape paint(int number, double[] b, double step, int limit, List<MapRenderer.Item> map, double stroke) throws IOException {
        double s = step > 0 ? step : 1;
        int w = Math.max(2, Math.min(limit, (int) Math.ceil((b[2] - b[0]) / s)));
        int h = Math.max(2, Math.min(limit, (int) Math.ceil((b[3] - b[1]) / s)));
        MapRenderer.Region r = new MapRenderer.Region(b[0], b[3], s, w, h);
        BufferedImage image = MapRenderer.render(r, map, null, stroke, false, MapRenderer.outdated(() -> number != requested));
        return image == null ? null : new Drape(r, image);
    }

    // ------------------------------------------------------------------ Netze

    private void report(Layer layer, Raster raster, Throwable ex) {
        if (layer.getRaster() == raster && unreadable != raster) {
            unreadable = raster; // einmal melden genügt, versucht wird es bei jeder Bewegung wieder
            errors.accept(layer, "Der Ausschnitt ließ sich nicht lesen: " + LayerLoader.reason(ex));
        }
    }

    private static Built build(Input i, SceneFrame f, F3DScene.Heights heights, int budget, boolean skirts) throws IOException {
        Built have = i.have;
        boolean same = have != null && have.raster == i.raster && have.complete == i.complete && have.budget == budget && have.flat == i.flat;
        RasterLocation location = i.raster.getMetadata().getLocation();
        RasterGrid base = same ? have.base : i.flat ? TerrainMeshBuilder.plane(location) : i.raster.overview(budget);
        RasterGrid detail = same ? have.detail : null;
        TerrainDetail.Window window = same ? have.window : null;
        SceneFrame.Placement place = f.place(location);
        if (i.seen != null && !i.flat && !base.isFullResolution()) {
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
        F3DMeshNode mesh = TerrainMeshBuilder.build(i.raster, i.range, place, f.getUnitsPerMetre(), heights, base, detail, skirts && !i.flat, i.flat);
        return new Built(i.raster, i.complete, budget, skirts, i.flat, base, detail, window, i.range, f, heights, mesh);
    }

    private void apply(int number, List<Input> in, List<Built> out, Draped d, F3DScene scene) {
        if (number <= applied || in.stream().anyMatch(i -> i.layer.getRaster() != i.raster) || !active) {
            return;
        }
        applied = number;
        built.keySet().retainAll(stack.getLayers());
        for (int i = 0; i < in.size(); i++) {
            built.put(in.get(i).layer, out.get(i));
        }
        draped = d;
        canvas.setFinestCell(stage.getFinestCell());
        canvas.setScene(scene);
        // Solange geöffnet wird oder inzwischen anderes sichtbar ist oder das Maß vorgibt, folgt noch eine Szene
        boolean loading = stage.isLoading() || scene.getFrame() != stage.getFrame() || !in.stream().map(i -> i.layer).toList().equals(stage.getCarriers());
        if (pending != null && !loading) {
            ViewState v = pending;
            pending = null;
            if (v.whole()) {
                canvas.look(v.yaw(), v.pitch());
                canvas.fitView();
            } else if (stage.getReference() == v.reference()) {
                canvas.restore(v.yaw(), v.pitch(), v.x(), v.y(), v.metres(), v.stepFor(canvas.getWidth()));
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

    @Override
    public void fitWhenShown() {
        fitting = true;
    }

    @Override
    public void restore(ViewState view) {
        pending = view;
    }

    /** Der Benutzer hat den Blick selbst gewählt; was bestellt war, entfällt. */
    public void keepView() {
        fitting = false;
        pending = null;
    }

    /** {@code true}: Die nächste Szene wird ganz gezeigt. */
    public boolean isFitting() { return fitting; }

    /** Der bestellte, aber noch nicht eingenommene Blick, oder {@code null}. */
    public ViewState getPending() { return pending; }

    /** Passt eine Ebene ins Bild ein; liegt sie auf dem Gelände, zählt ihr Umriss. */
    public void zoomTo(Layer layer) {
        F3DScene s = canvas.getScene();
        if (s != null) {
            List<F3DMeshNode> meshes = s.getParts().stream().filter(p -> p.layer() == layer).map(F3DScene.Part::mesh).toList();
            if (!meshes.isEmpty()) {
                canvas.fitTo(meshes);
            }
        }
    }

    /** Rückt eine Stelle des Modells in die Bildmitte und markiert sie. */
    public void show(double x, double y, double metres, double across) {
        F3DScene s = canvas.getScene();
        if (s != null) {
            keepView();
            double ground = Double.isNaN(metres) ? s.groundAt(x, y) : metres;
            canvas.show(x, y, Double.isNaN(ground) ? s.getHeights().zeroMetres() : ground, across);
        }
    }
}
