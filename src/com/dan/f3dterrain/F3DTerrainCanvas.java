package com.dan.f3dterrain;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Zeigt ein {@link F3DMeshNode} und lässt es drehen, verschieben und zoomen.
 * <ul>
 *   <li><b>Ziehen:</b> drehen und neigen, auch mit den Pfeiltasten</li>
 *   <li><b>Ziehen mit der rechten Taste oder mit Umschalt:</b> verschieben, auch Umschalt und Pfeiltasten</li>
 *   <li><b>Mausrad:</b> Zoom auf die Stelle unter dem Mauszeiger, + und − auf die Bildmitte</li>
 *   <li><b>Doppelklick, Pos1:</b> Gelände einpassen</li>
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
    /** Beim stärksten Zoom ist eine Zelle so viele Bildpunkte groß. */
    private static final double PIXELS_PER_CELL = 48;

    private transient F3DMeshNode mesh;
    private transient F3DColorizer colorizer;
    private final transient F3DViewMatrix viewMatrix = new F3DViewMatrix();
    private final transient F3DRenderer renderer = new F3DRenderer();

    private final transient ExecutorService renderExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "F3DTerrainCanvas-Renderer");
        t.setDaemon(true);
        return t;
    });
    private boolean renderInProgress;
    private boolean renderQueued;

    private transient BufferedImage backBuffer;
    /** Das vorige Bild; in ihm entsteht das nächste. */
    private transient BufferedImage spare;
    private boolean renderDirty = true;
    private boolean dragging;
    private boolean panning;
    private int lastMouseX;
    private int lastMouseY;
    private boolean showOverlay = true;

    /** Anteil der Auflösung beim Ziehen, wenn das volle Bild zu lange braucht. */
    private float dragRenderScale = 0.5f;
    private volatile long fullRenderMillis = Long.MAX_VALUE;
    private boolean coarse;

    /** Ausdehnung des Geländes bei der Blickrichtung, für die zuletzt eingepasst wurde; {@code null}: noch einzupassen. */
    private float[] fitReach;
    private double cellSize = 1;

    private transient Runnable viewListener = () -> { };
    private final Timer settle = new Timer(SETTLE_MILLIS, e -> {
        if (!renderInProgress && !renderDirty) {
            viewListener.run();
        }
    });
    private transient F3DRenderer.Surface surface;

    public F3DTerrainCanvas() {
        setOpaque(true);
        setBackground(renderer.getBackgroundColor());
        setFocusable(true);
        setPreferredSize(new java.awt.Dimension(800, 600));
        settle.setRepeats(false);
        installInputHandlers();
    }

    // ------------------------------------------------------------------ Eigenschaften

    public void setMesh(F3DMeshNode mesh) {
        this.mesh = mesh;
        markDirty();
    }

    public F3DMeshNode getMesh() { return mesh; }

    public void setColorizer(F3DColorizer colorizer) {
        this.colorizer = colorizer;
        markDirty();
    }

    public F3DColorizer getColorizer() { return colorizer; }

    public F3DViewMatrix getViewMatrix() { return viewMatrix; }

    public F3DRenderer getRenderer() { return renderer; }

    public void setShowOverlay(boolean showOverlay) {
        this.showOverlay = showOverlay;
        repaint();
    }

    public boolean isShowOverlay() { return showOverlay; }

    public void setDragRenderScale(float scale) {
        if (scale <= 0f || scale > 1f) {
            throw new IllegalArgumentException("scale muss in (0, 1] liegen");
        }
        this.dragRenderScale = scale;
    }

    /** Dauer des letzten Bildes in voller Auflösung. */
    long getFullRenderMillis() { return fullRenderMillis; }

    /** Modell-X und Modell-Y der Stellen, die im letzten Bild zu sehen sind, paarweise. */
    float[] getVisiblePoints() {
        return surface == null ? new float[0] : surface.points();
    }

    /** Wird gerufen, sobald sich die Ansicht geändert hat, wieder ruht und fertig gezeichnet ist. */
    void setViewListener(Runnable listener) {
        viewListener = listener;
    }

    /** Größe einer Zelle des Rasters im Modell; sie begrenzt den Zoom. */
    void setCellSize(double modelUnits) {
        cellSize = modelUnits;
    }

    /** Zeichnet neu, etwa nach einer Änderung an Licht oder Farben. */
    public void markDirty() {
        renderDirty = true;
        repaint();
    }

    /** Passt das Gelände mit der jetzigen Blickrichtung in das Fenster ein. */
    public void fitView() {
        viewMatrix.centre();
        fitReach = null;
        markDirty();
    }

    // ------------------------------------------------------------------ Eingaben

    private void installInputHandlers() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragging = true;
                panning = !SwingUtilities.isLeftMouseButton(e) || e.isShiftDown();
                coarse = fullRenderMillis > SLOW_MILLIS;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                if (panning) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
                requestFocusInWindow();
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    fitView();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragging = false;
                setCursor(null);
                markDirty(); // noch einmal in voller Auflösung
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                int dx = e.getX() - lastMouseX;
                int dy = e.getY() - lastMouseY;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                if (panning) {
                    pan(dx, dy);
                } else {
                    viewMatrix.rotate(dx * 0.5f, -dy * 0.5f);
                    markDirty();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);

        addMouseWheelListener(e -> {
            if (mesh != null && e.getPreciseWheelRotation() != 0) {
                float factor = (float) Math.pow(1.15, -e.getPreciseWheelRotation());
                viewMatrix.zoomAt(factor, e.getX() - getWidth() / 2, e.getY() - getHeight() / 2, mesh);
                markDirty();
            }
        });

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                boolean shift = e.isShiftDown();
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_LEFT -> arrow(shift, -1, 0);
                    case KeyEvent.VK_RIGHT -> arrow(shift, 1, 0);
                    case KeyEvent.VK_UP -> arrow(shift, 0, 1);
                    case KeyEvent.VK_DOWN -> arrow(shift, 0, -1);
                    case KeyEvent.VK_PLUS, KeyEvent.VK_ADD, KeyEvent.VK_EQUALS -> viewMatrix.zoomBy(1.15f);
                    case KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT -> viewMatrix.zoomBy(1f / 1.15f);
                    case KeyEvent.VK_HOME -> fitView();
                    default -> {
                        return;
                    }
                }
                markDirty();
            }
        });

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                markDirty();
            }
        });
    }

    private void arrow(boolean shift, int x, int y) {
        if (shift) {
            pan(-40 * x, 40 * y);
        } else {
            viewMatrix.rotate(3f * x, 3f * y);
        }
    }

    private void pan(int dx, int dy) {
        if (mesh != null) {
            viewMatrix.pan(dx, dy, mesh);
            markDirty();
        }
    }

    // ------------------------------------------------------------------ Zeichnen

    /** Die jetzige Ansicht in voller Auflösung, für den Export. */
    public BufferedImage renderSnapshot() {
        if (mesh == null || colorizer == null) {
            throw new IllegalStateException("Noch kein Gelände geladen");
        }
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        BufferedImage snapshot = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        F3DViewMatrix view = viewMatrix.copy();
        view.setScreenCenter(w / 2, h / 2);
        renderer.render(snapshot, mesh, view, colorizer);
        return snapshot;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        ensureRendered();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            if (backBuffer != null) {
                if (backBuffer.getWidth() == getWidth() && backBuffer.getHeight() == getHeight()) {
                    g2.drawImage(backBuffer, 0, 0, null);
                } else {
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g2.drawImage(backBuffer, 0, 0, getWidth(), getHeight(), null);
                }
            }
            if (showOverlay) {
                drawOverlay(g2);
            }
        } finally {
            g2.dispose();
        }
    }

    /** Stößt ein neues Bild an, wenn das vorhandene nicht mehr stimmt; kehrt immer sofort zurück. */
    private void ensureRendered() {
        int w = getWidth();
        int h = getHeight();
        if (mesh == null || colorizer == null || w <= 0 || h <= 0) {
            return;
        }
        if (fitReach == null) {
            fitReach = viewMatrix.reach(mesh);
        }
        viewMatrix.setFitScale(F3DViewMatrix.scaleFor(fitReach, w, h));
        viewMatrix.setMaxZoom((float) (PIXELS_PER_CELL / cellSize / viewMatrix.getFitScale()));
        boolean fits = backBuffer != null && backBuffer.getWidth() == renderSize(w) && backBuffer.getHeight() == renderSize(h);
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
        F3DMeshNode shownMesh = mesh;
        F3DColorizer shownColours = colorizer;
        F3DViewMatrix view = viewMatrix.copy(); // die Ansicht kann sich währenddessen weiter ändern
        F3DViewMatrix asked = viewMatrix.copy();
        view.setFitScale(viewMatrix.getFitScale() * rw / w);
        view.setScreenCenter(rw / 2, rh / 2);

        BufferedImage image = spare != null && spare.getWidth() == rw && spare.getHeight() == rh ? spare
                : new BufferedImage(rw, rh, BufferedImage.TYPE_INT_ARGB);
        spare = null;
        renderExecutor.submit(() -> {
            F3DRenderer.Surface seen = null;
            long start = System.nanoTime();
            try {
                seen = renderer.render(image, shownMesh, view, shownColours);
            } catch (RuntimeException ex) {
                ex.printStackTrace(); // ein misslungenes Bild darf die Ansicht nicht für immer anhalten
            }
            if (full) {
                fullRenderMillis = (System.nanoTime() - start) / 1_000_000;
            }
            F3DRenderer.Surface now = seen;
            SwingUtilities.invokeLater(() -> {
                spare = backBuffer;
                backBuffer = image;
                surface = now;
                renderInProgress = false;
                if (now != null && !Float.isNaN(now.middle()) && !dragging && mesh == shownMesh && viewMatrix.sameAs(asked)) {
                    viewMatrix.anchor(now.middle(), mesh);
                }
                if (renderQueued) {
                    renderQueued = false;
                    renderDirty = true;
                }
                settle.restart();
                repaint();
            });
        });
    }

    private int renderSize(int size) {
        return dragging && coarse ? Math.max(1, (int) (size * dragRenderScale)) : size;
    }

    private void drawOverlay(Graphics2D g2) {
        if (mesh == null) {
            return;
        }
        long x = Math.round(mesh.getStepX());
        long y = Math.round(mesh.getStepY());
        String below = String.format("Drehung %.0f\u00b0   Neigung %.0f\u00b0   Zoom %.2f", viewMatrix.getYawDegrees(), viewMatrix.getPitchDegrees(), viewMatrix.getZoom())
                + "   Höhen " + (mesh.isScaled() ? Exaggeration.format(mesh.getExaggeration()) : "frei skaliert")
                + (x <= 1 && y <= 1 ? "   Netz: jede Zelle" : "   Netz: " + x + " × " + y + " Zellen je Masche");
        ElevationClipRange clip = colorizer == null ? null : colorizer.getClipRange();
        String above = clip == null ? "" : String.format("Farbskala: %,.2f bis %,.2f", clip.getClipMin(), clip.getClipMax());

        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(g2.getFont().deriveFont(11f));
        int wide = Math.max(g2.getFontMetrics().stringWidth(below), g2.getFontMetrics().stringWidth(above));
        g2.setColor(new Color(0x12, 0x15, 0x19, 170)); // beim Heranzoomen liegt das Gelände unter der Schrift
        g2.fillRoundRect(6, getHeight() - 43, wide + 16, 37, 10, 10);
        g2.setColor(new Color(255, 255, 255, 215));
        g2.drawString(above, 14, getHeight() - 28);
        g2.drawString(below, 14, getHeight() - 13);
    }
}
