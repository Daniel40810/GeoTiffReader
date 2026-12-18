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
import com.dan.layer.Calculation;
import com.dan.layer.Colouring;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.LayerStack;
import com.dan.layer.Style;
import com.dan.map.Decoration;
import com.dan.raster.Analysis;
import com.dan.raster.Appearance;
import com.dan.raster.CoordinateText;
import com.dan.raster.Crop;
import com.dan.raster.FileReport;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.Resampling;
import com.dan.raster.Step;

/** Wie die ausgewählte Ebene entsteht und aussieht: Auswertung, Darstellung, Bänder, Palette, Wertebereich, Deckkraft. */
final class LayerSettings extends JPanel {

    private static final long serialVersionUID = 1L;
    /** Bis zu dieser Größe ist eine Auswertung so schnell gerechnet, dass das Bild dem Regler schon beim Ziehen folgt. */
    private static final long QUICK_CELLS = 3_000_000;
    /** Teilung des Reglers für die Überhöhung: Zehntel. */
    private static final int TENTHS = 10;

    private final transient Studio studio;
    private final FLabel name = Dialogs.label("", Look.text());
    private final FLabel path = Dialogs.label("", Look.quiet());
    private final FComboBox variant = new FComboBox();
    private final FComboBox gradient = new FComboBox((Object[]) Analysis.Gradient.values());
    private final FLabel fromLabel = Dialogs.label("", Look.quiet());
    private final FSlider from = new FSlider(0, 360, 315);
    private final FLabel heightLabel = Dialogs.label("", Look.quiet());
    private final FSlider height = new FSlider(0, 90, 45);
    private final FLabel factorLabel = Dialogs.label("", Look.quiet());
    private final FSlider factor = new FSlider(1, 10 * TENTHS, TENTHS);
    private final FComboBox mode = new FComboBox();
    private final FComboBox band = new FComboBox();
    private final FComboBox[] colours = {new FComboBox(), new FComboBox(), new FComboBox()};
    private final FComboBox palette = new FComboBox();
    private final FCheckBox reversed = new FCheckBox("Palette umkehren");
    private final FComboBox division = new FComboBox((Object[]) Style.Division.values());
    private final FLabel classesLabel = Dialogs.label("", Look.quiet());
    private final FSlider classes = new FSlider(2, Style.MAX_CLASSES, 7);
    private final FLabel intervalLabel = Dialogs.label("", Look.quiet());
    private final FTextfield interval = new FTextfield("");
    private final FComboBox ink = new FComboBox((Object[]) Style.Ink.values());
    private final FLabel widthLabel = Dialogs.label("", Look.quiet());
    private final FSlider width = new FSlider(Math.round(Style.Lines.LEAST_WIDTH * TENTHS), Math.round(Style.Lines.MOST_WIDTH * TENTHS), TENTHS);
    private final FCheckBox labels = new FCheckBox("Linien beschriften");
    private final FComboBox stretch = new FComboBox((Object[]) Style.Stretch.values());
    private final FTextfield low = new FTextfield("");
    private final FTextfield high = new FTextfield("");
    private final Legend legend = new Legend();
    private final FLabel opacityLabel = Dialogs.label("", Look.quiet());
    private final FSlider opacity = new FSlider(0, 100, 100);
    private final FCheckBox relief = new FCheckBox("Formt das Gelände");
    private final FLabel cell = Dialogs.label("", Look.quiet());
    private final FLabel extent = Dialogs.label("", Look.quiet());

    private final FLabel kind = Dialogs.label("", Look.quiet());
    private final JComponent variantRow = group(null, kind, variant);
    private final JComponent gradientRow = group(null, gradient);
    private final JComponent fromRow = group(null, fromLabel, from);
    private final JComponent heightRow = group(null, heightLabel, height);
    private final JComponent factorRow = group(null, factorLabel, factor);
    private final JComponent linesRow = group(null, intervalLabel, interval, Dialogs.label("Linienfarbe", Look.quiet()), ink, widthLabel, width, labels);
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
        for (JComponent c : new JComponent[] {name, path, variantRow, gradientRow, fromRow, heightRow, factorRow, modeRow, bandRow, coloursRow, linesRow, paletteRow, classesRow, stretchRow, limits, legend, opacityRow, relief, cell, extent}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(c);
            add(Box.createVerticalStrut(c == name ? 8 : 4));
        }

