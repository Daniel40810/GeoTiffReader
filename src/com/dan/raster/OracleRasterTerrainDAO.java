package com.dan.raster;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;

/**
 * {@link RasterTerrainDAO}-Implementierung für Oracle GeoRaster (Phase 5).
 * <p>
 * <b>Strategie:</b> Statt GeoRaster-Zelldaten selbst zu parsen (riskant ohne
 * Zugriff auf eine echte Instanz zum Verifizieren - siehe die drei
 * Fehlversuche bei der reinen TIFF-Diagnose in Phase 1), ruft diese Klasse
 * die Stored Procedure {@link TerrainDevConfig#GEORASTER_EXPORT_PROC}
 * ({@code STS(p_rid IN INTEGER, p_tiff OUT BLOB)}) auf, die serverseitig
 * über {@code SDO_GEOR.exportTo(...)} nach TIFF exportiert. Das Ergebnis-BLOB
 * wird in eine temporäre Datei geschrieben und wie jede andere Datei über
 * {@link RasterLoader} gelesen - dadurch wird keine neue,
 * ungetestete Parsing-Logik für GeoRaster-Rohdaten gebraucht.
 * <p>
 * <b>Voraussetzung:</b> Die Prozedur muss in der DB als
 * {@code CREATE OR REPLACE PROCEDURE STS(p_rid IN INTEGER, p_tiff OUT BLOB)}
 * angelegt sein (OUT-Parameter für den TIFF-BLOB - eine reine IN-Variante,
 * die den Blob nur intern erzeugt und wieder freigibt, kann von hier aus
 * nicht gelesen werden). Committen nicht vergessen bzw. die Prozedur sollte
 * selbst committen, sonst bleibt die Zeile per {@code FOR UPDATE} gesperrt
 * und der nächste Aufruf (Java oder ein offen gebliebenes SQL-Worksheet)
 * hängt ohne Fehlermeldung an derselben RID.
 * <p>
 * <b>Schema</b> (verifiziert gegen dein echtes DDL):
 * Tabelle {@link TerrainDevConfig#GEORASTER_TABLE} ({@code GR_SIMPLE}) mit
 * einer {@code SDO_GEORASTER}-Spalte ({@link TerrainDevConfig#GEORASTER_COLUMN})
 * und numerischer ID-Spalte {@link TerrainDevConfig#GEORASTER_ID_COLUMN}
 * ({@code RID NUMBER}, Primärschlüssel). Die zugehörige Blockdaten-Tabelle
 * {@code GR_SIMPLE_RDT} wird von {@code SDO_GEOR.exportTo} intern über die
 * GeoRaster-Objektreferenz angesprochen - kein direkter Zugriff nötig.
 */
public class OracleRasterTerrainDAO implements RasterTerrainDAO {

    private final ConnectionProviderForRaster connectionProvider;
    private final FileRasterTerrainDAO fileDelegate = new FileRasterTerrainDAO();

    public OracleRasterTerrainDAO(ConnectionProviderForRaster connectionProvider) {
        if (connectionProvider == null) {
            throw new IllegalArgumentException("connectionProvider darf nicht null sein");
        }
        this.connectionProvider = connectionProvider;
    }

    @Override
    public Raster loadFromFile(File file, int band) throws RasterTerrainException {
        return fileDelegate.loadFromFile(file, band);
    }

    @Override
    public Raster loadFromOracle(String rasterId) throws RasterTerrainException {
        if (rasterId == null || rasterId.trim().isEmpty()) {
            throw new RasterTerrainException("rasterId darf nicht leer sein");
        }

        long rid;
        try {
            rid = Long.parseLong(rasterId.trim());
        } catch (NumberFormatException e) {
            throw new RasterTerrainException(
                    "rasterId muss numerisch sein (Spalte " + TerrainDevConfig.GEORASTER_ID_COLUMN
                            + " ist NUMBER) - erhalten: '" + rasterId + "'");
        }

        File tempFile = null;
        try {
            tempFile = File.createTempFile("georaster_export_", ".tif");

            String call = "{call " + TerrainDevConfig.GEORASTER_EXPORT_PROC + "(?, ?)}";

            try (Connection conn = connectionProvider.getConnection();
                 CallableStatement cs = conn.prepareCall(call)) {

                cs.setLong(1, rid);
                cs.registerOutParameter(2, Types.BLOB);
                // Ohne Timeout blockiert "SELECT ... FOR UPDATE" (in der
                // Prozedur) unbegrenzt, falls eine andere Session (z.B. ein
                // offen gebliebenes SQL Developer/SQL*Plus-Worksheet mit
                // derselben RID und nicht committeter Transaktion) die Zeile
                // bereits gesperrt hält - wieder das "friert ein, ohne
                // Fehler"-Muster.
                cs.setQueryTimeout(15);
                cs.execute();

                java.sql.Blob blob = cs.getBlob(2);
                if (blob == null) {
                    throw new RasterTerrainException(
                            TerrainDevConfig.GEORASTER_EXPORT_PROC + " lieferte kein BLOB zurück für RID=" + rid);
                }

                writeBlobToFile(blob, tempFile);
                blob.free();
            }

            Raster raster = RasterLoader.load(tempFile.toPath(), 0);
            if (!raster.isComplete()) {
                File source = tempFile; // wird weiter gelesen und erst mit dem Raster gelöscht
                source.deleteOnExit(); // falls das Programm vorher endet
                raster.onClose(() -> discard(source));
                tempFile = null;
            }
            return raster;

        } catch (SQLException e) {
            throw new RasterTerrainException(
                    "Oracle GeoRaster-Export fehlgeschlagen für RID=" + rid + ". " +
                    "Bitte prüfen, ob " + TerrainDevConfig.GEORASTER_EXPORT_PROC
                    + "(p_rid IN INTEGER, p_tiff OUT BLOB) in der DB existiert und committet.", e);
        } catch (IOException e) {
            throw new RasterTerrainException("Temp-Datei für GeoRaster-Export fehlgeschlagen", e);
        } finally {
            if (tempFile != null) {
                discard(tempFile);
            }
        }
    }

