package com.dan.layer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import javax.swing.SwingUtilities;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Analysis;
import com.dan.raster.Raster;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;

/**
 * Was Karte und 3D-Bild gemeinsam haben: das Maß, in dem alle Ebenen liegen,
 * Überhöhung, Licht und Farben. Beide Ansichten zeigen dadurch immer dasselbe.
 * Benutzt im Oberflächen-Thread.
 */
public final class Stage {

    /** Eine Ansicht, die dem gemeinsamen Stand folgt. */
    public interface View {
        /** Ebenen, Farben, Überhöhung oder Licht sind anders. */
        void changed();

        /** Alles einpassen, sobald die sichtbaren Ebenen geöffnet sind. */
        void fitWhenShown();

        /** Diesen Blick einnehmen, sobald die sichtbaren Ebenen geöffnet sind; {@code null} hebt einen früheren Auftrag auf. */
        void restore(ViewState state);
    }

    /**
     * Ein Blick zum Aufheben und Wiederherstellen.
     *
     * @param reference Ebene, in deren Koordinatensystem der Blickpunkt steht
     * @param yaw       Drehung des 3D-Bildes
     * @param pitch     Neigung des 3D-Bildes
     * @param metres    Höhe des Blickpunkts, {@code NaN} = mittlere Höhe
     * @param across    Breite des Bildes in Metern am Boden
     * @param step      Meter je Bildpunkt; gilt vor {@code across}, 0 = unbekannt, weil der Blick aus einem anderen Fenster stammt
     * @param whole     alles war zu sehen; dann zählen Blickpunkt und Breite nicht
     */
    public record ViewState(Layer reference, float yaw, float pitch, double x, double y, double metres, double across, double step, float exaggeration, boolean whole) {

        /** Meter je Bildpunkt in einem Bild dieser Breite, oder 0. */
        public double stepFor(int width) {
            return step > 0 ? step : width > 0 && across > 0 ? across / width : 0;
        }
    }

    private record Coloured(Style style, PaletteDTO palette, Raster raster, boolean complete, ElevationClipRange range, Colouring colouring) { }

    private final LayerStack stack;
    private final List<View> views = new ArrayList<>();
    private Runnable listener = () -> { };
    private final Map<Layer, Coloured> colours = new IdentityHashMap<>();

    private Layer reference;
    private SceneFrame frame;
    /** Die Raster, die zuletzt zu sehen waren. */
    private final Set<Raster> shown = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean shownScaled;
    /** Was gleich zu sehen ist, setzt das Bisherige fort. */
    private boolean goesOn;
    private ViewState wanted;
    private boolean queued;

    private float exaggeration = 1;
    private float suggested = 1;
    private boolean commonRange = true;
    private boolean light = true;
    private float azimuth = 315;
    private float altitude = 45;

    public Stage(LayerStack stack) {
        this.stack = stack;
        stack.addListener((layer, change) -> {
            switch (change) {
                case LIST, VISIBLE, COLOURS -> queue();
                case DATA -> {
                    adjust();
                    queue();
                }
                default -> { }
            }
        });
    }

    public LayerStack getStack() { return stack; }

    public void add(View v) {
        views.add(v);
    }

    /** Wird gerufen, nachdem die Ansichten von einer Änderung erfahren haben. */
    public void setListener(Runnable l) {
        listener = l;
    }

    // ------------------------------------------------------------------ Maß

    /** Das gemeinsame Maß, oder {@code null}, wenn nichts zu sehen ist. */
    public SceneFrame getFrame() { return frame; }

    /** Die Ebene, die das Maß vorgibt, oder {@code null}. */
    public Layer getReference() { return reference; }

    /**
     * Was in einem Zug zusammen geschieht, etwa eine Ebene zeigen und fünf ausblenden, ergibt nur eine Änderung; die
     * Zwischenstände wären sonst kurz zu sehen und das Bild würde auf sie eingepasst.
     */
    private void queue() {
        if (!queued) {
            queued = true;
            SwingUtilities.invokeLater(() -> {
                queued = false;
                update();
            });
        }
    }

    private void update() {
        List<Layer> visible = stack.getVisible();
        colours.keySet().retainAll(stack.getLayers());
        if (visible.isEmpty()) {
            if (isLoading()) {
                return; // gleich gibt es wieder etwas zu sehen, so lange bleibt das alte Bild
            }
            frame = null;
            reference = null;
            shown.clear();
        } else {
            choose(visible);
            goesOn = false;
            suggested = suggest();
            shown.clear();
            visible.forEach(l -> shown.add(l.getRaster()));
            shownScaled = isScaled();
        }
        views.forEach(View::changed);
        listener.run();
    }

    /** {@code true}: Die Ansichten wissen von allen Änderungen. */
    public boolean isUpToDate() { return !queued; }

    /** {@code true}: Eine sichtbare Ebene wird gerade geöffnet. */
    public boolean isLoading() {
        return stack.getLayers().stream().anyMatch(l -> l.isVisible() && l.getState() == Layer.State.LOADING);
    }

