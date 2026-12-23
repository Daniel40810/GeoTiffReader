package com.dan.studio;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.dan.f3dterrain.F3DTerrainCanvas;
import com.dan.f3dterrain.TerrainSceneBuilder;
import com.dan.geotiff.GeoTiffFile;
import com.dan.layer.Calculation;
import com.dan.layer.Drawing;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.layer.LayerStack;
import com.dan.layer.Prober;
import com.dan.layer.SceneFrame;
import com.dan.layer.Sketch;
import com.dan.layer.Stage;
import com.dan.layer.Stage.ViewState;
import com.dan.layer.Style;
import com.dan.map.Decoration;
import com.dan.map.MapCanvas;
import com.dan.raster.Analysis;
import com.dan.raster.Crop;
import com.dan.raster.Raster;
import com.dan.raster.RasterLocation;
import com.dan.raster.Resampling;
import com.dan.raster.Step;

/**
 * Das Programm ohne sein Fenster: Ebenen, 3D-Ansicht, Projekt und was der
 * Benutzer damit tun kann. Benutzt im Oberflächen-Thread.
 */
public final class Studio {

    public enum Tone { INFO, SUCCESS, ERROR }

    /** Nimmt Meldungen an den Benutzer entgegen. */
    public interface Messages {
        void show(String text, Tone tone);
    }

    final StudioSettings settings;
    final LayerStack layers = new LayerStack();
    final LayerLoader loader = new LayerLoader(layers);
    /** Der Zugang zu Oracle; Passwörter nur für diesen Lauf. */
    final OracleLink oracle;
    final Stage stage = new Stage(layers);
    final Prober prober = new Prober(stage);
    final MapCanvas map = new MapCanvas(stage);
    final F3DTerrainCanvas canvas = new F3DTerrainCanvas();
    final TerrainSceneBuilder scene = new TerrainSceneBuilder(stage, canvas);
    /** Die Messung, die in beiden Ansichten zu sehen ist. */
    final Drawing drawing = new Drawing();

    private Messages messages = (t, o) -> { };

    /** Eine Meldung an den Benutzer. */
    void tell(String text, Tone tone) {
        messages.show(text, tone);
    }
    private Runnable projectListener = () -> { };
    private Runnable toolListener = () -> { };
    private File projectFile;
    private String savedContent = "";
    /** Beim Öffnen eines Projekts bestimmt die Datei, was zu sehen ist. */
    private boolean restoring;
    private ViewPane.Mode mode = ViewPane.Mode.BOTH;
    /** Die Ansichten gleichen sich ab, sobald beide dasselbe zeigen; {@code null}: Das tun sie schon. */
    private Runnable catchUp;
    /** Ebenen, die verschwinden, sobald die zu sehen ist, die aus ihnen entstand. */
    private final Map<Layer, Layer> replaced = new IdentityHashMap<>();

    public Studio(StudioSettings settings) {
        this.settings = settings;
        oracle = new OracleLink(settings, () -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow());
        loader.setConnector(oracle);
        oracle.onConnected(() -> {
            loader.databaseChanged();
            say("Mit Oracle verbunden: " + oracle.active().describe() + "; die Paletten aus COLOR_ADMIN stehen jetzt zur Wahl", Tone.INFO);
        });
        loader.setErrorListener((layer, reason) -> messages.show("„" + layer + "“: " + reason, Tone.ERROR));
        scene.setErrorListener((layer, reason) -> messages.show("„" + layer + "“: " + reason, Tone.ERROR));
        map.setErrorListener((layer, reason) -> messages.show("„" + layer + "“: " + reason, Tone.ERROR));
        loader.setDefaultPalette(settings.getPalette());
        loader.setOpenedListener(layer -> {
            if (!restoring && layer.isVisible()) {
                makeRoom(layer, false);
            }
            Layer before = replaced.remove(layer);
            if (before != null && before.isVisible() && layers.getLayers().contains(before)) {
                stage.keepView();
                if (mode.hasMap() ? map.isFitted() : canvas.isFitted()) {
                    stage.fitWhenShown(); // war alles im Bild, soll auch das Neue es füllen
                }
                layers.setVisible(before, false);
            }
            say("„" + layer + "“ " + (layer.isDerived() ? "gerechnet: " : "geöffnet: ") + LayerPanel.describe(layer)
                    + (before == null ? "" : "; „" + before + "“ ist jetzt ausgeblendet"), Tone.INFO);
        });
        String empty = "Noch nichts geöffnet\nRaster oder Projekt hierher ziehen\noder mit Strg+O eine Datei öffnen";
        canvas.setEmptyText(empty);
        map.setEmptyText(empty);
        link();
    }

