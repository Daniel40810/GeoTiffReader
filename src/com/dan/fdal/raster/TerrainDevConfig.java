package com.dan.fdal.raster;

import java.sql.DriverManager;

/**
 * Feste Entwicklungs-Konfiguration für lokale Testläufe (Phase 1-4).
 * <p>
 * Zweck: Keine wiederholte, fehleranfällige Argument-Eingabe pro Programmstart
 * mehr. Alle Demo-/Diagnose-Klassen (in {@code com.dan.fdal.raster} UND
 * {@code com.dan.f3dterrain}) greifen auf diese Konstanten als Default
 * zurück; wer explizit etwas anderes testen will, kann optional weiterhin
 * Kommandozeilen-Argumente übergeben (siehe jeweilige {@code main()}-Methode),
 * muss es aber nicht.
 * <p>
 * Bewusst in {@code com.dan.fdal.raster} statt in {@code com.dan.f3dterrain}
 * platziert, damit die Abhängigkeitsrichtung stimmt: die DAL-Schicht kennt
 * keine Rendering-Klassen, aber das Rendering-Modul darf die DAL-Schicht
 * referenzieren (und tut das für Datei-/DB-Zugriff ohnehin schon).
 * <p>
 * <b>Nicht für Produktion gedacht</b> - Zugangsdaten gehören dort in eine
 * gesicherte Konfiguration (z.B. externe .properties-Datei außerhalb des
 * Repos), nicht in Java-Konstanten. Für die lokale Phase-1-4-Entwicklung
 * mit deiner eigenen Oracle-Instanz ist das hier bewusst pragmatisch gehalten.
 */
public final class TerrainDevConfig {

    static {
        // Ohne Timeout kann DriverManager.getConnection(...) bei Netzwerk-/
        // Listener-Problemen sehr lange (praktisch unbegrenzt) blockieren,
        // ohne jemals eine Exception zu werfen - das sieht dann aus wie ein
        // eingefrorenes Programm ohne Fehlermeldung. setLoginTimeout() allein
        // greift beim Oracle-Thin-Treiber nicht zuverlässig bei TCP-Level-
        // Hängern (bekanntes Verhalten) - siehe openConnection() für den
        // zusätzlichen, treiberspezifischen Connect-Timeout.
        DriverManager.setLoginTimeout(10);
    }

    /**
     * Zentrale Connection-Factory mit explizitem, treiberspezifischem
     * Connect-Timeout (10s). Bitte anstelle von direktem
     * {@code DriverManager.getConnection(JDBC_URL, DB_USER, DB_PASSWORD)}
     * verwenden - sonst kann ein TCP-Level-Hänger (z.B. Listener down,
     * falscher Port, Firewall) das Programm scheinbar "einfrieren" lassen,
     * ohne dass jemals eine Exception ankommt.
     */
    public static java.sql.Connection openConnection() throws java.sql.SQLException {
        java.util.Properties props = new java.util.Properties();
        props.setProperty("user", DB_USER);
        props.setProperty("password", DB_PASSWORD);
        // Oracle-Thin-Treiber-spezifisches Property, in Millisekunden.
        props.setProperty("oracle.net.CONNECT_TIMEOUT", "10000");
        // CONNECT_TIMEOUT deckt nur den TCP-Connect ab. Steht der Listener,
        // ist die PDB (PDBORCL) aber nicht offen/gemountet oder antwortet
        // der Service nicht, haengt der Login-Roundtrip danach ohne jedes
        // Timeout - genau das "einfriert ohne Fehlermeldung"-Verhalten.
        // READ_TIMEOUT deckt diesen Teil zusaetzlich ab.
        props.setProperty("oracle.net.READ_TIMEOUT", "10000");
        return DriverManager.getConnection(JDBC_URL, props);
    }

    /** Lokale Oracle-Instanz - Service-Name PDBORCL (dein Standard-Setup). */
    public static final String JDBC_URL = "jdbc:oracle:thin:@localhost:1521/PDBORCL";
    public static final String DB_USER = "DB02";
    public static final String DB_PASSWORD = "db";

    /**
     * Mitgeliefertes Standard-Raster (SH_Topo_Slope) - Ressource neben dieser
     * Klasse, liegt also im Quellbaum und im JAR. Zugriff über {@link BundledRaster#asFile()}.
     */
    public static final String DEFAULT_TIFF_RESOURCE = "SH_Topo_Slope.tif";

    /** Bekannter Sentinel-Wert dieser Datei (siehe Phase 1 - kein GDAL_NODATA-Tag gesetzt). */
    public static final float DEFAULT_NODATA = -9999f;

    /** Standard-Palette aus COLOR_ADMIN für Terrain-Rendering-Tests. */
    public static final String DEFAULT_PALETTE_NAME = "Elevation";

    /** Standard-Ausgabedatei für gerenderte PNGs, relativ zum Arbeitsverzeichnis (in NetBeans: Projektordner). */
    public static final String DEFAULT_OUTPUT_PNG = "terrain_render.png";

    // ------------------------------------------------------------------
    // Phase 5 - Oracle GeoRaster
    // ------------------------------------------------------------------
    // Verifiziert gegen dein echtes Schema (DDL von dir bestätigt):
    //   GR_SIMPLE(RID NUMBER PK, RASTER SDO_GEORASTER)
    //   GR_SIMPLE_RDT(RASTERID, PYRAMIDLEVEL, ..., RASTERBLOCK BLOB)
    // GR_SIMPLE_RDT wird von SDO_GEOR.exportTo() intern über die
    // GeoRaster-Objektreferenz angesprochen - dafür ist kein direkter
    // Zugriff von unserer Seite nötig.

    /** Tabelle mit der SDO_GEORASTER-Spalte. */
    public static final String GEORASTER_TABLE = "GR_SIMPLE";

    /** Name der SDO_GEORASTER-Spalte in {@link #GEORASTER_TABLE}. */
    public static final String GEORASTER_COLUMN = "RASTER";

    /** Numerische ID-Spalte (Primärschlüssel), über die ein Raster gefunden wird. */
    public static final String GEORASTER_ID_COLUMN = "RID";

    /**
     * Name der Stored Procedure für den GeoRaster-TIFF-Export (Signatur:
     * {@code STS(p_rid IN INTEGER, p_tiff OUT BLOB)}). Ersetzt den früheren
     * anonymen PL/SQL-Block in {@link OracleRasterTerrainDAO} - siehe dort.
     */
    public static final String GEORASTER_EXPORT_PROC = "STS";

    /**
     * Name der Stored Procedure für den GeoRaster-TIFF-Import (Signatur:
     * {@code STS_IMPORT(p_tiff IN BLOB, p_rid OUT INTEGER)}) - Gegenstück zu
     * {@link #GEORASTER_EXPORT_PROC}, vergibt die RID serverseitig
     * (MAX(rid)+1) und liefert sie zurück. Siehe {@link OracleRasterTerrainDAO#importToOracle}.
     */
    public static final String GEORASTER_IMPORT_PROC = "STS_IMPORT";

    private TerrainDevConfig() {
        // Konstanten-Klasse
    }
}
