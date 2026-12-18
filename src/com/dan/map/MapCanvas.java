package com.dan.map;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.dan.layer.Drawing;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.layer.Prober;
import com.dan.layer.SceneFrame;
import com.dan.layer.Sketch;
import com.dan.layer.Stage;
import com.dan.layer.Stage.ViewState;
import com.dan.raster.Picture;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLocation;

/**
 * Die Karte: alle sichtbaren Ebenen senkrecht von oben, Norden oben.
 * <ul>
 *   <li><b>Ziehen:</b> verschieben, auch mit den Pfeiltasten</li>
 *   <li><b>Mausrad:</b> Zoom auf die Stelle unter dem Mauszeiger, + und − auf die Bildmitte</li>
 *   <li><b>Doppelklick:</b> alles einpassen</li>
 *   <li><b>Beim Messen</b> setzt ein Klick einen Punkt, siehe {@link Pen}</li>
 * </ul>
 * Beim Heranzoomen erscheinen zuletzt die einzelnen Zellen mit ihren Werten.
 * Gezeichnet wird im Hintergrund; bis das neue Bild fertig ist, steht das
 * vorige verschoben und vergrößert an seiner Stelle.
 */
public final class MapCanvas extends JPanel implements Stage.View {

    private static final long serialVersionUID = 1L;

    private static final double ZOOM_STEP = 1.15;
    /** So viel mehr als das Fenster wird gezeichnet, damit beim Verschieben kein leerer Rand erscheint. */
    private static final double MARGIN = 0.15;
    private static final int OVERVIEW = 900;
    /** Ab dieser Zellgröße erscheinen Gitterlinien, ab der zweiten auch die Werte. */
    private static final double GRID_FROM = 14;
    private static final double VALUES_FROM = 46;
    private static final int MAX_NUMBERS = 40_000;

    /** Ein fertiges Bild und der Ausschnitt, den es zeigt. */
    private record Frame(BufferedImage image, MapRenderer.Region region, SceneFrame frame, Numbers numbers) { }

    /** Die Zellen der obersten Ebene, wenn sie groß genug für Zahlen sind; bei Farbbildern drei Gitter. */
    private record Numbers(MapRenderer.Item item, RasterGrid[] grids) { }

