package com.dan.studio;

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.List;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;

import com.dan.fbutton.FButton;

/** E01 „Rundgang“: ansehen, auswerten, messen, vergleichen, weitergeben, finden. */
final class FilmE01 extends Regie {

    private FilmE01(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE01(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        File neu = karte("Spitzbergen_2009.tif");
        File alt = karte("Spitzbergen_1990.tif");
        File everest = karte("Everest_Landsat.tif");
        edt(() -> window.open(List.of(neu)));
        ruhe(300);
        parken();
        bild("offen");
        Rectangle k = ort("karte", studio.map);
        Rectangle g = ort("gelaende", studio.canvas);
        ort("links", window.left);
        ort("rechts", window.right);

        // ---- Ansehen: kurz drehen
        double gx = g.width * 0.36;
        double gy = g.height * 0.60;
        punkt("dreh_von", studio.canvas, gx, gy);
        punkt("dreh_bis", studio.canvas, gx + 170, gy - 26);
        zeiger(studio.canvas, gx, gy);
        maus(studio.canvas, MouseEvent.MOUSE_PRESSED, gx, gy, 1, 1);
        fahrt("drehen", 2.8, (a, b) -> {
            edt(() -> studio.canvas.rotate((float) (85 * (b - a)), (float) (13 * (b - a))));
            zeiger(studio.canvas, gx + 170 * b, gy - 26 * b);
        });
        maus(studio.canvas, MouseEvent.MOUSE_RELEASED, gx + 170, gy - 26, 1, 1);
        parken();
        bild("gedreht");

        // ---- Ein Satellitenbild
        edt(() -> window.open(List.of(everest)));
        ruhe(300);
        ruhig();
        bild("everest");
        befehl("layer.remove");
        befehl("layer.all");
        befehl("view.fit", "wieder");

        // ---- Auswerten
        JMenu menue = holen(() -> alle(window.frame.getRootPane(), JMenu.class).stream().filter(m -> m.getText().equals("Auswertung")).findFirst().orElseThrow());
        anklicken("menue", menue);
        JMenuItem neigung = holen(() -> menue.getItem(0));
        anklicken("neigung", neigung);
        parken();
        bild("hang");
        befehl("layer.remove");
        befehl("analysis.aspect", "richtung");
        befehl("layer.remove");
        befehl("analysis.contours", "linien");
        befehl("layer.remove");
        bild("blank");

        // ---- Messen: drei Punkte auf der Karte, dann das Profil
        double[][] weg = {{k.width * 0.16, k.height * 0.60}, {k.width * 0.47, k.height * 0.46}, {k.width * 0.80, k.height * 0.58}};
        befehl("measure.line");
        zeiger(studio.map, weg[0][0], weg[0][1]);
        for (int i = 0; i < 3; i++) {
            punkt("mess_" + i, studio.map, weg[i][0], weg[i][1]);
        }
        bild("lineal");
        druecke();
        for (int i = 1; i < 3; i++) {
            double[] von = weg[i - 1];
            double[] bis = weg[i];
            fahrt("strecke_" + i, 0.9, (a, b) -> zeiger(studio.map, von[0] + (bis[0] - von[0]) * b, von[1] + (bis[1] - von[1]) * b));
            druecke();
        }
        befehl("measure.finish");
        parken();
        bild("gemessen");
        befehl("tool.profile");
        ruhe(700);
        ort("profil_feld", dialog());
        bild("profil");
        schliessen();
        befehl("measure.clear");

        // ---- Zwei Zeiten vergleichen
        edt(() -> window.open(List.of(alt)));
        ruhe(300);
        ruhig();
        bild("beide");
        befehl("tool.calculator");
        ruhe(500);
        Window rechner = dialog();
        ort("rechner_feld", rechner);
        bild("rechner");
        List<JTextComponent> felder = holen(() -> alle(rechner, JTextComponent.class));
        System.out.println(felder.size() + " Felder im Rechner");
        ort("formel", felder.get(0));
        tippe("formel", felder.get(0), "b - a");
        FButton machen = holen(() -> alle(rechner, FButton.class).stream().filter(b -> b.isShowing() && b.getText().startsWith("Als neue")).findFirst().orElseThrow());
        anklicken("rechne", (Component) machen);
        ruhe(500);
        parken();
        bild("unterschied");
        double[] eis = aufDerKarte(GLETSCHER[0], GLETSCHER[1]);
        punkt("eis", studio.map, eis[0], eis[1]);
        zeiger(studio.map, eis[0], eis[1]);
        fahrt("naeher", 2.2, (a, b) -> rad(studio.map, eis[0], eis[1], -8 * (b - a)));
        bild("gletscher");
        parken();
        befehl("view.fit");
        befehl("layer.remove");
        befehl("layer.remove");

        // ---- Weitergeben: Höhen mit Höhenlinien als Kartenblatt
        befehl("analysis.contours");
        befehl("export.sheet");
        ruhe(1500);
        List<JTextComponent> angaben = holen(() -> alle((java.awt.Container) dialog(), JTextComponent.class));
        for (JTextComponent t : angaben) {
            String text = holen(t::getText);
            System.out.println("Kartenblatt: " + text);
            if (text.startsWith("Höhenlinien")) {
                edt(() -> t.setText("Spitzbergen 2009"));
            } else if (text.contains(".pdf")) {
                edt(() -> t.setText("D:\\Karten\\Spitzbergen_2009.pdf")); // so sieht es unter Windows aus
            }
        }
        ruhe(2500);
        ort("blatt_feld", dialog());
        bild("blatt");
        schliessen();
        befehl("layer.remove");
        befehl("oracle.save");
        ruhe(800);
        ort("oracle_feld", dialog());
        bild("oracle");
        schliessen();

        // ---- Finden
        befehl("palette");
        ruhe(300);
        Window suche = dialog();
        ort("suche_feld", suche);
        bild("suche");
        tippe("gesucht", holen(() -> alle(suche, JTextField.class).get(0)), "volumen");
        schliessen();
        befehl("help.help");
        ruhe(600);
        ort("hilfe_feld", dialog());
        bild("hilfe");
        schliessen();
        bild("ende");
    }

    /** Zelle zwischen den Gletschern, die von 1990 bis 2009 am meisten an Höhe verloren haben. */
    private static final int[] GLETSCHER = {575, 660};
}
