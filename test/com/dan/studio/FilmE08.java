package com.dan.studio;

import java.awt.Container;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.File;
import java.util.List;

import javax.swing.JComboBox;
import javax.swing.text.JTextComponent;

import com.dan.layer.Layer;

/** E08 „Zwei Zeiten vergleichen“: Rasterrechner, Bedingung, Statistik und Volumen an den Gletschern von Spitzbergen. */
final class FilmE08 extends Regie {

    /** Umriss eines Gletschers im Jahr 2010, vereinfacht; derselbe wie in E06. */
    private static final int[][] RAND = {{1001, 138}, {869, 232}, {855, 257}, {860, 314}, {889, 323}, {947, 289}, {949, 200}};

    private FilmE08(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE08(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        for (String name : new String[] {"Gletscher_2010.tif", "Spitzbergen_2009.tif", "Spitzbergen_1990.tif"}) {
            File f = karte(name);
            edt(() -> window.open(List.of(f)));
            ruhe(300);
            ruhig();
        }
        edt(() -> studio.canvas.rotate(180, 8));
        befehl("view.fit");
        parken();
        bild("offen");
        Rectangle k = ort("karte", studio.map);
        ort("gelaende", studio.canvas);

        // ---- b - a
        fenster("tool.calculator");
        ort("rechner_feld", dialog());
        bild("rechner");
        JTextComponent formel = holen(() -> alle((Container) dialog(), JTextComponent.class)).get(0);
        ort("formel", formel);
        tippe("formel", formel, "b - a");
        anklicken("rechne", knopf("Als neue"));
        ruhe(500);
        ruhig();
        parken();
        bild("unterschied");
        double[] m = aufDerKarte(925, 220);
        double f = Math.pow(1.15, 7);
        vergroessere("naeher", studio.map, (f * m[0] - k.width / 2.0) / (f - 1), (f * m[1] - k.height / 2.0) / (f - 1), -7, 2.2);
        parken();
        bild("nah");

        // ---- Nur auf den Gletschern
        fenster("tool.calculator");
        ort("aendern_feld", dialog());
        bild("aendern");
        JTextComponent wieder = holen(() -> alle((Container) dialog(), JTextComponent.class)).get(0);
        ort("wenn_feld", wieder);
        tippe("wenn", wieder, "wenn(c > 0; b - a; leer)");
        anklicken("uebernehmen", knopf("Ebene ändern"));
        ruhe(500);
        ruhig();
        parken();
        bild("eingegrenzt");
        befehl("view.fit", "alle");

        // ---- Statistik
        fenster("analysis.statistics");
        ruhe(900);
        ort("statistik_feld", dialog());
        for (com.dan.flabel.FLabel l : holen(() -> alle((Container) dialog(), com.dan.flabel.FLabel.class))) {
            if (holen(l::isShowing) && "Mittelwert".equals(holen(l::getText))) {
                ort("mittelwert", l);
            }
        }
        bild("statistik");
        schliessen();

        // ---- Volumen
        vergroessere("wieder_nah", studio.map, (f * m[0] - k.width / 2.0) / (f - 1), (f * m[1] - k.height / 2.0) / (f - 1), -7, 1.6);
        Layer neu = holen(() -> studio.layers.getLayers().stream().filter(l -> l.getName().equals("Spitzbergen_2009")).findFirst().orElseThrow());
        anklicken("vieleck", werkzeug("measure.area"));
        zeichne("flaeche", RAND, 0.4);
        parken();
        edt(() -> studio.layers.setActive(neu));
        ruhe(300);
        bild("umrandet");
        fenster("tool.volume");
        Window volumen = dialog();
        edt(() -> {
            java.awt.Point o = window.frame.getLocationOnScreen();
            volumen.setLocation(o.x + 830, o.y + 190);
        });
        ruhe(900);
        ort("volumen_feld", volumen);
        bild("volumen");
        List<JComboBox> listen = holen(() -> alle((Container) volumen, JComboBox.class));
        waehle("bezug", listen.get(1), VolumeDialog.Reference.LAYER);
        ruhe(600);
        bild("bezug_da");
        waehle("mit", listen.get(2), "Spitzbergen_1990");
        ruhe(1500);
        parken();
        bild("abtrag");
        schliessen();
        befehl("measure.clear", "ende");
    }
}