    // ------------------------------------------------------------------ Zwei Ansichten, ein Blick

    /** Wer eine Ansicht bewegt, bewegt die andere mit; der Mauszeiger ist in beiden zu sehen. */
    private void link() {
        map.setProber(prober);
        scene.setProber(prober);
        map.setDrawing(drawing);
        canvas.setDrawing(drawing);
        layers.addListener((layer, change) -> {
            if (change == LayerStack.Change.LIST && layers.isEmpty()) {
                drawing.clear();
            }
        });
        map.setMoveListener(() -> {
            if (!map.isFitted()) {
                scene.keepView();
            }
            follow(this::mapLeads);
        });
        canvas.setMoveListener(byUser -> {
            if (byUser) {
                scene.keepView();
                if (mode.hasMap()) {
                    map.keepView();
                }
            }
            // Auch ein eben noch gezeichnetes Bild meldet sich; was der Benutzer inzwischen auf der Karte tat, geht vor
            if ((byUser || catchUp == null) && scene.getPending() == null && !scene.isFitting()) { // sonst bekommt das 3D-Bild gleich einen anderen Blick
                follow(this::terrainLeads);
            }
        });
        scene.setSceneListener(() -> {
            if (scene.getPending() == null && !scene.isFitting()) {
                if (catchUp != null) {
                    follow(catchUp);
                } else if (isInStep() && canvas.isFitted()) {
                    mapLeads(); // neu eingepasst, obwohl die Karte längst einen Ausschnitt zeigt
                }
            }
            if (showsTerrain() && map.hasMarker() && !canvas.hasMarker()) {
                canvas.setMarker(map.getMarker()[0], map.getMarker()[1]);
            }
        });
        map.setFitAction(this::fitAll);
        canvas.setFitAction(this::fitAll);
        map.setDecorator((g, size) -> decorate(g, size, map.getMetresPerPixel(), map.getCentre(), 0, 0, true));
        canvas.setDecorator((g, size) -> decorate(g, canvas.isShowOverlay() && size.width < 800 ? new Dimension(size.width, size.height - 26) : size, canvas.getMetresPerPixel(), canvas.getCentre(), canvas.getViewMatrix().getYawDegrees(),
                canvas.getViewMatrix().getPitchDegrees(), mode != ViewPane.Mode.BOTH));
    }

    /**
     * Legende, Maßstab und Nordpfeil; stehen beide Ansichten nebeneinander, genügt die Legende auf der Karte.
     *
     * @param centre Mitte der Ansicht im Modell; dort zeigt der Pfeil nach geografisch Nord
     */
    private void decorate(Graphics2D g, Dimension size, double metresPerPixel, double[] centre, double yaw, double pitch, boolean legend) {
        if (stage.getFrame() == null) {
            return;
        }
        boolean metric = stage.getFrame().getReference().isMetric();
        if (settings.isShown(StudioSettings.Extra.SCALE)) {
            Decoration.scaleBar(g, size, metresPerPixel, metric, Look.font(12f));
        }
        if (settings.isShown(StudioSettings.Extra.NORTH) && metric) {
            Decoration.north(g, size, yaw - stage.getFrame().northAngle(centre[0], centre[1]), pitch, Look.font(12f));
        }
        if (legend && settings.isShown(StudioSettings.Extra.LEGEND)) {
            Decoration.legend(g, size, stage, Look.font(12f));
        }
    }

    /** {@code true}: Beide Ansichten sind zu sehen und rechnen im selben Maß. */
    private void follow(Runnable leader) {
        catchUp = null;
        if (isInStep()) {
            leader.run();
        } else if (mode == ViewPane.Mode.BOTH) {
            catchUp = leader; // das 3D-Bild entsteht noch
        }
    }

