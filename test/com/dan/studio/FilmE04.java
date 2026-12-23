package com.dan.studio;

import java.awt.Rectangle;
import java.io.File;
import java.util.List;

import javax.swing.JList;
import javax.swing.text.JTextComponent;

import com.dan.fslider.FSlider;

/** E04 „Ebenen und Projekt“: Kacheln, Farbskala, Deckkraft, Reihenfolge, Projekt speichern und öffnen. */
final class FilmE04 extends Regie {

    private FilmE04(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE04(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        for (File alt : new File(heim, "Karten").listFiles()) {
            alt.delete(); // im Dateifenster steht nur, was hierher gehört
        }
        List<File> kacheln = List.of(karte("Kachel_SO.tif"), karte("Kachel_SW.tif"), karte("Kachel_NO.tif"), karte("Kachel_NW.tif"));
        File gletscher = karte("Gletscher_2010.tif");
        bild("leer");

        // ---- Vier Kacheln
        edt(() -> window.open(kacheln));
        bewegung("oeffnen", this::fertig, 60);
        ruhig();
        parken();
        bild("kacheln");
        ort("karte", studio.map);
        Rectangle g = ort("gelaende", studio.canvas);
        ort("links", window.left);
        JList<?> liste = teil(window.layerPanel, "list");
        ort("liste", liste);
        ort("farbskala", window.display.colours);
        anklicken("getrennt", (java.awt.Component) teil(window.display, "common"));
        anklicken("gemeinsam", (java.awt.Component) teil(window.display, "common"));
        parken();
        bild("eins");

        // ---- Gletscher obenauf
        edt(() -> window.open(List.of(gletscher)));
        ruhe(400);
        ruhig();
        bild("gletscher");
        FSlider deckkraft = teil(window.layerSettings, "opacity");
        regler("durch", deckkraft, 100, 30, 1.8);
        regler("wieder", deckkraft, 30, 85, 1.2);
        parken();
        bild("gedeckt");

        // ---- Ausblenden und umordnen
        Rectangle zeile = holen(() -> liste.getCellBounds(0, 0));
        Rectangle haken = flaeche(liste, new Rectangle(zeile.x + 6, zeile.y + 14, 24, 24));
        anklicken("aus", haken);
        anklicken("an", haken);
        List<CommandButton> knoepfe = holen(() -> alle(window.layerPanel, CommandButton.class));
        anklicken("tiefer", knoepfe.get(2));
        anklicken("hoeher", knoepfe.get(1));

        // ---- Projekt
        drehe("drehen", g.width * 0.40, g.height * 0.60, 150, -30, 75, 15, 1.8);
        double[] t = {g.width * 0.55, g.height * 0.52};
        vergroessere("naeher", studio.canvas, t[0], t[1], -6, 1.6);
        parken();
        bild("blick");
        fenster("project.save");
        ort("speichern_feld", dialog());
        windowsWeg();
        for (JTextComponent f : holen(() -> alle(dialog(), JTextComponent.class))) {
            if (holen(f::getText).endsWith(".gtstudio")) {
                edt(() -> f.setText("Spitzbergen.gtstudio"));
            }
        }
        ruhe(300);
        bild("speichern");
        schliessen();
        File projekt = new File(heim, "Karten/Spitzbergen.gtstudio");
        edt(() -> studio.saveProject(projekt));
        ruhe(200);
        bild("gespeichert");
        edt(studio::newProject);
        ruhe(300);
        bild("geleert");
        edt(() -> window.open(List.of(projekt)));
        bewegung("zurueck", this::fertig, 60);
        ruhig();
        bild("da");
    }
}