    /** Wählt die Ebene, die das Maß vorgibt; sie wechselt nur, wenn die bisherige nicht mehr zu sehen ist. */
    private void choose(List<Layer> visible) {
        Layer next = wanted != null && visible.contains(wanted.reference) ? wanted.reference : reference;
        if (next == null || !visible.contains(next)) {
            next = visible.contains(stack.getActive()) ? stack.getActive() : visible.get(0);
        }
        RasterLocation place = next.getRaster().getMetadata().getLocation();
        boolean same = shownScaled == isScaled() && (goesOn || visible.stream().anyMatch(l -> shown.contains(l.getRaster())));
        if (next != reference || !frame.getReference().isSameAs(place)) {
            reference = next;
            frame = new SceneFrame(place);
            if (!same) {
                exaggeration = suggest(); // etwas ganz anderes als bisher: mit seinem eigenen Vorschlag und ganz im Bild beginnen
                views.forEach(View::fitWhenShown);
            }
        }
        if (wanted != null && (next == wanted.reference || !isLoading())) {
            exaggeration = next == wanted.reference && wanted.exaggeration > 0 ? wanted.exaggeration : exaggeration;
            wanted = null;
        }
    }

    /** Die nächste Änderung ersetzt eine Ebene durch eine, die aus ihr entstand: Blick und Überhöhung bleiben. */
    public void keepView() {
        goesOn = true;
    }

    /** Passt alle Ansichten ein, bis alle Ebenen geöffnet sind. */
    public void fitWhenShown() {
        views.forEach(View::fitWhenShown);
    }

    /** Stellt einen Blick wieder her, sobald alle Ebenen geöffnet sind; {@code null}: alles zeigen. */
    public void restore(ViewState v) {
        wanted = v;
        fitWhenShown();
        views.forEach(w -> w.restore(v));
    }

    /** So viele Bildpunkte ist eine Zelle höchstens groß, in beiden Ansichten. */
    public static final double PIXELS_PER_CELL = 160;

    /** Kleinster Maßstab in Bildpunkten je Modelleinheit: Das Raster, das das Maß vorgibt, bleibt als Fleck von 24 Bildpunkten zu sehen. */
    public static final double LEAST_SCALE = 24 / SceneFrame.MODEL_SIZE;

    /** Kantenlänge der kleinsten Zelle aller sichtbaren Ebenen in Metern. */
    public double getFinestCell() {
        return stack.getVisible().stream().map(l -> l.getRaster().getMetadata().getLocation())
                .mapToDouble(p -> Math.min(p.getCellWidth(), p.getCellHeight())).min().orElse(1);
    }

    // ------------------------------------------------------------------ Gelände

    /** Die Ebenen, deren Werte das Gelände formen: alle sichtbaren Höhen, sonst die oberste sichtbare. */
    public List<Layer> getCarriers() {
        List<Layer> visible = stack.getVisible();
        List<Layer> heights = visible.stream().filter(Layer::isRelief).toList();
        if (heights.isEmpty()) {
            heights = visible.stream().filter(l -> l.isLines() && l.hasScale()).limit(1).toList(); // die Linien bringen ihre Höhen mit
        }
        return !heights.isEmpty() || visible.isEmpty() ? heights : List.of(visible.get(0));
    }

    /** {@code false}: Die Werte sind keine Höhen, oder die Größe der Zellen ist unbekannt. */
    public boolean isScaled() {
        List<Layer> c = getCarriers();
        return !c.isEmpty() && c.stream().allMatch(Layer::hasScale);
    }

    /** {@code true}: Keine sichtbare Ebene hat Werte, die sich als Gelände zeigen lassen; das 3D-Bild ist eine Ebene. */
    public boolean isFlat() {
        return getCarriers().stream().allMatch(Stage::isFlat);
    }

    /** {@code true}: Diese Ebene liegt im 3D-Bild glatt, weil ihre Werte Farben, Klassen oder das Ergebnis einer Auswertung sind. */
    public static boolean isFlat(Layer l) {
        RasterMetadataDTO m = l.getRaster().getMetadata();
        return l.getStyle().mode() == Style.Mode.PICTURE || l.getStyle().isCategories()
                || (m.getAppearance().greyImage() || m.getAnalysis() != null || m.isFormula()) && !l.isRelief();
    }

    public float getExaggeration() { return exaggeration; }

    /** Der Faktor, mit dem die sichtbaren Ebenen gut zu erkennen sind. */
    public float getSuggestedExaggeration() { return suggested; }

    public void setExaggeration(float value) {
        if (value != exaggeration && value > 0) {
            exaggeration = value;
            queue();
        }
    }

