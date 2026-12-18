package com.dan.map;

import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Eine PDF-Seite, ohne fremde Bibliothek geschrieben: Linien und Flächen als
 * Vektoren, Text in Helvetica, Bilder verlustfrei gepackt. Auf Wunsch trägt
 * die Seite die Lage eines Kartenausschnitts nach ISO 32000-2 (Viewport mit
 * Measure GEO), so wie GDAL sie schreibt und liest.
 */
final class Pdf implements Paper {

    private static final double PT = 72 / 25.4;

    private final double width;
    private final double height;
    private final StringBuilder content = new StringBuilder();
    private final List<byte[]> images = new ArrayList<>();
    private final List<int[]> imageSizes = new ArrayList<>();
    private String viewport = "";

    /** @param widthMm Breite der Seite in Millimetern */
    Pdf(double widthMm, double heightMm) {
        width = widthMm * PT;
        height = heightMm * PT;
    }

    private static String n(double v) {
        if (Math.abs(v) < 5e-5) {
            return "0";
        }
        String s = String.format(Locale.ROOT, "%.4f", v);
        int end = s.length();
        while (s.charAt(end - 1) == '0') {
            end--;
        }
        return s.charAt(end - 1) == '.' ? s.substring(0, end - 1) : s.substring(0, end);
    }

    private static String colour(Color c) {
        return n(c.getRed() / 255.0) + " " + n(c.getGreen() / 255.0) + " " + n(c.getBlue() / 255.0);
    }

    /** Millimeter von oben links in Punkt von unten links. */
    private AffineTransform toPage() {
        return new AffineTransform(PT, 0, 0, -PT, 0, height);
    }

    private void path(Shape s) {
        PathIterator it = s.getPathIterator(toPage());
        double[] c = new double[6];
        double lx = 0;
        double ly = 0;
        while (!it.isDone()) {
            switch (it.currentSegment(c)) {
                case PathIterator.SEG_MOVETO -> {
                    content.append(n(c[0])).append(' ').append(n(c[1])).append(" m\n");
                    lx = c[0];
                    ly = c[1];
                }
                case PathIterator.SEG_LINETO -> {
                    content.append(n(c[0])).append(' ').append(n(c[1])).append(" l\n");
                    lx = c[0];
                    ly = c[1];
                }
                case PathIterator.SEG_QUADTO -> {
                    double x1 = lx + 2.0 / 3 * (c[0] - lx);
                    double y1 = ly + 2.0 / 3 * (c[1] - ly);
                    double x2 = c[2] + 2.0 / 3 * (c[0] - c[2]);
                    double y2 = c[3] + 2.0 / 3 * (c[1] - c[3]);
                    content.append(n(x1)).append(' ').append(n(y1)).append(' ').append(n(x2)).append(' ').append(n(y2)).append(' ')
                            .append(n(c[2])).append(' ').append(n(c[3])).append(" c\n");
                    lx = c[2];
                    ly = c[3];
                }
                case PathIterator.SEG_CUBICTO -> {
                    for (int i = 0; i < 6; i++) {
                        content.append(n(c[i])).append(i == 5 ? " c\n" : " ");
                    }
                    lx = c[4];
                    ly = c[5];
                }
                default -> content.append("h\n");
            }
            it.next();
        }
    }

    @Override
    public void fill(Shape mm, Color colour) {
        content.append(colour(colour)).append(" rg\n");
        path(mm);
        content.append("f\n");
    }

    @Override
    public void stroke(Shape mm, Color colour, double widthMm) {
        content.append(colour(colour)).append(" RG ").append(n(widthMm * PT)).append(" w 0 J 0 j\n");
        path(mm);
        content.append("S\n");
    }

