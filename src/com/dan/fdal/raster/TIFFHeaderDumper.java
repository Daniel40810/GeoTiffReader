package com.dan.fdal.raster;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.io.File;
import java.util.Iterator;

/**
 * Reines Diagnose-Tool (Phase 1 - Troubleshooting) - liest und druckt die
 * TIFF-Rohstruktur (Compression, Predictor, SampleFormat, BitsPerSample,
 * PlanarConfiguration) OHNE die Pixel-Daten zu decodieren.
 * <p>
 * Zweck: GeoTIFFs identifizieren, die vom eingebauten JDK-TIFF-Reader nicht
 * korrekt gelesen werden (bekannte Schwachstellen: Predictor=3 /
 * Floating-Point-Prediction, bestimmte Compression/SampleFormat-Kombinationen),
 * ohne dass eine externe GDAL/gdalinfo-Installation nötig ist.
 * <p>
 * Aufruf: {@code java com.dan.fdal.raster.TIFFHeaderDumper <pfad-zur-tif>}
 */
public final class TIFFHeaderDumper {

    // Relevante Baseline-TIFF-Tag-Nummern (siehe TIFF 6.0 Spec)
    private static final int TAG_COMPRESSION = 259;
    private static final int TAG_PHOTOMETRIC_INTERPRETATION = 262;
    private static final int TAG_SAMPLES_PER_PIXEL = 277;
    private static final int TAG_BITS_PER_SAMPLE = 258;
    private static final int TAG_PLANAR_CONFIGURATION = 284;
    private static final int TAG_PREDICTOR = 317;
    private static final int TAG_SAMPLE_FORMAT = 339;
    private static final int TAG_TILE_WIDTH = 322;
    private static final int TAG_GDAL_NODATA = 42113;

    private TIFFHeaderDumper() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Usage: TIFFHeaderDumper <pfad-zur-tif>");
            System.exit(1);
        }

        File file = new File(args[0]);
        try (ImageInputStream iis = ImageIO.createImageInputStream(file)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                System.err.println("Kein Reader gefunden.");
                System.exit(2);
            }
            ImageReader reader = readers.next();
            reader.setInput(iis, true, false);

            System.out.println("Reader: " + reader.getClass().getName());
            System.out.println("Bild-Dimensionen (laut Header): "
                    + reader.getWidth(0) + " x " + reader.getHeight(0));
            System.out.println();

            IIOMetadata metadata = reader.getImageMetadata(0);
            IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree("javax_imageio_tiff_image_1.0");
            IIOMetadataNode ifd = (IIOMetadataNode) root.getElementsByTagName("TIFFIFD").item(0);

            System.out.println("=== Alle TIFF-Tags (Nummer / Name / Rohwerte) ===");
            org.w3c.dom.NodeList fields = ifd.getElementsByTagName("TIFFField");
            for (int i = 0; i < fields.getLength(); i++) {
                IIOMetadataNode field = (IIOMetadataNode) fields.item(i);
                int number = Integer.parseInt(field.getAttribute("number"));
                String name = field.getAttribute("name");
                String values = dumpFieldValues(field);

                String note = "";
                switch (number) {
                    case TAG_COMPRESSION: note = "  <-- COMPRESSION"; break;
                    case TAG_PREDICTOR: note = "  <-- PREDICTOR (3 = Floating Point!)"; break;
                    case TAG_SAMPLE_FORMAT: note = "  <-- SAMPLE_FORMAT (3 = IEEE Float)"; break;
                    case TAG_BITS_PER_SAMPLE: note = "  <-- BITS_PER_SAMPLE"; break;
                    case TAG_PLANAR_CONFIGURATION: note = "  <-- PLANAR_CONFIG (2 = getrennt = riskant)"; break;
                    case TAG_PHOTOMETRIC_INTERPRETATION: note = "  <-- PHOTOMETRIC"; break;
                    case TAG_SAMPLES_PER_PIXEL: note = "  <-- SAMPLES_PER_PIXEL"; break;
                    case TAG_TILE_WIDTH: note = "  <-- TILED (statt Stripped)"; break;
                    case TAG_GDAL_NODATA: note = "  <-- GDAL_NODATA"; break;
                    default: break;
                }

                System.out.printf("Tag %-6d %-30s = %-20s%s%n", number, name, values, note);
            }

            reader.dispose();
        }
    }

    private static String dumpFieldValues(IIOMetadataNode field) {
        StringBuilder sb = new StringBuilder();
        org.w3c.dom.NodeList children = field.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            org.w3c.dom.Node valuesNode = children.item(i); // TIFFShorts, TIFFLongs, TIFFAsciis, ...
            org.w3c.dom.NodeList values = valuesNode.getChildNodes();
            for (int j = 0; j < values.getLength(); j++) {
                if (values.item(j) instanceof IIOMetadataNode) {
                    IIOMetadataNode v = (IIOMetadataNode) values.item(j);
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(v.getAttribute("value"));
                    if (v.hasAttribute("description") && !v.getAttribute("description").isEmpty()) {
                        sb.append(" (").append(v.getAttribute("description")).append(")");
                    }
                }
            }
        }
        return sb.toString();
    }
}
