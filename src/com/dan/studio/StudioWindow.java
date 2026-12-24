package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingWorker;

import com.dan.ffilechooser.FFileFilter;
import com.dan.fframe.FFrame;
import com.dan.ficons.FIconComponent;
import com.dan.ficons.FIconType;
import com.dan.foptionpane.FOptionPane;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.layer.LayerStack;
import com.dan.layer.Prober.Probe;
import com.dan.layer.Sketch;
import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.Einstellungen;
import com.dan.steuerhaus.thema.Faerber;
import com.dan.steuerhaus.thema.Thema;
import com.dan.steuerhaus.ui.Abschnitt;
import com.dan.steuerhaus.ui.Befehlspalette;
import com.dan.steuerhaus.ui.Dock;
import com.dan.steuerhaus.ui.Hinweis;
import com.dan.steuerhaus.ui.Menueleiste;

/**
 * Das Hauptfenster: Menü, Symbole, links die Ebenen, rechts die Darstellung,
 * unten Meldungen und Statuszeile. Menü, Befehlspalette, Andockbereiche und
 * Themen kommen aus dem Kern des Steuerhauses.
 */
public final class StudioWindow {

    static final String APP_NAME = "GeoTIFF Studio";

    final Studio studio;
    final FFrame frame = new FFrame(APP_NAME);
    final Dock left = new Dock(Dock.Seite.LINKS, "links", "Ebenen auf- oder zuklappen (F4) · ziehen: Breite", 300, 230, 560);
    final Dock right = new Dock(Dock.Seite.RECHTS, "rechts", "Darstellung auf- oder zuklappen (F2) · ziehen: Breite", 250, 210, 460);
    final Dock bottom = new Dock(Dock.Seite.UNTEN, "unten", "Meldungen auf- oder zuklappen (F3) · ziehen: Höhe", 130, 80, 400);
    final LayerPanel layerPanel;
    final LayerSettings layerSettings;
    final DisplayPanel display;
    final OracleActions oracle;