    @Override
    public void text(String text, double x, double y, boolean bold, double size, Color colour, int align, double degrees) {
        if (text.isEmpty()) {
            return;
        }
        double shift = align == LEFT ? 0 : Helvetica.width(text, bold, size) * (align == CENTRE ? 0.5 : 1);
        double a = Math.toRadians(degrees);
        double cos = Math.cos(a);
        double sin = Math.sin(a);
        double px = x * PT - shift * cos;
        double py = height - y * PT - shift * sin;
        content.append("BT ").append(colour(colour)).append(" rg /").append(bold ? "F2" : "F1").append(' ').append(n(size)).append(" Tf ")
                .append(n(cos)).append(' ').append(n(sin)).append(' ').append(n(-sin)).append(' ').append(n(cos)).append(' ')
                .append(n(px)).append(' ').append(n(py)).append(" Tm (");
        for (byte b : Helvetica.encode(text)) {
            int c = b & 0xFF;
            if (c == '(' || c == ')' || c == '\\') {
                content.append('\\').append((char) c);
            } else if (c < 32 || c > 126) {
                content.append('\\').append(String.format(Locale.ROOT, "%03o", c));
            } else {
                content.append((char) c);
            }
        }
        content.append(") Tj ET\n");
    }

    @Override
    public void image(BufferedImage image, double x, double y, double w, double h) {
        int index = images.size();
        images.add(rgb(image));
        imageSizes.add(new int[] {image.getWidth(), image.getHeight()});
        content.append("q ").append(n(w * PT)).append(" 0 0 ").append(n(h * PT)).append(' ').append(n(x * PT)).append(' ')
                .append(n(height - (y + h) * PT)).append(" cm /Im").append(index + 1).append(" Do Q\n");
    }

    /** Die Farben zeilenweise mit dem PNG-Filter „Paeth“ vor jeder Zeile; so packt Deflate Karten deutlich kleiner. */
    private static byte[] rgb(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        int[] row = new int[w];
        byte[] prev = new byte[3 * w];
        byte[] cur = new byte[3 * w];
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        Deflater d = new Deflater(6);
        try (OutputStream out = new DeflaterOutputStream(raw, d, 1 << 16)) {
            byte[] line = new byte[3 * w + 1];
            for (int y = 0; y < h; y++) {
                image.getRGB(0, y, w, 1, row, 0, w);
                for (int i = 0; i < w; i++) {
                    int c = row[i];
                    cur[3 * i] = (byte) (c >> 16);
                    cur[3 * i + 1] = (byte) (c >> 8);
                    cur[3 * i + 2] = (byte) c;
                }
                line[0] = 4;
                for (int i = 0; i < 3 * w; i++) {
                    int a = i >= 3 ? cur[i - 3] & 0xFF : 0;
                    int b = prev[i] & 0xFF;
                    int c = i >= 3 ? prev[i - 3] & 0xFF : 0;
                    int p = a + b - c;
                    int pa = Math.abs(p - a);
                    int pb = Math.abs(p - b);
                    int pc = Math.abs(p - c);
                    int guess = pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
                    line[i + 1] = (byte) (cur[i] - guess);
                }
                out.write(line);
                byte[] t = prev;
                prev = cur;
                cur = t;
            }
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        } finally {
            d.end();
        }
        return raw.toByteArray();
    }

    @Override
    public void clip(Shape mm) {
        content.append("q\n");
        path(mm);
        content.append("W n\n");
    }

    @Override
    public void unclip() {
        content.append("Q\n");
    }

    /**
     * Die Lage eines Rechtecks der Seite, wie GDAL sie schreibt: die vier Ecken in Breite und Länge im Bezugssystem des
     * Koordinatensystems.
     *
     * @param box     Rechteck in Millimetern: links, oben, Breite, Höhe
     * @param corners Breite und Länge der Ecken oben links, unten links, unten rechts, oben rechts
     */
    void geo(double[] box, int epsg, boolean geographic, double[][] corners) {
        double x0 = box[0] * PT;
        double y1 = height - box[1] * PT;
        double x1 = (box[0] + box[2]) * PT;
        double y0 = height - (box[1] + box[3]) * PT;
        StringBuilder g = new StringBuilder();
        for (double[] c : corners) {
            g.append(' ').append(String.format(Locale.ROOT, "%.15f %.15f", c[0], c[1]));
        }
        viewport = " /VP [ << /Type /Viewport /Name (Karte) /BBox [ " + n(x0) + " " + n(y0) + " " + n(x1) + " " + n(y1) + " ] /Measure << /Type /Measure"
                + " /Subtype /GEO /Bounds [ 0 1 0 0 1 0 1 1 ] /GCS << /Type /" + (geographic ? "GEOGCS" : "PROJCS") + " /EPSG " + epsg + " >>"
                + " /GPTS [" + g + " ] /LPTS [ 0 1 0 0 1 0 1 1 ] >> >> ]";
    }

