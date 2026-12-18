package com.dan.raster;

/**
 * Feste Vorgaben für Werkzeuge ohne Fenster und für das mitgelieferte Raster.
 * <p>
 * Zugangsdaten für Oracle stehen hier nicht mehr: Verbindungen laufen über Profile in den Einstellungen, das Passwort
 * wird je Programmlauf erfragt (siehe {@code com.dan.georaster.Profile}).
 */
public final class TerrainDevConfig {

    /**
     * Mitgeliefertes Standard-Raster (SH_Topo_Slope) - Ressource neben dieser
     * Klasse, liegt also im Quellbaum und im JAR. Zugriff über {@link BundledRaster#asFile()}.
     */
    public static final String DEFAULT_TIFF_RESOURCE = "SH_Topo_Slope.tif";

    /** Standard-Palette für neue Dateien und für {@code TerrainRenderDemo}. */
    public static final String DEFAULT_PALETTE_NAME = "Elevation";

    /** Standard-Ausgabedatei für gerenderte PNGs, relativ zum Arbeitsverzeichnis (in NetBeans: Projektordner). */
    public static final String DEFAULT_OUTPUT_PNG = "terrain_render.png";

    private TerrainDevConfig() {
        // Konstanten-Klasse
    }
}
