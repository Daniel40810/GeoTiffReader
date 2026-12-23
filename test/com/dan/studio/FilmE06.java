package com.dan.studio;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.File;
import java.util.List;

import javax.swing.JComboBox;

/** E06 „Messen und Profil“: Strecke und Höhenprofil eines Gletschers, Vergleich mit 1990, Fläche, Ausschnitt. */
final class FilmE06 extends Regie {

    /** Zellen entlang des Gletschers, vom Sattel bis zur Zunge. */
    private static final int[][] WEG = {{868, 302}, {890, 232}, {945, 185}, {998, 137}};
    /** Sein Umriss im Jahr 2010, vereinfacht. */
    private static final int[][] RAND = {{1001, 138}, {869, 232}, {855, 257}, {860, 314}, {889, 323}, {947, 289}, {949, 200}};

    private FilmE06(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE06(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        File neu = karte("Spitzbergen_2009.tif");
        File alt = karte("Spitzbergen_1990.tif");
        edt(() -> window.open(List.of(alt)));
        ruhe(300);
        ruhig();
        edt(() -> window.open(List.of(neu)));
        ruhe(300);
        ruhig();
        edt(() -> studio.canvas.rotate(180, 8)); // von Nordosten, dem Gletscher entgegen
        ruhig();
        parken();
        bild("offen");
        Rectangle k = ort("karte", studio.map);
        Rectangle g = ort("gelaende", studio.canvas);
        ort("rechts", window.right);

        // ---- Heran an den Gletscher; der Punkt für das Mausrad liegt so, dass er in die Mitte rückt. Das Gelände folgt
        double[] m = aufDerKarte(925, 220);
        double f = Math.pow(1.15, 9);
        vergroessere("karte_nah", studio.map, (f * m[0] - k.width / 2.0) / (f - 1), (f * m[1] - k.height / 2.0) / (f - 1), -9, 2.4);
        parken();
        bild("nah");

        // ---- Strecke
        CommandButton lineal = werkzeug("measure.line");
        anklicken("lineal", lineal);
        zeichne("strecke", WEG, 0.8);
        parken();
        bild("gemessen");
        MeasurePanel masse = holen(() -> alle(window.right, MeasurePanel.class).get(0));
        ort("masse", masse);

        // ---- Höhenprofil
        fenster("tool.profile");
        Window profil = dialog();
        edt(() -> {
            java.awt.Point o = window.frame.getLocationOnScreen();
            profil.setBounds(o.x + 704, o.y + 236, 822, 556);
            profil.validate();
        });
        ruhe(900);
        ort("profil_feld", profil);
        bild("profil");
        ProfileView kurve = holen(() -> alle((Container) profil, ProfileView.class).get(0));
        Rectangle b = ort("kurve", kurve);
        punkt("lauf_von", kurve, b.width * 0.12, b.height * 0.5);
        punkt("lauf_bis", kurve, b.width * 0.94, b.height * 0.5);
        fahrt("lauf", 3.4, (x, y) -> zeiger(kurve, b.width * (0.12 + 0.82 * y), b.height * 0.5));
        List<JComboBox> listen = holen(() -> alle((Container) profil, JComboBox.class));
        waehle("vergleich", listen.get(1), holen(() -> listen.get(1).getItemAt(1)));
        ruhe(900);
        bild("verglichen");
        fahrt("lauf2", 2.6, (x, y) -> zeiger(kurve, b.width * (0.40 + 0.52 * y), b.height * 0.5));
        punkt("lauf2_von", kurve, b.width * 0.40, b.height * 0.5);
        punkt("lauf2_bis", kurve, b.width * 0.92, b.height * 0.5);
        parken();
        bild("abstand");
        schliessen();
        edt(() -> studio.layers.remove(studio.layers.getLayers().get(1))); // sonst füllt 1990 den Rand des Ausschnitts
        ruhig();
        befehl("measure.clear", "leer");

        // ---- Fläche und Ausschnitt
        CommandButton vieleck = werkzeug("measure.area");
        anklicken("vieleck", vieleck);
        zeichne("flaeche", RAND, 0.45);
        parken();
        bild("umrandet");
        CommandButton schere = werkzeug("tool.crop");
        anklicken("schnitt", schere);
        ruhe(600);
        parken();
        bild("ausschnitt");
        befehl("measure.clear", "sauber");
        befehl("view.fitLayer", "eingepasst");
    }

    /** Klickt die Ecken auf der Karte an und schließt ab; Stellen NAME_0 …, dazwischen Fahrten NAME_1 … */
    private void zeichne(String name, int[][] zellen, double sekunden) throws Exception {
        double[][] p = new double[zellen.length][];
        for (int i = 0; i < p.length; i++) {
            p[i] = aufDerKarte(zellen[i][0], zellen[i][1]);
            punkt(name + "_" + i, studio.map, p[i][0], p[i][1]);
        }
        zeiger(studio.map, p[0][0], p[0][1]);
        bild(name + "_vor");
        druecke();
        for (int i = 1; i < p.length; i++) {
            double[] von = p[i - 1];
            double[] bis = p[i];
            fahrt(name + "_" + i, sekunden, (a, b) -> zeiger(studio.map, von[0] + (bis[0] - von[0]) * b, von[1] + (bis[1] - von[1]) * b));
            druecke();
        }
        befehl("measure.finish");
        ruhe(500);
        ruhig();
    }
}
