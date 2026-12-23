package com.dan.studio;

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.List;

import com.dan.fslider.FSlider;
import com.dan.layer.Exaggeration;
import com.dan.layer.Style;

/** E03 „Farben, Licht, Überhöhung“: Paletten, Klassen, Wertebereich, Schummerung, maßstäbliche Höhen. */
final class FilmE03 extends Regie {

    private FilmE03(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE03(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        File datei = karte("Spitzbergen_2009.tif");
        edt(() -> window.open(List.of(datei)));
        ruhe(300);
        ruhig();
        parken();
        bild("offen");
        ort("karte", studio.map);
        ort("gelaende", studio.canvas);
        ort("links", window.left);
        ort("rechts", window.right);

        // ---- Paletten
        waehle("palette", teil(window.layerSettings, "palette"), "Viridis (eingebaut)");
        parken();
        bild("palette_da");
        befehl("palette.next", "blatt_glut");
        for (String p : new String[] {"viridis", "meer", "atlas", "elevation"}) {
            befehl("palette.previous", "blatt_" + p);
        }

        // ---- Klassen
        waehle("klassen", teil(window.layerSettings, "mode"), Style.Mode.CLASSES);
        ort("einteilung", (Component) teil(window.layerSettings, "classesRow"));
        waehle("anzahl", teil(window.layerSettings, "division"), Style.Division.COUNT);
        FSlider klassen = teil(window.layerSettings, "classes");
        regler("weniger", klassen, klassen.getValue(), 4, 1.2);
        bild("vier");
        befehl("style.ramp");
        parken();
        bild("verlauf");

        // ---- Licht
        FSlider richtung = teil(window.display, "azimuth");
        FSlider hoehe = teil(window.display, "altitude");
        ort("licht", new Rectangle(flaeche(window.display.light, null)));
        regler("licht_links", richtung, 315, 90, 3.0);
        regler("licht_zurueck", richtung, 90, 315, 2.4);
        regler("licht_flach", hoehe, 45, 16, 1.8);
        bild("flach");
        regler("licht_hoch", hoehe, 16, 45, 1.0);

        // ---- Überhöhung
        parken();
        befehl("mode.terrain", "gross");
        Rectangle g = ort("gross_feld", studio.canvas);
        double x = g.width * 0.40;
        double y = g.height * 0.60;
        punkt("neig_von", studio.canvas, x, y);
        punkt("neig_bis", studio.canvas, x + 40, y - 62);
        zeiger(studio.canvas, x, y);
        maus(studio.canvas, MouseEvent.MOUSE_PRESSED, x, y, 1, 1);
        fahrt("neigen", 1.4, (a, b) -> {
            edt(() -> studio.canvas.rotate((float) (20 * (b - a)), (float) (31 * (b - a))));
            zeiger(studio.canvas, x + 40 * b, y - 62 * b);
        });
        maus(studio.canvas, MouseEvent.MOUSE_RELEASED, x + 40, y - 62, 1, 1);
        ruhig();
        bild("geneigt");
        FSlider hoch = teil(window.display, "slider");
        int jetzt = Exaggeration.toSlider(studio.stage.getExaggeration());
        System.out.println("Überhöhung " + studio.stage.getExaggeration() + " = Regler " + jetzt + " in " + hoch.getMinimum() + " bis " + hoch.getMaximum());
        ort("hoehen", new Rectangle(flaeche(window.display.heights, null)));
        regler("flacher", hoch, jetzt, 0, 2.6);
        bild("eins");
        anklicken("passend", (Component) teil(window.display, "suggest"));
        parken();
        bild("ende");
    }
}
