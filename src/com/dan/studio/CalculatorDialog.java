package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.ftable.FScrollPane;
import com.dan.ftextfield.FTextfield;
import com.dan.layer.Calculation;
import com.dan.layer.Layer;
import com.dan.raster.Formula;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.Step;

/**
 * Fenster „Rasterrechner“: Jede geöffnete Ebene hat einen Buchstaben, eine
 * Formel macht daraus eine neue. Was an der Formel nicht stimmt, steht gleich
 * darunter. Ist eine gerechnete Ebene ausgewählt, lässt sich ihre Formel ändern.
 */
final class CalculatorDialog {

    /**
     * Ein Name, der in der Formel stehen darf.
     *
     * @param bands   Zahl der Bänder; mit mehr als einem geht auch {@code a3} für das dritte
     * @param picture ein Farbbild, dessen Band erst zu nennen ist
     * @param place   Lage der Zellen oder {@code null}, wenn unbekannt
     */
    private record Variable(String name, String title, Layer.Source source, int band, List<Step> steps, int bands, boolean picture, String unit, RasterLocation place) { }

    private static final Pattern WITH_BAND = Pattern.compile("([a-z]+)(\\d{1,4})");

    private final Studio studio;
    /** Die gerechnete Ebene, deren Formel sich ändern lässt, oder {@code null}. */
    private final Layer edited;
    private final List<Variable> variables = new ArrayList<>();
    private final FTextfield formula = new FTextfield();
    private final FTextfield unit = new FTextfield();
    private final FComboBox insert = new FComboBox();
    private final FComboBox grid = new FComboBox();
    private final FLabel verdict = Dialogs.label("", Look.quiet());
    private final FButton make = new FButton();
    private final FButton change = new FButton();
    private Calculation result;
    /** Der Benutzer hat die Einheit selbst eingetragen. */
    private boolean ownUnit;
    private boolean filling;

    private CalculatorDialog(Studio studio) {
        this.studio = studio;
        Layer a = studio.layers.getActive();
        edited = a != null && a.getSource().kind() == Layer.Kind.FORMULA && a.getSteps().isEmpty() ? a : null;
        collect();
    }

    static CalculatorDialog show(Window owner, Studio studio) {
        CalculatorDialog d = new CalculatorDialog(studio);
        d.open(owner);
        return d;
    }

    private void collect() {
        if (edited != null) {
            for (Calculation.Operand o : edited.getSource().calculation().operands()) {
                Layer same = studio.layers.getLayers().stream().filter(l -> l.isReady() && l.getSource().equals(o.source()) && l.getBand() == o.band() && l.getSteps().equals(o.steps()))
                        .findFirst().orElse(null);
                RasterMetadataDTO m = same == null ? null : same.getRaster().getMetadata();
                variables.add(new Variable(o.name(), same == null ? o.source().title() : same.getName(), o.source(), o.band(), o.steps(), 1, false, m == null ? "" : m.getUnit(),
                        m == null ? null : m.getLocation()));
            }
        }
        for (Layer l : studio.layers.getLayers()) {
            if (l.isReady() && l != edited && variables.stream().noneMatch(v -> v.source.equals(l.getSource()) && v.steps.equals(l.getSteps()) && v.band == l.getBand())) {
                RasterMetadataDTO m = l.getRaster().getMetadata();
                variables.add(new Variable(free(), l.getName(), l.getSource(), l.getBand(), l.getSteps(), m.getBandCount(), l.getPicture() != null, m.getUnit(), m.getLocation()));
            }
        }
    }

