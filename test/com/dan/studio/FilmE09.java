package com.dan.studio;

import java.awt.Container;
import java.awt.Rectangle;
import java.io.File;
import java.util.List;

import javax.swing.text.JTextComponent;

/** E09 „Koordinaten“: Statuszeile, Fenster „Koordinaten“, eigener Punkt, Umprojizieren, zwei Systeme zusammen. */
final class FilmE09 extends Regie {

    /** Der höchste Punkt des Ausschnitts: Spalte, Zeile. */
    private static final int[] GIPFEL = {656, 54};

    private FilmE09(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE09(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        File datei = karte("Spitzbergen_2009.tif");
        File gletscher = karte("Gletscher_2010.tif");
        edt(() -> window.open(List.of(datei)));
        ruhe(300);
        ruhig();
        parken();
        bild("offen");
        ort("karte", studio.map);
        Rectangle g = ort("gelaende", studio.canvas);
        Rectangle s = ort("status", window.getStatus());
        ort("angaben", new Rectangle(s.x + s.width - 620, s.y, 620, s.height));

        // ---- Statuszeile
        double[] von = aufDerKarte(240, 560);
        double[] bis = aufDerKarte(GIPFEL[0], GIPFEL[1]);
        punkt("zeig_von", studio.map, von[0], von[1]);
        punkt("zeig_bis", studio.map, bis[0], bis[1]);
        zeiger(studio.map, von[0], von[1]);
        fahrt("zeigen", 2.6, (a, b) -> zeiger(studio.map, von[0] + (bis[0] - von[0]) * b, von[1] + (bis[1] - von[1]) * b));
        bild("gezeigt");
        befehl("tool.coordinateStyle", "grad");
        befehl("tool.coordinateStyle", "minuten");
        befehl("tool.copyCoordinate", "kopiert");
        befehl("tool.coordinateStyle");
        parken();

        // ---- Fenster Koordinaten, eigener Punkt
        fenster("tool.coordinates");
        ruhe(500);
        ort("fenster_feld", dialog());
        bild("fenster");
        List<JTextComponent> felder = holen(() -> alle((Container) dialog(), JTextComponent.class).stream().filter(JTextComponent::isShowing).toList());
        for (JTextComponent f : felder) {
            System.out.println("Feld „" + holen(f::getText) + "“ " + flaeche(f, null));
        }
        ort("tabelle", holen(() -> alle((Container) dialog(), javax.swing.JTable.class).get(0)));
        ort("breite", felder.get(1));
        ort("laenge", felder.get(2));
        tippe("breite", felder.get(1), "78,1297");
        tippe("laenge", felder.get(2), "15,6942");
        ruhe(400);
        parken();
        bild("getippt");
        anklicken("finden", knopf("Im Bild zeigen"));
        schliessen();
        ruhe(500);
        ruhig();
        parken();
        bild("markiert");
        double[] hier = aufDerKarte(GIPFEL[0], GIPFEL[1]);
        ort("marke_karte", flaeche(studio.map, new Rectangle((int) hier[0] - 24, (int) hier[1] - 24, 48, 48)));
        double[] dort = imGelaende(GIPFEL[0], GIPFEL[1]);
        ort("marke_land", flaeche(studio.canvas, new Rectangle((int) dort[0] - 24, (int) dort[1] - 24, 48, 48)));
        befehl("tool.clearMarker", "ohne");

        // ---- Umprojizieren
        fenster("tool.resample");
        ort("um_feld", dialog());
        bild("um");
        JTextComponent suche = holen(() -> alle((Container) dialog(), JTextComponent.class).stream().filter(JTextComponent::isShowing).findFirst().orElseThrow());
        ort("suche", suche);
        tippe("nummer", suche, "3035");
        ruhe(500);
        parken();
        bild("gefunden");
        anklicken("umrechnen", knopf("Als neue Ebene"));
        ruhe(600);
        ruhig();
        parken();
        bild("gedreht");
        befehl("view.fit", "eingepasst");

        // ---- Zwei Systeme zusammen
        edt(() -> window.open(List.of(gletscher)));
        ruhe(400);
        ruhig();
        parken();
        bild("zusammen");
        drehe("drehen", g.width * 0.36, g.height * 0.60, 140, -20, 70, 10, 2.0);
        parken();
        bild("ende");
    }
}
