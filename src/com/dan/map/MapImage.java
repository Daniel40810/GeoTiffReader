package com.dan.map;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

import com.dan.crs.Crs;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffWriter;
import com.dan.layer.SceneFrame;
import com.dan.layer.Stage;

/**
 * Die Karte als Bild mit World-Datei: PNG oder JPEG, daneben die sechs Zahlen
 * der Lage ({@code .pgw}, {@code .jgw}) und das Koordinatensystem in einer
 * {@code .aux.xml}, wie GDAL sie liest. Das Bild zeigt nur die Karte, ohne
 * Legende und Maßstab, und lässt sich so in jedem GIS über andere Daten legen.
 */
public final class MapImage {

    /** So viele Bildpunkte darf ein Bild höchstens haben. */
    public static final long MAX_PIXELS = 50_000_000L;

    /**
     * @param width  Breite in Bildpunkten
     * @param height Höhe in Bildpunkten
     * @param metres Meter am Boden je Bildpunkt, 0 ohne Lage
     */
    public record Result(int width, int height, double metres, boolean located) { }

    private final List<MapRenderer.Item> items;
    private final MapRenderer.Light light;
    private final SceneFrame frame;
    private final MapRenderer.Region region;

    private MapImage(List<MapRenderer.Item> items, MapRenderer.Light light, SceneFrame frame, MapRenderer.Region region) {
        this.items = items;
        this.light = light;
        this.frame = frame;
        this.region = region;
    }

    /**
     * Hält fest, was gezeichnet wird. Im Oberflächen-Thread zu rufen.
     *
     * @param extent Ausschnitt im Modell: links, unten, rechts, oben
     * @param width  Breite des Bildes in Bildpunkten
     * @return {@code null}, wenn nichts zu sehen ist
     */
    public static MapImage of(Stage stage, double[] extent, int width) {
        SceneFrame f = stage.getFrame();
        List<MapRenderer.Item> items = MapRenderer.items(stage);
        if (f == null || extent == null || items.isEmpty() || width < 1) {
            return null;
        }
        double step = (extent[2] - extent[0]) / width;
        int height = Math.max(1, (int) Math.round((extent[3] - extent[1]) / step));
        MapRenderer.Light light = stage.isLight() ? new MapRenderer.Light(stage.getAzimuth(), stage.getAltitude()) : null;
        return new MapImage(items, light, f, new MapRenderer.Region(extent[0], extent[3], step, width, height));
    }

    public int getWidth() { return region.width(); }

    public int getHeight() { return region.height(); }

    /** Meter am Boden je Bildpunkt. */
    public double getMetresPerPixel() { return region.step() / frame.getUnitsPerMetre(); }

    /**
     * Die sechs Zahlen der World-Datei: Größe eines Bildpunkts in x, Drehung, Drehung, Größe in y (negativ), x und y der
     * Mitte des Bildpunkts oben links.
     */
    public double[] worldFile() {
        double[] p0 = centre(0, 0);
        double[] px = centre(1, 0);
        double[] py = centre(0, 1);
        return new double[] {px[0] - p0[0], px[1] - p0[1], py[0] - p0[0], py[1] - p0[1], p0[0], p0[1]};
    }

    private double[] centre(int col, int row) {
        return frame.toMap(region.left() + (col + 0.5) * region.step(), region.top() - (row + 0.5) * region.step());
    }

    /**
     * Schreibt Bild, World-Datei und, wenn das Koordinatensystem bekannt ist, die {@code .aux.xml}.
     *
     * @param jpeg {@code false}: PNG mit Durchsichtigkeit, wo keine Ebene Daten hat
     * @return {@code null}, wenn abgebrochen
     */
    public Result write(Path target, boolean jpeg, BooleanSupplier cancelled) throws IOException {
        if ((long) region.width() * region.height() > MAX_PIXELS) {
            throw new GeoTiffException(String.format(Locale.GERMANY, "Das Bild hätte %,d Bildpunkte; mehr als %,d gehen nicht",
                    (long) region.width() * region.height(), MAX_PIXELS));
        }
        BufferedImage map = MapRenderer.render(region, items, light, 1, true, cancelled);
        if (map == null) {
            return null;
        }
        BufferedImage out = new BufferedImage(map.getWidth(), map.getHeight(), jpeg ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        if (jpeg) {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
        }
        g.drawImage(map, 0, 0, null);
        g.dispose();
        Path part = target.resolveSibling(target.getFileName() + ".part");
        if (jpeg) {
            jpeg(out, part);
        } else if (!ImageIO.write(out, "png", part.toFile())) {
            throw new GeoTiffException("Dieses Java schreibt keine PNG-Dateien");
        }
        if (cancelled.getAsBoolean()) {
            Files.deleteIfExists(part);
            return null;
        }
        boolean located = frame.getReference().isMetric();
        if (located) {
            StringBuilder sb = new StringBuilder();
            for (double v : worldFile()) {
                sb.append(String.valueOf(v)).append("\r\n");
            }
            Files.writeString(world(target), sb.toString(), StandardCharsets.US_ASCII);
            Crs crs = frame.getReference().getCrs();
            Path aux = target.resolveSibling(target.getFileName() + ".aux.xml");
            String srs = crs == null ? "" : crs.toUserInput();
            if (!srs.isEmpty()) {
                Files.writeString(aux, "<PAMDataset>\n  <SRS>" + srs.replace("&", "&amp;").replace("<", "&lt;") + "</SRS>\n</PAMDataset>\n",
                        StandardCharsets.UTF_8);
            } else {
                Files.deleteIfExists(aux);
            }
        }
        GeoTiffWriter.replace(part, target);
        return new Result(out.getWidth(), out.getHeight(), located ? getMetresPerPixel() : 0, located);
    }

    /** Name der World-Datei: aus „.png“ wird „.pgw“, aus „.jpg“ „.jgw“. */
    public static Path world(Path image) {
        String n = image.getFileName().toString();
        int dot = n.lastIndexOf('.');
        String ext = dot < 0 ? "" : n.substring(dot + 1);
        String w = ext.length() >= 2 ? "" + ext.charAt(0) + ext.charAt(ext.length() - 1) + "w" : "wld";
        return image.resolveSibling((dot < 0 ? n : n.substring(0, dot)) + "." + w);
    }

    private static void jpeg(BufferedImage image, Path target) throws IOException {
        Iterator<ImageWriter> it = ImageIO.getImageWritersByFormatName("jpeg");
        if (!it.hasNext()) {
            throw new GeoTiffException("Dieses Java schreibt keine JPEG-Dateien");
        }
        ImageWriter w = it.next();
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(0.92f);
        Files.deleteIfExists(target);
        try (ImageOutputStream out = ImageIO.createImageOutputStream(target.toFile())) {
            w.setOutput(out);
            w.write(null, new IIOImage(image, null, null), p);
        } finally {
            w.dispose();
        }
    }
}