    private void mapLeads() {
        if (!map.isFitted()) {
            double[] c = map.getCentre();
            canvas.look(c[0], c[1], map.getMetresPerPixel());
        }
    }

    private void terrainLeads() {
        if (!canvas.isFitted()) {
            double[] c = canvas.getCentre();
            map.look(c[0], c[1], canvas.getMetresPerPixel());
        }
    }

    private boolean isInStep() {
        return mode == ViewPane.Mode.BOTH && showsTerrain();
    }

    /** {@code true}: Die 3D-Szene hat dasselbe Maß wie die Karte. */
    private boolean showsTerrain() {
        return canvas.getScene() != null && canvas.getScene().getFrame() == stage.getFrame();
    }

    ViewPane.Mode getMode() { return mode; }

    /** Schaltet Ansichten zu und ab; die neue übernimmt den Blick der bisherigen. */
    void setMode(ViewPane.Mode next) {
        if (next == mode) {
            return;
        }
        ViewPane.Mode before = mode;
        ViewState v = getView();
        mode = next;
        scene.setActive(next.hasTerrain());
        if (next.hasTerrain() && !before.hasTerrain()) {
            canvas.clearMarker();
            scene.restore(v);
            if (v == null) {
                scene.fitWhenShown();
            }
        }
        if (next.hasMap() && !before.hasMap()) {
            map.setMarker(canvas.getMarker());
            map.restore(v);
            if (v == null) {
                map.fitWhenShown();
            }
        }
        if (next.hasMap()) {
            javax.swing.SwingUtilities.invokeLater(map::changed); // erst dann hat die Karte ihre Größe
        }
    }

    void repaintViews() {
        map.repaint();
        canvas.repaint();
    }

    /** Passt alles ein, in beiden Ansichten. */
    void fitAll() {
        if (mode.hasMap()) {
            map.fitView();
        }
        if (mode.hasTerrain()) {
            canvas.fitView();
            if (!scene.isUpToDate()) {
                scene.fitWhenShown();
            }
        }
    }

    /** Beide Ansichten bewegen sich gemeinsam; es genügt, eine davon zu bedienen. */
    void zoomIn() {
        if (mode.hasMap()) {
            map.zoomIn();
        } else {
            canvas.zoomIn();
        }
    }

    void zoomOut() {
        if (mode.hasMap()) {
            map.zoomOut();
        } else {
            canvas.zoomOut();
        }
    }

    /** Rückt den Ausschnitt um einen Schritt. */
    void arrow(int x, int y) {
        if (mode.hasMap()) {
            map.arrow(x, y);
        } else {
            canvas.arrow(true, x, y);
        }
    }

    void zoomTo(Layer l) {
        if (mode.hasMap()) {
            map.zoomTo(l);
        }
        if (mode.hasTerrain()) {
            scene.zoomTo(l);
        }
    }

    /** Der jetzige Blick, oder {@code null}, wenn nichts zu sehen ist. */
    ViewState getView() {
        ViewState ordered = mode.hasMap() ? map.getPending() : scene.getPending();
        if (ordered != null) {
            return ordered; // es wird noch geöffnet
        }
        SceneFrame f = stage.getFrame();
        if (f == null || stage.getReference() == null) {
            return null;
        }
        float yaw = canvas.getViewMatrix().getYawDegrees();
        float pitch = canvas.getViewMatrix().getPitchDegrees();
        boolean terrain = mode.hasTerrain() && canvas.getScene() != null && canvas.getScene().getFrame() == f;
        double[] at = terrain ? canvas.getCentre() : map.getCentre();
        double[] p = f.toMap(at[0], at[1]);
        double step = terrain ? canvas.getMetresPerPixel() : map.getMetresPerPixel();
        return new ViewState(stage.getReference(), yaw, pitch, p[0], p[1], terrain ? canvas.getTargetMetres() : Double.NaN, step * (terrain ? canvas : map).getWidth(), step, stage.getExaggeration(),
                mode.hasMap() ? map.isFitted() : canvas.isFitted() || scene.isFitting());
    }

