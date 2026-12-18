package com.dan.georaster;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.WktReader;

/** Koordinatensysteme in Oracle: SRID hin und her. Für die meisten Systeme ist die SRID die EPSG-Nummer. */
final class Srid {

    private Srid() { }

    /**
     * Das System zu einer SRID: aus dem eigenen Register, wenn es die Nummer kennt, sonst aus dem Text, den Oracle in
     * {@code MDSYS.CS_SRS} dazu führt; {@code null}, wenn beides nicht weiterhilft.
     */
    static Crs crs(Connection con, int srid) throws SQLException {
        if (srid <= 0) {
            return null;
        }
        if (srid == 8307) {
            return CrsRegistry.wgs84(); // Oracles alte Nummer für Länge und Breite in WGS 84
        }
        Crs c = CrsRegistry.find(srid);
        if (c != null) {
            return c;
        }
        try (PreparedStatement ps = con.prepareStatement("SELECT wktext FROM mdsys.cs_srs WHERE srid = ?")) {
            ps.setInt(1, srid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getString(1) != null) {
                    try {
                        return WktReader.read(rs.getString(1));
                    } catch (RuntimeException ex) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    /** Die SRID, unter der Oracle ein System führt, oder 0, wenn es keine EPSG-Nummer hat oder Oracle sie nicht kennt. */
    static int of(Connection con, Crs crs) throws SQLException {
        if (crs == null || crs.getCode() <= 0) {
            return 0;
        }
        try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM mdsys.cs_srs WHERE srid = ?")) {
            ps.setInt(1, crs.getCode());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0 ? crs.getCode() : 0;
            }
        }
    }
}