    /**
     * Schreibt die Datei.
     *
     * @param created erscheint als Entstehungszeit in den Angaben zum Dokument
     */
    void write(Path target, String title, ZonedDateTime created) throws IOException {
        List<byte[]> objects = new ArrayList<>();
        int fonts = 4;
        int firstImage = 6;
        int contents = firstImage + images.size();
        int info = contents + 1;
        objects.add(text("<< /Type /Catalog /Pages 2 0 R >>"));
        objects.add(text("<< /Type /Pages /Kids [ 3 0 R ] /Count 1 >>"));
        StringBuilder xo = new StringBuilder();
        for (int i = 0; i < images.size(); i++) {
            xo.append(" /Im").append(i + 1).append(' ').append(firstImage + i).append(" 0 R");
        }
        objects.add(text("<< /Type /Page /Parent 2 0 R /MediaBox [ 0 0 " + n(width) + " " + n(height) + " ] /Resources << /Font << /F1 " + fonts
                + " 0 R /F2 " + (fonts + 1) + " 0 R >>" + (images.isEmpty() ? "" : " /XObject <<" + xo + " >>") + " >> /Contents " + contents + " 0 R"
                + viewport + " >>"));
        objects.add(text("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"));
        objects.add(text("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"));
        for (int i = 0; i < images.size(); i++) {
            int w = imageSizes.get(i)[0];
            byte[] data = images.get(i);
            objects.add(stream("<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + imageSizes.get(i)[1]
                    + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /DecodeParms << /Predictor 15 /Colors 3 /BitsPerComponent 8 /Columns "
                    + w + " >> /Length " + data.length + " >>", data));
        }
        byte[] page = deflate(content.toString().getBytes(StandardCharsets.ISO_8859_1));
        objects.add(stream("<< /Filter /FlateDecode /Length " + page.length + " >>", page));
        String zone = created.getOffset().getId().equals("Z") ? "Z" : created.getOffset().getId().replace(":", "'") + "'";
        String date = "D:" + created.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)) + zone;
        objects.add(text("<< /Title " + literal(title) + " /Producer (GeoTIFF Studio) /Creator (GeoTIFF Studio) /CreationDate (" + date + ") >>"));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n".getBytes(StandardCharsets.ISO_8859_1));
        long[] at = new long[objects.size()];
        for (int i = 0; i < objects.size(); i++) {
            at[i] = out.size();
            out.write(((i + 1) + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
            out.write(objects.get(i));
            out.write("\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        }
        long xref = out.size();
        StringBuilder x = new StringBuilder("xref\n0 " + (objects.size() + 1) + "\n0000000000 65535 f \n");
        for (long a : at) {
            x.append(String.format(Locale.ROOT, "%010d 00000 n \n", a));
        }
        x.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R /Info ").append(info).append(" 0 R >>\nstartxref\n")
                .append(xref).append("\n%%EOF\n");
        out.write(x.toString().getBytes(StandardCharsets.US_ASCII));
        Path part = target.resolveSibling(target.getFileName() + ".part");
        Files.write(part, out.toByteArray());
        com.dan.geotiff.GeoTiffWriter.replace(part, target);
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] stream(String dict, byte[] data) {
        byte[] head = (dict + "\nstream\n").getBytes(StandardCharsets.ISO_8859_1);
        byte[] tail = "\nendstream".getBytes(StandardCharsets.ISO_8859_1);
        byte[] out = new byte[head.length + data.length + tail.length];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(data, 0, out, head.length, data.length);
        System.arraycopy(tail, 0, out, head.length + data.length, tail.length);
        return out;
    }

    private static byte[] deflate(byte[] data) {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        Deflater d = new Deflater(6);
        try (OutputStream out = new DeflaterOutputStream(raw, d)) {
            out.write(data);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        } finally {
            d.end();
        }
        return raw.toByteArray();
    }

    /** Text als PDF-Zeichenkette in UTF-16 mit Kennung, damit Umlaute im Titel ankommen. */
    private static String literal(String s) {
        StringBuilder sb = new StringBuilder("<FEFF");
        for (char c : s.toCharArray()) {
            sb.append(String.format(Locale.ROOT, "%04X", (int) c));
        }
        return sb.append('>').toString();
    }
}
