package com.dan.f3dterrain;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import com.dan.layer.Drawing;
import com.dan.layer.Exaggeration;
import com.dan.layer.SceneFrame;
import com.dan.layer.Stage;
import com.dan.map.Marks;
import com.dan.map.Pen;
import com.dan.map.SketchPainter;

/**
 * Zeigt eine {@link F3DScene} und lässt sie drehen, verschieben und zoomen.
 * <ul>
 *   <li><b>Ziehen:</b> drehen und neigen, auch mit den Pfeiltasten</li>
 *   <li><b>Ziehen mit der rechten Taste oder mit Umschalt:</b> verschieben, auch Umschalt und Pfeiltasten</li>
 *   <li><b>Mausrad:</b> Zoom auf die Stelle unter dem Mauszeiger, + und − auf die Bildmitte</li>
 *   <li><b>Doppelklick:</b> Gelände einpassen</li>
 * </ul>
 * Zoom 1 heißt: Das Gelände füllt das Fenster, auch wenn dessen Größe sich
 * ändert. Gedreht wird um die Stelle des Geländes in der Bildmitte.
 * <p>
 * Gezeichnet wird in einem eigenen Faden; die Oberfläche zeigt immer das
 * zuletzt fertige Bild und bleibt bedienbar. Reicht das Tempo nicht, erscheint
 * beim Ziehen eine gröbere Fassung.
 */
public class F3DTerrainCanvas extends javax.swing.JPanel {

    private static final long serialVersionUID = 1L;

    /** Ab dieser Dauer eines vollen Bildes wird beim Ziehen gröber gezeichnet. */
    private static final long SLOW_MILLIS = 45;
    /** Ruht die Ansicht so lange, werden Feinheiten nachgeladen. */
    private static final int SETTLE_MILLIS = 120;
    private static final float ZOOM_STEP = 1.15f;

    private transient F3DScene scene;
    private final transient F3DViewMatrix viewMatrix = new F3DViewMatrix();
    private final transient F3DRenderer renderer = new F3DRenderer();

