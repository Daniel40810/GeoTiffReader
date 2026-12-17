package com.dan.studio;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.swing.SwingUtilities;

import com.dan.layer.Colouring;
import com.dan.layer.Layer;
import com.dan.layer.SceneFrame;
import com.dan.layer.Stage;
import com.dan.map.MapRenderer;
import com.dan.raster.Raster;
import com.dan.raster.RasterLocation;

/** Kleine Bilder der Ebenen für die Liste. Sie entstehen im Hintergrund, sobald sie gebraucht werden. */
final class Thumbnails {

    private record Made(Colouring colours, BufferedImage image) { }

    private final Stage stage;
    private final Runnable ready;
    private final int size;
    private final Map<Layer, Made> made = new WeakHashMap<>();
    private final Map<Layer, Colouring> ordered = new WeakHashMap<>();
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Vorschaubilder");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    /**
     * @param size  längere Seite in Bildpunkten
     * @param ready läuft im Oberflächen-Thread, wenn ein Bild fertig ist
     */
    Thumbnails(Stage stage, int size, Runnable ready) {
        this.stage = stage;
        this.size = size;
        this.ready = ready;
    }

    /** Das Bild der Ebene, auch ein veraltetes, bis das neue fertig ist; {@code null}, solange es noch keines gibt. */
    BufferedImage get(Layer l) {
        Colouring c = stage.getColouring(l);
        Made m = made.get(l);
        if (c != null && (m == null || m.colours != c) && ordered.get(l) != c) {
            ordered.put(l, c);
            order(l, c);
        }
        return m == null ? null : m.image;
    }

    private void order(Layer l, Colouring c) {
        Raster r = l.getRaster();
        RasterLocation place = r.getMetadata().getLocation();
        SceneFrame f = new SceneFrame(place);
        double w = place.getGroundWidth() * f.getUnitsPerMetre();
        double h = place.getGroundHeight() * f.getUnitsPerMetre();
        // Ein langer schmaler Streifen wird breiter gezeigt, als er ist, sonst wäre er nicht zu sehen
        double step = Math.max(w, h) / size;
        MapRenderer.Region region = MapRenderer.Region.around(0, 0, step, Math.max(6, (int) Math.round(w / step)), Math.max(6, (int) Math.round(h / step)));
        List<MapRenderer.Item> items = List.of(new MapRenderer.Item(l, r, l.getPicture(), c, f.place(place), 1, 0));
        background.execute(() -> {
            try {
                BufferedImage image = MapRenderer.render(region, items, null, 0.7, false, () -> false);
                SwingUtilities.invokeLater(() -> {
                    made.put(l, new Made(c, image));
                    ready.run();
                });
            } catch (IOException | RuntimeException ex) {
                // ohne Vorschaubild geht es auch
            }
        });
    }
}
