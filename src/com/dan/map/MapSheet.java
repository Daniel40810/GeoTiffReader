package com.dan.map;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

import com.dan.crs.Crs;
import com.dan.layer.Colouring;
import com.dan.layer.SceneFrame;
import com.dan.layer.Stage;

/**
 * Ein Kartenblatt zum Drucken oder Weitergeben: die Karte in einem Rahmen mit
 * Koordinaten am Rand, darüber Titel und Ebenen, rechts Legende, Nordpfeil
 * und Maßstabsleiste, unten Koordinatensystem und Datum. Gesetzt wird einmal
 * und dann gezeichnet: als PDF mit Text und Linien als Vektoren oder als Bild
 * für die Vorschau. Die Karte selbst ist ein Bild mit 200 Punkten je Zoll.
 * <p>
 * Das PDF nennt die Lage der Karte nach ISO 32000-2, wie GDAL sie schreibt;
 * GDAL und QGIS legen es damit an die richtige Stelle.
 */
public final class MapSheet {

    /** Papierformat, hochkant gemessen. */
    public enum Size {
        A4("A4", 210, 297), A3("A3", 297, 420), A2("A2", 420, 594);

        private final String label;
        final double shortSide;
        final double longSide;

        Size(String label, double shortSide, double longSide) {
            this.label = label;
            this.shortSide = shortSide;
            this.longSide = longSide;
        }

        @Override
        public String toString() { return label; }
    }

    /**
     * @param scale Maßstabszahl, etwa 25000 für 1 : 25 000; 0 = so, dass der sichtbare Ausschnitt der Karte hineinpasst
     * @param grid  Gitterlinien über der Karte, sonst nur Marken am Rand
     */
    public record Options(Size size, boolean landscape, long scale, String title, boolean grid) { }

    /** Auflösung der Karte im PDF. */
    static final int DPI = 200;

    private static final double MARGIN = 10;
    private static final double COLUMN = 54;
    private static final double GAP = 7;
    private static final double TOP = 27;
    private static final double LABEL = 4.5;
    private static final Color INK = new Color(0x1E, 0x22, 0x28);
    private static final Color QUIET = new Color(0x6B, 0x72, 0x7C);
    private static final Color LINE = new Color(0x9A, 0xA1, 0xAA);
    private static final Color GRID = new Color(0xFF, 0xFF, 0xFF);
    /** Schöne Maßstabszahlen je Zehnerpotenz. */
    private static final double[] NICE = {1, 1.25, 1.5, 2, 2.5, 3, 4, 5, 6, 7.5, 10};

    private final Options options;
    private final double width;
    private final double height;
    /** Die Karte auf dem Blatt: links, oben, Breite, Höhe in Millimetern. */
    private final double[] box;
    private final long scale;
    private final double centreX;
    private final double centreY;
    private final List<MapRenderer.Item> items;
    private final MapRenderer.Light light;
    private final SceneFrame frame;
    private final List<Decoration.Entry> legend;
    private final String subtitle;
    private final ZonedDateTime created;

    private MapSheet(Options options, double[] view, List<MapRenderer.Item> items, MapRenderer.Light light, SceneFrame frame, List<Decoration.Entry> legend,
                     String subtitle, ZonedDateTime created) {
        this.options = options;
        width = options.landscape ? options.size.longSide : options.size.shortSide;
        height = options.landscape ? options.size.shortSide : options.size.longSide;
        box = new double[] {MARGIN + LABEL, TOP + LABEL, width - 2 * MARGIN - 2 * LABEL - GAP - COLUMN, height - TOP - LABEL - MARGIN - LABEL - 6};
        this.items = items;
        this.light = light;
        this.frame = frame;
        this.legend = legend;
        this.subtitle = subtitle;
        this.created = created;
        centreX = (view[0] + view[2]) / 2;
        centreY = (view[1] + view[3]) / 2;
        if (options.scale > 0) {
            scale = options.scale;
        } else {
            // So viele Meter am Boden je Millimeter auf dem Papier, dass alles hineinpasst, aufgerundet auf eine schöne Zahl
            double perMm = Math.max((view[2] - view[0]) / box[2], (view[3] - view[1]) / box[3]) / frame.getUnitsPerMetre();
            scale = nice(perMm * 1000);
        }
    }