    /**
     * Zeigt eine Koordinate aus dem System der Ebene in der Bildmitte und markiert sie.
     *
     * @return {@code false}, wenn die Ebene nicht im Bild ist oder die Stelle außerhalb liegt
     */
    boolean show(Layer layer, double x, double y) {
        SceneFrame f = stage.getFrame();
        if (f == null || !layers.getVisible().contains(layer)) {
            return false;
        }
        Raster r = layer.getRaster();
        RasterLocation place = r.getMetadata().getLocation();
        double[] cell = place.toCell(x, y);
        if (!(cell[0] >= 0 && cell[1] >= 0 && cell[0] < place.getWidth() && cell[1] < place.getHeight())) {
            return false;
        }
        double[] at = new double[2];
        f.place(place).model(cell[0], cell[1], at);
        double across = 400 * Math.max(place.getCellWidth(), place.getCellHeight());
        clearMarker();
        if (mode.hasMap()) {
            map.show(at[0], at[1], across); // das 3D-Bild folgt ihr
            if (isInStep()) {
                canvas.setMarker(at[0], at[1]);
            }
        } else {
            java.util.concurrent.CompletableFuture.supplyAsync(() -> layer.isRelief()
                    ? r.getElevation((int) cell[0], (int) cell[1]) * ElevationClipRange.metresPerValue(r.getMetadata()) : Double.NaN)
                    .thenAccept(m -> javax.swing.SwingUtilities.invokeLater(() -> scene.show(at[0], at[1], m, across)));
        }
        return true;
    }

    void clearMarker() {
        map.clearMarker();
        canvas.clearMarker();
    }

    boolean hasMarker() {
        return map.hasMarker() || canvas.hasMarker();
    }

    public void setMessages(Messages m) {
        messages = m;
    }

    /** Wird gerufen, wenn sich ändert, welches Werkzeug an ist. */
    void setToolListener(Runnable l) {
        toolListener = l;
    }

    void repaintTools() {
        toolListener.run();
    }

    /** Wird gerufen, wenn Projekt oder Liste der letzten Dateien wechseln. */
    void setProjectListener(Runnable l) {
        projectListener = l;
    }

    void say(String text, Tone tone) {
        messages.show(text, tone);
    }

    // ------------------------------------------------------------------ Öffnen

    static boolean isProject(File f) {
        return f.getName().toLowerCase(Locale.ROOT).endsWith("." + Project.EXTENSION);
    }

    /** {@code true}: Die Endung verspricht ein Raster oder ein Projekt. */
    static boolean isSupported(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return f.isFile() && (isProject(f) || GeoTiffFile.EXTENSIONS.stream().anyMatch(e -> n.endsWith("." + e)));
    }

    /** Öffnet Raster als neue Ebenen; ist ein Projekt dabei, nur dieses. Was schon offen ist, wird ausgewählt. */
    public void open(List<File> files) {
        for (File f : files) {
            if (isProject(f)) {
                openProject(f);
                return;
            }
        }
        for (File f : files) {
            Layer.Source source = Layer.Source.of(f);
            Layer known = layers.getLayers().stream().filter(l -> l.getSource().equals(source) && !l.isDerived()).findFirst().orElse(null);
            if (known != null) {
                layers.setActive(known);
                setVisible(known, true);
                continue;
            }
            add(new Layer(source, 0, null, null));
            settings.addRecent(f);
            settings.setLastFolder(f.getAbsoluteFile().getParentFile());
        }
        projectListener.run();
    }

    void openSample() {
        add(new Layer(Layer.Source.bundled(), 0, null, null));
    }

    /** Legt ein GeoRaster als Ebene an; geöffnet wird im Hintergrund. */
    void openOracle(com.dan.georaster.GeoRasterKey key) {
        add(new Layer(Layer.Source.oracle(key), 0, null, null));
    }

    private void add(Layer layer) {
        restoring = false;
        layers.add(layer, 0);
        layers.setActive(layer);
        stage.fitWhenShown();
        loader.load(layer);
    }

    // ------------------------------------------------------------------ Sichtbarkeit

    /** Blendet aus, was mit dieser Ebene nicht in eine Szene passt. */
    private void makeRoom(Layer layer, boolean explain) {
        for (Layer o : layers.getVisible()) {
            String why = o == layer ? null : SceneFrame.conflict(layer, o);
            if (why != null) {
                layers.setVisible(o, false);
                if (explain) {
                    say("„" + o + "“ ist jetzt ausgeblendet, weil " + why, Tone.INFO);
                }
            }
        }
    }

