package com.dan.studio;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JPanel;

import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.fslider.FSlider;
import com.dan.ftextfield.FTextfield;
import com.dan.layer.Colouring;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.LayerStack;
import com.dan.layer.Style;
import com.dan.map.Decoration;
import com.dan.raster.Appearance;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;

/** Wie die ausgewählte Ebene aussieht: Darstellung, Bänder, Palette, Wertebereich, Deckkraft. */
final class LayerSettings extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Studio studio;
    private final FLabel name = Dialogs.label("", Look.text());
    private final FComboBox mode = new FComboBox();
    private final FComboBox band = new FComboBox();
    private final FComboBox[] colours = {new FComboBox(), new FComboBox(), new FComboBox()};
    private final FComboBox palette = new FComboBox();
    private final FCheckBox reversed = new FCheckBox("Palette umkehren");
    private final FComboBox division = new FComboBox((Object[]) Style.Division.values());
    private final FLabel classesLabel = Dialogs.label("", Look.quiet());
    private final FSlider classes = new FSlider(2, Style.MAX_CLASSES, 7);
    private final FComboBox stretch = new FComboBox((Object[]) Style.Stretch.values());
    private final FTextfield low = new FTextfield("");
    private final FTextfield high = new FTextfield("");
    private final Legend legend = new Legend();
    private final FLabel opacityLabel = Dialogs.label("", Look.quiet());
    private final FSlider opacity = new FSlider(0, 100, 100);
    private final FCheckBox relief = new FCheckBox("Formt das Gelände");
    private final FLabel cell = Dialogs.label("", Look.quiet());
    private final FLabel extent = Dialogs.label("", Look.quiet());

    private final JComponent modeRow = group("Darstellung", mode);
    private final JComponent bandRow = group("Band", band);
    private final JComponent coloursRow;
    private final JComponent paletteRow = group("Palette", palette, reversed);
    private final JComponent classesRow = group("Einteilung", division, classesLabel, classes);
    private final JComponent stretchRow = group("Wertebereich", stretch);
    private final JPanel limits = new JPanel(new GridLayout(1, 2, 8, 0));
    private final JComponent opacityRow = group(null, opacityLabel, opacity);

    private transient List<String> palettes = List.of();
    private boolean syncing;

    LayerSettings(Studio studio) {
        this.studio = studio;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setOpaque(false);
        coloursRow = group(null, Dialogs.label("Rot", Look.quiet()), colours[0], Dialogs.label("Grün", Look.quiet()), colours[1],
                Dialogs.label("Blau", Look.quiet()), colours[2]);
        limits.setOpaque(false);
        for (FTextfield t : new FTextfield[] {low, high}) {
            t.setPreferredSize(new Dimension(80, 38));
            limits.add(t);
            t.addActionListener(e -> takeLimits());
            t.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    takeLimits();
                }
            });
        }
        limits.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        low.setToolTipText("Dieser und alle kleineren Werte bekommen die erste Farbe");
        high.setToolTipText("Dieser und alle größeren Werte bekommen die letzte Farbe");
        relief.setToolTipText("Im 3D-Bild werden die Werte zu Höhen; sonst liegt die Ebene als Bild auf dem Gelände");
        for (JComponent c : new JComponent[] {name, modeRow, bandRow, coloursRow, paletteRow, classesRow, stretchRow, limits, legend, opacityRow, relief, cell, extent}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(c);
            add(Box.createVerticalStrut(c == name ? 8 : 4));
        }

        mode.addActionListener(e -> style(s -> s.withMode((Style.Mode) mode.getSelectedItem())));
        band.addActionListener(e -> {
            Layer l = studio.layers.getActive();
            if (!syncing && l != null && band.getSelectedIndex() >= 0) {
                studio.loader.setBand(l, band.getSelectedIndex());
            }
        });
        for (FComboBox c : colours) {
            c.addActionListener(e -> style(s -> s.withBands(colours[0].getSelectedIndex(), colours[1].getSelectedIndex(), colours[2].getSelectedIndex())));
        }
        palette.addActionListener(e -> {
            Layer l = studio.layers.getActive();
            if (!syncing && l != null && palette.getSelectedItem() != null) {
                studio.loader.setPalette(l, palette.getSelectedItem().toString());
            }
        });
        reversed.addActionListener(e -> style(s -> s.withReversed(reversed.isSelected())));
        division.addActionListener(e -> style(s -> s.withDivision((Style.Division) division.getSelectedItem())));
        classes.addChangeListener(e -> style(s -> s.withClasses(classes.getValue())));
        stretch.addActionListener(e -> chooseStretch());
        opacity.addChangeListener(e -> style(s -> s.withOpacity(opacity.getValue() / 100f)));
        relief.addActionListener(e -> style(s -> s.withRelief(relief.isSelected())));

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

    /** Untereinander, mit einer Überschrift darüber. */
    private static JPanel group(String title, JComponent... parts) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        List<JComponent> all = new ArrayList<>(List.of(parts));
        if (title != null) {
            all.add(0, Dialogs.label(title, Look.quiet()));
        }
        for (JComponent c : all) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
            p.add(Box.createVerticalStrut(3));
        }
        return p;
    }

    // ------------------------------------------------------------------ Vom Benutzer

    /** Ändert den Stil der ausgewählten Ebene, außer die Felder werden gerade nur gefüllt. */
    private void style(UnaryOperator<Style> change) {
        Layer l = studio.layers.getActive();
        if (!syncing && l != null) {
            studio.loader.setStyle(l, change.apply(l.getStyle()));
        }
    }

    private void chooseStretch() {
        Layer l = studio.layers.getActive();
        Style.Stretch s = (Style.Stretch) stretch.getSelectedItem();
        if (syncing || l == null || !l.isReady()) {
            return;
        }
        if (s == Style.Stretch.MANUAL) {
            // Mit dem beginnen, was gerade gilt
            ElevationClipRange r = studio.stage.getColouring(l).getRange();
            style(t -> t.withRange(r.getClipMin(), r.getClipMax()));
            low.requestFocusInWindow();
        } else {
            style(t -> t.withStretch(s));
        }
    }

    private void takeLimits() {
        Layer l = studio.layers.getActive();
        if (syncing || l == null || l.getStyle().stretch() != Style.Stretch.MANUAL) {
            return;
        }
        Float a = number(low.getText());
        Float b = number(high.getText());
        if (a == null || b == null || !(a < b)) {
            studio.say("Der Wertebereich braucht zwei Zahlen, die kleinere zuerst", Studio.Tone.ERROR);
            sync();
        } else if (a != l.getStyle().low() || b != l.getStyle().high()) {
            style(s -> s.withRange(a, b));
        }
    }

    /** Eine Zahl in deutscher oder englischer Schreibweise, oder {@code null}. */
    static Float number(String text) {
        String t = text.strip().replace('−', '-').replace(" ", "");
        if (t.indexOf(',') >= 0) {
            t = t.replace(".", "").replace(',', '.');
        } else if (t.matches("-?\\d{1,3}(\\.\\d{3})+")) {
            t = t.replace(".", ""); // 1.250 ist hier eintausendzweihundertfünfzig
        }
        try {
            float f = Float.parseFloat(t);
            return Float.isFinite(f) ? f : null;
        } catch (NumberFormatException ex) {
            return null;
        }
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

    /** Was sich bei dieser Ebene als Darstellung anbietet. */
    static List<Style.Mode> modes(Layer l) {
        List<Style.Mode> out = new ArrayList<>(List.of(Style.Mode.RAMP, Style.Mode.CLASSES));
        if (l != null && l.isReady() && l.getFile() != null) {
            RasterMetadataDTO m = l.getRaster().getMetadata();
            Appearance a = m.getAppearance();
            if (m.getBandCount() > 2 || a.colourBands() != null) {
                out.add(0, Style.Mode.PICTURE);
            }
            if (a.colourTable() != null) {
                out.add(0, Style.Mode.TABLE);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Anzeige

    void sync() {
        syncing = true;
        try {
            Layer l = studio.layers.getActive();
            boolean ready = l != null && l.isReady();
            name.setText(l == null ? "Keine Ebene ausgewählt" : l.getName());
            name.setToolTipText(l == null || l.getFile() == null ? null : l.getFile().getPath());
            RasterMetadataDTO meta = ready ? l.getRaster().getMetadata() : null;
            Style s = ready ? l.getStyle() : Style.PLAIN;
            boolean picture = ready && s.mode() == Style.Mode.PICTURE;
            boolean table = ready && s.mode() == Style.Mode.TABLE;
            boolean divided = ready && s.mode() == Style.Mode.CLASSES;

            modeRow.setVisible(ready);
            choose(mode, modes(l).toArray(), s.mode());
            bandRow.setVisible(ready && !picture && meta.getBandCount() > 1);
            coloursRow.setVisible(picture);
            if (ready && meta.getBandCount() > 1) {
                String[] names = meta.getBandNames();
                choose(band, names, names[Math.min(l.getBand(), names.length - 1)]);
                for (int i = 0; i < 3; i++) {
                    choose(colours[i], names, names[Math.min(s.bands()[i], names.length - 1)]);
                }
            }
            paletteRow.setVisible(!picture && !table);
            palette.setEnabled(l != null);
            reversed.setEnabled(ready);
            reversed.setSelected(s.reversed());
            if (l != null) {
                String shown = l.getPalette().getPaletteName();
                List<String> all = new ArrayList<>(palettes);
                if (!all.contains(shown)) {
                    all.add(shown);
                }
                choose(palette, all.toArray(), shown);
                boolean instead = l.getPaletteName() != null && !shown.equals(l.getPaletteName());
                palette.setToolTipText(instead ? "Gewünscht ist „" + l.getPaletteName() + "“, aber Oracle antwortet nicht oder kennt sie nicht" : l.getPalette().getDescription());
            }
            classesRow.setVisible(divided);
            division.setSelectedItem(s.division());
            boolean counted = s.division() != Style.Division.VALUES;
            classesLabel.setText("Höchstens " + s.classes() + " Klassen");
            classesLabel.setVisible(counted);
            classes.setVisible(counted);
            if (!classes.getValueIsAdjusting()) {
                classes.setValue(s.classes());
            }
            stretchRow.setVisible(ready && !table && !(divided && !counted));
            stretch.setSelectedItem(s.stretch());
            limits.setVisible(stretchRow.isVisible() && s.stretch() == Style.Stretch.MANUAL);
            if (!low.isFocusOwner() && !high.isFocusOwner()) {
                low.setText(FileReport.number(s.low()));
                high.setText(FileReport.number(s.high()));
            }
            Colouring c = ready ? studio.stage.getColouring(l) : null;
            legend.set(ready && !picture ? l : null, c);
            legend.setVisible(ready && !picture);
            opacityRow.setVisible(ready);
            opacityLabel.setText("Deckkraft " + Math.round(s.opacity() * 100) + " %");
            if (!opacity.getValueIsAdjusting()) {
                opacity.setValue(Math.round(s.opacity() * 100));
            }
            relief.setVisible(ready && !picture && !s.isCategories());
            relief.setSelected(ready && l.isRelief());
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

    /** Füllt eine Auswahl neu, aber nur, wenn sich ihre Einträge geändert haben; sonst klappte eine offene Liste zu. */
    @SuppressWarnings("unchecked")
    private static void choose(FComboBox box, Object[] items, Object selected) {
        boolean same = box.getItemCount() == items.length;
        for (int i = 0; same && i < items.length; i++) {
            same = items[i].equals(box.getItemAt(i));
        }
        if (!same) {
            box.setModel(new DefaultComboBoxModel<>(items));
        }
        if (!selected.equals(box.getSelectedItem())) {
            box.setSelectedItem(selected);
        }
    }

    /** Die Farben als Balken mit den Grenzen der Skala. */
    private static final class Legend extends JComponent {
        private static final long serialVersionUID = 1L;
        private transient Layer layer;
        private transient Colouring colours;

        Legend() {
            setPreferredSize(new Dimension(200, 46));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
        }

        void set(Layer l, Colouring c) {
            layer = l;
            colours = c;
            ElevationClipRange r = c == null ? null : c.getRange();
            setToolTipText(l == null || c.isDiscrete() ? null : r.isClipping() ? "Werte außerhalb, von " + FileReport.number(r.getRawMin()) + " bis "
                    + FileReport.number(r.getRawMax()) + ", bekommen die Farbe am Rand" : "Vom kleinsten bis zum größten Wert");
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (layer == null || !layer.isReady()) {
                return;
            }
            Graphics2D g = Look.smooth(g0);
            int w = getWidth();
            List<Colouring.Step> steps = colours.getSteps();
            for (int x = 0; x < w; x++) {
                int rgb = steps.isEmpty() ? colours.getRamp((float) x / Math.max(1, w - 1)) : steps.get(Math.min(steps.size() - 1, x * steps.size() / Math.max(1, w))).rgb();
                g.setColor(new java.awt.Color(rgb));
                g.fillRect(x, 4, 1, 16);
            }
            g.setColor(Look.line());
            g.drawRect(0, 4, w - 1, 15);
            g.setFont(Look.font(11f));
            g.setColor(Look.text());
            FontMetrics fm = g.getFontMetrics();
            if (colours.isDiscrete()) {
                g.drawString(steps.size() == 1 ? "1 Klasse" : steps.size() + " Klassen", 0, 37);
            } else {
                double a = steps.isEmpty() ? colours.getRange().getClipMin() : steps.get(0).low();
                double b = steps.isEmpty() ? colours.getRange().getClipMax() : steps.get(steps.size() - 1).high();
                String unit = layer.getRaster().getMetadata().getUnit();
                boolean middle = steps.isEmpty();
                for (int i = 0; i < 3; i++) {
                    if (i == 1 && !middle) {
                        continue; // Klassen sind hier gleich breit gezeichnet, dazwischen stimmte der Wert nicht
                    }
                    String t = number(a + (b - a) * i / 2, b - a) + (i == 2 && !unit.isEmpty() ? " " + unit : "");
                    int x = i * (w - 1) / 2;
                    g.drawLine(x, 20, x, 24);
                    g.drawString(t, i == 0 ? 0 : i == 1 ? x - fm.stringWidth(t) / 2 : w - fm.stringWidth(t), 37);
                }
            }
            g.dispose();
        }

        /** So viele Stellen, wie die Spanne der Skala sinnvoll macht. */
        private static String number(double v, double span) {
            return Decoration.label(v, span > 100 ? 1 : span > 5 ? 0.1 : span > 0.5 ? 0.01 : span > 1e-3 ? 1e-4 : 0);
        }
    }
}