    private final ViewPane views;
    private final StatusBar status = new StatusBar();
    private final MessagePanel log = new MessagePanel();
    private final FileDrop drop;
    private final JPanel north = new JPanel(new BorderLayout());
    private final JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 3));
    private final Dock[] docks = {left, right, bottom};
    private final Shortcuts shortcuts;
    private Befehle commands;
    private Menueleiste menu;
    private Befehlspalette palette;
    private boolean pure;
    private boolean closing;

    public StudioWindow(Studio studio) {
        this.studio = studio;
        shortcuts = new Shortcuts(frame, c -> c == studio.map || c == studio.canvas);
        Einstellungen raw = studio.settings.raw();
        Thema.zu(raw.text("thema", "")).anwenden();
        Dialogs.useSettings(studio.settings);
        applyGdalFolder();
        frame.setLogoType(FIconType.GEO);
        frame.setIconImages(AppIcon.images());
        frame.setPreferredFrameSize(new Dimension(Math.max(900, raw.ganz("fenster.breite", 1280)), Math.max(600, raw.ganz("fenster.hoehe", 820))));

        views = new ViewPane(studio.map, studio.canvas);
        views.setShare(raw.zahl("ansicht.karte", 0.5));
        studio.setMode(studio.settings.getMode());
        views.setMode(studio.settings.getMode());
        drop = new FileDrop(studio, this::open);
        layerPanel = new LayerPanel(studio, () -> commands, drop);
        layerSettings = new LayerSettings(studio);
        display = new DisplayPanel(studio);
        oracle = new OracleActions(frame, studio);
        left.abschnitt(new Abschnitt("ebenen", "Ebenen", layerPanel));
        left.abschnitt(new Abschnitt("ebene", "Ausgewählte Ebene", layerSettings));
        right.abschnitt(new Abschnitt("messen", "Messen", new MeasurePanel(studio, () -> commands)));
        right.abschnitt(new Abschnitt("ueberhoehung", "Überhöhung", display.heights));
        right.abschnitt(new Abschnitt("licht", "Licht", display.light));
        right.abschnitt(new Abschnitt("farbskala", "Farbskala", display.colours));
        right.abschnitt(new Abschnitt("einblenden", "Einblenden", display.extras));
        bottom.inhalt(log, BorderLayout.CENTER);
        for (Dock d : docks) {
            d.setzeMass(raw.ganz("dock." + d.kennung + ".mass", d.mass()));
            d.zeige(raw.wahr("dock." + d.kennung + ".offen", d != bottom));
            for (Abschnitt a : d.abschnitte()) {
                a.zeige(raw.wahr("abschnitt." + a.kennung + ".offen", true));
            }
            d.geaendert = () -> frame.getComponentPane().revalidate();
        }

        for (StudioIcon[] group : new StudioIcon[][] {{StudioIcon.OPEN, StudioIcon.PROJECT, StudioIcon.PICTURE, StudioIcon.EXPORT, StudioIcon.SHEET},
            {StudioIcon.MAP, StudioIcon.OBLIQUE, StudioIcon.BOTH}, {StudioIcon.FIT, StudioIcon.TOP}, {StudioIcon.SLOPE, StudioIcon.CONTOURS, StudioIcon.HISTOGRAM},
            {StudioIcon.RULER, StudioIcon.AREA, StudioIcon.PROFILE, StudioIcon.CROP, StudioIcon.GRID, StudioIcon.CALCULATOR}, {StudioIcon.COORDINATES, StudioIcon.INFO},
            {StudioIcon.COMMANDS}}) {
            if (toolbar.getComponentCount() > 0) {
                toolbar.add(new Divider());
            }
            for (StudioIcon i : group) {
                toolbar.add(new CommandButton(i, switch (i) {
                    case OPEN -> "file.open";
                    case PROJECT -> "project.save";
                    case PICTURE -> "image.save";
                    case EXPORT -> "export.geotiff";
                    case SHEET -> "export.sheet";
                    case FIT -> "view.fit";
                    case TOP -> "view.top";
                    case MAP -> "mode.map";
                    case OBLIQUE -> "mode.terrain";
                    case BOTH -> "mode.both";
                    case SLOPE -> "analysis.slope";
                    case CONTOURS -> "analysis.contours";
                    case HISTOGRAM -> "analysis.statistics";
                    case RULER -> "measure.line";
                    case AREA -> "measure.area";
                    case PROFILE -> "tool.profile";
                    case CROP -> "tool.crop";
                    case GRID -> "tool.resample";
                    case CALCULATOR -> "tool.calculator";
                    case COORDINATES -> "tool.coordinates";
                    case INFO -> "layer.info";
                    default -> "palette";
                }, () -> commands));
            }
        }
        toolbar.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
        Faerber.rolle(toolbar, "flaeche");
        Faerber.rolle(north, "grund");
        north.add(toolbar, BorderLayout.SOUTH);

        JPanel middle = new JPanel(new BorderLayout());
        Faerber.rolle(middle, "grund");
        middle.add(left, BorderLayout.WEST);
        middle.add(views, BorderLayout.CENTER);
        middle.add(right, BorderLayout.EAST);
        JPanel south = new JPanel(new BorderLayout());
        Faerber.rolle(south, "grund");
        south.add(bottom, BorderLayout.CENTER);
        south.add(status, BorderLayout.SOUTH);
        JPanel root = frame.getComponentPane();
        root.setLayout(new BorderLayout());
        Faerber.rolle(root, "grund");
        root.add(north, BorderLayout.NORTH);
        root.add(middle, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        root.setTransferHandler(drop);
        studio.canvas.setShowOverlay(raw.wahr("angaben", true));

        wire();
        rebuildCommands();
        Thema.beiWechsel(this::themeChanged);
        themeChanged();
    }

    private void wire() {
        studio.setMessages(this::message);
        studio.setProjectListener(() -> {
            rebuildCommands();
            display.sync();
            title();
        });
        studio.layers.addListener((layer, change) -> {
            if (change == LayerStack.Change.PROGRESS || change == LayerStack.Change.DATA || change == LayerStack.Change.LIST) {
                progress();
            }
            if (change != LayerStack.Change.PROGRESS) {
                title();
            }
        });
        studio.stage.setListener(() -> {
            display.sync();
            layerSettings.sync();
        });
        studio.prober.setListener(this::probe);
        studio.setToolListener(toolbar::repaint);
        status.setStyle(studio.settings.getCoordinates());
        status.setClick(this::nextCoordinateStyle);
        frame.setDefaultCloseOperation(FFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
    }

    Befehle getCommands() { return commands; }

    StatusBar getStatus() { return status; }

    /** Baut Register, Menü und Befehlspalette neu, etwa wenn sich die Liste der letzten Dateien geändert hat. */
    void rebuildCommands() {
        commands = StudioCommands.create(this);
        if (menu != null) {
            north.remove(menu);
        }
        menu = new Menueleiste(commands);
        menu.setVisible(!pure);
        north.add(menu, BorderLayout.NORTH);
        north.revalidate();
        if (palette != null) {
            palette.dispose();
        }
        palette = new Befehlspalette(frame, commands);
        Look.scrollPanes(palette.getContentPane());
        CommandRow.install(palette);
        shortcuts.use(commands);
    }

    private void themeChanged() {
        Thema t = Thema.aktuell();
        Faerber.fenster(frame, t);
        menu.bauen();
        studio.canvas.getRenderer().setBackgroundColor(t == Thema.LABOR ? new Color(0x1A, 0x1D, 0x21) : t.flaeche);
        studio.canvas.setBackground(studio.canvas.getRenderer().getBackgroundColor());
        studio.map.setBackground(studio.canvas.getBackground());
        Faerber.faerbe(frame.getRootPane());
        Look.scrollPanes(frame.getRootPane());
        if (palette != null) {
            Look.scrollPanes(palette.getContentPane());
        }
        studio.canvas.markDirty();
        studio.settings.raw().setze("thema", t.schluessel());
        frame.repaint();
    }

    // ------------------------------------------------------------------ Anzeige

    private void title() {
        String project = studio.getProjectName();
        Layer a = studio.layers.getActive();
        String what = !project.isEmpty() ? (studio.isModified() ? "● " : "") + project : a == null ? "" : a.getName();
        String t = what.isEmpty() ? APP_NAME : what + " - " + APP_NAME;
        if (!t.equals(frame.getTitle())) {
            frame.setTitle(t);
        }
    }

    private void message(String text, Studio.Tone tone) {
        status.setMessage(text, tone);
        log.add(text, tone);
        if (tone == Studio.Tone.ERROR && frame.isShowing()) {
            Hinweis.zeige(frame, text, Hinweis.Art.FEHLER);
        }
    }

    private void progress() {
        List<Layer> reading = studio.layers.getLayers().stream().filter(l -> l.getProgress() < 1).toList();
        long opening = studio.layers.getLayers().stream().filter(l -> l.getState() == Layer.State.LOADING).count();
        if (reading.isEmpty()) {
            status.setProgress("", 1);
            if (opening > 0) {
                boolean files = studio.layers.getLayers().stream().anyMatch(l -> l.getState() == Layer.State.LOADING && !l.isDerived());
                status.setMessage(!files ? "Wird gerechnet …" : opening == 1 ? "Datei wird geöffnet …" : opening + " Dateien werden geöffnet …", Studio.Tone.INFO);
            }
        } else {
            double sum = reading.stream().mapToDouble(Layer::getProgress).sum() / reading.size();
            status.setProgress(reading.size() == 1 ? "„" + reading.get(0) + (reading.get(0).isDerived() ? "“ wird gerechnet" : "“ wird gelesen") : reading.size() + " Ebenen werden gelesen", sum);
        }
    }

    private void probe(Probe p) {
        status.setProbe(p);
        boolean map = studio.map.getMousePosition() != null;
        double[] at = p == null || studio.getMode() != ViewPane.Mode.BOTH ? null : new double[] {p.modelX(), p.modelY()};
        studio.canvas.setTwin(map ? at : null);
        studio.map.setTwin(map ? null : at);
    }

    // ------------------------------------------------------------------ Befehle

    void open(List<File> files) {
        if (files.stream().anyMatch(Studio::isProject) && !mayDiscard()) {
            return;
        }
        studio.open(files);
    }

    void openFile() {
        File f = Dialogs.open(frame, "Öffnen", studio.settings.getLastFolder(), Dialogs.RASTERS, Dialogs.PROJECTS, FFileFilter.ALL_FILES);
        if (f != null) {
            open(List.of(f));
        }
    }

    void openProject() {
        File f = Dialogs.open(frame, "Projekt öffnen", studio.settings.getLastFolder(), Dialogs.PROJECTS);
        if (f != null && mayDiscard()) {
            studio.openProject(f);
        }
    }

    void newProject() {
        if (mayDiscard()) {
            studio.newProject();
        }
    }

    void saveProject() {
        File f = studio.getProjectFile();
        if (f == null) {
            saveProjectAs();
        } else {
            studio.saveProject(f);
        }
    }

    boolean saveProjectAs() {
        String name = studio.getProjectName().isEmpty() ? "Projekt" : studio.getProjectName();
        File f = Dialogs.save(frame, "Projekt speichern", studio.settings.getLastFolder(), name + "." + Project.EXTENSION, Dialogs.PROJECTS);
        return f != null && studio.saveProject(f);
    }

    /** Fragt nach, wenn ein gespeichertes Projekt ungesicherte Änderungen hat; {@code false}: lieber doch nicht. */
    private boolean mayDiscard() {
        if (!studio.isModified()) {
            return true;
        }
        int answer = FOptionPane.showConfirmDialog(frame, "Das Projekt „" + studio.getProjectName() + "“ hat sich geändert.\nÄnderungen speichern?",
                "Projekt speichern", FOptionPane.YES_NO_CANCEL_OPTION);
        return answer == FOptionPane.NO_OPTION || answer == FOptionPane.YES_OPTION && studio.saveProject(studio.getProjectFile());
    }

    void saveImage() {
        String name = studio.layers.getActive() == null ? "Karte" : studio.layers.getActive().getName();
        File f = Dialogs.save(frame, "Bild speichern", studio.settings.getLastFolder(), name + ".png", new FFileFilter("PNG-Bild", "png"));
        if (f != null) {
            studio.settings.setLastFolder(f.getAbsoluteFile().getParentFile());
            picture(image -> {
                if (!ImageIO.write(image, "png", f)) {
                    throw new IOException("Dieses Java schreibt keine PNG-Dateien");
                }
            }, "Bild gespeichert: " + f.getName());
        }
    }

    void copyImage() {
        picture(image -> {
            BufferedImage plain = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics g = plain.getGraphics();
            g.drawImage(image, 0, 0, null);
            g.dispose();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new ImageSelection(plain), null);
        }, "Bild kopiert");
    }

    private interface Sink {
        void accept(BufferedImage image) throws IOException;
    }

    private void picture(Sink sink, String done) {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                sink.accept(snapshot());
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    message(done, Studio.Tone.SUCCESS);
                } catch (Exception ex) {
                    message("Das Bild ließ sich nicht speichern: " + LayerLoader.reason(ex), Studio.Tone.ERROR);
                }
            }
        }.execute();
    }

    /** Was zu sehen ist, mit Legende, Maßstab und Nordpfeil, soweit eingeblendet; nicht im Oberflächen-Thread. */
    BufferedImage snapshot() throws Exception {
        ViewPane.Mode m = studio.getMode();
        BufferedImage map = m.hasMap() ? studio.map.renderSnapshot() : null;
        BufferedImage terrain = m.hasTerrain() ? studio.canvas.renderSnapshot() : null;
        if (map == null || terrain == null) {
            return map == null ? terrain : map;
        }
        int gap = 8;
        BufferedImage both = new BufferedImage(map.getWidth() + gap + terrain.getWidth(), Math.max(map.getHeight(), terrain.getHeight()), BufferedImage.TYPE_INT_ARGB);
        Graphics g = both.getGraphics();
        g.drawImage(map, 0, 0, null);
        g.drawImage(terrain, map.getWidth() + gap, 0, null);
        g.dispose();
        return both;
    }

    /** Zeigt Karte, Gelände oder beides. */
    void setMode(ViewPane.Mode m) {
        studio.setMode(m);
        views.setMode(m);
        studio.settings.setMode(m);
        focusView();
        toolbar.repaint();
    }

    void relink() {
        Layer l = studio.layers.getActive();
        File folder = l.getSource().file() == null ? null : l.getSource().file().getParentFile();
        File f = Dialogs.open(frame, "Datei für „" + l + "“", folder != null && folder.isDirectory() ? folder : studio.settings.getLastFolder(), Dialogs.RASTERS,
                FFileFilter.ALL_FILES);
        if (f != null) {
            studio.loader.setSource(l, Layer.Source.of(f));
        }
    }

    void renameLayer() {
        left.zeige(true);
        left.abschnitte().get(0).zeige(true);
        layerPanel.rename(studio.layers.getActive());
    }

    void choosePalette() {
        left.zeige(true);
        left.abschnitte().get(1).zeige(true);
        javax.swing.SwingUtilities.invokeLater(layerSettings::choosePalette);
    }

    void showInfo() {
        FileInfoDialog.show(frame, studio.layers.getActive().getFile());
    }

    void showStatistics() {
        Layer l = studio.layers.getActive();
        StatisticsDialog.show(frame, l, studio.stage.getColouring(l));
    }

    /** Gibt den Ansichten die Tastatur, damit Eingabe, Esc und Rücktaste beim Messen wirken. */
    void focusView() {
        (studio.getMode().hasMap() ? studio.map : studio.canvas).requestFocusInWindow();
    }

    void copyMeasurement() {
        Sketch s = studio.drawing.getSketch();
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(MeasurePanel.table(s)), null);
        message("Messung kopiert", Studio.Tone.SUCCESS);
    }

    /** Gibt es noch keine Strecke, wird zuerst eine gezeichnet. */
    void showProfile() {
        if (studio.finished(false) != null) {
            ProfileDialog.show(frame, studio);
        } else {
            studio.measure(Sketch.Kind.LINE, this::showProfile);
            focusView();
        }
    }

    void showVolume() {
        if (studio.finished(true) != null) {
            VolumeDialog.show(frame, studio);
        } else {
            studio.measure(Sketch.Kind.AREA, this::showVolume);
            focusView();
        }
    }

    void exportGeoTiff() {
        GeoTiffDialog.show(frame, studio, studio.layers.getActive());
    }

    void exportImage() {
        ImageDialog.show(frame, studio);
    }

    void exportContours() {
        ContourDialog.show(frame, studio, studio.layers.getActive());
    }

    void exportSheet() {
        SheetDialog.show(frame, studio);
    }

    /** Die fertige Messung als GeoJSON in Länge und Breite, mit Länge und Fläche. */
    void exportMeasurement() {
        Sketch s = studio.finished(false) != null ? studio.finished(false) : studio.finished(true);
        if (s == null) {
            return;
        }
        File f = Dialogs.save(frame, "Messung als GeoJSON", studio.settings.getLastFolder(), s.getKind().toString(), ContourDialog.GEOJSON);
        if (f == null) {
            return;
        }
        studio.settings.setLastFolder(f.getParentFile());
        try {
            MeasureExport.write(s, f.toPath());
            message("Messung gespeichert: " + f.getName(), Studio.Tone.SUCCESS);
        } catch (IOException | RuntimeException ex) {
            message("Die Messung ließ sich nicht speichern: " + LayerLoader.reason(ex), Studio.Tone.ERROR);
        }
    }

    void showResampling() {
        ResampleDialog.show(frame, studio, studio.layers.getActive());
    }

    void showCalculator() {
        CalculatorDialog.show(frame, studio);
    }

    void showCoordinates() {
        Layer l = studio.layers.getActive();
        CoordinateDialog.show(frame, l.getRaster(), l.getName(), p -> studio.show(l, p[0], p[1]));
    }

    void copyCoordinate() {
        String c = status.coordinateUnderMouse();
        if (c.isEmpty()) {
            message("Unter der Maus liegt gerade keine Koordinate", Studio.Tone.INFO);
        } else {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(c), null);
            message("Kopiert: " + c, Studio.Tone.SUCCESS);
        }
    }

    void nextCoordinateStyle() {
        StudioSettings.Coordinates[] all = StudioSettings.Coordinates.values();
        StudioSettings.Coordinates next = all[(studio.settings.getCoordinates().ordinal() + 1) % all.length];
        studio.settings.setCoordinates(next);
        status.setStyle(next);
        message("Koordinate: " + next, Studio.Tone.INFO);
    }

    void showSettings() {
        SettingsDialog.show(frame, studio.settings, layerSettings.getPalettes(), () -> {
            Thema.zu(studio.settings.raw().text("thema", "")).anwenden();
            status.setStyle(studio.settings.getCoordinates());
            studio.loader.setDefaultPalette(studio.settings.getPalette());
            applyGdalFolder();
        });
    }

    /** Ein Ordner aus den Einstellungen geht vor; der Leser sucht sonst selbst. */
    private void applyGdalFolder() {
        String own = studio.settings.getGdalFolder();
        if (!own.isEmpty()) {
            System.setProperty("geotiff.gdal", own);
        } else if (studio.settings.raw().hat("gdal.gesetzt")) {
            System.clearProperty("geotiff.gdal");
        }
        studio.settings.raw().setze("gdal.gesetzt", own.isEmpty() ? null : true);
    }

    void showHelp() {
        HelpWindow.show(frame, commands, HelpWindow.current() != null ? HelpWindow.current().currentId() : "start");
    }

    void showKeys() {
        HelpWindow.show(frame, commands, "tasten");
    }

    void showAbout() {
        AboutDialog.show(frame, studio);
    }

    void showPalette() {
        palette.oeffnen();
    }

    boolean isPure() { return pure; }

    /** Nur das Bild: Menü, Symbole, Bereiche und Statuszeile weichen; dieselbe Taste holt sie zurück. */
    void togglePure() {
        pure = !pure;
        menu.setVisible(!pure);
        toolbar.setVisible(!pure);
        status.setVisible(!pure);
        for (Dock d : docks) {
            d.setVisible(!pure);
        }
        frame.getComponentPane().revalidate();
        if (pure) {
            Hinweis.zeige(frame, "F11 holt Menü und Bereiche zurück", Hinweis.Art.INFO);
        }
        studio.canvas.requestFocusInWindow();
    }

    // ------------------------------------------------------------------ Fenster auf und zu

    /** Zeigt das Fenster und öffnet, was der Aufruf nennt oder der Start vorsieht. */
    public void open(String[] args) {
        frame.setVisible(true);
        if (studio.settings.raw().wahr("fenster.maximiert", true)) {
            maximize();
        }
        studio.canvas.requestFocusInWindow();
        studio.start(java.util.Arrays.stream(args).map(File::new).toList());
    }

    /**
     * Vergrößert das Fenster auf den ganzen Arbeitsbereich, die Taskleiste bleibt frei. Das geschieht über den
     * Maximieren-Knopf von {@link FFrame}: Nur so kennt das Fenster seine vorherige Größe und kann sie mit demselben
     * Knopf wiederherstellen; nach {@code setExtendedState} allein bliebe er ohne Wirkung.
     */
    private void maximize() {
        FIconComponent button = button(frame.getContentPane(), FIconType.MAXIMIZE);
        if (button == null) {
            frame.setMaximizedBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
            frame.setExtendedState(Frame.MAXIMIZED_BOTH);
            return;
        }
        for (int event : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
            button.dispatchEvent(new MouseEvent(button, event, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
                    button.getWidth() / 2, button.getHeight() / 2, 1, false, MouseEvent.BUTTON1));
        }
    }

    private static FIconComponent button(Container in, FIconType type) {
        for (Component c : in.getComponents()) {
            if (c instanceof FIconComponent i && i.getType() == type) {
                return i;
            }
            FIconComponent found = c instanceof Container k ? button(k, type) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Schreibt Fenster, Bereiche und Sitzung in die Einstellungen. */
    void remember() {
        Einstellungen raw = studio.settings.raw();
        boolean max = button(frame.getContentPane(), FIconType.RESTORE) != null || (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
        raw.setze("fenster.maximiert", max);
        if (!max) {
            raw.setze("fenster.breite", frame.getWidth());
            raw.setze("fenster.hoehe", frame.getHeight());
        }
        for (Dock d : docks) {
            raw.setze("dock." + d.kennung + ".offen", d.offen());
            raw.setze("dock." + d.kennung + ".mass", d.mass());
            for (Abschnitt a : d.abschnitte()) {
                raw.setze("abschnitt." + a.kennung + ".offen", a.offen());
            }
        }
        raw.setze("angaben", studio.canvas.isShowOverlay());
        raw.setze("ansicht.karte", views.getShare());
        raw.setze("thema", Thema.aktuell().schluessel());
        studio.rememberSession();
        studio.settings.save();
    }

    void exit() {
        if (closing) {
            return;
        }
        closing = true;
        try {
            if (mayDiscard()) {
                remember();
                frame.setVisible(false);
                System.exit(0);
            }
        } finally {
            closing = false;
        }
    }

    // ------------------------------------------------------------------ Kleinteile

    private static final class Divider extends JComponent {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(11, 26);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Look.line());
            g.drawLine(getWidth() / 2, 2, getWidth() / 2, getHeight() - 3);
        }
    }

    private record ImageSelection(Image image) implements Transferable {
        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] {DataFlavor.imageFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor f) {
            return DataFlavor.imageFlavor.equals(f);
        }

        @Override
        public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(f)) {
                throw new UnsupportedFlavorException(f);
            }
            return image;
        }
    }
}
