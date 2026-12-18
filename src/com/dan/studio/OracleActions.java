package com.dan.studio;

import java.awt.Window;

import com.dan.layer.Layer;

/** Die Befehle unter Datei › Oracle: Verbindungen, GeoRaster laden, Ebene als GeoRaster speichern. */
final class OracleActions {

    private final Window owner;
    private final Studio studio;

    OracleActions(Window owner, Studio studio) {
        this.owner = owner;
        this.studio = studio;
    }

    ConnectionDialog connections() {
        return ConnectionDialog.show(owner, studio, studio.oracle);
    }

    GeoRasterOpenDialog load() {
        return GeoRasterOpenDialog.show(owner, studio, studio.oracle);
    }

    GeoRasterSaveDialog save(Layer layer) {
        return GeoRasterSaveDialog.show(owner, studio, studio.oracle, layer);
    }
}
