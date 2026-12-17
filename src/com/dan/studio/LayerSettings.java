package com.dan.studio;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.List;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JPanel;

import com.dan.fcombobox.FComboBox;
import com.dan.fdal.color.ColorDTO;
import com.dan.flabel.FLabel;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.LayerStack;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;

/** Band, Palette und Farbskala der ausgewählten Ebene. */
final class LayerSettings extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Studio studio;
    private final FLabel name = Dialogs.label("", Look.text());
    private final FLabel bandLabel = Dialogs.label("Band", Look.quiet());
    private final FComboBox band = new FComboBox();
    private final FLabel paletteLabel = Dialogs.label("Palette", Look.quiet());
    private final FComboBox palette = new FComboBox();
    private final Legend legend = new Legend();
    private final FLabel cell = Dialogs.label("", Look.quiet());
    private final FLabel extent = Dialogs.label("", Look.quiet());
    private transient List<String> palettes = List.of();
    private boolean syncing;

    LayerSettings(Studio studio) {
        this.studio = studio;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setOpaque(false);
        for (JComponent c : new JComponent[] {name, bandLabel, band, paletteLabel, palette, legend, cell, extent}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(c);
            add(Box.createVerticalStrut(c == band || c == palette || c == name ? 10 : 4));
        }
        band.addActionListener(e -> {
            Layer l = studio.layers.getActive();
            if (!syncing && l != null && band.getSelectedIndex() >= 0) {
                studio.loader.setBand(l, band.getSelectedIndex());
            }
        });
        palette.addActionListener(e -> {
            Layer l = studio.layers.getActive();
            if (!syncing && l != null && palette.getSelectedItem() != null) {
                studio.loader.setPalette(l, palette.getSelectedItem().toString());
            }
        });
        studio.layers.addListener((layer, change) -> {
            if (change != LayerStack.Change.PROGRESS && (layer == null || layer == studio.layers.getActive() || change != LayerStack.Change.NAME)) {
                sync();
            }
        });
        studio.loader.listPalettes(list -> {
            palettes = list;
            sync();
        });
        sync();
    }

    List<String> getPalettes() { return palettes; }

    /** Öffnet die Liste der Paletten. */
    void choosePalette() {
        if (palette.isShowing() && palette.isEnabled()) {
            palette.requestFocusInWindow();
            palette.setPopupVisible(true);
        }
    }

    /** Die Palette davor oder dahinter in der Liste. */
    void stepPalette(int step) {
        Layer l = studio.layers.getActive();
        if (l != null && !palettes.isEmpty()) {
            int i = palettes.indexOf(l.getPalette().getPaletteName());
            studio.loader.setPalette(l, palettes.get(Math.floorMod(i + step, palettes.size())));
        }
    }

    void sync() {
        syncing = true;
        try {
            Layer l = studio.layers.getActive();
            boolean ready = l != null && l.isReady();
            name.setText(l == null ? "Keine Ebene ausgewählt" : l.getName());
            name.setToolTipText(l == null || l.getFile() == null ? null : l.getFile().getPath());
            RasterMetadataDTO meta = ready ? l.getRaster().getMetadata() : null;
            boolean bands = ready && meta.getBandCount() > 1;
            bandLabel.setVisible(bands);
            band.setVisible(bands);
            if (bands) {
                band.setModel(new DefaultComboBoxModel<>(meta.getBandNames()));
                band.setSelectedIndex(Math.min(l.getBand(), meta.getBandCount() - 1));
            }
            palette.setEnabled(l != null);
            if (l != null) {
                String shown = l.getPalette().getPaletteName();
                DefaultComboBoxModel<Object> m = new DefaultComboBoxModel<>(palettes.toArray());
                if (!palettes.contains(shown)) {
                    m.addElement(shown);
                }
                palette.setModel(m);
                palette.setSelectedItem(shown);
                boolean instead = !shown.equals(l.getPaletteName());
                palette.setToolTipText(instead ? "Gewünscht ist „" + l.getPaletteName() + "“, aber Oracle antwortet nicht oder kennt sie nicht" : l.getPalette().getDescription());
            }
            legend.set(ready ? l : null, ready ? studio.scene.getColourRange(l) : null);
            if (ready) {
                RasterLocation p = meta.getLocation();
                cell.setText(p.isMetric() ? "Zelle am Boden: " + CoordinateText.size(p.getCellWidth(), p.getCellHeight()) : "Die Datei nennt keine Lage");
                extent.setText(p.isMetric() ? "Ausdehnung: " + CoordinateText.size(p.getGroundWidth(), p.getGroundHeight()) : "");
            } else {
                cell.setText(l != null && l.getState() == Layer.State.FAILED ? "Nicht geöffnet" : "");
                extent.setText("");
            }
        } finally {
            syncing = false;
        }
        revalidate();
        repaint();
    }

    /** Die Palette als Balken mit den Grenzen der Farbskala. */
    private static final class Legend extends JComponent {
        private static final long serialVersionUID = 1L;
        private transient Layer layer;
        private transient ElevationClipRange range;

        Legend() {
            setPreferredSize(new Dimension(200, 46));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        }

        void set(Layer l, ElevationClipRange r) {
            layer = l;
            range = r;
            setToolTipText(r == null ? null : r.isClipping() ? "Werte außerhalb, von " + FileReport.number(r.getRawMin()) + " bis " + FileReport.number(r.getRawMax())
                    + ", bekommen die Farbe am Rand" : "Vom kleinsten bis zum größten Wert");
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (layer == null) {
                return;
            }
            Graphics2D g = Look.smooth(g0);
            int w = getWidth();
            List<ColorDTO> c = layer.getPalette().getColors();
            for (int x = 0; x < w; x++) {
                g.setColor(c.get(Math.min(c.size() - 1, x * c.size() / Math.max(1, w))).toColor());
                g.fillRect(x, 4, 1, 16);
            }
            g.setColor(Look.line());
            g.drawRect(0, 4, w - 1, 15);
            g.setFont(Look.font(11f));
            g.setColor(Look.text());
            FontMetrics fm = g.getFontMetrics();
            String unit = layer.getRaster().getMetadata().getUnit();
            for (int i = 0; i < 3; i++) {
                double v = range.getClipMin() + (range.getClipMax() - (double) range.getClipMin()) * i / 2;
                String t = number(v, range.getClipMax() - range.getClipMin()) + (i == 2 && !unit.isEmpty() ? " " + unit : "");
                int x = i * (w - 1) / 2;
                g.drawLine(x, 20, x, 24);
                g.drawString(t, i == 0 ? 0 : i == 1 ? x - fm.stringWidth(t) / 2 : w - fm.stringWidth(t), 37);
            }
            g.dispose();
        }

        /** So viele Stellen, wie die Spanne der Skala sinnvoll macht. */
        private static String number(double v, double span) {
            int digits = span > 100 ? 0 : span > 5 ? 1 : span > 0.5 ? 2 : 4;
            return Math.abs(v) >= 1e7 || span > 0 && span < 1e-3 ? FileReport.number(v) : String.format(java.util.Locale.GERMANY, "%,." + digits + "f", v);
        }
    }
}