    void setVisible(Layer layer, boolean visible) {
        if (visible && layer.isReady()) {
            makeRoom(layer, true);
        }
        layers.setVisible(layer, visible);
    }

    void showOnly(Layer layer) {
        layers.setVisible(layer, true);
        for (Layer o : List.copyOf(layers.getLayers())) {
            if (o != layer) {
                layers.setVisible(o, false);
            }
        }
    }

    /** Zeigt alle Ebenen, die zur ausgewählten passen. */
    void showAll() {
        Layer a = layers.getActive();
        if (a == null) {
            return;
        }
        setVisible(a, true);
        int left = 0;
        for (Layer o : layers.getLayers()) {
            if (o != a && o.isReady() && a.isReady()) {
                if (SceneFrame.conflict(a, o) == null) {
                    layers.setVisible(o, true);
                } else {
                    left++;
                }
            }
        }
        if (left > 0) {
            say((left == 1 ? "Eine Ebene bleibt" : left + " Ebenen bleiben") + " ausgeblendet, weil sie nicht zu „" + a + "“ passen", Tone.INFO);
        }
    }

    // ------------------------------------------------------------------ Ebenen

    void duplicate(Layer l) {
        Layer copy = new Layer(l.getSource(), l.getBand(), l.getPaletteName(), l.getStyle(), l.getSteps());
        restoring = false;
        layers.add(copy, layers.getLayers().indexOf(l));
        layers.rename(copy, copyName(l.getName()));
        layers.setVisible(copy, l.isVisible());
        layers.setActive(copy);
        loader.load(copy);
    }

    /** {@code true}: Aus dieser Ebene lässt sich etwas rechnen; Farbbilder und Farbnummern sind keine Messwerte. */
    static boolean canAnalyse(Layer l) {
        return l != null && l.isReady() && l.getPicture() == null && l.getRaster().getMetadata().getAppearance().colourTable() == null;
    }

    /**
     * Legt das Ergebnis einer Auswertung als eigene Ebene über die ausgewählte. Ist die selbst schon eine Auswertung, gelten
     * die Höhen, aus denen sie stammt.
     */
    void analyse(Analysis.Kind kind) {
        Layer from = layers.getActive();
        Analysis a = Analysis.of(kind).withLight(Math.round(stage.getAzimuth()), Math.round(stage.getAltitude()));
        if (from.getAnalysis() == null && !from.hasScale()) {
            say(from.getRaster().getMetadata().getLocation().isMetric() ? "Die Werte von „" + from + "“ sind vermutlich keine Höhen; gerechnet wird, als wären es Meter"
                    : "„" + from + "“ nennt keine Lage; gerechnet wird, als wäre jede Zelle 1 × 1 m groß", Tone.INFO);
        }
        place(new Layer(from.getSource(), from.getBand(), null, null, join(heights(from), a)), from);
    }

    /** Der Rechenweg ohne Auswertung, also bis zu den Höhen, aus denen sie entstand. */
    private static List<Step> heights(Layer l) {
        return l.getSteps().stream().filter(s -> !(s instanceof Analysis)).toList();
    }

    private static List<Step> join(List<Step> steps, Step last) {
        List<Step> out = new ArrayList<>(steps);
        out.add(last);
        return out;
    }

    /** Legt Höhenlinien der ausgewählten Ebene als eigene Ebene darüber. */
    void contours() {
        Layer from = layers.getActive();
        String palette = from.getAnalysis() == null ? from.getPaletteName() : null;
        Layer made = new Layer(from.getSource(), from.getBand(), palette, Style.PLAIN.withMode(Style.Mode.LINES), heights(from));
        place(made, from);
        layers.rename(made, "Höhenlinien · " + from.getSource().title());
    }

    /** Fügt eine Ebene über einer anderen ein, ohne den Blick zu ändern. */
    private void place(Layer made, Layer above) {
        restoring = false;
        layers.add(made, layers.getLayers().indexOf(above));
        layers.setActive(made);
        loader.load(made);
    }