    /**
     * Hält fest, was die Karte gerade zeigt. Im Oberflächen-Thread zu rufen.
     *
     * @param view sichtbarer Ausschnitt im Modell, siehe {@link MapCanvas#getViewExtent}
     * @return {@code null}, wenn nichts zu sehen ist
     */
    public static MapSheet of(Stage stage, double[] view, Options options, ZonedDateTime now) {
        SceneFrame f = stage.getFrame();
        List<MapRenderer.Item> items = MapRenderer.items(stage);
        if (f == null || view == null || items.isEmpty()) {
            return null;
        }
        MapRenderer.Light light = stage.isLight() ? new MapRenderer.Light(stage.getAzimuth(), stage.getAltitude()) : null;
        // Darunter steht, woher die Daten stammen
        java.util.Set<String> sources = new java.util.LinkedHashSet<>();
        for (MapRenderer.Item i : items) {
            sources.add(i.raster().getMetadata().getSourceName());
        }
        String from = (sources.size() == 1 ? "Daten: " : "Daten aus ") + String.join(", ", sources);
        return new MapSheet(options, view, items, light, f, Decoration.entries(stage), from, now);
    }

    /** Die nächste schöne Zahl ab {@code v}: 1, 1,25, 1,5, 2, 2,5 … mal eine Zehnerpotenz. */
    static long nice(double v) {
        if (!(v > 1)) {
            return 1;
        }
        double p = Math.pow(10, Math.floor(Math.log10(v)));
        for (double n : NICE) {
            if (n * p >= v * (1 - 1e-9)) {
                return Math.round(n * p);
            }
        }
        return Math.round(10 * p);
    }

    /** Maßstabszahl, etwa 25000. */
    public long getScale() { return scale; }

    public double getWidth() { return width; }

    public double getHeight() { return height; }

    /** Lage der Karte auf dem Blatt in Millimetern: links, oben, Breite, Höhe. */
    public double[] getMapBox() { return box.clone(); }

    /** {@code true}: Die Karte hat eine Lage, also gibt es Maßstab, Koordinaten und Nordpfeil. */
    public boolean isMetric() { return frame.getReference().isMetric(); }

    /** Das Koordinatensystem der Karte oder {@code null}. */
    public Crs getCrs() { return frame.getReference().getCrs(); }

    // ------------------------------------------------------------------ Lage

    /** Der Ausschnitt des Modells für die Karte bei dieser Auflösung. */
    MapRenderer.Region region(double dpi) {
        int w = Math.max(1, (int) Math.round(box[2] / 25.4 * dpi));
        int h = Math.max(1, (int) Math.round(box[3] / 25.4 * dpi));
        double step = scale * 0.0254 / dpi * frame.getUnitsPerMetre();
        return MapRenderer.Region.around(centreX, centreY, step, w, h);
    }

    /** Stelle im Modell zu einer Stelle auf dem Blatt (Millimeter). */
    private double[] model(double x, double y) {
        double perMm = scale / 1000.0 * frame.getUnitsPerMetre();
        return new double[] {centreX + (x - box[0] - box[2] / 2) * perMm, centreY - (y - box[1] - box[3] / 2) * perMm};
    }

    /** Koordinate im System der Karte zu einer Stelle auf dem Blatt. */
    double[] map(double x, double y) {
        double[] m = model(x, y);
        return frame.toMap(m[0], m[1]);
    }

    /** Breite und Länge (im eigenen Bezugssystem) der vier Ecken der Karte: oben links, unten links, unten rechts, oben rechts. */
    double[][] corners() {
        Crs crs = getCrs();
        double[][] at = {{box[0], box[1]}, {box[0], box[1] + box[3]}, {box[0] + box[2], box[1] + box[3]}, {box[0] + box[2], box[1]}};
        double[][] out = new double[4][];
        for (int i = 0; i < 4; i++) {
            double[] p = map(at[i][0], at[i][1]);
            double[] ll = crs.toLonLat(p[0], p[1]);
            out[i] = new double[] {ll[1], ll[0]};
        }
        return out;
    }

