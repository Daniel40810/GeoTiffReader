package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Window;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import javax.swing.JPanel;
import javax.swing.SwingWorker;

import com.dan.fcombobox.FComboBox;
import com.dan.foptionpane.FOptionPane;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.raster.OracleRasterTerrainDAO;
import com.dan.raster.TerrainDevConfig;

/** GeoRaster aus Oracle laden und dort ablegen. */
final class OracleActions {

    private final Window owner;
    private final Studio studio;

    OracleActions(Window owner, Studio studio) {
        this.owner = owner;
        this.studio = studio;
    }

    private static OracleRasterTerrainDAO dao() {
        return new OracleRasterTerrainDAO(TerrainDevConfig::openConnection);
    }

    /** Erledigt eine Datenbankarbeit nebenbei und meldet, wenn sie scheitert. */
    private <T> void run(String what, Callable<T> work, Consumer<T> then) {
        studio.say(what + " …", Studio.Tone.INFO);
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.call();
            }

            @Override
            protected void done() {
                try {
                    then.accept(get());
                } catch (Exception ex) {
                    studio.say(what + " ging nicht: " + LayerLoader.reason(ex), Studio.Tone.ERROR);
                }
            }
        }.execute();
    }

    /** Lässt aus den vorhandenen GeoRastern wählen und öffnet eines als Ebene. */
    void load() {
        run("GeoRaster auflisten", () -> dao().listRasterIds(), (List<Long> ids) -> {
            if (ids.isEmpty()) {
                studio.say("Die Tabelle " + TerrainDevConfig.GEORASTER_TABLE + " enthält keine GeoRaster", Studio.Tone.INFO);
                return;
            }
            FComboBox choice = new FComboBox(ids.toArray());
            JPanel panel = new JPanel(new BorderLayout(0, 8));
            panel.setOpaque(false);
            panel.add(Dialogs.label("Nummer (" + TerrainDevConfig.GEORASTER_ID_COLUMN + ") in " + TerrainDevConfig.GEORASTER_TABLE, Look.text()), BorderLayout.NORTH);
            panel.add(choice, BorderLayout.CENTER);
            if (FOptionPane.showConfirmDialog(owner, panel, "Aus Oracle laden", FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION) {
                studio.openOracle(String.valueOf(choice.getSelectedItem()));
            }
        });
    }

    /** Legt die Datei der Ebene als neues GeoRaster ab. */
    void save(Layer layer) {
        run("„" + layer + "“ in Oracle speichern", () -> dao().importToOracle(layer.getFile()),
                id -> studio.say("„" + layer + "“ liegt in " + TerrainDevConfig.GEORASTER_TABLE + " unter der Nummer " + id, Studio.Tone.SUCCESS));
    }
}
