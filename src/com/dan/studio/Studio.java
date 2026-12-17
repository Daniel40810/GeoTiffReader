package com.dan.studio;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.dan.f3dterrain.F3DTerrainCanvas;
import com.dan.f3dterrain.SceneFrame;
import com.dan.f3dterrain.TerrainSceneBuilder;
import com.dan.geotiff.GeoTiffFile;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.layer.LayerStack;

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
    final F3DTerrainCanvas canvas = new F3DTerrainCanvas();
    final TerrainSceneBuilder scene = new TerrainSceneBuilder(layers, canvas);

    private Messages messages = (t, o) -> { };
    private Runnable projectListener = () -> { };
    private File projectFile;
    private String savedContent = "";
    /** Beim Öffnen eines Projekts bestimmt die Datei, was zu sehen ist. */
    private boolean restoring;

    public Studio(StudioSettings settings) {
        this.settings = settings;
        loader.setErrorListener((layer, reason) -> messages.show("„" + layer + "“: " + reason, Tone.ERROR));
        scene.setErrorListener((layer, reason) -> messages.show("„" + layer + "“: " + reason, Tone.ERROR));
        loader.setOpenedListener(layer -> {
            if (!restoring && layer.isVisible()) {
                makeRoom(layer, false);
            }
            say("„" + layer + "“ geöffnet: " + LayerPanel.describe(layer), Tone.INFO);
        });
        canvas.setEmptyText("Noch nichts geöffnet\nRaster oder Projekt hierher ziehen\noder mit Strg+O eine Datei öffnen");
    }

    public void setMessages(Messages m) {
        messages = m;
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
            Layer known = layers.getLayers().stream().filter(l -> l.getSource().equals(source)).findFirst().orElse(null);
            if (known != null) {
                layers.setActive(known);
                setVisible(known, true);
                continue;
            }
            add(new Layer(source, 0, settings.getPalette()));
            settings.addRecent(f);
            settings.setLastFolder(f.getAbsoluteFile().getParentFile());
        }
        projectListener.run();
    }

    void openSample() {
        add(new Layer(Layer.Source.bundled(), 0, settings.getPalette()));
    }

    void openOracle(String rid) {
        add(new Layer(Layer.Source.oracle(rid), 0, settings.getPalette()));
    }

    private void add(Layer layer) {
        restoring = false;
        layers.add(layer, 0);
        layers.setActive(layer);
        scene.fitWhenShown();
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
        Layer copy = new Layer(l.getSource(), l.getBand(), l.getPaletteName());
        restoring = false;
        layers.add(copy, layers.getLayers().indexOf(l));
        layers.rename(copy, copyName(l.getName()));
        layers.setVisible(copy, l.isVisible());
        layers.setActive(copy);
        loader.load(copy);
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
            entries.add(new Project.Entry(l.getSource(), l.getBand(), l.getPaletteName(), l.getName(), l.isVisible()));
        }
        TerrainSceneBuilder.ViewState v = scene.getView();
        Project.View view = v == null ? null : new Project.View(layers.getLayers().indexOf(v.reference()), v.yaw(), v.pitch(), v.x(), v.y(), v.metres(),
                v.across(), v.exaggeration());
        var r = canvas.getRenderer();
        Project.Light light = new Project.Light(r.isHillshadeEnabled(), Math.round(r.getHillshadeAzimuth()), Math.round(r.getHillshadeAltitude()), scene.isCommonRange());
        return new Project(entries, layers.getLayers().indexOf(layers.getActive()), view, light);
    }

    void restore(Project p) {
        layers.clear();
        restoring = true;
        setLight(p.light());
        List<Layer> made = new ArrayList<>();
        for (Project.Entry e : p.layers()) {
            Layer l = new Layer(e.source(), e.band(), e.palette().isBlank() ? settings.getPalette() : e.palette());
            made.add(l);
            layers.add(l, layers.size());
            layers.rename(l, e.name());
            layers.setVisible(l, e.visible());
        }
        if (p.active() >= 0 && p.active() < made.size()) {
            layers.setActive(made.get(p.active()));
        }
        scene.fitWhenShown();
        Project.View v = p.view();
        scene.setView(v == null || v.reference() < 0 || v.reference() >= made.size() ? null
                : new TerrainSceneBuilder.ViewState(made.get(v.reference()), v.yaw(), v.pitch(), v.x(), v.y(), v.metres(), v.across(), v.exaggeration()));
        made.forEach(loader::load);
    }

    void setLight(Project.Light light) {
        canvas.getRenderer().setHillshadeEnabled(light.hillshade());
        canvas.getRenderer().setHillshadeAzimuth(light.azimuth());
        canvas.getRenderer().setHillshadeAltitude(light.altitude());
        scene.setCommonRange(light.commonRange());
        canvas.markDirty();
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