    private float suggest() {
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        double[] at = new double[2];
        boolean flat = true;
        List<Layer> carriers = getCarriers();
        for (Layer l : carriers) {
            double m = ElevationClipRange.metresPerValue(l.getRaster().getMetadata());
            low = Math.min(low, l.getRange().getClipMin() * m);
            high = Math.max(high, l.getRange().getClipMax() * m);
            flat &= l.getRange().getRawMax() <= l.getRange().getRawMin() || isFlat(l);
            RasterLocation place = l.getRaster().getMetadata().getLocation();
            SceneFrame.Placement p = frame.place(place);
            for (int i = 0; i < 4; i++) {
                p.model((i & 1) * (double) place.getWidth(), (i >> 1) * (double) place.getHeight(), at);
                b[0] = Math.min(b[0], at[0]);
                b[1] = Math.min(b[1], at[1]);
                b[2] = Math.max(b[2], at[0]);
                b[3] = Math.max(b[3], at[1]);
            }
        }
        double length = carriers.size() == 1 && carriers.get(0) == reference ? SceneFrame.MODEL_SIZE : Math.max(b[2] - b[0], b[3] - b[1]);
        return flat ? 1 : Exaggeration.suggest((high - low) * frame.getUnitsPerMetre() / length, isScaled());
    }

    /**
     * Nach dem vollständigen Lesen kann der Vorschlag anders ausfallen. Die Stichprobe trifft ihn fast immer; nur wenn sie
     * weit danebenlag und der Regler nicht berührt wurde, ändert sich das Bild noch einmal.
     */
    private void adjust() {
        if (frame != null && stack.getVisible().contains(reference) && frame.getReference().isSameAs(reference.getRaster().getMetadata().getLocation())) {
            float before = suggested;
            suggested = suggest();
            if (exaggeration == before && Math.abs(Math.log(suggested / before)) > 0.65) {
                exaggeration = suggested;
            }
        }
    }

    // ------------------------------------------------------------------ Licht

    /** {@code true}: Hänge werden schattiert. */
    public boolean isLight() { return light; }

    /** Richtung, aus der das Licht kommt, 0 = Norden, im Uhrzeigersinn. */
    public float getAzimuth() { return azimuth; }

    /** Höhe des Lichts über dem Horizont, 0 bis 90. */
    public float getAltitude() { return altitude; }

    public void setLight(boolean on, float from, float height) {
        float a = (from % 360 + 360) % 360;
        float h = Math.max(0, Math.min(90, height));
        if (on != light || a != azimuth || h != altitude) {
            light = on;
            azimuth = a;
            altitude = h;
            queue();
        }
    }

    // ------------------------------------------------------------------ Farben

    /** {@code true}: Vergleichbare sichtbare Ebenen teilen sich eine Farbskala, gleiche Werte haben dann dieselbe Farbe. */
    public boolean isCommonRange() { return commonRange; }

    public void setCommonRange(boolean common) {
        if (common != commonRange) {
            commonRange = common;
            queue();
        }
    }

    /** Wie die Ebene gerade gefärbt ist; {@code null}, solange sie nicht geöffnet ist. */
    public Colouring getColouring(Layer l) {
        if (!l.isReady()) {
            return null;
        }
        ElevationClipRange r = range(l);
        Coloured c = colours.get(l);
        if (c == null || c.style != l.getStyle() || c.palette != l.getPalette() || c.raster != l.getRaster() || c.complete != l.getRaster().isComplete()
                || !same(c.range, r)) {
            c = new Coloured(l.getStyle(), l.getPalette(), l.getRaster(), l.getRaster().isComplete(), r, Colouring.of(l, r, l.getValues()));
            colours.put(l, c);
        }
        return c.colouring;
    }

    private static boolean same(ElevationClipRange a, ElevationClipRange b) {
        return a == b || a.getClipMin() == b.getClipMin() && a.getClipMax() == b.getClipMax();
    }

    private ElevationClipRange range(Layer l) {
        ElevationClipRange r = Colouring.rangeFor(l.getStyle(), l.getRaster(), l.getRange());
        if (commonRange && l.isVisible() && shares(l)) {
            for (Layer o : stack.getVisible()) {
                if (o != l && shares(o) && o.isRelief() == l.isRelief() && Objects.equals(measures(o), measures(l)) && o.getRaster().getMetadata().getUnit().equals(l.getRaster().getMetadata().getUnit())) {
                    r = r.union(o.getRange());
                }
            }
        }
        return r;
    }

    /** Was die Ebene misst; {@code null} = die Werte der Datei. Vergleichbar ist nur Gleiches mit Gleichem. */
    private static Object measures(Layer l) {
        Analysis a = l.getRaster().getMetadata().getAnalysis();
        return a != null ? a.variant() : l.getSource().calculation();
    }

    /** Eigene Grenzen, Farbbilder, einzelne Klassen und Höhenlinien haben in der gemeinsamen Skala nichts zu suchen. */
    private static boolean shares(Layer l) {
        return l.getStyle().stretch() == Style.Stretch.AUTO && l.getStyle().mode() != Style.Mode.PICTURE && !l.getStyle().isCategories() && !l.isLines()
                && !l.getRaster().getMetadata().getAppearance().greyImage();
    }

    /** Dieselbe Reihenfolge wie {@link LayerStack#getVisible}. */
    public List<Colouring> getColourings() {
        return Arrays.asList(stack.getVisible().stream().map(this::getColouring).toArray(Colouring[]::new));
    }
}
