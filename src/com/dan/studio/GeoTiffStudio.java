package com.dan.studio;

import java.awt.event.MouseEvent;
import java.util.Locale;

import javax.swing.SwingUtilities;

/** Startet GeoTIFF Studio. Dateien aus dem Aufruf werden gleich geöffnet, Raster ebenso wie Projekte. */
public final class GeoTiffStudio {

    private GeoTiffStudio() { }

    public static void main(String[] args) {
        if (System.getProperty("awt.useSystemAAFontSettings") == null) {
            System.setProperty("awt.useSystemAAFontSettings", "on"); // glatte Schrift auch unter Linux; Windows hat eigene Vorgaben
        }
        Locale.setDefault(Locale.GERMANY); // die Oberfläche ist deutsch, also auch die Zahlen
        // Unter Linux kann sich Java aufhängen, wenn diese Klasse erst beim ersten Fenster geladen wird
        MouseEvent.getMouseModifiersText(0);
        SwingUtilities.invokeLater(() -> new StudioWindow(new Studio(new StudioSettings())).open(args));
    }
}