    /** „Harz“ wird zu „Harz (2)“, das wieder zu „Harz (3)“. */
    private String copyName(String name) {
        String plain = name.replaceFirst(" \\(\\d+\\)$", "");
        for (int i = 2;; i++) {
            String next = plain + " (" + i + ")";
            if (layers.getLayers().stream().noneMatch(o -> o.getName().equals(next))) {
                return next;
            }
        }
    }

    // ------------------------------------------------------------------ Messen und zuschneiden

    /**
     * Beginnt eine Messung.
     *
     * @param then läuft, sobald sie fertig ist, oder {@code null}
     */
    void measure(Sketch.Kind kind, Runnable then) {
        drawing.start(kind, then);
        say(switch (kind) {
            case LINE -> "Strecke: Punkte anklicken; Doppelklick oder Eingabe schließt ab, Esc bricht ab";
            case AREA -> "Fläche: Ecken anklicken; Doppelklick oder Eingabe schließt ab, Esc bricht ab";
            case BOX -> "Rechteck: aufziehen oder zwei gegenüberliegende Ecken anklicken; Esc bricht ab";
        }, Tone.INFO);
    }

    /** Die fertige Messung, wenn sie eine Strecke oder eine Fläche ist, wie verlangt, sonst {@code null}. */
    Sketch finished(boolean closed) {
        Sketch s = drawing.isActive() ? null : drawing.getSketch();
        return s != null && s.isMeasurable() && s.isClosed() == closed ? s : null;
    }

    /** Schneidet die ausgewählte Ebene auf die gezeichnete Fläche zu; gibt es keine, wird zuerst ein Rechteck aufgezogen. */
    void crop() {
        Sketch s = finished(true);
        if (s == null) {
            measure(Sketch.Kind.BOX, () -> {
                cut(drawing.getSketch());
                drawing.clear();
            });
        } else {
            cut(s);
        }
    }

    private void cut(Sketch s) {
        Layer from = layers.getActive();
        if (from == null || !from.isReady()) {
            return;
        }
        RasterLocation place = from.getRaster().getMetadata().getLocation();
        try {
            Crop c = s.crop(place);
            c.check(place);
            replace(from, join(from.getSteps(), c));
        } catch (IllegalArgumentException ex) {
            say("„" + from + "“ ließ sich nicht zuschneiden: " + ex.getMessage(), Tone.ERROR);
        }
    }

    /** Bringt die ausgewählte Ebene auf ein anderes Gitter. */
    void resample(Layer from, Resampling r) {
        replace(from, join(from.getSteps(), r));
    }

    /** Legt eine Ebene an, die denselben Inhalt zeigt, aber anders gerechnet; die alte weicht, sobald die neue da ist. */
    private void replace(Layer from, List<Step> steps) {
        Layer made = new Layer(from.getSource(), from.getBand(), from.getPaletteName(), from.getChosenStyle(), steps);
        if (from.isVisible()) {
            replaced.put(made, from);
        }
        place(made, from);
    }

    /** Legt das Ergebnis einer Formel als Ebene über die ausgewählte. */
    void calculate(Calculation c) {
        Layer above = layers.getActive();
        restoring = false;
        Layer made = new Layer(Layer.Source.of(c), 0, null, null);
        layers.add(made, above == null ? 0 : layers.getLayers().indexOf(above));
        layers.setActive(made);
        loader.load(made);
    }

    void stepBand(Layer l, int step) {
        int n = l.getRaster().getMetadata().getBandCount();
        loader.setBand(l, Math.floorMod(l.getBand() + step, n));
    }

    /** Wählt die Ebene darüber oder darunter. */
    void stepActive(int step) {
        int i = layers.getLayers().indexOf(layers.getActive()) + step;
        if (i >= 0 && i < layers.size()) {
            layers.setActive(layers.getLayers().get(i));
        }
    }

    // ------------------------------------------------------------------ Projekt

    File getProjectFile() { return projectFile; }

    String getProjectName() {
        if (projectFile == null) {
            return "";
        }
        String n = projectFile.getName();
        return n.substring(0, n.length() - Project.EXTENSION.length() - 1);
    }

    /** {@code true}: Ein gespeichertes Projekt hat sich seither geändert. */
    boolean isModified() {
        return projectFile != null && !snapshot().content().equals(savedContent);
    }