    private static void discard(File f) {
        if (f.exists() && !f.delete()) {
            f.deleteOnExit(); // spätestens beim Beenden des Programms
        }
    }

    /**
     * Lädt eine lokale TIFF-Datei als neues GeoRaster nach Oracle hoch
     * (Gegenstück zu {@link #loadFromOracle(String)}). Die RID wird
     * serverseitig von {@link TerrainDevConfig#GEORASTER_IMPORT_PROC}
     * vergeben (aktuell {@code MAX(rid)+1} - siehe Prozedur-Kommentar; für
     * Mehrbenutzerbetrieb wäre eine Oracle-SEQUENCE die robustere Wahl,
     * für den lokalen Einzelnutzer-Dev-Fall reicht das).
     * <p>
     * Die Datei wird als Stream übertragen (kein vollständiges Einlesen in
     * ein {@code byte[]}), damit auch größere TIFFs ohne unnötigen
     * Speicher-Overhead hochgeladen werden können.
     *
     * @param tiffFile lokale, bereits über {@code FFileChooser} geladene TIFF-Datei
     * @return die vom Server vergebene RID
     */
    public long importToOracle(File tiffFile) throws RasterTerrainException {
        if (tiffFile == null || !tiffFile.isFile()) {
            throw new RasterTerrainException("tiffFile existiert nicht: " + tiffFile);
        }

        String call = "{call " + TerrainDevConfig.GEORASTER_IMPORT_PROC + "(?, ?)}";

        try (Connection conn = connectionProvider.getConnection();
             CallableStatement cs = conn.prepareCall(call);
             InputStream in = new java.io.FileInputStream(tiffFile)) {

            cs.setBinaryStream(1, in, tiffFile.length());
            cs.registerOutParameter(2, Types.INTEGER);
            cs.setQueryTimeout(30); // Import braucht i.d.R. länger als der reine Export
            cs.execute();

            return cs.getLong(2);

        } catch (SQLException e) {
            throw new RasterTerrainException(
                    "Oracle GeoRaster-Import fehlgeschlagen für Datei " + tiffFile.getName() + ". "
                    + "Bitte prüfen, ob " + TerrainDevConfig.GEORASTER_IMPORT_PROC
                    + "(p_tiff IN BLOB, p_rid OUT INTEGER) in der DB existiert und committet.", e);
        } catch (IOException e) {
            throw new RasterTerrainException("Datei konnte nicht gelesen werden: " + tiffFile, e);
        }
    }

    /**
     * Liest alle verfügbaren RIDs aus {@link TerrainDevConfig#GEORASTER_TABLE},
     * aufsteigend sortiert - Basis für den RID-Auswahldialog (FComboBox statt
     * Freitext-Eingabe, siehe {@code TerrainStudioController#promptAndOpenFromOracle}).
     *
     * @return alle RIDs (nie {@code null}, ggf. leer)
     */
    public java.util.List<Long> listRasterIds() throws RasterTerrainException {
        String sql = "SELECT " + TerrainDevConfig.GEORASTER_ID_COLUMN
                + " FROM " + TerrainDevConfig.GEORASTER_TABLE
                + " ORDER BY " + TerrainDevConfig.GEORASTER_ID_COLUMN;
        java.util.List<Long> ids = new java.util.ArrayList<>();
        try (Connection conn = connectionProvider.getConnection();
             java.sql.PreparedStatement ps = conn.prepareStatement(sql);
             java.sql.ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ids.add(rs.getLong(1));
            }
        } catch (SQLException e) {
            throw new RasterTerrainException(
                    "RID-Liste konnte nicht aus " + TerrainDevConfig.GEORASTER_TABLE + " gelesen werden", e);
        }
        return ids;
    }

    private static void writeBlobToFile(java.sql.Blob blob, File targetFile) throws SQLException, IOException {
        try (InputStream in = blob.getBinaryStream();
             OutputStream out = new FileOutputStream(targetFile)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
    }

    /**
     * Eigenes Provider-Interface (statt {@code com.dan.fdal.color.ConnectionProvider})
     * damit {@code fdal.raster} nicht von {@code fdal.color} abhängen muss -
     * dieselbe funktionale Signatur, nur schichtsauber getrennt.
     */
    @FunctionalInterface
    public interface ConnectionProviderForRaster {
        Connection getConnection() throws SQLException;
    }
}