    /** Der nächste Buchstabe von a bis w, danach aa, ab und so weiter; x und y sind die Koordinaten. */
    private String free() {
        for (int i = 0;; i++) {
            String s = (i < 23 ? "" : String.valueOf((char) ('a' + i / 23 - 1))) + (char) ('a' + i % 23);
            if (variables.stream().noneMatch(v -> v.name.replaceAll("\\d", "").equals(s))) {
                return s;
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void open(Window owner) {
        FDialog dialog = Dialogs.window(owner, "Rasterrechner", 820, 600, false);
        DefaultTableModel rows = new DefaultTableModel(new Object[] {"Name", "Ebene", "Zellen", "Einheit"}, 0) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        for (Variable v : variables) {
            rows.addRow(new Object[] {v.bands > 1 ? v.picture ? v.name + "1 bis " + v.name + v.bands : v.name + ", " + v.name + "1 bis " + v.name + v.bands : v.name, v.title,
                v.place == null ? "–" : String.format(Locale.GERMANY, "%,d × %,d", v.place.getWidth(), v.place.getHeight()), v.unit});
        }
        JTable table = new JTable(rows);
        Tables.style(table, 2);
        table.getColumnModel().getColumn(1).setPreferredWidth(340);
        table.setToolTipText("Doppelklick setzt den Namen in die Formel; a3 meint das dritte Band von a");
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int i = table.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && i >= 0) {
                    Variable v = variables.get(i);
                    put(v.picture ? v.name + "1" : v.name);
                }
            }
        });
        FScrollPane scroll = new FScrollPane(table);
        scroll.setPreferredSize(new Dimension(760, 190));

        Map<String, String> functions = Formula.functions();
        List<Object> names = new ArrayList<>();
        names.add("Funktion einfügen …");
        functions.forEach((k, v) -> names.add(k + "   " + v));
        insert.setModel(new DefaultComboBoxModel<>(names.toArray()));
        insert.addActionListener(e -> {
            int i = insert.getSelectedIndex() - 1;
            if (i >= 0) {
                String f = new ArrayList<>(functions.keySet()).get(i);
                put(f.equals("x, y") ? "x" : f);
                insert.setSelectedIndex(0);
            }
        });
        List<Object> grids = new ArrayList<>();
        grids.add("Das erste Raster der Formel");
        variables.forEach(v -> grids.add(v.name + ": " + v.title));
        grid.setModel(new DefaultComboBoxModel<>(grids.toArray()));
        grid.setToolTipText("Auf wessen Zellen gerechnet wird; Raster mit anderen Zellen werden dafür umgerechnet");
        for (FTextfield t : new FTextfield[] {formula, unit}) {
            t.setPreferredSize(new Dimension(160, 40));
        }
        formula.setToolTipText("Etwa b - a für den Unterschied, (a4 - a3) / (a4 + a3) oder wenn(a > 500; a; leer)");
        unit.setToolTipText("Einheit des Ergebnisses, soweit sie sich nicht von selbst ergibt");

        JPanel fields = Dialogs.grid();
        Dialogs.row(fields, 0, Dialogs.label("Formel", Look.GOLD), formula);
        Dialogs.row(fields, 1, Dialogs.label("", Look.quiet()), verdict);
        Dialogs.row(fields, 2, Dialogs.label("Hilfe", Look.quiet()), insert);
        Dialogs.row(fields, 3, Dialogs.label("Einheit", Look.quiet()), unit);
        Dialogs.row(fields, 4, Dialogs.label("Zellen wie", Look.quiet()), grid);

        make.setText("Als neue Ebene");
        make.addActionListener(e -> {
            studio.calculate(result);
            dialog.dispose();
        });
        change.setText("Ebene ändern");
        change.setVisible(edited != null);
        change.addActionListener(e -> {
            studio.loader.setSource(edited, Layer.Source.of(result));
            dialog.dispose();
        });
        JPanel pane = dialog.getComponentPane();
        pane.add(scroll, BorderLayout.NORTH);
        pane.add(fields, BorderLayout.CENTER);
        pane.add(Dialogs.buttons(Dialogs.button("Abbrechen", dialog::dispose), change, make), BorderLayout.SOUTH);

