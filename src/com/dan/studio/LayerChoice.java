package com.dan.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import javax.swing.DefaultComboBoxModel;

import com.dan.fcombobox.FComboBox;
import com.dan.layer.Layer;
import com.dan.layer.LayerStack;

/** Auswahl einer geöffneten Ebene; die Liste folgt dem, was im Hauptfenster geschieht. */
final class LayerChoice {

    final FComboBox box = new FComboBox();
    private final Studio studio;
    private final Predicate<Layer> fits;
    /** Erster Eintrag ohne Ebene, oder {@code null}. */
    private final String none;
    private final Runnable changed;
    private final LayerStack.Listener listener;
    private List<Layer> offered = List.of();
    private Layer chosen;
    private boolean filling;

    /**
     * @param fits    welche Ebenen zur Wahl stehen
     * @param none    Eintrag für „keine“, oder {@code null}, wenn immer eine gewählt ist
     * @param changed eine andere Ebene ist gewählt, oder die gewählte hat andere Werte
     */
    LayerChoice(Studio studio, Predicate<Layer> fits, String none, Layer first, Runnable changed) {
        this.studio = studio;
        this.fits = fits;
        this.none = none;
        this.changed = changed;
        chosen = first;
        listener = (layer, change) -> {
            if (change == LayerStack.Change.PROGRESS || change == LayerStack.Change.COLOURS) {
                return;
            }
            Layer before = chosen;
            fill();
            if (chosen != before || change == LayerStack.Change.DATA && layer == chosen) {
                changed.run();
            }
        };
        studio.layers.addListener(listener);
        fill();
        box.addActionListener(e -> {
            int i = box.getSelectedIndex() - (none == null ? 0 : 1);
            if (!filling) {
                chosen = i >= 0 && i < offered.size() ? offered.get(i) : null;
                changed.run();
            }
        });
    }

    Layer get() { return chosen; }

    /** Wählt eine andere Ebene, als hätte der Benutzer es getan. */
    void choose(Layer l) {
        box.setSelectedIndex(offered.indexOf(l) + (none == null ? 0 : 1));
    }

    /** Liest die Ebenen neu ein, etwa weil eine andere Bedingung gilt. */
    void refresh() {
        fill();
    }

    @SuppressWarnings("unchecked")
    private void fill() {
        List<Layer> now = studio.layers.getLayers().stream().filter(l -> l.isReady() && fits.test(l)).toList();
        if (!now.contains(chosen)) {
            chosen = none != null || now.isEmpty() ? null : now.get(0);
        }
        List<Object> names = new ArrayList<>(now.stream().map(Layer::getName).toList());
        if (none != null) {
            names.add(0, none);
        }
        filling = true;
        offered = now;
        box.setModel(new DefaultComboBoxModel<>(names.toArray()));
        box.setSelectedIndex(names.isEmpty() ? -1 : chosen == null ? 0 : now.indexOf(chosen) + (none == null ? 0 : 1));
        filling = false;
    }

    void dispose() {
        studio.layers.removeListener(listener);
    }
}
