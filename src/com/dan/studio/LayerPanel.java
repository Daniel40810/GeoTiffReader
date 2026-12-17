package com.dan.studio;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Composite;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

import com.dan.crs.Crs;
import com.dan.layer.Layer;
import com.dan.layer.LayerStack;
import com.dan.raster.Analysis;
import com.dan.raster.CoordinateText;
import com.dan.raster.RasterMetadataDTO;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.thema.Thema;

/**
 * Die Liste der Ebenen, die oberste zuerst. Das Kästchen blendet eine Ebene
 * ein und aus, Ziehen ordnet um, ein Doppelklick zoomt auf sie, die rechte
 * Taste öffnet ihre Befehle.
 */
final class LayerPanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int ROW = 52;
    private static final int BOX = 34;
    private static final int THUMB = 36;

    private final transient Studio studio;
    private final transient Supplier<Befehle> register;
    private final DefaultListModel<Layer> model = new DefaultListModel<>();
    private final Rows list = new Rows(model);
    private boolean syncing;
    private JTextField editor;

    LayerPanel(Studio studio, Supplier<Befehle> register, TransferHandler drop) {
        super(new BorderLayout(0, 6));
        this.studio = studio;
        this.register = register;
        setOpaque(false);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new Row(new Thumbnails(studio.stage, THUMB, list::repaint)));
        list.setFixedCellHeight(ROW);
        list.setOpaque(true);
        list.setTransferHandler(drop);
        list.addListSelectionListener(e -> {
            if (!syncing && list.getSelectedValue() != null) {
                studio.layers.setActive(list.getSelectedValue());
            }
        });
        Mouse mouse = new Mouse();
        list.addMouseListener(mouse);
        list.addMouseMotionListener(mouse);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        buttons.setOpaque(false);
        buttons.add(new CommandButton(StudioIcon.OPEN, "file.open", register));
        buttons.add(new CommandButton(StudioIcon.UP, "layer.up", register));
        buttons.add(new CommandButton(StudioIcon.DOWN, "layer.down", register));
        buttons.add(new CommandButton(StudioIcon.FIT, "view.fitLayer", register));
        buttons.add(new CommandButton(StudioIcon.REMOVE, "layer.remove", register));
        add(list, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);

        studio.layers.addListener((layer, change) -> {
            if (change == LayerStack.Change.LIST) {
                fill();
            } else if (change == LayerStack.Change.ACTIVE) {
                select();
            }
            list.repaint();
        });
    }

    private void fill() {
        syncing = true;
        finishEditing(false);
        model.clear();
        studio.layers.getLayers().forEach(model::addElement);
        syncing = false;
        select();
        revalidate();
    }

    private void select() {
        syncing = true;
        Layer a = studio.layers.getActive();
        if (a == null) {
            list.clearSelection();
        } else {
            list.setSelectedValue(a, true);
        }
        syncing = false;
    }

    // ------------------------------------------------------------------ Umbenennen

    /** Lässt den Namen gleich in der Liste ändern; Eingabe übernimmt, Esc verwirft. */
    void rename(Layer layer) {
        int i = model.indexOf(layer);
        if (i < 0) {
            return;
        }
        finishEditing(true);
        Rectangle r = list.getCellBounds(i, i);
        editor = new JTextField(layer.getName());
        editor.setBackground(Look.deep());
        editor.setForeground(Look.text());
        editor.setCaretColor(Look.primary());
        editor.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Look.primary()), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
        editor.setBounds(BOX + 34, r.y + 6, r.width - BOX - 42, 26);
        editor.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    finishEditing(e.getKeyCode() == KeyEvent.VK_ENTER);
                    e.consume();
                }
            }
        });
        editor.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                finishEditing(true);
            }
        });
        editor.putClientProperty("layer", layer);
        list.add(editor);
        editor.selectAll();
        editor.requestFocusInWindow();
        list.repaint();
    }

    private void finishEditing(boolean keep) {
        JTextField f = editor;
        if (f != null) {
            editor = null;
            list.remove(f);
            list.repaint();
            if (keep) {
                studio.layers.rename((Layer) f.getClientProperty("layer"), f.getText());
            }
        }
    }

    // ------------------------------------------------------------------ Maus

    private final class Mouse extends MouseAdapter {
        private int from = -1;

        @Override
        public void mousePressed(MouseEvent e) {
            int i = row(e);
            from = -1;
            if (i < 0) {
                return;
            }
            Layer l = model.get(i);
            if (e.isPopupTrigger()) {
                popup(e, l);
            } else if (SwingUtilities.isLeftMouseButton(e)) {
                if (e.getX() < BOX) {
                    studio.setVisible(l, !l.isVisible());
                } else {
                    from = i;
                }
            }
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (from >= 0) {
                int gap = Math.max(0, Math.min(model.size(), (e.getY() + ROW / 2) / ROW));
                list.drop = gap == from || gap == from + 1 ? -1 : gap;
                list.repaint();
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (e.isPopupTrigger() && row(e) >= 0) {
                popup(e, model.get(row(e)));
            } else if (from >= 0 && list.drop >= 0) {
                studio.layers.move(model.get(from), list.drop > from ? list.drop - 1 : list.drop);
            }
            from = -1;
            list.drop = -1;
            list.repaint();
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            int i = row(e);
            if (i >= 0 && e.getClickCount() == 2 && e.getX() >= BOX && SwingUtilities.isLeftMouseButton(e)) {
                studio.scene.zoomTo(model.get(i));
            }
        }

        private int row(MouseEvent e) {
            int i = e.getY() / ROW;
            return e.getY() >= 0 && i < model.size() ? i : -1;
        }
    }

    private void popup(MouseEvent e, Layer l) {
        studio.layers.setActive(l);
        JPopupMenu menu = new JPopupMenu();
        menu.setBackground(Look.surface());
        menu.setBorder(BorderFactory.createLineBorder(Look.line()));
        for (String group : new String[] {"Ebene", "Auswertung"}) {
            if (menu.getComponentCount() > 0) {
                menu.add(new Line());
            }
            commands(menu, group);
        }
        menu.show(list, e.getX(), e.getY());
    }

    /** Ein feiner Strich zwischen zwei Gruppen von Befehlen. */
    private static final class Line extends JComponent {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(10, 7);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Look.line());
            g.drawLine(8, 3, getWidth() - 9, 3);
        }
    }

    private void commands(JPopupMenu menu, String group) {
        for (Befehl b : register.get().inGruppe(group)) {
            if (b.geht()) {
                JMenuItem item = new JMenuItem(b.name);
                item.setOpaque(true);
                item.setBackground(Look.surface());
                item.setForeground(Look.text());
                item.setFont(Look.font(13f));
                item.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
                item.addActionListener((ActionEvent a) -> b.ausfuehren());
                menu.add(item);
            }
        }
    }

    // ------------------------------------------------------------------ Zeichnen

    private static final class Rows extends JList<Layer> {
        private static final long serialVersionUID = 1L;
        /** Lücke, in die gerade gezogen wird, oder −1. */
        private int drop = -1;

        Rows(DefaultListModel<Layer> model) {
            super(model);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, Math.max(1, getModel().getSize()) * ROW);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            setBackground(Look.surface());
            super.paintComponent(g0);
            Graphics2D g = Look.smooth(g0);
            if (getModel().getSize() == 0) {
                g.setFont(Look.font(12f));
                g.setColor(Look.quiet());
                g.drawString("Keine Ebene geöffnet", 8, ROW / 2 + 4);
            }
            if (drop >= 0) {
                g.setColor(Look.GOLD);
                g.setStroke(new BasicStroke(2f));
                g.drawLine(2, Math.max(1, drop * ROW), getWidth() - 3, Math.max(1, drop * ROW));
            }
            g.dispose();
        }
    }

    /** Zweite Zeile: was die Ebene ist oder warum sie nicht zu sehen ist. */
    static String describe(Layer l) {
        if (l.getState() == Layer.State.LOADING) {
            return l.getAnalysis() == null ? "wird geöffnet …" : "wird gerechnet …";
        }
        if (l.getState() == Layer.State.FAILED) {
            return l.getError();
        }
        if (l.getProgress() < 1) {
            return (l.getAnalysis() == null ? "wird gelesen, " : "wird gerechnet, ") + (int) (l.getProgress() * 100) + " %";
        }
        Analysis a = l.getAnalysis();
        if (a != null) {
            return a.variant() + (a.kind() == Analysis.Kind.SLOPE || a.kind() == Analysis.Kind.ASPECT ? ", n" + a.gradient().toString().substring(1)
                    : a.usesAzimuth() ? ", Licht aus " + CoordinateText.direction(a.azimuth()) : "");
        }
        RasterMetadataDTO m = l.getRaster().getMetadata();
        Crs crs = m.getLocation().getCrs();
        String size = String.format("%,d × %,d", l.getRaster().getWidth(), l.getRaster().getHeight());
        String bands = m.getBandCount() < 2 ? "" : l.getPicture() != null ? " · " + m.getBandCount() + " Bänder" : " · Band " + (l.getBand() + 1) + " von " + m.getBandCount();
        return size + bands
                + (crs == null ? " · ohne Koordinatensystem" : crs.getCode() > 0 ? " · EPSG:" + crs.getCode() : " · " + crs.getName());
    }

    private static final class Row extends JComponent implements ListCellRenderer<Layer> {
        private static final long serialVersionUID = 1L;
        private final transient Thumbnails thumbnails;
        private transient Layer layer;
        private boolean selected;

        Row(Thumbnails thumbnails) {
            this.thumbnails = thumbnails;
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Layer> l, Layer value, int i, boolean sel, boolean focus) {
            layer = value;
            selected = sel;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Look.smooth(g0);
            int w = getWidth();
            int h = getHeight();
            boolean failed = layer.getState() == Layer.State.FAILED;
            g.setColor(selected ? Look.selected() : Look.surface());
            g.fillRoundRect(1, 2, w - 2, h - 4, 10, 10);
            if (selected) {
                g.setColor(Look.GOLD);
                g.fillRoundRect(1, 8, 3, h - 16, 3, 3);
            }
            // Kästchen
            int y = (h - 16) / 2;
            boolean on = layer.isVisible();
            g.setColor(on ? Look.primary() : Look.line());
            g.setStroke(new BasicStroke(1.4f));
            g.drawRoundRect(10, y, 16, 16, 5, 5);
            if (on) {
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawPolyline(new int[] {14, 17, 23}, new int[] {y + 8, y + 12, y + 4}, 3);
            }
            preview(g, failed ? null : thumbnails.get(layer), BOX, (h - THUMB) / 2, on, layer.isLines());
            int x = BOX + THUMB + 12;
            g.setFont(selected ? Look.bold(13f) : Look.font(13f));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(failed ? Look.ERROR : on ? Look.text() : Look.quiet());
            g.drawString(Look.clip(layer.getName(), fm, w - x - 8), x, 22);
            g.setFont(Look.font(11f));
            fm = g.getFontMetrics();
            g.setColor(failed ? Look.ERROR : Look.quiet());
            g.drawString(Look.clip(describe(layer), fm, w - x - 8), x, 38);
            if (layer.getProgress() < 1) {
                g.setColor(Look.line());
                g.fillRect(x, h - 8, w - x - 10, 2);
                g.setColor(Look.primary());
                g.fillRect(x, h - 8, (int) ((w - x - 10) * layer.getProgress()), 2);
            }
            g.dispose();
        }
    }

    private static final Color PAPER = new Color(0xEC, 0xE6, 0xD6);

    /** Das Vorschaubild, bis dahin ein leeres Feld. */
    private static void preview(Graphics2D g, BufferedImage image, int x, int y, boolean bright, boolean paper) {
        g.setColor(!paper ? Look.deep() : bright ? PAPER : Thema.mische(Look.deep(), PAPER, 0.35)); // dunkle Linien wären sonst nicht zu sehen
        g.fillRect(x, y, THUMB, THUMB);
        if (image != null) {
            Composite all = g.getComposite();
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, bright ? 1 : 0.35f));
            g.drawImage(image, x + (THUMB - image.getWidth()) / 2, y + (THUMB - image.getHeight()) / 2, null);
            g.setComposite(all);
        }
        g.setColor(Look.line());
        g.setStroke(new BasicStroke(1f));
        g.drawRect(x - 1, y - 1, THUMB + 1, THUMB + 1);
    }
}
