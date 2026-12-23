package com.dan.studio;

import java.awt.Component;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.File;
import java.util.List;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.text.JTextComponent;

import com.dan.fslider.FSlider;
import com.dan.layer.Style;
import com.dan.raster.Analysis;

/** E05 „Auswertung“: Hangneigung und ihr Maß, die anderen Auswertungen, Höhenlinien, Statistik. */
final class FilmE05 extends Regie {

    private FilmE05(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE05(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        File datei = karte("Spitzbergen_2009.tif");
        edt(() -> window.open(List.of(datei)));
        ruhe(300);
        ruhig();
        parken();
        bild("offen");
        Rectangle k = ort("karte", studio.map);
        Rectangle g = ort("gelaende", studio.canvas);
        ort("links", window.left);

        // ---- Hangneigung über die Werkzeugleiste
        anklicken("neigung", werkzeug("analysis.slope"));
        parken();
        bild("hang");
        drehe("drehen", g.width * 0.36, g.height * 0.60, 150, -30, 75, 14, 2.4);
        parken();
        bild("gedreht");
        waehle("prozent", teil(window.layerSettings, "variant"), Analysis.Variant.PERCENT);
        ort("legende", new Rectangle(k.x + 8, k.y + 8, 200, 60));

        // ---- Die anderen, über das Menü
        befehl("layer.remove");
        bild("blank");
        JMenu menue = holen(() -> alle(window.frame.getRootPane(), JMenu.class).stream().filter(m -> m.getText().equals("Auswertung")).findFirst().orElseThrow());
        anklicken("menue", menue);
        JMenuItem richtung = holen(() -> menue.getItem(1));
        anklicken("richtung_klick", richtung);
        parken();
        bild("richtung");
        for (String art : new String[] {"hillshade", "roughness", "position", "curvature"}) {
            edt(() -> studio.layers.remove(studio.layers.getActive()));
            befehl("analysis." + art, art);
        }
        befehl("layer.remove");

        // ---- Höhenlinien
        befehl("analysis.contours", "linien");
        double[] m = aufDerKarte(473, 287);
        vergroessere("naeher", studio.map, m[0], m[1], -11, 3.2);
        parken();
        bild("nah");
        ort("linienfelder", (Component) teil(window.layerSettings, "linesRow"));
        JTextComponent abstand = teil(window.layerSettings, "interval");
        ort("abstand", abstand);
        tippe("getippt", abstand, "100");
        befehl("lines.auto");
        edt(() -> studio.loader.setStyle(studio.layers.getActive(), studio.layers.getActive().getStyle().withLines(studio.layers.getActive().getStyle()
                .lines().withInterval(100))));
        ruhig();
        bild("weiter");
        waehle("farbe", teil(window.layerSettings, "ink"), Style.Ink.WHITE);
        FSlider staerke = teil(window.layerSettings, "width");
        regler("strich", staerke, staerke.getValue(), 22, 1.0);
        parken();
        bild("kraeftig");
        befehl("view.fit");

        // ---- Statistik
        befehl("layer.remove");
        fenster("analysis.statistics");
        ruhe(900);
        Window fenster = dialog();
        ort("statistik_feld", fenster);
        bild("statistik");
        HistogramView balken = holen(() -> alle(fenster, HistogramView.class).get(0));
        Rectangle b = ort("balken", balken);
        punkt("zeig_von", balken, b.width * 0.16, b.height * 0.62);
        punkt("zeig_bis", balken, b.width * 0.74, b.height * 0.62);
        fahrt("zeigen", 2.6, (x, y) -> zeiger(balken, b.width * (0.16 + 0.58 * y), b.height * 0.62));
        anklicken("kopieren", knopf("Kopieren"));
        schliessen();
        parken();
        bild("ende");
    }
}
