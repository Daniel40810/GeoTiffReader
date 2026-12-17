package com.dan.f3dterrain;

import java.awt.Color;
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

/**
 * Interaktive Terrain-Canvas: zeigt ein {@link F3DMeshNode} über den
 * {@link F3DRenderer} an und bietet Maus-/Tastatur-Navigation.
 * <p>
 * Steuerung:
 * <ul>
 *   <li><b>Maus ziehen:</b> Rotation (Yaw/Pitch)</li>
 *   <li><b>Mausrad:</b> Zoom</li>
 *   <li><b>Pfeiltasten:</b> Feinrotation</li>
 *   <li><b>+/-:</b> Zoom</li>
 * </ul>
 * <p>
 * <b>Performance-Kompromiss:</b> Während des Drag-Vorgangs wird in eine
 * kleinere Offscreen-Auflösung gerendert und hochskaliert dargestellt
 * (spürbar flüssiger bei großen Meshes); nach Loslassen der Maus erfolgt
 * ein finaler Render in voller Auflösung.
 * <p>
 * <b>Wichtig (Bugfix):</b> Das eigentliche Rendern (Software-Rasterizer,
 * pixelweises {@code setRGB()} über tausende Dreiecke) läuft NICHT mehr
 * synchron in {@code paintComponent()} - das blockierte den EDT bei großen
 * Meshes so lange, dass die ganze App (inkl. Fenster-Drag) einfror.
 * Stattdessen stößt {@code paintComponent()} nur einen Hintergrund-Render
 * an (Single-Thread-Executor) und zeichnet den zuletzt fertigen Buffer -
 * "neuestes Ergebnis anzeigen, nie blockieren".
 * <p>
 * Nutzung: {@code setMesh(...)} und {@code setColorizer(...)} setzen,
 * Rest übernimmt die Komponente selbst (Rendering passiert lazy beim Paint).
 */
public class F3DTerrainCanvas extends javax.swing.JPanel {

    private F3DMeshNode mesh;
    private F3DColorizer colorizer;
    private final F3DViewMatrix viewMatrix = new F3DViewMatrix();
    private final F3DRenderer renderer = new F3DRenderer();

