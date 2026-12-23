package com.dan.studio;

import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.util.List;

import javax.swing.JComboBox;
import javax.swing.text.JTextComponent;

import com.dan.fbutton.FButton;

/** E07 „Export“: GeoTIFF und COG, Bild mit World-Datei, Kartenblatt, GeoJSON. */
final class FilmE07 extends Regie {

    private FilmE07(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE07(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        for (File alt : new File(heim, "Karten").listFiles()) {
            alt.delete(); // im Dateifenster steht nur, was hierher gehört
        }
        File datei = karte("Spitzbergen_2009.tif");
        edt(() -> window.open(List.of(datei)));
        ruhe(300);
        ruhig();
        parken();
        bild("offen");
        ort("karte", studio.map);
        ort("gelaende", studio.canvas);
        ort("status", window.getStatus());

        // ---- GeoTIFF
        fenster("export.geotiff");
        ruhe(900);
        ort("tif_feld", dialog());
        List<JComboBox> listen = holen(() -> alle((Container) dialog(), JComboBox.class));
        edt(() -> listen.get(0).setSelectedItem(GeoTiffDialog.Format.GEOTIFF));
        ziel("Spitzbergen_2009_neu.tif");
        bild("tif");
        waehle("cog", listen.get(0), GeoTiffDialog.Format.COG);
        ausgeben("tif", "Spitzbergen_2009_neu.tif");

        // ---- Karte als Bild
        befehl("mode.map");
        rad(studio.map, studio.map.getWidth() / 2.0, studio.map.getHeight() / 2.0, -1.5); // die Karte füllt das Blatt
        ruhig();
        bild("nur_karte");
        ort("grosse_karte", studio.map);
        fenster("export.image");
        ruhe(600);
        ziel("Spitzbergen_2009.png");
        ort("png_feld", dialog());
        bild("png");
        ausgeben("png", "Spitzbergen_2009.png");

        // ---- Kartenblatt
        befehl("analysis.contours", "linien");
        fenster("export.sheet");
        ruhe(1200);
        for (JTextComponent t : holen(() -> alle((Container) dialog(), JTextComponent.class))) {
            if (holen(t::getText).startsWith("Höhenlinien")) {
                edt(() -> t.setText("Spitzbergen 2009"));
            }
        }
        ziel("Spitzbergen_2009.pdf");
        ruhe(2500);
        ort("blatt_feld", dialog());
        bild("blatt");
        com.dan.fcheckbox.FCheckBox gitter = holen(() -> alle((Container) dialog(), com.dan.fcheckbox.FCheckBox.class).get(0));
        anklicken("gitter_klick", gitter);
        ruhe(2500);
        parken();
        bild("gitter");
        ausgeben("pdf", "Spitzbergen_2009.pdf");

        // ---- Höhenlinien und Messung als GeoJSON
        fenster("export.contours");
        ruhe(600);
        ziel("Hoehenlinien_50_m.geojson");
        ort("json_feld", dialog());
        bild("json");
        ausgeben("json", "Hoehenlinien_50_m.geojson");
        double w = studio.map.getWidth();
        double h = studio.map.getHeight();
        double[][] weg = {{w * 0.30, h * 0.62}, {w * 0.52, h * 0.44}, {w * 0.70, h * 0.52}};
        befehl("measure.line");
        for (double[] p : weg) {
            zeiger(studio.map, p[0], p[1]);
            druecke();
        }
        befehl("measure.finish");
        parken();
        ruhe(300);
        bild("gemessen");
        fenster("export.measure");
        windowsWeg();
        for (JTextComponent t : holen(() -> alle((Container) dialog(), JTextComponent.class))) {
            if (holen(t::getText).endsWith(".geojson")) {
                edt(() -> t.setText("Messung.geojson"));
            }
        }
        ruhe(300);
        ort("messung_feld", dialog());
        ort("messung_knopf", knopf("Speichern"));
        bild("messung");
        schliessen();
        bild("ende");
    }

    /** Schreibt die Datei wirklich: NAME_knopf ist die Stelle des Knopfes, NAME_fertig das Bild danach. */
    private void ausgeben(String name, String datei) throws Exception {
        parken();
        Component los = knopf("Exportieren");
        ort(name + "_knopf", los);
        File f = new File(heim, "Karten/" + datei);
        setzeZiel(f.getPath());
        edt(((FButton) los)::doClick);
        for (int i = 0; i < 600 && holen(() -> dialog() != null); i++) {
            Thread.sleep(100);
        }
        ruhe(300);
        ruhig();
        System.out.println(name + ": " + f.length() + " Bytes");
        bild(name + "_fertig");
    }
}