    // ------------------------------------------------------------------ Zeichnen

    /** Die Karte als Bild in der verlangten Auflösung, auf weißem Papier. */
    BufferedImage render(double dpi, BooleanSupplier cancelled) throws IOException {
        MapRenderer.Region r = region(dpi);
        BufferedImage map = MapRenderer.render(r, items, light, dpi / 110, true, cancelled);
        if (map == null) {
            return null;
        }
        BufferedImage out = new BufferedImage(r.width(), r.height(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.drawImage(map, 0, 0, null);
        g.dispose();
        return out;
    }

    /**
     * Schreibt das PDF.
     *
     * @return {@code false}, wenn abgebrochen
     */
    public boolean writePdf(Path target, BooleanSupplier cancelled) throws IOException {
        BufferedImage map = render(DPI, cancelled);
        if (map == null) {
            return false;
        }
        Pdf pdf = new Pdf(width, height);
        draw(pdf, map);
        Crs crs = getCrs();
        if (crs != null && crs.getCode() > 0 && crs.isComputable() && isMetric()) {
            pdf.geo(box, crs.getCode(), crs.isGeographic(), corners());
        }
        if (cancelled.getAsBoolean()) {
            return false;
        }
        pdf.write(target, options.title, created);
        return true;
    }

    /** {@code true}: Das PDF wird seine Lage tragen; sonst fehlt dem Koordinatensystem eine EPSG-Nummer. */
    public boolean isGeoreferenced() {
        Crs crs = getCrs();
        return crs != null && crs.getCode() > 0 && crs.isComputable() && isMetric();
    }

    /**
     * Das Blatt als Bild für die Vorschau.
     *
     * @param pixelsPerMm Auflösung; die Karte darin entsteht nur so fein wie nötig
     */
    public BufferedImage preview(double pixelsPerMm, BooleanSupplier cancelled) throws IOException {
        BufferedImage map = render(Math.min(DPI, pixelsPerMm * 25.4 * 1.5), cancelled);
        if (map == null) {
            return null;
        }
        BufferedImage out = new BufferedImage((int) Math.round(width * pixelsPerMm), (int) Math.round(height * pixelsPerMm), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.scale(pixelsPerMm, pixelsPerMm);
        draw(new Screen(g), map);
        g.dispose();
        return out;
    }

    /** Setzt das ganze Blatt. */
    void draw(Paper p, BufferedImage map) {
        p.text(options.title, MARGIN, MARGIN + 6.5, true, 16, INK, Paper.LEFT, 0);
        p.text(clip(subtitle, false, 8.5, width - 2 * MARGIN), MARGIN, MARGIN + 12.5, false, 8.5, QUIET, Paper.LEFT, 0);
        Rectangle2D r = new Rectangle2D.Double(box[0], box[1], box[2], box[3]);
        p.image(map, box[0], box[1], box[2], box[3]);
        if (isMetric() && getCrs() != null) {
            coordinates(p);
        }
        p.stroke(r, INK, 0.3);
        double x = box[0] + box[2] + LABEL + GAP;
        double bottom = box[1] + box[3];
        double used = isMetric() ? bottom - 36 : bottom;
        legend(p, x, box[1], used);
        if (isMetric()) {
            north(p, x + 7, bottom - 25);
            scaleBar(p, x, bottom - 4);
        }
        String system = getCrs() != null ? getCrs().toString() : isMetric() ? "Koordinatensystem unbekannt" : "ohne Lage, gezählt in Zellen";
        p.text(clip(system + (gridStep() > 0 ? " · Gitter alle " + step(gridStep()) : ""), false, 7, width * 0.62), MARGIN, height - MARGIN + 2, false, 7, QUIET,
                Paper.LEFT, 0);
        p.text("GeoTIFF Studio · " + created.format(DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)), width - MARGIN, height - MARGIN + 2, false, 7,
                QUIET, Paper.RIGHT, 0);
    }

    // ------------------------------------------------------------------ Koordinaten am Rand

    /** Abstand der Gitterlinien in Einheiten des Koordinatensystems, so dass etwa fünf über die Breite kommen; 0 ohne. */
    double gridStep() {
        if (!isMetric() || getCrs() == null) {
            return 0;
        }
        double[] a = map(box[0], box[1] + box[3]);
        double[] b = map(box[0] + box[2], box[1] + box[3]);
        double span = Math.hypot(b[0] - a[0], b[1] - a[1]);
        double s = com.dan.raster.RoundStep.atLeast(span / 5);
        return s > 0 && Double.isFinite(s) ? s : 0;
    }

    private String step(double s) {
        boolean degrees = getCrs().isGeographic();
        return degrees ? Decoration.label(s, s) + "°" : Decoration.distance(s * getCrs().getMetresPerUnit());
    }

    private void coordinates(Paper p) {
        double s = gridStep();
        if (s <= 0) {
            return;
        }
        boolean degrees = getCrs().isGeographic();
        double[][] edges = {{box[0], box[1], box[0] + box[2], box[1]}, {box[0], box[1] + box[3], box[0] + box[2], box[1] + box[3]},
            {box[0], box[1], box[0], box[1] + box[3]}, {box[0] + box[2], box[1], box[0] + box[2], box[1] + box[3]}};
        List<double[]> lines = new ArrayList<>();
        for (int e = 0; e < 4; e++) {
            int axis = e < 2 ? 0 : 1; // oben und unten die x-Werte, links und rechts die y-Werte
            double[] a = map(edges[e][0], edges[e][1]);
            double[] b = map(edges[e][2], edges[e][3]);
            double from = Math.min(a[axis], b[axis]);
            double to = Math.max(a[axis], b[axis]);
            for (double k = Math.ceil(from / s); k * s <= to; k++) {
                double t = (k * s - a[axis]) / (b[axis] - a[axis]);
                double x = edges[e][0] + t * (edges[e][2] - edges[e][0]);
                double y = edges[e][1] + t * (edges[e][3] - edges[e][1]);
                String text = Decoration.label(k * s, s) + (degrees ? "°" : "");
                switch (e) {
                    case 0 -> {
                        p.stroke(new Line2D.Double(x, y - 1.4, x, y), INK, 0.2);
                        p.text(text, x, y - 2, false, 6.5, INK, Paper.CENTRE, 0);
                    }
                    case 1 -> {
                        p.stroke(new Line2D.Double(x, y, x, y + 1.4), INK, 0.2);
                        p.text(text, x, y + 4.2, false, 6.5, INK, Paper.CENTRE, 0);
                    }
                    case 2 -> {
                        p.stroke(new Line2D.Double(x - 1.4, y, x, y), INK, 0.2);
                        p.text(text, x - 2, y, false, 6.5, INK, Paper.CENTRE, 90);
                    }
                    default -> {
                        p.stroke(new Line2D.Double(x, y, x + 1.4, y), INK, 0.2);
                        p.text(text, x + 4.2, y, false, 6.5, INK, Paper.CENTRE, 90);
                    }
                }
                lines.add(new double[] {axis, k, x, y});
            }
        }
        if (!options.grid) {
            return;
        }
        // Gitterlinien verbinden die Marken gleicher Werte auf gegenüberliegenden Seiten
        p.clip(new Rectangle2D.Double(box[0], box[1], box[2], box[3]));
        for (int i = 0; i < lines.size(); i++) {
            for (int j = i + 1; j < lines.size(); j++) {
                double[] a = lines.get(i);
                double[] b = lines.get(j);
                if (a[0] == b[0] && a[1] == b[1] && (a[2] != b[2] || a[3] != b[3])) {
                    p.stroke(new Line2D.Double(a[2], a[3], b[2], b[3]), GRID, 0.18);
                }
            }
        }
        p.unclip();
    }

    // ------------------------------------------------------------------ Legende, Nordpfeil, Maßstab

    private void legend(Paper p, double x, double top, double bottom) {
        double y = top + 3;
        int left = 0;
        for (Decoration.Entry e : legend) {
            double need = 5 + (e.ramp() != null ? 11 : e.rows().size() * 4.6 + 1);
            if (y + need > bottom) {
                left++;
                continue;
            }
            String unit = e.unit().isEmpty() ? "" : " [" + e.unit() + "]";
            p.text(clip(e.title(), true, 8, COLUMN - Paper.width(unit, true, 8)) + unit, x, y, true, 8, INK, Paper.LEFT, 0);
            y += 2.2;
            if (e.ramp() != null) {
                ramp(p, e, x, y);
                y += 11;
            } else {
                for (Decoration.Row row : e.rows()) {
                    Rectangle2D sw = new Rectangle2D.Double(x, y, 6, 3.4);
                    if (row.line() > 0) {
                        p.stroke(new Line2D.Double(x, y + 1.7, x + 6, y + 1.7), new Color(row.rgb()), row.line() * 0.25);
                    } else if (row.rgb() != 0) {
                        p.fill(sw, new Color(row.rgb()));
                        p.stroke(sw, LINE, 0.1);
                    }
                    p.text(clip(row.text(), false, 7, COLUMN - 9), x + (row.rgb() != 0 ? 8.5 : 0), y + 2.7, false, 7, INK, Paper.LEFT, 0);
                    y += 4.6;
                }
                y += 1;
            }
            y += 4;
        }
        if (left > 0) {
            p.text(left == 1 ? "und eine weitere Ebene" : "und " + left + " weitere Ebenen", x, y, false, 7, QUIET, Paper.LEFT, 0);
        }
    }

    private void ramp(Paper p, Decoration.Entry e, double x, double y) {
        Colouring c = e.ramp();
        BufferedImage strip = new BufferedImage(256, 1, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < 256; i++) {
            strip.setRGB(i, 0, c.getRamp(i / 255f));
        }
        p.image(strip, x, y, COLUMN, 3.6);
        p.stroke(new Rectangle2D.Double(x, y, COLUMN, 3.6), LINE, 0.1);
        List<Decoration.Tick> ticks = e.compass() ? Decoration.compassTicks(c.getRange(), COLUMN, t -> Paper.width(t, false, 6.5))
                : Decoration.ticks(c.getRange(), COLUMN, t -> Paper.width(t, false, 6.5), 1.5);
        for (Decoration.Tick t : ticks) {
            p.stroke(new Line2D.Double(x + t.at(), y + 3.6, x + t.at(), y + 4.6), INK, 0.15);
            p.text(t.text(), x + t.from(), y + 7.3, false, 6.5, INK, Paper.LEFT, 0);
        }
    }

    /** Ein Pfeil nach geografisch Nord, gedreht um den Winkel zwischen Nord und der Oberkante des Blattes in der Mitte der Karte. */
    private void north(Paper p, double cx, double cy) {
        double angle = northAngle();
        AffineTransform t = AffineTransform.getTranslateInstance(cx, cy);
        t.rotate(Math.toRadians(angle));
        Path2D left = new Path2D.Double();
        left.moveTo(0, -7);
        left.lineTo(-3.2, 5);
        left.lineTo(0, 2.6);
        left.closePath();
        Path2D right = new Path2D.Double();
        right.moveTo(0, -7);
        right.lineTo(3.2, 5);
        right.lineTo(0, 2.6);
        right.closePath();
        p.fill(t.createTransformedShape(left), INK);
        p.fill(t.createTransformedShape(right), Color.WHITE);
        Path2D outline = new Path2D.Double();
        outline.moveTo(0, -7);
        outline.lineTo(3.2, 5);
        outline.lineTo(0, 2.6);
        outline.lineTo(-3.2, 5);
        outline.closePath();
        p.stroke(t.createTransformedShape(outline), INK, 0.25);
        double[] n = {Math.sin(Math.toRadians(angle)) * 10.5, -Math.cos(Math.toRadians(angle)) * 10.5};
        p.text("N", cx + n[0], cy + n[1] + 1.3, true, 9, INK, Paper.CENTRE, 0);
    }

    /** Winkel von der Oberkante des Blattes zu geografisch Nord, im Uhrzeigersinn, in Grad. */
    double northAngle() {
        Crs crs = getCrs();
        if (crs == null || !crs.isComputable()) {
            return 0;
        }
        double[] c = map(box[0] + box[2] / 2, box[1] + box[3] / 2);
        double[] ll = crs.toLonLat(c[0], c[1]);
        double[] up = crs.fromLonLat(ll[0], ll[1] + 1e-4);
        double[] a = frame.toModel(c[0], c[1]);
        double[] b = frame.toModel(up[0], up[1]);
        double angle = Math.toDegrees(Math.atan2(b[0] - a[0], b[1] - a[1]));
        return Double.isFinite(angle) ? angle : 0;
    }

    private void scaleBar(Paper p, double x, double y) {
        double perMm = scale / 1000.0;
        double length = Decoration.barLength(perMm, COLUMN - 6);
        double w = length / perMm;
        for (int i = 0; i < 4; i++) {
            Rectangle2D part = new Rectangle2D.Double(x + w * i / 4, y - 2.2, w / 4, 1.6);
            p.fill(part, i % 2 == 0 ? INK : Color.WHITE);
        }
        p.stroke(new Rectangle2D.Double(x, y - 2.2, w, 1.6), INK, 0.2);
        // Alle Zahlen in derselben Einheit wie die ganze Länge
        String whole = Decoration.distance(length);
        String unit = whole.substring(whole.lastIndexOf(' ') + 1);
        double per = switch (unit) {
            case "km" -> 1000;
            case "cm" -> 0.01;
            case "mm" -> 0.001;
            default -> 1;
        };
        p.text("0", x, y - 3.2, false, 6.5, INK, Paper.CENTRE, 0);
        p.text(com.dan.raster.FileReport.number(length / 2 / per), x + w / 2, y - 3.2, false, 6.5, INK, Paper.CENTRE, 0);
        p.text(whole, x + w, y - 3.2, false, 6.5, INK, Paper.CENTRE, 0);
        p.text("Maßstab 1 : " + String.format(Locale.GERMANY, "%,d", scale), x, y + 3.6, true, 8, INK, Paper.LEFT, 0);
    }

    private static String clip(String text, boolean bold, double size, double mm) {
        if (Paper.width(text, bold, size) <= mm) {
            return text;
        }
        int n = text.length();
        while (n > 0 && Paper.width(text.substring(0, n) + "…", bold, size) > mm) {
            n--;
        }
        return text.substring(0, n) + "…";
    }

    /** Zeichnet mit Java 2D, gemessen in Millimetern; die Schrift ist Arial, die dieselben Breiten wie Helvetica hat. */
    private static final class Screen implements Paper {
        private final Graphics2D g;
        private final java.util.Deque<Shape> clips = new java.util.ArrayDeque<>();

        Screen(Graphics2D g) {
            this.g = g;
        }

        @Override
        public void fill(Shape mm, Color colour) {
            g.setColor(colour);
            g.fill(mm);
        }

        @Override
        public void stroke(Shape mm, Color colour, double widthMm) {
            g.setColor(colour);
            g.setStroke(new BasicStroke((float) widthMm, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g.draw(mm);
        }

        @Override
        public void text(String text, double x, double y, boolean bold, double size, Color colour, int align, double degrees) {
            Font f = new Font("Arial", bold ? Font.BOLD : Font.PLAIN, 1).deriveFont((float) (size * 25.4 / 72));
            double shift = align == LEFT ? 0 : Paper.width(text, bold, size) * (align == CENTRE ? 0.5 : 1);
            AffineTransform keep = g.getTransform();
            g.translate(x, y);
            g.rotate(-Math.toRadians(degrees));
            g.setFont(f);
            g.setColor(colour);
            g.drawString(text, (float) -shift, 0f);
            g.setTransform(keep);
        }

        @Override
        public void image(BufferedImage image, double x, double y, double w, double h) {
            AffineTransform t = new AffineTransform(w / image.getWidth(), 0, 0, h / image.getHeight(), x, y);
            g.drawImage(image, t, null);
        }

        @Override
        public void clip(Shape mm) {
            clips.push(g.getClip() == null ? new Rectangle2D.Double(-1e6, -1e6, 2e6, 2e6) : g.getClip());
            g.clip(mm);
        }

        @Override
        public void unclip() {
            g.setClip(clips.pop());
        }
    }
}