        variant.addActionListener(e -> analysis(a -> a.withVariant((Analysis.Variant) variant.getSelectedItem()), null));
        gradient.addActionListener(e -> analysis(a -> a.withGradient((Analysis.Gradient) gradient.getSelectedItem()), null));
        from.addChangeListener(e -> analysis(a -> a.withLight(from.getValue(), a.altitude()), from));
        height.addChangeListener(e -> analysis(a -> a.withLight(a.azimuth(), height.getValue()), height));
        factor.addChangeListener(e -> analysis(a -> a.withFactor(factor.getValue() / (float) TENTHS), factor));
        interval.setToolTipText("In der Einheit der Werte; leer = passend zum Raster. Wird es auf der Karte zu eng, bleiben nur die stärkeren Linien stehen");
        interval.addActionListener(e -> takeInterval());
        interval.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                takeInterval();
            }
        });
        ink.addActionListener(e -> style(s -> s.withLines(s.lines().withInk((Style.Ink) ink.getSelectedItem()))));
        width.addChangeListener(e -> style(s -> s.withLines(s.lines().withWidth(width.getValue() / (float) TENTHS))));
        labels.addActionListener(e -> style(s -> s.withLines(s.lines().withLabels(labels.isSelected()))));
        labels.setToolTipText("Die stärkeren Linien tragen auf der Karte ihre Höhe");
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
            // Eine Beschriftung, die ihren Text erst später bekommt, braucht trotzdem schon ihren Platz
            boolean blank = c instanceof FLabel l && l.getText().isEmpty();
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, (blank ? Dialogs.label("X", Look.quiet()) : c).getPreferredSize().height));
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

    /**
     * Rechnet die ausgewählte Auswertung anders.
     *
     * @param slider Regler, der gerade bewegt wird; ein großes Raster und eines aus Oracle rechnen erst, wenn er losgelassen ist
     */
    private void analysis(UnaryOperator<Analysis> change, FSlider slider) {
        Layer l = studio.layers.getActive();
        if (syncing || l == null || l.getAnalysis() == null || !l.isReady()) {
            return;
        }
        Analysis next = change.apply(l.getAnalysis());
        boolean quick = l.getFile() != null && (long) l.getRaster().getWidth() * l.getRaster().getHeight() <= QUICK_CELLS;
        if (slider != null && slider.getValueIsAdjusting() && !quick) {
            describeLight(next);
            return;
        }
        studio.loader.setAnalysis(l, next);
        sync();
    }

    private void describeLight(Analysis a) {
        fromLabel.setText("Licht aus " + CoordinateText.direction(a.azimuth()) + ", " + a.azimuth() + "°");
        heightLabel.setText("Höhe über dem Horizont: " + a.altitude() + "°");
        factorLabel.setText("Überhöhung " + FileReport.number(a.factor()) + "-fach");
    }

    private void takeInterval() {
        Layer l = studio.layers.getActive();
        if (syncing || l == null || !l.isReady() || !l.isLines()) {
            return;
        }
        boolean auto = interval.getText().isBlank();
        Float v = auto ? (Float) 0f : number(interval.getText());
        if (v == null || !auto && !(v > 0)) {
            studio.say("Der Abstand der Höhenlinien braucht eine Zahl größer als 0; leer heißt passend zum Raster", Studio.Tone.ERROR);
            sync();
        } else if (v != l.getStyle().lines().interval()) {
            style(s -> s.withLines(s.lines().withInterval(v)));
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
        if (l != null && l.isReady()) {
            RasterMetadataDTO m = l.getRaster().getMetadata();
            Appearance a = m.getAppearance();
            if (m.getAnalysis() != null ? !m.getAnalysis().isAngle() && !a.greyImage() : !a.greyImage() && a.colourTable() == null) {
                out.add(Style.Mode.LINES);
            }
            if (m.getAnalysis() != null || l.getSource().kind() == Layer.Kind.FORMULA) {
                return out; // Farbbild und Farbtabelle gibt es nur bei Bändern einer Datei oder eines GeoRasters
            }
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
            boolean lines = ready && s.mode() == Style.Mode.LINES;
            boolean inked = lines && s.lines().ink() != Style.Ink.PALETTE;
            Analysis made = ready ? l.getAnalysis() : null;
            Colouring c = ready ? studio.stage.getColouring(l) : null;

            String way = l == null ? "" : path(l);
            path.setText(way);
            path.setToolTipText(way.isEmpty() ? null : explain(l));
            path.setVisible(!way.isEmpty());
            variantRow.setVisible(made != null);
            gradientRow.setVisible(made != null && made.kind().usesGradient());
            fromRow.setVisible(made != null && made.usesAzimuth());
            heightRow.setVisible(made != null && made.usesAltitude());
            factorRow.setVisible(made != null && made.kind() == Analysis.Kind.HILLSHADE);
            if (made != null) {
                kind.setText("Auswertung: " + made.kind());
                kind.setToolTipText(made.variant().hint());
                choose(variant, made.kind().variants().toArray(), made.variant());
                variant.setVisible(made.kind().variants().size() > 1);
                variant.setToolTipText(made.variant().hint());
                gradient.setSelectedItem(made.gradient());
                gradient.setToolTipText(made.gradient().hint());
                describeLight(made);
                follow(from, made.azimuth());
                follow(height, made.altitude());
                follow(factor, Math.round(made.factor() * TENTHS));
            }
            linesRow.setVisible(lines);
            if (lines) {
                String unit = meta.getUnit().isEmpty() ? "" : " " + meta.getUnit();
                double step = c.getContour().step();
                intervalLabel.setText("Abstand: " + Decoration.label(step, step) + unit + (s.lines().interval() > 0 ? "" : ", passend zum Raster"));
                if (!interval.isFocusOwner()) {
                    interval.setText(s.lines().interval() > 0 ? FileReport.number(s.lines().interval()) : "");
                }
                ink.setSelectedItem(s.lines().ink());
                widthLabel.setText("Strichstärke " + FileReport.number(s.lines().width()));
                follow(width, Math.round(s.lines().width() * TENTHS));
                labels.setSelected(s.lines().labels());
            }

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
            paletteRow.setVisible(!picture && !table && !inked);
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
            follow(classes, s.classes());
            stretchRow.setVisible(ready && !table && !(divided && !counted) && !inked && !(made != null && made.isAngle()));
            stretch.setSelectedItem(s.stretch());
            limits.setVisible(stretchRow.isVisible() && s.stretch() == Style.Stretch.MANUAL);
            if (!low.isFocusOwner() && !high.isFocusOwner()) {
                low.setText(FileReport.number(s.low()));
                high.setText(FileReport.number(s.high()));
            }
            legend.set(ready && !picture ? l : null, c);
            legend.setVisible(ready && !picture && !inked);
            opacityRow.setVisible(ready);
            opacityLabel.setText("Deckkraft " + Math.round(s.opacity() * 100) + " %");
            follow(opacity, Math.round(s.opacity() * 100));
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

    /** Woraus die Ebene entstand, in einer Zeile; leer, wenn sie zeigt, was in der Datei steht. */
    private static String path(Layer l) {
        List<String> parts = new ArrayList<>();
        if (l.getSource().calculation() != null) {
            parts.add("Formel");
        }
        for (Step s : l.getSteps()) {
            parts.add(switch (s) {
                case Analysis a -> a.kind().toString();
                case Crop c -> "Zuschnitt";
                case Resampling r -> r.epsg() > 0 ? "EPSG:" + r.epsg() : "neue Zellgröße";
            });
        }
        return parts.isEmpty() || parts.size() == 1 && l.getAnalysis() != null ? "" : "Rechenweg: " + String.join(" → ", parts);
    }

    /** Der Rechenweg ausführlich, für den Hinweis. */
    private static String explain(Layer l) {
        StringBuilder sb = new StringBuilder("<html>");
        Calculation c = l.getSource().calculation();
        if (c != null) {
            sb.append(escape(c.formula()));
            c.operands().forEach(o -> sb.append("<br>").append(escape(o.name())).append(" = ").append(escape(o.source().title())).append(", Band ").append(o.band() + 1));
        } else {
            sb.append(escape(l.getSource().title())).append(", Band ").append(l.getBand() + 1);
        }
        for (Step s : l.getSteps()) {
            sb.append("<br>→ ").append(switch (s) {
                case Analysis a -> a.kind() + ", " + a.variant();
                case Crop k -> k.box() ? "auf ein Rechteck zugeschnitten" : "auf einen Umriss mit " + k.outline().length / 2 + " Punkten zugeschnitten";
                case Resampling r -> (r.epsg() > 0 ? "nach EPSG:" + r.epsg() : "im selben System") + (r.cellWidth() > 0 ? ", Zelle " + FileReport.number(r.cellWidth()) : "")
                        + ", " + r.method();
            });
        }
        return sb.append("</html>").toString();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Stellt einen Regler, außer er wird gerade gezogen. */
    private static void follow(FSlider slider, int value) {
        if (!slider.getValueIsAdjusting()) {
            slider.setValue(value);
        }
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
                unit = unit.isEmpty() || unit.equals("°") ? unit : " " + unit;
                for (int i = 0; i < 3; i++) {
                    if (i == 1 && !middle) {
                        continue; // Klassen sind hier gleich breit gezeichnet, dazwischen stimmte der Wert nicht
                    }
                    String t = number(a + (b - a) * i / 2, b - a) + (i == 2 ? unit : "");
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