    Project snapshot() {
        List<Project.Entry> entries = new ArrayList<>();
        for (Layer l : layers.getLayers()) {
            entries.add(new Project.Entry(l.getSource(), l.getBand(), l.getPaletteName() == null ? "" : l.getPaletteName(), l.getName(), l.isVisible(), l.getChosenStyle(), l.getSteps()));
        }
        ViewState v = getView();
        Project.View view = v == null ? null : new Project.View(layers.getLayers().indexOf(v.reference()), v.yaw(), v.pitch(), v.x(), v.y(), v.metres(),
                v.across(), v.exaggeration(), v.whole());
        Project.Light light = new Project.Light(stage.isLight(), Math.round(stage.getAzimuth()), Math.round(stage.getAltitude()), stage.isCommonRange());
        return new Project(entries, layers.getLayers().indexOf(layers.getActive()), view, light);
    }

    void restore(Project p) {
        layers.clear();
        replaced.clear();
        drawing.clear();
        restoring = true;
        setLight(p.light());
        List<Layer> made = new ArrayList<>();
        for (Project.Entry e : p.layers()) {
            Layer l = new Layer(e.source(), e.band(), e.palette().isBlank() ? null : e.palette(), e.style(), e.steps());
            made.add(l);
            layers.add(l, layers.size());
            layers.rename(l, e.name());
            layers.setVisible(l, e.visible());
        }
        if (p.active() >= 0 && p.active() < made.size()) {
            layers.setActive(made.get(p.active()));
        }
        Project.View v = p.view();
        stage.restore(v == null || v.reference() < 0 || v.reference() >= made.size() ? null
                : new ViewState(made.get(v.reference()), v.yaw(), v.pitch(), v.x(), v.y(), v.metres(), v.across(), 0, v.exaggeration(), v.whole()));
        catchUp = this::terrainLeads;
        made.forEach(loader::load);
    }

    void setLight(Project.Light light) {
        stage.setLight(light.hillshade(), light.azimuth(), light.altitude());
        stage.setCommonRange(light.commonRange());
        projectListener.run();
    }

    void newProject() {
        restore(Project.empty());
        setProject(null);
    }

    boolean openProject(File f) {
        try {
            Project p = Project.read(f.toPath());
            restore(p);
            setProject(f);
            return true;
        } catch (IOException | InvalidPathException ex) {
            say("„" + f.getName() + "“ ließ sich nicht öffnen: " + LayerLoader.reason(ex), Tone.ERROR);
            return false;
        }
    }

    boolean saveProject(File f) {
        try {
            snapshot().write(f.toPath());
            setProject(f);
            say("Projekt gespeichert: " + f.getName(), Tone.SUCCESS);
            return true;
        } catch (IOException | InvalidPathException ex) {
            say("Das Projekt ließ sich nicht speichern: " + LayerLoader.reason(ex), Tone.ERROR);
            return false;
        }
    }

    private void setProject(File f) {
        projectFile = f == null ? null : f.getAbsoluteFile();
        savedContent = snapshot().content();
        if (f != null) {
            settings.addRecent(f);
            settings.setLastFolder(projectFile.getParentFile());
        }
        projectListener.run();
    }

    // ------------------------------------------------------------------ Start und Ende

    /** Zeigt, was beim Start gewünscht ist; Dateien vom Aufruf gehen vor. */
    void start(List<File> files) {
        if (!files.isEmpty()) {
            open(files);
            return;
        }
        File session = settings.getSessionFile();
        switch (settings.getStart()) {
            case SESSION -> {
                if (!session.isFile()) {
                    openSample();
                    return;
                }
                String last = settings.raw().text("projekt", "");
                if (!last.isEmpty() && new File(last).isFile() && openProject(new File(last))) {
                    return;
                }
                try {
                    restore(Project.read(session.toPath()));
                } catch (IOException ex) {
                    openSample();
                }
            }
            case SAMPLE -> openSample();
            case EMPTY -> { }
        }
    }

    /** Merkt sich die Ebenen für den nächsten Start. */
    void rememberSession() {
        settings.raw().setze("projekt", projectFile == null ? null : projectFile.getPath());
        try {
            snapshot().write(settings.getSessionFile().toPath());
        } catch (IOException ex) {
            System.err.println("Sitzung nicht gespeichert: " + ex.getMessage());
        }
    }
}