        if (edited != null) {
            Calculation c = edited.getSource().calculation();
            formula.setText(c.formula());
            grid.setSelectedIndex(c.grid() == 0 ? 0 : c.grid() + 1);
            sync(); // trägt die Einheit ein, die sich von selbst ergibt
            ownUnit = !c.unit().isBlank() && !c.unit().equals(unit.getText());
            unit.setText(ownUnit ? c.unit() : unit.getText());
        }
        formula.getDocument().addDocumentListener(Dialogs.changed(this::sync));
        unit.getDocument().addDocumentListener(Dialogs.changed(() -> {
            if (!filling) {
                ownUnit = !unit.getText().isBlank();
                sync();
            }
        }));
        grid.addActionListener(e -> sync());
        sync();
        Dialogs.show(dialog);
        formula.requestFocusInWindow();
    }

    /** Setzt etwas an die Schreibmarke. */
    private void put(String text) {
        formula.replaceSelection(text);
        formula.requestFocusInWindow();
    }

    /** Schreibt eine Formel hin, als hätte der Benutzer es getan. */
    void write(String text, String itsUnit, int gridIndex) {
        formula.setText(text);
        if (itsUnit != null) {
            unit.setText(itsUnit);
        }
        grid.setSelectedIndex(gridIndex);
    }

    Calculation getResult() { return result; }

    String getVerdict() { return verdict.getText(); }

    String getUnit() { return unit.getText(); }

    FButton getButton() { return edited == null ? make : change; }

    private Calculation.Operand operand(String name) {
        for (Variable v : variables) {
            if (v.name.equals(name)) {
                if (v.picture) {
                    throw new IllegalArgumentException("„" + name + "“ ist ein Farbbild; bitte ein Band nennen, etwa " + name + "1");
                }
                return new Calculation.Operand(name, v.source, v.band, v.steps);
            }
        }
        Matcher m = WITH_BAND.matcher(name);
        for (Variable v : variables) {
            if (m.matches() && v.name.equals(m.group(1))) {
                int band = Integer.parseInt(m.group(2));
                if (band < 1 || band > v.bands) {
                    throw new IllegalArgumentException("„" + v.title + "“ hat " + (v.bands == 1 ? "nur ein Band" : "die Bänder 1 bis " + v.bands));
                }
                return new Calculation.Operand(name, v.source, band - 1, v.steps);
            }
        }
        throw new IllegalArgumentException("„" + name + "“ steht nicht in der Liste");
    }

    private Variable variable(Calculation.Operand o) {
        return variables.stream().filter(v -> v.source.equals(o.source()) && v.steps.equals(o.steps())).findFirst().orElseThrow();
    }

    private void sync() {
        if (filling) {
            return;
        }
        result = null;
        String say;
        if (formula.getText().isBlank()) {
            say = "Zum Beispiel: b - a";
        } else {
            try {
                Formula f = Formula.parse(formula.getText());
                List<Calculation.Operand> all = new ArrayList<>();
                Map<String, String> units = new HashMap<>();
                for (String name : f.getNames()) {
                    Calculation.Operand o = operand(name);
                    all.add(o);
                    units.put(name, variable(o).unit);
                }
                int g = 0;
                if (grid.getSelectedIndex() > 0) {
                    Variable v = variables.get(grid.getSelectedIndex() - 1);
                    g = -1;
                    for (int i = 0; i < all.size() && g < 0; i++) {
                        g = variable(all.get(i)) == v ? i : -1;
                    }
                    if (g < 0) {
                        all.add(new Calculation.Operand(v.name, v.source, v.band, v.steps));
                        g = all.size() - 1;
                    }
                }
                if (all.isEmpty()) {
                    throw new IllegalArgumentException("Die Formel nennt keine Ebene; bitte eine verwenden oder unten die Zellen wählen");
                }
                if (!ownUnit) {
                    filling = true;
                    unit.setText(f.unit(units));
                    filling = false;
                }
                result = new Calculation(f.getText(), unit.getText().strip(), g, all);
                say = describe(all, g);
            } catch (Formula.Mistake ex) {
                say = ex.getMessage() + (ex.getPosition() > 0 && ex.getPosition() < formula.getText().length() ? " (Zeichen " + (ex.getPosition() + 1) + ")" : "");
            } catch (IllegalArgumentException ex) {
                say = ex.getMessage();
            }
        }
        verdict.setText(say);
        verdict.setForeground(result != null ? Look.quiet() : Look.text());
        make.setEnabled(result != null);
        change.setEnabled(result != null);
    }

    /** Was herauskommt, und welche Raster dafür umgerechnet werden. */
    private String describe(List<Calculation.Operand> all, int g) {
        RasterLocation place = variable(all.get(g)).place;
        if (place == null) {
            return "Die Formel ist in Ordnung";
        }
        List<String> moved = all.stream().filter(o -> variable(o).place != null && !variable(o).place.isSameAs(place)).map(Calculation.Operand::name).toList();
        return String.format(Locale.GERMANY, "Ergibt %,d × %,d Zellen", place.getWidth(), place.getHeight())
                + (moved.isEmpty() ? "" : "; auf diese Zellen umgerechnet: " + String.join(", ", moved));
    }
}
