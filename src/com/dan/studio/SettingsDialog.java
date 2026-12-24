package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.io.File;
import java.util.List;

import javax.swing.JPanel;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;
import com.dan.steuerhaus.thema.Thema;

/** Fenster „Einstellungen“; „Übernehmen“ wirkt sofort, ohne Neustart. */
final class SettingsDialog {

    private SettingsDialog() { }

    /**
     * @param palettes alle bekannten Paletten
     * @param changed  läuft nach dem Übernehmen
     */
    static void show(Window owner, StudioSettings settings, List<String> palettes, Runnable changed) {
        FDialog d = Dialogs.window(owner, "Einstellungen", 640, 430, true);
        FComboBox start = combo((Object[]) StudioSettings.Start.values());
        start.setSelectedItem(settings.getStart());
        FComboBox theme = combo((Object[]) Thema.values());
        theme.setSelectedItem(Thema.aktuell());
        FComboBox coordinates = combo((Object[]) StudioSettings.Coordinates.values());
        coordinates.setSelectedItem(settings.getCoordinates());
        FComboBox palette = combo(palettes.toArray());
        if (!palettes.contains(settings.getPalette())) {
            palette.addItem(settings.getPalette());
        }
        palette.setSelectedItem(settings.getPalette());
        FTextfield gdal = new FTextfield(settings.getGdalFolder());
        gdal.setPreferredSize(new Dimension(200, 40));
        gdal.setToolTipText("Ordner mit gdal_translate; leer lassen, um GDAL und QGIS selbst zu suchen");
        FButton choose = Dialogs.button("…", () -> {
            File now = new File(gdal.getText().strip());
            File f = Dialogs.directory(d, "Ordner mit gdal_translate", now.isDirectory() ? now : null);
            if (f != null) {
                gdal.setText(f.getPath());
            }
        });
        JPanel folder = new JPanel(new BorderLayout(8, 0));
        folder.setOpaque(false);
        folder.add(gdal, BorderLayout.CENTER);
        folder.add(choose, BorderLayout.EAST);

        JPanel grid = Dialogs.grid();
        Dialogs.row(grid, 0, name("Beim Start"), start);
        Dialogs.row(grid, 1, name("Aussehen"), theme);
        Dialogs.row(grid, 2, name("Koordinate unten"), coordinates);
        Dialogs.row(grid, 3, name("Palette für Neues"), palette);
        Dialogs.row(grid, 4, name("GDAL-Ordner"), folder);
        FLabel where = Dialogs.label("Gespeichert in " + settings.getFolder(), Look.quiet());
        JPanel north = new JPanel(new BorderLayout(0, 12));
        north.setOpaque(false);
        north.add(grid, BorderLayout.NORTH);
        north.add(where, BorderLayout.SOUTH);

        FButton apply = Dialogs.button("Übernehmen", () -> {
            settings.setStart((StudioSettings.Start) start.getSelectedItem());
            settings.setCoordinates((StudioSettings.Coordinates) coordinates.getSelectedItem());
            settings.setPalette(String.valueOf(palette.getSelectedItem()));
            settings.setGdalFolder(gdal.getText());
            settings.raw().setze("thema", ((Thema) theme.getSelectedItem()).schluessel());
            settings.save();
            d.dispose();
            changed.run();
        });
        d.getComponentPane().add(north, BorderLayout.NORTH);
        d.getComponentPane().add(Dialogs.buttons(apply, Dialogs.button("Abbrechen", d::dispose)), BorderLayout.SOUTH);
        Dialogs.show(d);
    }

    private static FLabel name(String text) {
        return Dialogs.label(text, Look.quiet());
    }

    private static FComboBox combo(Object... items) {
        return new FComboBox(items);
    }
}
