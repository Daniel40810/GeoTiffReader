package com.dan.layer;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Picture;
import com.dan.raster.Raster;

/**
 * Die geöffneten Ebenen in ihrer Reihenfolge, die oberste zuerst, und welche
 * davon ausgewählt ist. Alle Ansichten und Listen hören hier mit. Benutzt wird
 * der Stapel nur im Oberflächen-Thread.
 */
public final class LayerStack {

    /** Was sich geändert hat. */
    public enum Change {
        /** Ebenen kamen hinzu, gingen oder wechselten den Platz. */
        LIST,
        ACTIVE,
        NAME,
        VISIBLE,
        /** Raster, Band oder Wertebereich sind neu, oder das Öffnen schlug fehl. */
        DATA,
        COLOURS,
        PROGRESS
    }

    public interface Listener {
        /** @param layer die betroffene Ebene oder {@code null}, wenn es alle angeht */
        void layersChanged(Layer layer, Change change);
    }

    private final List<Layer> layers = new ArrayList<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private Layer active;

    /** Schließen wartet unter Umständen auf ein laufendes Lesen und geschieht deshalb nebenbei. */
    private static final ExecutorService CLOSER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Raster schließen");
        t.setDaemon(true);
        return t;
    });

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    void fire(Layer layer, Change change) {
        for (Listener l : listeners) {
            l.layersChanged(layer, change);
        }
    }

    public List<Layer> getLayers() {
        return Collections.unmodifiableList(layers);
    }

    public int size() { return layers.size(); }

    public boolean isEmpty() { return layers.isEmpty(); }

    public Layer getActive() { return active; }

    public boolean contains(Layer layer) { return layers.contains(layer); }

    /** @param index 0 = ganz oben */
    public void add(Layer layer, int index) {
        layers.add(index, layer);
        fire(layer, Change.LIST);
        if (active == null) {
            setActive(layer);
        }
    }

    /** Entfernt die Ebene und schließt ihre Datei; ausgewählt ist danach die nächste. */
    public void remove(Layer layer) {
        int i = layers.indexOf(layer);
        if (i < 0) {
            return;
        }
        layers.remove(i);
        layer.request++;
        layer.drop();
        layer.state = Layer.State.FAILED;
        if (active == layer) {
            active = layers.isEmpty() ? null : layers.get(Math.min(i, layers.size() - 1));
        }
        fire(layer, Change.LIST);
        fire(active, Change.ACTIVE);
    }

    public void clear() {
        while (!layers.isEmpty()) {
            remove(layers.get(layers.size() - 1));
        }
    }

    /** Schiebt die Ebene an eine andere Stelle. */
    public void move(Layer layer, int index) {
        int from = layers.indexOf(layer);
        int to = Math.max(0, Math.min(layers.size() - 1, index));
        if (from >= 0 && from != to) {
            layers.remove(from);
            layers.add(to, layer);
            fire(layer, Change.LIST);
        }
    }

    public void setActive(Layer layer) {
        if (active != layer) {
            active = layer;
            fire(layer, Change.ACTIVE);
        }
    }

    public void setVisible(Layer layer, boolean visible) {
        if (layer.visible != visible) {
            layer.visible = visible;
            fire(layer, Change.VISIBLE);
        }
    }

    /** Ein leerer Name stellt den der Datei wieder her. */
    public void rename(Layer layer, String name) {
        String n = name == null || name.isBlank() ? layer.title() : name.strip();
        if (!n.equals(layer.name)) {
            layer.name = n;
            fire(layer, Change.NAME);
        }
    }

    public List<Layer> getVisible() {
        return layers.stream().filter(l -> l.visible && l.isReady()).toList();
    }

    // ------------------------------------------------------------------ Vom Lader

    void opened(Layer layer, LayerLoader.Opened o, Consumer<Layer> hook) {
        Raster before = layer.raster;
        Picture picture = layer.picture;
        layer.raster = o.raster();
        layer.picture = o.picture();
        layer.values = o.values();
        if (layer.style == null) {
            layer.style = o.style();
            layer.suggested = true;
        }
        layer.range = o.range();
        layer.file = o.file();
        layer.state = Layer.State.READY;
        layer.error = "";
        layer.progress = 1;
        close(before);
        close(picture);
        hook.accept(layer);
        fire(layer, Change.DATA);
    }

    void failed(Layer layer, String reason) {
        layer.state = layer.raster == null ? Layer.State.FAILED : Layer.State.READY;
        layer.error = reason;
        fire(layer, Change.DATA);
    }

    /** Nach dem vollständigen Lesen stimmt der Wertebereich genau. */
    void refined(Layer layer, float[] values) {
        layer.values = values;
        layer.range = ElevationClipRange.forDisplay(layer.raster);
        layer.progress = 1;
        fire(layer, Change.DATA);
    }

    void progress(Layer layer, double value) {
        layer.progress = value;
        fire(layer, Change.PROGRESS);
    }

    void palette(Layer layer, PaletteDTO palette) {
        if (layer.palette != palette) {
            layer.palette = palette;
            fire(layer, Change.COLOURS);
        }
    }

    void style(Layer layer, Style style) {
        if (!style.equals(layer.style)) {
            layer.style = style;
            layer.suggested = false;
            fire(layer, Change.COLOURS);
        }
    }

    static void close(Closeable file) {
        if (file != null) {
            CLOSER.execute(() -> {
                try {
                    file.close();
                } catch (IOException ex) {
                    // gelesen ist alles Nötige, beim Schließen geht nichts mehr verloren
                }
            });
        }
    }
}
