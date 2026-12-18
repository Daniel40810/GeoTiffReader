package com.dan.georaster;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/**
 * Ein Verbindungsprofil: wohin und als wer. Das Passwort gehört nicht dazu; es wird je Programmlauf erfragt und nie
 * gespeichert.
 */
public record Profile(String name, String host, int port, String service, String user) {

    /** Wie lange höchstens auf den Aufbau und auf jede Antwort gewartet wird. */
    private static final int TIMEOUT_MS = 10_000;

    /** So lange darf eine einzelne Antwort nach dem Anmelden höchstens dauern. */
    private static final int WORK_TIMEOUT_MS = 30 * 60_000;

    public Profile {
        name = name == null ? "" : name.strip();
        host = host == null || host.isBlank() ? "localhost" : host.strip();
        service = service == null ? "" : service.strip();
        user = user == null ? "" : user.strip();
        if (port <= 0 || port > 65535) {
            throw new IllegalArgumentException("Der Port liegt zwischen 1 und 65535");
        }
    }

    /** Das Profil der lokalen Entwicklung: PDBORCL auf diesem Rechner. */
    public static Profile local(String user) {
        return new Profile(user + "@PDBORCL", "localhost", 1521, "PDBORCL", user);
    }

    public String url() {
        return "jdbc:oracle:thin:@//" + host + ":" + port + "/" + service;
    }

    /** Etwa „DB02 auf localhost:1521/PDBORCL“. */
    public String describe() {
        return user + " auf " + host + ":" + port + "/" + service;
    }

    /**
     * Baut eine Verbindung auf. Ohne Zeitgrenzen hinge der Thin-Treiber bei einem stummen Listener oder einer
     * geschlossenen PDB unbegrenzt.
     *
     * @throws SQLException mit Oracles Grund
     */
    public Connection connect(char[] password) throws SQLException {
        Properties p = new Properties();
        p.setProperty("user", user);
        p.setProperty("password", new String(password));
        p.setProperty("oracle.net.CONNECT_TIMEOUT", Integer.toString(TIMEOUT_MS));
        // Auch das Anmelden bekommt eine Grenze: Ist die PDB nicht offen, käme sonst nie eine Antwort
        p.setProperty("oracle.net.READ_TIMEOUT", Integer.toString(TIMEOUT_MS));
        // Blöcke bis 4 MB kommen mit ihrer Zeile, ohne eigenen Weg zur Datenbank
        p.setProperty("oracle.jdbc.defaultLobPrefetchSize", Integer.toString(4 << 20));
        DriverManager.setLoginTimeout(TIMEOUT_MS / 1000);
        Connection c = DriverManager.getConnection(url(), p);
        try {
            // Danach darf eine Antwort dauern: Pyramiden großer Raster rechnet Oracle minutenlang
            c.setNetworkTimeout(Runnable::run, WORK_TIMEOUT_MS);
        } catch (SQLException | RuntimeException ex) {
            c.close();
            throw ex;
        }
        return c;
    }
}
