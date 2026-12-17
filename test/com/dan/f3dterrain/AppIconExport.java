package com.dan.f3dterrain;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * Schreibt das Programmsymbol aus {@link AppIcon} als
 * {@code packaging/GeoTiffReader.ico} (Größen 16 bis 256), z.B. für eine
 * Windows-Verknüpfung. Nur nötig, wenn sich das Symbol ändert: in
 * {@link AppIcon#DEFAULT} den Entwurf wählen, dann diese Klasse starten.
 */
public final class AppIconExport {

    private static final int[] SIZES = {16, 24, 32, 48, 64, 128, 256};

    private AppIconExport() { }

    public static void main(String[] args) throws IOException {
        File file = new File(args.length > 0 ? args[0] : "packaging/GeoTiffReader.ico").getAbsoluteFile();
        if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) {
            throw new IOException("Ordner lässt sich nicht anlegen: " + file.getParentFile());
        }
        byte[][] png = new byte[SIZES.length][];
        for (int i = 0; i < SIZES.length; i++) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(AppIcon.paint(SIZES[i], AppIcon.DEFAULT), "png", bos);
            png[i] = bos.toByteArray();
        }
        // ICO-Datei mit PNG-Bildern (Windows liest dieses Format seit Vista), alle Zahlen little-endian
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(file))) {
            le16(out, 0);
            le16(out, 1);
            le16(out, SIZES.length);
            int offset = 6 + 16 * SIZES.length;
            for (int i = 0; i < SIZES.length; i++) {
                out.writeByte(SIZES[i] >= 256 ? 0 : SIZES[i]);
                out.writeByte(SIZES[i] >= 256 ? 0 : SIZES[i]);
                out.writeByte(0);
                out.writeByte(0);
                le16(out, 1);
                le16(out, 32);
                le16(out, png[i].length & 0xFFFF);
                le16(out, png[i].length >> 16);
                le16(out, offset & 0xFFFF);
                le16(out, offset >> 16);
                offset += png[i].length;
            }
            for (byte[] p : png) {
                out.write(p);
            }
        }
        System.out.println("Programmsymbol (" + AppIcon.DEFAULT + ") geschrieben: " + file);
    }

    private static void le16(DataOutputStream out, int v) throws IOException {
        out.writeByte(v & 0xFF);
        out.writeByte(v >> 8 & 0xFF);
    }
}
