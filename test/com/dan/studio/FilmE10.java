package com.dan.studio;

import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.File;
import java.sql.Connection;
import java.util.List;

import javax.swing.JList;
import javax.swing.text.JTextComponent;

import com.dan.fbutton.FButton;
import com.dan.flabel.FLabel;
import com.dan.georaster.GeoRasterWriter;
import com.dan.georaster.Profile;
import com.dan.layer.Layer;
import com.dan.raster.RasterExport;

/** E10 „Oracle GeoRaster“: Verbindung prüfen, laden, auswerten, speichern; mit der nachgestellten Datenbank aus {@link FilmDatenbank}. */
final class FilmE10 extends Regie {

    private FilmE10(File ziel, File heim) {
        super(ziel, heim);
    }

    public static void main(String[] args) throws Exception {
        start(() -> new FilmE10(ordner("film.ziel"), ordner("film.heim")));
    }

    @Override
    void drehen() throws Exception {
        FilmDatenbank.anmelden(250);
        for (String name : new String[] {"Everest_Landsat.tif", "Spitzbergen_1990.tif", "Spitzbergen_2009.tif"}) {
            File f = karte(name);
            edt(() -> window.open(List.of(f)));
            ruhe(300);
            ruhig();
            ablegen(holen(studio.layers::getActive));
            befehl("layer.remove");
        }
        Profile p = holen(studio.oracle::active);
        studio.oracle.forget(p.name());
        edt(studio::newProject);
        edt(() -> window.getStatus().setMessage("", Studio.Tone.INFO));
        ruhe(300);
        parken();
        bild("leer");
        ort("karte", studio.map);
        Rectangle g = ort("gelaende", studio.canvas);
        ort("status", window.getStatus());

        // ---- Verbinden
        fenster("oracle.connections");
        Window profil = dialog();
        edt(() -> { // größer gezogen, damit die ganze Antwort der Datenbank Platz hat
            java.awt.Point o = window.frame.getLocationOnScreen();
            profil.setBounds(o.x + 310, o.y + 130, 916, 600);
            profil.validate();
        });
        ruhe(400);
        ort("profil_feld", profil);
        bild("profil");
        ort("profil_angaben", profil);
        Component pruefen = knopf("Verbindung prüfen");
        ort("pruefen", pruefen);
        edt(((FButton) pruefen)::doClick);
        Window passwort = naechstes(profil);
        ort("passwort_feld", passwort);
        bild("passwort");
        JTextComponent geheim = holen(() -> alle((Container) passwort, JTextComponent.class)).get(0);
        ort("geheim", geheim);
        tippe("punkte", geheim, "geheim12");
        Component verbinden = knopf("Verbinden");
        ort("verbinden", verbinden);
        edt(((FButton) verbinden)::doClick);
        naechstes(passwort);
        bis(() -> alle((Container) profil, FLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().startsWith("Verbunden")));
        FLabel stand = holen(() -> alle((Container) profil, FLabel.class).stream().filter(l -> l.getText() != null && l.getText().startsWith("Verbunden")).findFirst().orElseThrow());
        ort("verbunden_text", stand);
        parken();
        bild("verbunden");
        System.out.println(holen(stand::getText));
        schliessen();

        // ---- Laden
        fenster("oracle.load");
        JList<?> liste = holen(() -> alle((Container) dialog(), JList.class).stream().filter(l -> l.isShowing()).findFirst().orElseThrow());
        bis(() -> liste.getModel().getSize() == 3);
        ort("laden_feld", dialog());
        ort("liste", liste);
        bild("liste");
        anklicken("eintrag", flaeche(liste, holen(() -> liste.getCellBounds(2, 2))));
        Component oeffnen = knopf("Öffnen");
        ort("oeffnen", oeffnen);
        edt(((FButton) oeffnen)::doClick);
        ruhe(600);
        ruhig();
        parken();
        bild("geladen");
        drehe("drehen", g.width * 0.36, g.height * 0.60, 150, -30, 75, 14, 2.2);
        parken();
        bild("gedreht");
        befehl("analysis.slope", "hang");

        // ---- Speichern
        fenster("oracle.save");
        ruhe(700);
        ort("speichern_feld", dialog());
        for (JTextComponent t : holen(() -> alle((Container) dialog(), JTextComponent.class))) {
            if (holen(t::getText).startsWith("Hangneigung")) {
                edt(() -> t.setText("Hangneigung_2009"));
            }
        }
        ruhe(300);
        bild("speichern");
        Component sichern = knopf("Speichern");
        ort("sichern", sichern);
        edt(((FButton) sichern)::doClick);
        bis(() -> dialog() == null);
        ruhig();
        parken();
        bild("gespeichert");
        fenster("oracle.load");
        JList<?> neu = holen(() -> alle((Container) dialog(), JList.class).stream().filter(l -> l.isShowing()).findFirst().orElseThrow());
        bis(() -> neu.getModel().getSize() == 4);
        edt(() -> neu.setSelectedIndex(3));
        ruhe(300);
        ort("neu", flaeche(neu, holen(() -> neu.getCellBounds(3, 3))));
        bild("liste_neu");
        schliessen();
        bild("ende");
    }

    /** Legt eine Ebene vor dem ersten Bild in die Datenbank, mit dem Schreiber des Programms. */
    private void ablegen(Layer l) throws Exception {
        Profile p = studio.oracle.active();
        studio.oracle.remember(p.name(), new char[] {'x'});
        try (RasterExport e = GeoTiffDialog.content(studio, l); Connection con = studio.oracle.connect(p.name())) {
            GeoRasterWriter w = new GeoRasterWriter(e.writer());
            w.write(con, p.name(), new GeoRasterWriter.Settings(GeoRasterWriter.TABLE, l.getName(), l.getSource().title(), GeoRasterWriter.Compression.NONE, 512, true),
                    () -> false, x -> { });
            System.out.println("Abgelegt: " + l.getName() + " " + w.getWarnings());
        }
    }
}