    private final ExecutorService renderExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "F3DTerrainCanvas-Renderer");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean renderInProgress = false;
    private volatile boolean renderQueued = false;

    private BufferedImage backBuffer;
    private boolean renderDirty = true;
    private boolean dragging = false;
    private int lastMouseX;
    private int lastMouseY;

    private boolean showOverlay = true;

    /** Skalierungsfaktor der Render-Auflösung während des Drag-Vorgangs (0 < x <= 1). */
    private float dragRenderScale = 0.5f;

    public F3DTerrainCanvas() {
        setOpaque(true);
        setBackground(renderer.getBackgroundColor());
        setFocusable(true);
        setPreferredSize(new java.awt.Dimension(800, 600));
        installInputHandlers();
    }

    // ------------------------------------------------------------------
    // JavaBean-Properties
    // ------------------------------------------------------------------

    public void setMesh(F3DMeshNode mesh) {
        this.mesh = mesh;
        markDirty();
    }

    public F3DMeshNode getMesh() {
        return mesh;
    }

    public void setColorizer(F3DColorizer colorizer) {
        this.colorizer = colorizer;
        markDirty();
    }

    public F3DColorizer getColorizer() {
        return colorizer;
    }

    public F3DViewMatrix getViewMatrix() {
        return viewMatrix;
    }

    public F3DRenderer getRenderer() {
        return renderer;
    }

    public void setShowOverlay(boolean showOverlay) {
        this.showOverlay = showOverlay;
        repaint();
    }

    public boolean isShowOverlay() {
        return showOverlay;
    }

    public void setDragRenderScale(float scale) {
        if (scale <= 0f || scale > 1f) {
            throw new IllegalArgumentException("scale muss in (0, 1] liegen");
        }
        this.dragRenderScale = scale;
    }

    /** Erzwingt einen Re-Render beim nächsten Paint (z.B. nach externer Änderung an ViewMatrix/Renderer-Optionen). */
    public void markDirty() {
        this.renderDirty = true;
        repaint();
    }

    // ------------------------------------------------------------------
    // Eingabe-Handling
    // ------------------------------------------------------------------

    private void installInputHandlers() {
        MouseAdapter mouseHandler = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragging = true;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                requestFocusInWindow();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragging = false;
                markDirty(); // finaler Render in voller Auflösung
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                int dx = e.getX() - lastMouseX;
                int dy = e.getY() - lastMouseY;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
                viewMatrix.rotate(dx * 0.5f, -dy * 0.5f);
                markDirty();
            }
        };
        addMouseListener(mouseHandler);
        addMouseMotionListener(mouseHandler);

        addMouseWheelListener(e -> {
            float factor = e.getWheelRotation() < 0 ? 1.1f : (1f / 1.1f);
            viewMatrix.zoomBy(factor);
            markDirty();
        });

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_LEFT:
                        viewMatrix.rotate(-3f, 0);
                        break;
                    case KeyEvent.VK_RIGHT:
                        viewMatrix.rotate(3f, 0);
                        break;
                    case KeyEvent.VK_UP:
                        viewMatrix.rotate(0, 3f);
                        break;
                    case KeyEvent.VK_DOWN:
                        viewMatrix.rotate(0, -3f);
                        break;
                    case KeyEvent.VK_PLUS:
                    case KeyEvent.VK_ADD:
                    case KeyEvent.VK_EQUALS:
                        viewMatrix.zoomBy(1.1f);
                        break;
                    case KeyEvent.VK_MINUS:
                    case KeyEvent.VK_SUBTRACT:
                        viewMatrix.zoomBy(1f / 1.1f);
                        break;
                    default:
                        return; // kein Redraw nötig für unbehandelte Tasten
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

    /** Erzeugt vollständigen Full-Res-Render (unabhängig vom evtl. reduzierten Drag-Buffer) für Export. */
    public BufferedImage renderSnapshot() {
        if (mesh == null || colorizer == null) {
            throw new IllegalStateException("Kein Mesh/Colorizer gesetzt - nichts zu exportieren");
        }
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        BufferedImage snapshot = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        viewMatrix.setScreenCenter(w / 2, h / 2);
        renderer.render(snapshot, mesh, viewMatrix, colorizer);
        return snapshot;
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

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
                    // Drag-Modus: kleinerer Buffer wird hochskaliert gezeichnet
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                            RenderingHints.VALUE_INTERPOLATION_BILINEAR);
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

    /**
     * Prüft, ob ein Re-Render nötig ist, und stößt ihn im Hintergrund an.
     * Blockiert NIE - kehrt sofort zurück, auch während ein Render läuft
     * (dann wird nach dessen Ende automatisch nachgerendert, falls sich
     * in der Zwischenzeit wieder etwas geändert hat).
     */
    private void ensureRendered() {
        if (mesh == null || colorizer == null) {
            return;
        }
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }

        boolean sizeMatchesTarget = backBuffer != null
                && backBuffer.getWidth() == expectedRenderWidth(w)
                && backBuffer.getHeight() == expectedRenderHeight(h);

        if (!renderDirty && sizeMatchesTarget) {
            return;
        }

        triggerBackgroundRender(w, h);
    }

    private void triggerBackgroundRender(int w, int h) {
        if (renderInProgress) {
            // Läuft schon ein Render, aber die Parameter haben sich seither
            // erneut geändert (z.B. schnelles Ziehen) - nach Fertigstellung
            // automatisch nochmal rendern, statt Frames zu verlieren.
            renderQueued = true;
            return;
        }

        renderInProgress = true;
        renderDirty = false;

        final int renderWidth = expectedRenderWidth(w);
        final int renderHeight = expectedRenderHeight(h);
        final F3DMeshNode meshSnapshot = mesh;
        final F3DColorizer colorizerSnapshot = colorizer;

        // Aktuellen Kamera-Zustand einfrieren (Werte kopieren, nicht das
        // gemeinsame viewMatrix-Objekt aus dem Hintergrund-Thread lesen -
        // vermeidet Race Conditions, falls der Nutzer während des Renderns
        // weiterzieht).
        final float yaw = viewMatrix.getYawDegrees();
        final float pitch = viewMatrix.getPitchDegrees();
        final float zoom = viewMatrix.getZoom();

        renderExecutor.submit(() -> {
            BufferedImage buf = new BufferedImage(renderWidth, renderHeight, BufferedImage.TYPE_INT_ARGB);

            F3DViewMatrix localView = new F3DViewMatrix();
            localView.setYawDegrees(yaw);
            localView.setPitchDegrees(pitch);
            localView.setZoom(zoom);
            localView.setScreenCenter(renderWidth / 2, renderHeight / 2);

            renderer.render(buf, meshSnapshot, localView, colorizerSnapshot);

            SwingUtilities.invokeLater(() -> {
                backBuffer = buf;
                renderInProgress = false;
                repaint();

                if (renderQueued) {
                    renderQueued = false;
                    renderDirty = true;
                    ensureRendered(); // mit dem inzwischen aktuellen Zustand nochmal anstoßen
                }
            });
        });
    }

    private int expectedRenderWidth(int w) {
        return dragging ? Math.max(1, (int) (w * dragRenderScale)) : w;
    }

    private int expectedRenderHeight(int h) {
        return dragging ? Math.max(1, (int) (h * dragRenderScale)) : h;
    }

    private void drawOverlay(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(new Color(255, 255, 255, 210));
        g2.setFont(g2.getFont().deriveFont(11f));

        String line = String.format("Yaw: %.0f\u00b0   Pitch: %.0f\u00b0   Zoom: %.2f",
                viewMatrix.getYawDegrees(), viewMatrix.getPitchDegrees(), viewMatrix.getZoom());
        g2.drawString(line, 10, getHeight() - 12);

        if (mesh != null && colorizer != null) {
            ElevationClipRange clip = colorizer.getClipRange();
            String rangeLine = String.format("Farbskala: %,.2f bis %,.2f", clip.getClipMin(), clip.getClipMax());
            g2.drawString(rangeLine, 10, getHeight() - 28);
        }
    }
}
