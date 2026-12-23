package com.dan.studio;

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** E02 „Karte und Gelände“: öffnen, verschieben, drehen, zoomen bis zur Zelle, ganzes Fenster. */
final class FilmE02 extends Regie {

    private FilmE02(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE02(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        File datei = new File(heim, "Karten/Spitzbergen_2009.tif");
        datei.getParentFile().mkdirs();
        Files.copy(new File(System.getProperty("film.werkzeug", "tools/erklaervideos"), "daten/Spitzbergen_2009.tif").toPath(), datei.toPath(),
                StandardCopyOption.REPLACE_EXISTING);
        Component karte = studio.map;
        Component gelaende = studio.canvas;

        // ---- Öffnen
        bild("leer");
        ort("fenster", studio.map);
        edt(() -> window.open(List.of(datei)));
        bewegung("oeffnen", this::fertig, 60);
        ruhig();
        bild("offen");
        ort("links", window.left);
        ort("rechts", window.right);
        befehl("dock.left", "links_zu");
        befehl("dock.right", "beide_zu");
        Rectangle k = ort("karte", karte);
        Rectangle g = ort("gelaende", gelaende);
        System.out.println("Karte " + k + ", Gelände " + g);

        // ---- Karte verschieben, das Gelände geht mit
        double kx = k.width * 0.60;
        double ky = k.height * 0.42;
        punkt("schieb_von", karte, kx, ky);
        punkt("schieb_bis", karte, kx - 210, ky + 95);
        zeiger(karte, kx, ky);
        maus(karte, MouseEvent.MOUSE_PRESSED, kx, ky, 1, 1);
        fahrt("schieben", 2.4, (a, b) -> {
            edt(() -> studio.map.pan(-210 * (b - a), 95 * (b - a)));
            zeiger(karte, kx - 210 * b, ky + 95 * b);
        });
        maus(karte, MouseEvent.MOUSE_RELEASED, kx - 210, ky + 95, 1, 1);

        // ---- Der Zeiger in beiden Ansichten
        double zx = kx - 210;
        double zy = ky + 95;
        punkt("zeig_bis", karte, zx + 190, zy - 60);
        fahrt("zeigen", 2.6, (a, b) -> {
            zeiger(karte, zx + 190 * b, zy - 60 * b);
        });
        bild("gezeigt");
        kreuz("kreuz");
        Rectangle s = ort("status", window.getStatus());
        ort("angaben", new Rectangle(s.x + s.width - 560, s.y, 560, s.height));
        befehl("view.fit");
        parken();
        bild("ganz");

        // ---- Drehen und neigen
        double gx = g.width * 0.36;
        double gy = g.height * 0.62;
        punkt("dreh_von", gelaende, gx, gy);
        punkt("dreh_mitte", gelaende, gx + 230, gy - 76);
        zeiger(gelaende, gx, gy);
        maus(gelaende, MouseEvent.MOUSE_PRESSED, gx, gy, 1, 1);
        fahrt("drehen", 3.4, (a, b) -> {
            edt(() -> studio.canvas.rotate((float) (115 * (b - a)), (float) (38 * (b - a))));
            zeiger(gelaende, gx + 230 * b, gy - 76 * b);
        });
        fahrt("zurueck", 2.4, (a, b) -> {
            edt(() -> studio.canvas.rotate((float) (-60 * (b - a)), (float) (-30 * (b - a))));
            zeiger(gelaende, gx + 230 - 120 * b, gy - 76 + 60 * b);
        });
        punkt("dreh_bis", gelaende, gx + 230 - 120, gy - 76 + 60);
        maus(gelaende, MouseEvent.MOUSE_RELEASED, gx + 110, gy - 16, 1, 1);
        ruhig();
        bild("gedreht");

        // ---- Mit der rechten Taste verschieben: Ein heller Hang mit vielen Höhen kommt in die Mitte
        double rx = gx + 110;
        double ry = gy - 16;
        int[] zelle = sichtbar(HAENGE);
        double[] hang = imGelaende(zelle[0], zelle[1]);
        double weiterX = Math.max(-190, Math.min(190, g.width * 0.5 - hang[0]));
        double weiterY = Math.max(-120, Math.min(120, g.height * 0.48 - hang[1]));
        System.out.println("Hang bei " + hang[0] + ", " + hang[1] + "; Schwenk " + weiterX + ", " + weiterY);
        punkt("rechts_bis", gelaende, rx + weiterX, ry + weiterY);
        maus(gelaende, MouseEvent.MOUSE_PRESSED, rx, ry, 3, 1);
        int[] bisher = new int[2];
        fahrt("schwenk", 1.6, (a, b) -> {
            edt(() -> {
                int x = (int) Math.round(weiterX * b);
                int y = (int) Math.round(weiterY * b);
                studio.canvas.pan(x - bisher[0], y - bisher[1]);
                bisher[0] = x;
                bisher[1] = y;
            });
            zeiger(gelaende, rx + weiterX * b, ry + weiterY * b);
        });
        maus(gelaende, MouseEvent.MOUSE_RELEASED, rx + weiterX, ry + weiterY, 3, 1);
        ruhig();
        bild("verschoben");

        // ---- Zoom im Gelände
        double[] t = imGelaende(zelle[0], zelle[1]);
        punkt("zoom_hier", gelaende, t[0], t[1]);
        zeiger(gelaende, t[0], t[1]);
        fahrt("naeher", 4.6, (a, b) -> rad(gelaende, t[0], t[1], -12 * (b - a)));
        bild("nah");

        // ---- Zoom auf der Karte bis zur Zelle
        double[] m = aufDerKarte(zelle[0], zelle[1]);
        System.out.println("Karte: " + m[0] + ", " + m[1]);
        punkt("zelle_hier", karte, m[0], m[1]);
        zeiger(karte, m[0], m[1]);
        bild("nah_karte");
        fahrt("zellen", 5.0, (a, b) -> rad(karte, m[0], m[1], -24 * (b - a)));
        bild("zelle");
        ort("zellen_feld", new Rectangle(k.x + (int) m[0] - 150, k.y + (int) m[1] - 100, 300, 200));
        befehl("view.fit");
        parken();
        bild("wieder_ganz");

        // ---- Ganzes Fenster
        befehl("mode.map", "nur_karte");
        befehl("mode.terrain", "nur_gelaende");
        befehl("mode.both", "beides");
        befehl("mode.terrain", "gross");
        befehl("view.top", "oben");
        befehl("view.oblique", "schraeg");
        befehl("mode.both", "ende");
    }

    /** Zellen auf hellen Hängen südlich von Longyearbyen mit gut 200 Metern Unterschied im Umkreis; die erste sichtbare gilt. */
    private static final int[][] HAENGE = {{473, 287}, {527, 260}, {551, 287}, {412, 145}};
}
