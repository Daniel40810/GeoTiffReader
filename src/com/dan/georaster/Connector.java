package com.dan.georaster;

import java.sql.Connection;
import java.sql.SQLException;

/** Gibt Verbindungen zu Oracle heraus; das Programm fragt dafür vielleicht nach dem Passwort. */
public interface Connector {

    /**
     * Eine neue Verbindung, die der Aufrufer schließt.
     *
     * @param profile Name des Profils; leer = das aktive
     * @throws SQLException wenn sie sich nicht aufbauen lässt oder niemand das Passwort nennt
     */
    Connection connect(String profile) throws SQLException;

    /** Eine Verbindung mit dem aktiven Profil, aber nur, wenn das ohne Rückfrage geht; sonst {@code null}. */
    Connection connectQuietly() throws SQLException;

    /** Ohne Oracle: Jeder Versuch scheitert mit einer klaren Meldung. */
    Connector NONE = new Connector() {
        @Override
        public Connection connect(String profile) throws SQLException {
            throw new SQLException("Keine Verbindung zu Oracle eingerichtet");
        }

        @Override
        public Connection connectQuietly() {
            return null;
        }
    };
}