    private final transient Stage stage;
    private final transient ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Karte");
        t.setDaemon(true);
        return t;
    });

    private transient SceneFrame frame;
    private transient List<MapRenderer.Item> items = List.of();
    /** Ausdehnung aller Ebenen im Modell: links, unten, rechts, oben. */
    private double[] extent;
    /** Modellstelle in der Bildmitte und Bildpunkte je Modelleinheit; 0 = noch einzupassen. */
    private double centreX;
    private double centreY;
    private double scale;
    /** Das Bild bleibt eingepasst, bis der Benutzer es bewegt. */
    private boolean fitted = true;

    private transient Frame front;
    private transient Frame overview;
    private volatile int requested;
    private volatile int overviewRequested;
    /** Wofür das letzte Bild bestellt wurde. */
    private transient Object drawn;
    /** Nummer des Auftrags, aus dem {@link #front} stammt. */
    private int finished;

    private boolean fitting;
    private transient ViewState pending;
    private transient Point pointer;
    private transient Point last;
    /** Stelle, auf die der Zeiger in der anderen Ansicht weist. */
    private double[] twin;
    private double[] marker;
    private String emptyText = "";
    private transient Raster unreadable;

    private transient Prober prober;
    private final transient Pen pen = new Pen(this, new Pen.Paper() {
        @Override
        public double[] modelAt(int x, int y) {
            return hasContent() ? toModel(x + 0.5, y + 0.5) : null;
        }

        @Override
        public SketchPainter.Screen screen() {
            return onScreen(centreX, centreY, scale, getWidth(), getHeight());
        }

        @Override
        public SceneFrame frame() {
            return hasContent() ? frame : null;
        }
    });
    private transient Runnable moved = () -> { };
    private transient Runnable fitAction = this::fitView;
    private transient BiConsumer<Graphics2D, Dimension> decorator = (g, d) -> { };
    private transient BiConsumer<Layer, String> errors = (l, m) -> { };

    public MapCanvas(Stage stage) {
        this.stage = stage;
        setOpaque(true);
        setBackground(new Color(0x1A, 0x1D, 0x21));
        setFocusable(true);
        setPreferredSize(new Dimension(800, 600));
        stage.add(this);
        input();
    }

    // ------------------------------------------------------------------ Eigenschaften

    public void setProber(Prober p) {
        prober = p;
    }

    /** Zeigt diese Zeichnung und lässt sie mit der Maus entstehen. */
    public void setDrawing(Drawing d) {
        pen.use(d);
    }

    /** Wird gerufen, wenn der Benutzer die Karte verschoben oder vergrößert hat. */
    public void setMoveListener(Runnable r) {
        moved = r;
    }

    /** Was ein Doppelklick tut; sonst passt er nur diese Ansicht ein. */
    public void setFitAction(Runnable r) {
        fitAction = r;
    }

    /** Zeichnet Legende, Maßstab und Nordpfeil über die Karte. */
    public void setDecorator(BiConsumer<Graphics2D, Dimension> d) {
        decorator = d;
    }

    public void setErrorListener(BiConsumer<Layer, String> l) {
        errors = l;
    }

    /** Text in der Mitte, solange nichts zu zeigen ist; Zeilen mit {@code \n} getrennt, die erste größer. */
    public void setEmptyText(String text) {
        emptyText = text;
        repaint();
    }

    /** {@code true}: Es gibt etwas zu sehen. */
    public boolean hasContent() { return frame != null && !items.isEmpty(); }

    /** Meter am Boden je Bildpunkt; 0, wenn nichts zu sehen ist. */
    public double getMetresPerPixel() {
        ensureFit();
        return frame == null || scale <= 0 ? 0 : 1 / (scale * frame.getUnitsPerMetre());
    }

    /** Modellstelle in der Bildmitte. */
    public double[] getCentre() {
        ensureFit();
        return new double[] {centreX, centreY};
    }

    // ------------------------------------------------------------------ Gemeinsamer Stand

    @Override
    public void changed() {
        SceneFrame next = stage.getFrame();
        if (next == null) {
            frame = null;
            items = List.of();
            front = null;
            overview = null;
            marker = null;
            requested++;
            overviewRequested++;
            drawn = null;
            repaint();
            return;
        }
        if (frame != null && next != frame) {
            transfer(frame, next);
        }
        frame = next;
        items = MapRenderer.items(stage);
        extent = extent();
        if (pending != null && !stage.isLoading()) {
            ViewState v = pending;
            pending = null;
            double[] p = !v.whole() && stage.getReference() == v.reference() ? frame.toModel(v.x(), v.y()) : new double[] {Double.NaN, 0};
            double step = v.stepFor(getWidth());
            if (Double.isFinite(p[0] + p[1]) && step > 0) {
                centreX = p[0];
                centreY = p[1];
                fitted = false;
                scale = 1 / (step * frame.getUnitsPerMetre());
                fitting = false;
                limit();
            } else {
                fitting = true;
            }
        }
        if (fitting) {
            fitted = true;
            scale = 0;
            fitting = stage.isLoading();
        }
        drawn = null;
        render();
        renderOverview(); // danach, denn sie ist nur am Rand zu sehen, solange die Karte nachrückt
        repaint();
    }

    @Override
    public void fitWhenShown() {
        fitting = true;
    }

    @Override
    public void restore(ViewState state) {
        pending = state;
    }

    /** Der bestellte, aber noch nicht eingenommene Blick, oder {@code null}. */
    public ViewState getPending() { return pending; }

    /** Der Blickpunkt bleibt am Ort, auch wenn jetzt eine andere Ebene das Maß vorgibt. */
    private void transfer(SceneFrame from, SceneFrame to) {
        double[] m = from.toMap(centreX, centreY);
        double[] cell = from.getReference().toCell(m[0], m[1]);
        double[] at = new double[2];
        to.place(from.getReference()).model(cell[0], cell[1], at);
        if (Double.isFinite(at[0] + at[1])) {
            centreX = at[0];
            centreY = at[1];
            scale *= from.getUnitsPerMetre() / to.getUnitsPerMetre();
        } else {
            fitting = true;
        }
        marker = null;
        twin = null;
        front = null;
        overview = null;
    }

    /** Umriss aller Ebenen; an gebogenen Rändern zählen auch Punkte zwischen den Ecken. */
    private double[] extent() {
        double[] e = null;
        for (MapRenderer.Item i : items) {
            double[] b = extent(i.place());
            e = e == null ? b : b == null ? e : new double[] {Math.min(e[0], b[0]), Math.min(e[1], b[1]), Math.max(e[2], b[2]), Math.max(e[3], b[3])};
        }
        return e;
    }

    private static double[] extent(SceneFrame.Placement p) {
        RasterLocation l = p.getLocation();
        double[] e = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        double[] at = new double[2];
        for (int side = 0; side < 4; side++) {
            for (int k = 0; k <= 8; k++) {
                double t = k / 8.0;
                p.model(l.getWidth() * (side == 0 ? t : side == 1 ? 1 : side == 2 ? t : 0), l.getHeight() * (side == 0 ? 0 : side == 1 ? t : side == 2 ? 1 : t), at);
                if (Double.isFinite(at[0] + at[1])) {
                    e[0] = Math.min(e[0], at[0]);
                    e[1] = Math.min(e[1], at[1]);
                    e[2] = Math.max(e[2], at[0]);
                    e[3] = Math.max(e[3], at[1]);
                }
            }
        }
        return e[0] < e[2] && e[1] < e[3] ? e : null;
    }

    // ------------------------------------------------------------------ Blick

    private static double fitScale(double[] e, int w, int h) {
        return 0.94 * Math.min(w / (e[2] - e[0]), h / (e[3] - e[1]));
    }

    private void ensureFit() {
        if (fitted && extent != null && getWidth() > 0 && getHeight() > 0) {
            scale = fitScale(extent, getWidth(), getHeight());
            centreX = (extent[0] + extent[2]) / 2;
            centreY = (extent[1] + extent[3]) / 2;
        }
    }

    /** Alles, was die Karte zeigen würde, im Modell: links, unten, rechts, oben; {@code null} ohne Inhalt. */
    public double[] getContentExtent() {
        return extent == null ? null : extent.clone();
    }

    /**
     * Der sichtbare Ausschnitt im Modell: links, unten, rechts, oben. Ist die Karte gerade nicht zu sehen oder alles
     * eingepasst, alles, was sie zeigen würde; {@code null} ohne Inhalt. Im Oberflächen-Thread zu rufen.
     */
    public double[] getViewExtent() {
        if (extent == null) {
            return null;
        }
        if (getWidth() <= 0 || getHeight() <= 0 || fitted) {
            return extent.clone();
        }
        double hw = getWidth() / scale / 2;
        double hh = getHeight() / scale / 2;
        return new double[] {centreX - hw, centreY - hh, centreX + hw, centreY + hh};
    }

    /** {@code true}: Alles ist eingepasst und seither nicht bewegt worden. */
    public boolean isFitted() { return fitted || fitting; }

    /** Zeigt alle sichtbaren Ebenen ganz. */
    public void fitView() {
        fitted = true;
        touched();
    }

    /** Passt eine Ebene ein. */
    public void zoomTo(Layer layer) {
        for (MapRenderer.Item i : items) {
            double[] e = i.layer() == layer ? extent(i.place()) : null;
            if (e != null && getWidth() > 0) {
                keepView();
                scale = fitScale(e, getWidth(), getHeight());
                centreX = (e[0] + e[2]) / 2;
                centreY = (e[1] + e[3]) / 2;
                touched();
            }
        }
    }

    /** Übernimmt den Blick einer anderen Ansicht, ohne ihn zurückzumelden. */
    public void look(double x, double y, double metresPerPixel) {
        if (frame != null && metresPerPixel > 0 && Double.isFinite(x + y)) {
            fitted = false;
            centreX = x;
            centreY = y;
            scale = 1 / (metresPerPixel * frame.getUnitsPerMetre());
            limit();
            render();
            repaint();
        }
    }

    /** Rückt eine Stelle in die Mitte und markiert sie; näher heran geht es nur, wenn das Bild breiter ist als {@code metresAcross}. */
    public void show(double x, double y, double metresAcross) {
        if (frame != null) {
            keepView();
            marker = new double[] {x, y};
            centreX = x;
            centreY = y;
            scale = Math.max(scale, Math.max(1, getWidth()) / (metresAcross * frame.getUnitsPerMetre()));
            touched();
        }
    }

    public void clearMarker() {
        marker = null;
        repaint();
    }

    public boolean hasMarker() { return marker != null; }

    /** Die markierte Stelle im Modell oder {@code null}. */
    public double[] getMarker() { return marker; }

    public void setMarker(double[] modelPoint) {
        marker = modelPoint;
        repaint();
    }

    /** Zeigt, worauf der Mauszeiger in der anderen Ansicht weist; {@code null} = nirgends. */
    public void setTwin(double[] modelPoint) {
        twin = modelPoint;
        repaint();
    }

    public void zoomIn() {
        zoom(ZOOM_STEP, getWidth() / 2.0, getHeight() / 2.0);
    }

    public void zoomOut() {
        zoom(1 / ZOOM_STEP, getWidth() / 2.0, getHeight() / 2.0);
    }

    private void zoom(double factor, double x, double y) {
        if (frame == null) {
            return;
        }
        keepView();
        double mx = centreX + (x - getWidth() / 2.0) / scale;
        double my = centreY - (y - getHeight() / 2.0) / scale;
        double before = scale;
        scale *= factor;
        limit();
        if (scale != before) {
            centreX = mx - (x - getWidth() / 2.0) / scale;
            centreY = my + (y - getHeight() / 2.0) / scale;
        }
        touched();
    }

    /** Verschiebt die Karte um so viele Bildpunkte. */
    public void pan(double dx, double dy) {
        if (frame != null) {
            keepView();
            centreX -= dx / scale;
            centreY += dy / scale;
            touched();
        }
    }

    /** Ein Schritt mit den Pfeiltasten. */
    public void arrow(int x, int y) {
        pan(-60 * x, 60 * y);
    }

    /** Hält Maßstab und Blickpunkt in vernünftigen Grenzen. */
    private void limit() {
        if (extent == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        double fit = fitScale(extent, getWidth(), getHeight());
        scale = Math.max(Math.min(fit / 2, Stage.LEAST_SCALE), Math.min(Math.max(10 * fit, scale * Stage.PIXELS_PER_CELL / cellSize()), scale));
        double margin = Math.max(extent[2] - extent[0], extent[3] - extent[1]) / 4; // so weit wie im 3D-Bild
        centreX = Math.max(extent[0] - margin, Math.min(extent[2] + margin, centreX));
        centreY = Math.max(extent[1] - margin, Math.min(extent[3] + margin, centreY));
    }

    /** Der Benutzer hat den Blick selbst gewählt; was bestellt war, entfällt. */
    public void keepView() {
        ensureFit();
        fitted = false;
        fitting = false;
        pending = null;
    }

    private void touched() {
        if (frame == null) {
            return; // es ist nichts zu sehen
        }
        ensureFit();
        limit();
        render();
        repaint();
        moved.run();
    }

    // ------------------------------------------------------------------ Eingaben

    private void input() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (pen.pressed(e)) {
                    return;
                }
                last = e.getPoint();
                setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                last = null;
                setCursor(null);
                pen.released(e);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!pen.dragged(e) && last != null) {
                    pan(e.getX() - last.x, e.getY() - last.y);
                    last = e.getPoint();
                }
                point(e.getPoint());
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                pen.moved(e);
                point(e.getPoint());
            }

            @Override
            public void mouseExited(MouseEvent e) {
                pen.exited();
                point(null);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && !pen.isBusy()) {
                    fitAction.run();
                }
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                zoom(Math.pow(ZOOM_STEP, -e.getPreciseWheelRotation()), e.getX(), e.getY());
                point(e.getPoint());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.isControlDown() || e.isAltDown()) {
                    return;
                }
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_LEFT -> arrow(-1, 0);
                    case KeyEvent.VK_RIGHT -> arrow(1, 0);
                    case KeyEvent.VK_UP -> arrow(0, 1);
                    case KeyEvent.VK_DOWN -> arrow(0, -1);
                    case KeyEvent.VK_PLUS, KeyEvent.VK_ADD, KeyEvent.VK_EQUALS -> zoomIn();
                    case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> zoomOut();
                    default -> { }
                }
            }
        });
    }

    private void point(Point p) {
        pointer = p;
        if (prober == null) {
            return;
        }
        if (p == null || !hasContent()) {
            prober.clear();
        } else {
            double[] m = toModel(p.x + 0.5, p.y + 0.5);
            prober.ask(m[0], m[1]);
        }
    }

    /** Modellstelle unter einem Bildpunkt. */
    public double[] toModel(double x, double y) {
        ensureFit();
        return new double[] {centreX + (x - getWidth() / 2.0) / scale, centreY - (y - getHeight() / 2.0) / scale};
    }

    private static SketchPainter.Screen onScreen(double cx, double cy, double scale, int w, int h) {
        return (x, y, out) -> {
            out[0] = (x - cx) * scale + w / 2.0;
            out[1] = (cy - y) * scale + h / 2.0;
            return true;
        };
    }

    private Point toScreen(double x, double y) {
        return new Point((int) Math.round((x - centreX) * scale + getWidth() / 2.0), (int) Math.round((centreY - y) * scale + getHeight() / 2.0));
    }

    // ------------------------------------------------------------------ Zeichnen

    private MapRenderer.Light light() {
        return stage.isLight() ? new MapRenderer.Light(stage.getAzimuth(), stage.getAltitude()) : null;
    }

    /** Stößt ein neues Bild an, wenn das vorhandene nicht mehr stimmt; kehrt immer sofort zurück. */
    private void render() {
        int w = getWidth();
        int h = getHeight();
        if (!hasContent() || w <= 0 || h <= 0 || !isDisplayable()) {
            return;
        }
        ensureFit();
        List<Object> now = List.of(items, light() == null ? "" : light(), centreX, centreY, scale, w, h);
        if (now.equals(drawn)) {
            return;
        }
        drawn = now;
        int number = ++requested;
        int mx = (int) (w * MARGIN);
        int my = (int) (h * MARGIN);
        MapRenderer.Region r = MapRenderer.Region.around(centreX, centreY, 1 / scale, w + 2 * mx, h + 2 * my);
        List<MapRenderer.Item> shown = items;
        MapRenderer.Light light = light();
        SceneFrame f = frame;
        MapRenderer.Item top = cellSize() >= GRID_FROM ? topAt(centreX, centreY) : null;
        background.execute(() -> paint(r, f, shown, light, top, () -> number != requested, (image, numbers) -> {
            front = new Frame(image, r, f, numbers);
            finished = number;
            repaint();
        }));
    }

    /** Ein kleines Bild des Ganzen; es füllt den Rand, bis das genaue fertig ist. */
    private void renderOverview() {
        if (extent == null) {
            return;
        }
        int number = ++overviewRequested;
        double step = Math.max(extent[2] - extent[0], extent[3] - extent[1]) / OVERVIEW;
        MapRenderer.Region r = new MapRenderer.Region(extent[0], extent[3], step, Math.max(2, (int) Math.ceil((extent[2] - extent[0]) / step)),
                Math.max(2, (int) Math.ceil((extent[3] - extent[1]) / step)));
        List<MapRenderer.Item> shown = items;
        MapRenderer.Light light = light();
        SceneFrame f = frame;
        background.execute(() -> paint(r, f, shown, light, null, () -> number != overviewRequested, (image, numbers) -> {
            overview = new Frame(image, r, f, null);
            repaint();
        }));
    }

    private void paint(MapRenderer.Region r, SceneFrame f, List<MapRenderer.Item> shown, MapRenderer.Light light, MapRenderer.Item top, BooleanSupplier stale,
                       BiConsumer<BufferedImage, Numbers> sink) {
        if (stale.getAsBoolean()) {
            return;
        }
        try {
            BufferedImage image = MapRenderer.render(r, shown, light, MapRenderer.outdated(stale));
            if (image != null) {
                Numbers numbers = top == null ? null : numbers(r, top);
                SwingUtilities.invokeLater(() -> {
                    if (f == frame) {
                        sink.accept(image, numbers);
                    }
                });
            }
        } catch (IOException | RuntimeException | OutOfMemoryError ex) {
            if (shown.stream().noneMatch(i -> i.raster().isClosed())) {
                SwingUtilities.invokeLater(() -> report(shown, ex));
            }
        }
    }

    private void report(List<MapRenderer.Item> shown, Throwable ex) {
        MapRenderer.Item first = shown.get(0);
        if (unreadable != first.raster()) {
            unreadable = first.raster(); // einmal melden genügt, versucht wird es bei jeder Bewegung wieder
            errors.accept(first.layer(), "Die Karte ließ sich nicht zeichnen: " + LayerLoader.reason(ex));
        }
    }

    /** {@code true}: Das gezeigte Bild entspricht dem jetzigen Stand. */
    public boolean isUpToDate() {
        render();
        return !hasContent() || finished == requested;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        render();
        Graphics2D g = (Graphics2D) g0.create();
        try {
            if (!hasContent()) {
                drawEmpty(g);
                return;
            }
            boolean exact = front != null && front.frame == frame && covers(front);
            if (!exact) {
                draw(g, overview);
            }
            draw(g, front);
            if (front != null && front.frame == frame && front.numbers != null && items.contains(front.numbers.item)) {
                drawCells(g, front.numbers, MapRenderer.Region.around(centreX, centreY, 1 / scale, getWidth(), getHeight()));
            }
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            SketchPainter.paint(g, getSize(), pen.getSketch(), frame, onScreen(centreX, centreY, scale, getWidth(), getHeight()), true, getFont().deriveFont(12f));
            if (twin != null) {
                Point p = toScreen(twin[0], twin[1]);
                Marks.twin(g, p.x, p.y);
            }
            if (marker != null) {
                Point p = toScreen(marker[0], marker[1]);
                Marks.marker(g, p.x, p.y);
            }
            decorator.accept(g, getSize());
        } finally {
            g.dispose();
        }
    }

    private boolean covers(Frame f) {
        return f.region.covers(MapRenderer.Region.around(centreX, centreY, 1 / scale, getWidth(), getHeight()));
    }

    private void draw(Graphics2D g, Frame f) {
        if (f == null || f.frame != frame) {
            return;
        }
        double s = f.region.step() * scale;
        double x = (f.region.left() - centreX) * scale + getWidth() / 2.0;
        double y = (centreY - f.region.top()) * scale + getHeight() / 2.0;
        if (Math.abs(s - 1) < 1e-9) {
            g.drawImage(f.image, (int) Math.round(x), (int) Math.round(y), null);
        } else {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(f.image, new AffineTransform(s, 0, 0, s, x, y), null);
        }
    }

    /** Die Ansicht mit allem, was darauf eingeblendet ist, für den Export; nicht im Oberflächen-Thread. */
    public BufferedImage renderSnapshot() throws IOException, InterruptedException {
        MapRenderer.Region[] r = new MapRenderer.Region[1];
        Object[] state = new Object[5];
        try {
            SwingUtilities.invokeAndWait(() -> {
                ensureFit();
                r[0] = MapRenderer.Region.around(centreX, centreY, 1 / scale, Math.max(1, getWidth()), Math.max(1, getHeight()));
                state[0] = items;
                state[1] = light();
                state[2] = hasContent() && cellSize() >= GRID_FROM ? topAt(centreX, centreY) : null;
                state[3] = pen.getSketch();
                state[4] = frame;
            });
        } catch (java.lang.reflect.InvocationTargetException ex) {
            throw new IOException(ex.getCause());
        }
        @SuppressWarnings("unchecked")
        BufferedImage map = MapRenderer.render(r[0], (List<MapRenderer.Item>) state[0], (MapRenderer.Light) state[1], () -> false);
        BufferedImage out = new BufferedImage(map.getWidth(), map.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setColor(getBackground());
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.drawImage(map, 0, 0, null);
        Numbers n = state[2] == null ? null : numbers(r[0], (MapRenderer.Item) state[2]);
        if (n != null) {
            drawCells(g, n, r[0]);
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        MapRenderer.Region v = r[0];
        SketchPainter.paint(g, new Dimension(out.getWidth(), out.getHeight()), (Sketch) state[3], (SceneFrame) state[4], (x, y, p) -> {
            p[0] = (x - v.left()) / v.step();
            p[1] = (v.top() - y) / v.step();
            return true;
        }, true, getFont().deriveFont(12f));
        decorator.accept(g, new Dimension(out.getWidth(), out.getHeight()));
        g.dispose();
        return out;
    }

    /** Kleinste Seite einer Zelle der feinsten Ebene in Bildpunkten. */
    private double cellSize() {
        return stage.getFinestCell() * frame.getUnitsPerMetre() * scale;
    }

    private MapRenderer.Item topAt(double x, double y) {
        for (MapRenderer.Item i : items) {
            double[] c = i.place().cell(x, y);
            if (c[0] >= 0 && c[1] >= 0 && c[0] < i.raster().getWidth() && c[1] < i.raster().getHeight()) {
                return i;
            }
        }
        return null;
    }

    /** Holt die Zellen des Ausschnitts, jede einzeln; {@code null}, wenn es dafür zu viele sind. */
    private static Numbers numbers(MapRenderer.Region r, MapRenderer.Item item) throws IOException {
        double[] b = new Warp(r, item.place()).bounds(item.raster().getWidth(), item.raster().getHeight());
        if (b == null || (b[2] - b[0] + 2) * (b[3] - b[1] + 2) > MAX_NUMBERS) {
            return null;
        }
        if (item.colours().isPicture() && item.picture() != null) {
            Picture.Cells c = item.picture().window(b[0], b[1], b[2], b[3], MAX_NUMBERS);
            return c == null || !c.red().isFullResolution() ? null : new Numbers(item, new RasterGrid[] {c.red(), c.green(), c.blue()});
        }
        RasterGrid g = item.raster().window(b[0], b[1], b[2], b[3], MAX_NUMBERS);
        return g == null || !g.isFullResolution() ? null : new Numbers(item, new RasterGrid[] {g});
    }

    /** Gitterlinien und Werte der obersten Ebene, sobald die Zellen groß genug sind. */
    private void drawCells(Graphics2D g, Numbers n, MapRenderer.Region view) {
        RasterGrid grid = n.grids[0];
        SceneFrame.Placement place = n.item.place();
        RasterLocation l = place.getLocation();
        double cw = l.getCellWidth() * place.getFrame().getUnitsPerMetre() / view.step();
        double ch = l.getCellHeight() * place.getFrame().getUnitsPerMetre() / view.step();
        if (Math.min(cw, ch) < GRID_FROM) {
            return;
        }
        double c0 = grid.cols()[0] - 0.5;
        double r0 = grid.rows()[0] - 0.5;
        g.setColor(new Color(0, 0, 0, 60));
        double[] p = new double[2];
        for (int c = 0; c <= grid.width(); c++) {
            line(g, view, place, c0 + c, r0, c0 + c, r0 + grid.height(), p);
        }
        for (int r = 0; r <= grid.height(); r++) {
            line(g, view, place, c0, r0 + r, c0 + grid.width(), r0 + r, p);
        }
        boolean picture = n.grids.length > 1;
        if (cw < VALUES_FROM || ch < (picture ? 3 : 1) * 14) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(getFont().deriveFont(Font.PLAIN, 11f));
        FontMetrics fm = g.getFontMetrics();
        for (int i = 0; i < grid.values().length; i++) {
            place.model(grid.cols()[i % grid.width()], grid.rows()[i / grid.width()], p);
            Point at = at(view, p);
            if (at.x < -cw || at.y < -ch || at.x > view.width() + cw || at.y > view.height() + ch) {
                continue;
            }
            float v = grid.values()[i];
            int rgb = picture ? n.item.colours().argb(v, n.grids[1].values()[i], n.grids[2].values()[i], Float.POSITIVE_INFINITY) : n.item.colours().argb(v);
            if (rgb == 0) {
                continue;
            }
            int bright = ((rgb >> 16 & 0xFF) * 299 + (rgb >> 8 & 0xFF) * 587 + (rgb & 0xFF) * 114) / 1000;
            g.setColor(bright > 120 ? new Color(0, 0, 0, 200) : new Color(255, 255, 255, 220));
            for (int k = 0; k < n.grids.length; k++) {
                float w = n.grids[k].values()[i];
                String t = w != w ? "–" : n.item.raster().getMetadata().format(w);
                if (fm.stringWidth(t) > cw - 4) {
                    t = String.format(Locale.GERMANY, "%.4g", w);
                }
                if (fm.stringWidth(t) <= cw - 2) {
                    g.drawString(t, at.x - fm.stringWidth(t) / 2, at.y + fm.getAscent() / 2 - 1 + (2 * k - n.grids.length + 1) * 7);
                }
            }
        }
    }

    private static void line(Graphics2D g, MapRenderer.Region view, SceneFrame.Placement place, double c0, double r0, double c1, double r1, double[] p) {
        place.model(c0, r0, p);
        Point a = at(view, p);
        place.model(c1, r1, p);
        Point b = at(view, p);
        g.drawLine(a.x, a.y, b.x, b.y);
    }

    private static Point at(MapRenderer.Region view, double[] p) {
        return new Point((int) Math.round((p[0] - view.left()) / view.step()), (int) Math.round((view.top() - p[1]) / view.step()));
    }

    private void drawEmpty(Graphics2D g) {
        Marks.empty(g, emptyText, getFont(), getWidth(), getHeight());
    }
}