    private final transient ExecutorService renderExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "F3DTerrainCanvas-Renderer");
        t.setDaemon(true);
        return t;
    });
    private boolean renderInProgress;
    private boolean renderQueued;

    /** Das gezeigte Bild und das vorige; in dem entsteht das nächste. */
    private transient F3DFrame front;
    private transient F3DFrame spare;
    private boolean renderDirty = true;
    private boolean dragging;
    private boolean panning;
    private int lastMouseX;
    private int lastMouseY;
    private transient Point pointer;
    /** Modell-X, Modell-Y und Höhe in Metern einer gesuchten Stelle. */
    private transient double[] marker;
    /** Stelle, auf die der Zeiger in der anderen Ansicht weist, wie {@link #marker}. */
    private transient double[] twin;
    /** Der Blick stammt von der anderen Ansicht; das Nachrücken auf das Gelände geht sie nichts an. */
    private boolean following;
    private boolean fitted = true;
    private boolean showOverlay = true;
    private String emptyText = "";

    /** Anteil der Auflösung beim Ziehen, wenn das volle Bild zu lange braucht. */
    private float dragRenderScale = 0.5f;
    private volatile long fullRenderMillis = Long.MAX_VALUE;
    private boolean coarse;

    /** Ausdehnung des Geländes bei der Blickrichtung, für die zuletzt eingepasst wurde; {@code null}: noch einzupassen. */
    private float[] fitReach;
    private int scaledWidth;
    private int scaledHeight;
    /** Kleinste Zelle in Modelleinheiten; danach richtet sich, wie nah es heran geht. */
    private double cellSize = 1;
    private double finestCell = Double.NaN;

    private final transient Pen pen = new Pen(this, new Pen.Paper() {
        @Override
        public double[] modelAt(int x, int y) {
            F3DFrame f = front;
            F3DFrame.Hit h = f == null || scene == null ? null : f.at(x * f.width / Math.max(1, getWidth()), y * f.height / Math.max(1, getHeight()));
            return h == null ? null : new double[] {h.x(), h.y()};
        }

        @Override
        public SketchPainter.Screen screen() {
            return onScreen(front, getWidth(), getHeight());
        }

        @Override
        public SceneFrame frame() {
            return scene == null || front == null ? null : scene.getFrame();
        }
    });
    private transient Runnable viewListener = () -> { };
    private transient Consumer<Boolean> moved = byUser -> { };
    private transient Runnable fitAction = this::fitView;
    private transient BiConsumer<Graphics2D, Dimension> decorator = (g, d) -> { };
    private transient Consumer<F3DFrame.Hit> pointerListener = h -> { };
    private final Timer settle = new Timer(SETTLE_MILLIS, e -> {
        if (!renderInProgress && !renderDirty) {
            viewListener.run();
        }
    });

    public F3DTerrainCanvas() {
        setOpaque(true);
        setBackground(renderer.getBackgroundColor());
        setFocusable(true);
        setPreferredSize(new java.awt.Dimension(800, 600));
        settle.setRepeats(false);
        installInputHandlers();
    }

    // ------------------------------------------------------------------ Eigenschaften

    /**
     * Zeigt eine andere Szene. Der Blick bleibt, wo er ist, auch wenn jetzt eine andere Ebene das Maß vorgibt.
     *
     * @param next {@code null} oder leer: nichts zu zeigen
     */
    public void setScene(F3DScene next) {
        boolean had = scene != null && !scene.isEmpty();
        boolean has = next != null && !next.isEmpty();
        if (had && has && scene.getFrame() != next.getFrame()) {
            viewMatrix.transfer(scene.getFrame(), next);
            float ratio = (float) (next.getFrame().getUnitsPerMetre() / scene.getFrame().getUnitsPerMetre());
            fitReach = new float[] {fitReach[0] * ratio, fitReach[1] * ratio};
            marker = null;
            twin = null;
        }
        scene = has ? next : null;
        if (has) {
            cellSize = Double.isNaN(finestCell) ? Double.MAX_VALUE : finestCell;
            for (F3DScene.Part p : next.getParts()) {
                cellSize = Math.min(cellSize, Math.min(p.place().getLocation().getCellWidth(), p.place().getLocation().getCellHeight()));
            }
            cellSize *= next.getFrame().getUnitsPerMetre();
            if (!had) {
                fitView();
            }
        } else {
            front = null;
        }
        markDirty();
    }

    /** Kleinste Zelle in Metern, auch aus Ebenen, die nur als Bild auf dem Gelände liegen; gilt ab der nächsten Szene. */
    void setFinestCell(double metres) {
        finestCell = metres;
    }

    public F3DScene getScene() { return scene; }

    public F3DViewMatrix getViewMatrix() { return viewMatrix; }

    public F3DRenderer getRenderer() { return renderer; }

    public void setShowOverlay(boolean showOverlay) {
        this.showOverlay = showOverlay;
        repaint();
    }

    public boolean isShowOverlay() { return showOverlay; }

    /** Text in der Mitte, solange nichts zu zeigen ist; Zeilen mit {@code \n} getrennt, die erste größer. */
    public void setEmptyText(String text) {
        emptyText = text;
        repaint();
    }

    public void setDragRenderScale(float scale) {
        if (scale <= 0f || scale > 1f) {
            throw new IllegalArgumentException("scale muss in (0, 1] liegen");
        }
        this.dragRenderScale = scale;
    }

    /** Dauer des letzten Bildes in voller Auflösung. */
    long getFullRenderMillis() { return fullRenderMillis; }

    /** Das gezeigte Bild oder {@code null}. */
    F3DFrame getFrame() { return front; }

    /** Wird gerufen, sobald sich die Ansicht geändert hat, wieder ruht und fertig gezeichnet ist. */
    void setViewListener(Runnable listener) {
        viewListener = listener;
    }

    /** Bekommt die Stelle des Geländes unter dem Mauszeiger, {@code null}, wenn dort keines ist. */
    void setPointerListener(Consumer<F3DFrame.Hit> listener) {
        pointerListener = listener;
    }

    /** Zeichnet neu, etwa nach einer Änderung an Licht oder Farben. */
    public void markDirty() {
        renderDirty = true;
        repaint();
    }

    /** Zeigt diese Zeichnung und lässt sie mit der Maus entstehen. */
    public void setDrawing(Drawing d) {
        pen.use(d);
    }

    // ------------------------------------------------------------------ Blick

    /**
     * Wird gerufen, wenn der Blickpunkt ein anderer ist: mit {@code true}, wenn der Benutzer das Gelände verschoben oder
     * vergrößert hat, mit {@code false}, wenn danach die Stelle in der Bildmitte genauer feststeht.
     */
    public void setMoveListener(Consumer<Boolean> r) {
        moved = r;
    }

    /** Zeichnet Legende, Maßstab und Nordpfeil über das Bild. */
    public void setDecorator(BiConsumer<Graphics2D, Dimension> d) {
        decorator = d;
    }

    /** Was ein Doppelklick tut; sonst passt er nur diese Ansicht ein. */
    public void setFitAction(Runnable r) {
        fitAction = r;
    }

    private void userMoved() {
        fitted = false;
        following = false;
        moved.accept(true);
    }

    /** Übernimmt den Blickpunkt einer anderen Ansicht, ohne ihn zurückzumelden; Drehung und Neigung bleiben. */
    public void look(double x, double y, double metresPerPixel) {
        if (scene != null && metresPerPixel > 0 && getWidth() > 0) {
            fitted = false;
            following = true;
            double metres = scene.groundAt(x, y);
            viewMatrix.lookAt(x, y, Double.isNaN(metres) ? viewMatrix.getTargetMetres() : metres, scene);
            setMetresAcross(metresPerPixel * getWidth());
            markDirty();
        }
    }

    /** {@code true}: Alles ist eingepasst und seither nicht verschoben oder vergrößert worden. */
    public boolean isFitted() { return fitted; }

    /** Höhe des Blickpunkts in Metern, {@code NaN} = mittlere Höhe. */
    public double getTargetMetres() { return viewMatrix.getTargetMetres(); }

    /** Modellstelle, auf die der Blick gerichtet ist. */
    public double[] getCentre() {
        return viewMatrix.getTarget();
    }

    /** Meter am Boden je Bildpunkt, waagerecht im Bild; 0, wenn nichts zu sehen ist. */
    public double getMetresPerPixel() {
        return scene == null || getWidth() <= 0 ? 0 : getMetresAcross() / getWidth();
    }

    /** Zeigt, worauf der Mauszeiger in der anderen Ansicht weist; {@code null} = nirgends. */
    public void setTwin(double[] modelPoint) {
        double metres = modelPoint == null || scene == null ? Double.NaN : scene.groundAt(modelPoint[0], modelPoint[1]);
        twin = Double.isNaN(metres) ? null : new double[] {modelPoint[0], modelPoint[1], metres};
        repaint();
    }

    /** Passt das Gelände mit der jetzigen Blickrichtung in das Fenster ein. */
    public void fitView() {
        fitTo(null);
    }

    /** Passt nur diese Teile der Szene ein. */
    void fitTo(List<F3DMeshNode> meshes) {
        if (scene != null) {
            List<F3DMeshNode> of = meshes != null ? meshes : scene.getParts().stream().map(F3DScene.Part::mesh).toList();
            ensureScale();
            viewMatrix.centre(of);
            fitted = meshes == null;
            following = false;
            fitReach = viewMatrix.reach(of, scene);
            markDirty();
        }
    }

    /** Blickrichtung; danach ist das Gelände wieder ganz zu sehen. */
    public void look(float yaw, float pitch) {
        viewMatrix.setYawDegrees(yaw);
        viewMatrix.setPitchDegrees(pitch);
        fitView();
    }

    /** Dreht nur, der Blickpunkt bleibt. */
    public void setYaw(float yaw) {
        viewMatrix.setYawDegrees(yaw);
        markDirty();
    }

    public void rotate(float yaw, float pitch) {
        viewMatrix.rotate(yaw, pitch);
        markDirty();
    }

    /** Verschiebt das Gelände um so viele Bildpunkte. */
    public void pan(int dx, int dy) {
        if (scene != null) {
            viewMatrix.pan(dx, dy, scene);
            markDirty();
            userMoved();
        }
    }

    /** Zoomt auf die Bildmitte. */
    public void zoom(float factor) {
        if (scene != null) {
            viewMatrix.zoomBy(factor);
            markDirty();
            userMoved();
        }
    }

    public void zoomIn() {
        zoom(ZOOM_STEP);
    }

    public void zoomOut() {
        zoom(1 / ZOOM_STEP);
    }

    /** Rückt eine Stelle des Modells in die Bildmitte und markiert sie; näher heran geht es nur, wenn der Ausschnitt größer ist als {@code metresAcross}. */
    void show(double x, double y, double metres, double metresAcross) {
        if (scene != null) {
            marker = new double[] {x, y, metres};
            fitted = false;
            following = false;
            viewMatrix.lookAt(x, y, metres, scene);
            if (getMetresAcross() > metresAcross) {
                setMetresAcross(metresAcross);
            }
            markDirty();
        }
    }

    /** Entfernt die Markierung von {@link #show}. */
    public void clearMarker() {
        marker = null;
        repaint();
    }

    public boolean hasMarker() { return marker != null; }

    /** Die markierte Stelle im Modell oder {@code null}. */
    public double[] getMarker() { return marker; }

    /** Markiert eine Stelle, ohne den Blick zu ändern; nichts geschieht, wo kein Gelände ist. */
    public void setMarker(double x, double y) {
        double metres = scene == null ? Double.NaN : scene.groundAt(x, y);
        if (!Double.isNaN(metres)) {
            marker = new double[] {x, y, metres};
            repaint();
        }
    }

    /** So viele Meter am Boden ist das Bild breit. */
    public double getMetresAcross() {
        ensureScale();
        return scene == null ? 0 : getWidth() / (viewMatrix.getScale() * scene.getFrame().getUnitsPerMetre());
    }

    private void setMetresAcross(double metres) {
        ensureScale();
        viewMatrix.setZoom((float) (getWidth() / (metres * scene.getFrame().getUnitsPerMetre() * viewMatrix.getFitScale())));
    }

    /**
     * Stellt eine gemerkte Ansicht wieder her.
     *
     * @param mapX   Blickpunkt im Koordinatensystem des Bezugsrasters
     * @param metres Höhe des Blickpunkts, {@code NaN} = Höhe des Geländes dort
     * @param step   Meter am Boden je Bildpunkt
     */
    void restore(float yaw, float pitch, double mapX, double mapY, double metres, double step) {
        if (scene == null) {
            return;
        }
        look(yaw, pitch);
        double[] p = scene.getFrame().toModel(mapX, mapY);
        if (Double.isFinite(p[0] + p[1]) && step > 0) {
            fitted = false;
            following = false;
            setMetresAcross(step * getWidth());
            viewMatrix.lookAt(p[0], p[1], Double.isNaN(metres) ? scene.groundAt(p[0], p[1]) : metres, scene);
        }
        markDirty();
    }

    // ------------------------------------------------------------------ Eingaben

    private void installInputHandlers() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (pen.pressed(e)) {
                    return;
                }
                dragging = true;
                panning = !SwingUtilities.isLeftMouseButton(e) || e.isShiftDown();
                coarse = fullRenderMillis > SLOW_MILLIS;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                if (panning) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && !pen.isBusy()) {
                    fitAction.run();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragging = false;
                setCursor(null);
                pen.released(e);
                markDirty(); // noch einmal in voller Auflösung
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (pen.dragged(e)) {
                    pointer = e.getPoint();
                    reportPointer();
                    return;
                }
                int dx = e.getX() - lastMouseX;
                int dy = e.getY() - lastMouseY;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                pointer = e.getPoint();
                if (panning) {
                    pan(dx, dy);
                } else {
                    rotate(dx * 0.5f, -dy * 0.5f);
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                pen.moved(e);
                pointer = e.getPoint();
                reportPointer();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                pen.exited();
                if (!dragging) {
                    pointer = null;
                    reportPointer();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);

        addMouseWheelListener(e -> {
            if (scene != null && e.getPreciseWheelRotation() != 0) {
                float factor = (float) Math.pow(ZOOM_STEP, -e.getPreciseWheelRotation());
                viewMatrix.zoomAt(factor, e.getX() - getWidth() / 2, e.getY() - getHeight() / 2, scene);
                markDirty();
                userMoved();
            }
        });

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.isControlDown() || e.isAltDown()) {
                    return;
                }
                boolean shift = e.isShiftDown();
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_LEFT -> arrow(shift, -1, 0);
                    case KeyEvent.VK_RIGHT -> arrow(shift, 1, 0);
                    case KeyEvent.VK_UP -> arrow(shift, 0, 1);
                    case KeyEvent.VK_DOWN -> arrow(shift, 0, -1);
                    case KeyEvent.VK_PLUS, KeyEvent.VK_ADD, KeyEvent.VK_EQUALS -> zoomIn();
                    case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> zoomOut();
                    default -> { }
                }
            }
        });

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                markDirty();
            }
        });
    }

    /** Ein Schritt mit den Pfeiltasten. */
    public void arrow(boolean shift, int x, int y) {
        if (shift) {
            pan(-40 * x, 40 * y);
        } else {
            rotate(3f * x, 3f * y);
        }
    }

    private void reportPointer() {
        F3DFrame f = front;
        pointerListener.accept(f == null || pointer == null || getWidth() <= 0 ? null
                : f.at(pointer.x * f.width / getWidth(), pointer.y * f.height / getHeight()));
    }

    // ------------------------------------------------------------------ Zeichnen

    /** Die jetzige Ansicht in voller Auflösung, für den Export. */
    public BufferedImage renderSnapshot() {
        if (scene == null) {
            throw new IllegalStateException("Noch kein Gelände geladen");
        }
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        F3DFrame frame = new F3DFrame(w, h);
        BufferedImage snapshot = frame.image;
        F3DViewMatrix view = viewMatrix.copy();
        view.setScreenCenter(w / 2, h / 2);
        renderer.render(frame, scene, view);
        Graphics2D g = snapshot.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        SketchPainter.paint(g, new Dimension(w, h), pen.getSketch(), frame.scene.getFrame(), onScreen(frame, w, h), false, getFont().deriveFont(12f));
        decorator.accept(g, new Dimension(w, h));
        g.dispose();
        return snapshot;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        ensureRendered();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            if (scene == null) {
                Marks.empty(g2, emptyText, getFont(), getWidth(), getHeight());
                return;
            }
            if (front != null) {
                if (front.width == getWidth() && front.height == getHeight()) {
                    g2.drawImage(front.image, 0, 0, null);
                } else {
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g2.drawImage(front.image, 0, 0, getWidth(), getHeight(), null);
                }
            }
            if (front != null && front.scene == scene) {
                SketchPainter.paint(g2, getSize(), pen.getSketch(), scene.getFrame(), onScreen(front, getWidth(), getHeight()), false, getFont().deriveFont(12f));
            }
            if (twin != null && front != null) {
                Point p = toScreen(twin);
                Marks.twin(g2, p.x, p.y);
            }
            if (marker != null && front != null) {
                Point p = toScreen(marker);
                Marks.marker(g2, p.x, p.y);
            }
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            decorator.accept(g2, getSize());
            if (showOverlay) {
                drawOverlay(g2);
            }
        } finally {
            g2.dispose();
        }
    }

    /** Stellen auf dem Gelände in einem fertigen Bild, das auf diese Größe gebracht wird. */
    private static SketchPainter.Screen onScreen(F3DFrame f, int w, int h) {
        double slack = 8 / f.view.getScale() + SceneFrame.MODEL_SIZE / 500; // das Netz im Bild ist feiner als das, aus dem die Höhe kommt
        return (x, y, out) -> {
            double metres = f.scene.surfaceAt(x, y);
            if (metres != metres) {
                out[0] = Double.NaN;
                return false;
            }
            double[] p = f.view.project(x, y, metres, f.scene);
            out[0] = p[0] * w / f.width;
            out[1] = p[1] * h / f.height;
            int px = (int) p[0];
            int py = (int) p[1];
            boolean outside = px < 0 || py < 0 || px >= f.width || py >= f.height || f.owner[py * f.width + px] == 0;
            return outside || p[2] >= f.depth[py * f.width + px] - slack;
        };
    }

    private Point toScreen(double[] at) {
        double[] p = front.view.project(at[0], at[1], at[2], scene);
        return new Point((int) Math.round(p[0] * getWidth() / front.width), (int) Math.round(p[1] * getHeight() / front.height));
    }

    private void ensureScale() {
        int w = getWidth();
        int h = getHeight();
        if (scene != null && fitReach != null && w > 0 && h > 0) {
            float before = viewMatrix.getScale();
            viewMatrix.setFitScale(F3DViewMatrix.scaleFor(fitReach, w, h));
            viewMatrix.setMinZoom((float) (Stage.LEAST_SCALE / viewMatrix.getFitScale()));
            viewMatrix.setMaxZoom((float) (Stage.PIXELS_PER_CELL / cellSize / viewMatrix.getFitScale()));
            if (!fitted && (scaledWidth != w || scaledHeight != h) && scaledWidth > 0) {
                viewMatrix.setZoom(before / viewMatrix.getFitScale()); // wird das Fenster größer, ist mehr zu sehen; der Maßstab bleibt wie auf der Karte
            }
            scaledWidth = w;
            scaledHeight = h;
        }
    }

    /** {@code true}: Das gezeigte Bild entspricht dem jetzigen Stand. */
    public boolean isUpToDate() {
        ensureRendered();
        return scene == null || !renderInProgress && !renderDirty && front != null && front.scene == scene;
    }

    /** Stößt ein neues Bild an, wenn das vorhandene nicht mehr stimmt; kehrt immer sofort zurück. */
    private void ensureRendered() {
        int w = getWidth();
        int h = getHeight();
        if (scene == null || w <= 0 || h <= 0) {
            return;
        }
        ensureScale();
        boolean fits = front != null && front.width == renderSize(w) && front.height == renderSize(h);
        if (renderDirty || !fits) {
            render(w, h);
        }
    }

    private void render(int w, int h) {
        if (renderInProgress) {
            renderQueued = true; // nach dem laufenden Bild gleich noch eines mit dem dann gültigen Stand
            return;
        }
        renderInProgress = true;
        renderDirty = false;
        int rw = renderSize(w);
        int rh = renderSize(h);
        boolean full = rw == w;
        F3DScene shown = scene;
        F3DViewMatrix view = viewMatrix.copy(); // die Ansicht kann sich währenddessen weiter ändern
        F3DViewMatrix asked = viewMatrix.copy();
        view.setFitScale(viewMatrix.getFitScale() * rw / w);
        view.setScreenCenter(rw / 2, rh / 2);
        F3DFrame frame = spare != null && spare.width == rw && spare.height == rh ? spare : new F3DFrame(rw, rh);
        spare = null;
        renderExecutor.submit(() -> {
            long start = System.nanoTime();
            try {
                renderer.render(frame, shown, view);
            } catch (RuntimeException ex) {
                ex.printStackTrace(); // ein misslungenes Bild darf die Ansicht nicht für immer anhalten
            }
            if (full) {
                fullRenderMillis = (System.nanoTime() - start) / 1_000_000;
            }
            SwingUtilities.invokeLater(() -> {
                renderInProgress = false;
                if (scene == null) {
                    return;
                }
                spare = front;
                front = frame;
                float middle = frame.middle();
                // Gibt die Karte den Blickpunkt vor, gilt ihrer, auch neben dem Gelände
                if (!Float.isNaN(middle) && !dragging && !following && scene == shown && viewMatrix.sameAs(asked)) {
                    viewMatrix.anchor(middle, scene);
                    if (!fitted) {
                        moved.accept(false);
                    }
                }
                if (renderQueued) {
                    renderQueued = false;
                    renderDirty = true;
                }
                settle.restart();
                reportPointer();
                repaint();
            });
        });
    }

    private int renderSize(int size) {
        return dragging && coarse ? Math.max(1, (int) (size * dragRenderScale)) : size;
    }

    private void drawOverlay(Graphics2D g2) {
        double[] step = scene.getFinestStep();
        long x = Math.round(step[0]);
        long y = Math.round(step[1]);
        F3DScene.Heights heights = scene.getHeights();
        boolean flat = scene.getParts().stream().allMatch(F3DScene.Part::flat);
        String[] parts = {
            String.format("Drehung %.0f\u00b0   Neigung %.0f\u00b0   Zoom %.2f", viewMatrix.getYawDegrees(), viewMatrix.getPitchDegrees(), viewMatrix.getZoom()),
            flat ? "ohne Relief" : "Höhen " + (heights.scaled() ? Exaggeration.format(heights.exaggeration()) : "frei skaliert"),
            flat ? "" : x <= 1 && y <= 1 ? "Netz: jede Zelle" : "Netz: " + x + " × " + y + " Zellen je Masche"};
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(g2.getFont().deriveFont(11f));
        String line = parts[0];
        for (int i = 1; i < parts.length; i++) {
            String longer = line + "   " + parts[i];
            if (!parts[i].isEmpty() && g2.getFontMetrics().stringWidth(longer) + 28 <= getWidth()) {
                line = longer; // in einem schmalen Bild fehlt lieber das Letzte, als dass es abgeschnitten wird
            }
        }
        g2.setColor(new Color(0x12, 0x15, 0x19, 170)); // beim Heranzoomen liegt das Gelände unter der Schrift
        g2.fillRoundRect(6, getHeight() - 29, g2.getFontMetrics().stringWidth(line) + 16, 23, 10, 10);
        g2.setColor(new Color(255, 255, 255, 215));
        g2.drawString(line, 14, getHeight() - 13);
    }
}
