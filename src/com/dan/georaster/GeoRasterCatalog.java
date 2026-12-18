package com.dan.georaster;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.dan.geotiff.GeoTiffException;

/** Alle GeoRaster, die der angemeldete Benutzer lesen darf, mit dem Wichtigsten aus ihren Metadaten. */
public final class GeoRasterCatalog {

    /**
     * Ein Eintrag der Liste.
     *
     * @param label  was in der Liste steht: der gespeicherte Name oder der Primärschlüssel, sonst die Raster-ID
     * @param info   die Metadaten, oder {@code null}, wenn sie sich nicht lesen ließen
     * @param problem warum das Raster sich nicht öffnen lässt, oder leer
     */
    public record Entry(GeoRasterKey key, String label, GeoRasterInfo info, String problem) {

        /** Etwa „1.116 × 960 · 1 Band · 32BIT_REAL · SRID 3824 · 4 Pyramidenstufen“. */
        public String describe() {
            if (info == null) {
                return problem;
            }
            String s = String.format(Locale.GERMANY, "%,d × %,d · %s · %s", info.getColumns(), info.getRows(),
                    info.getBands() == 1 ? "1 Band" : info.getBands() + " Bänder", info.getDepth().text());
            s += info.getSrid() > 0 ? " · SRID " + info.getSrid() : " · ohne Lage";
            s += !info.getCompression().equals("NONE") ? " · " + info.getCompression() : "";
            s += info.getPyramidLevels() > 0 ? " · " + info.getPyramidLevels() + " Pyramidenstufen" : "";
            return problem.isEmpty() ? s : s + " · " + problem;
        }
    }

    private GeoRasterCatalog() { }

    /**
     * Liest die Liste. Tabellen, die sich nicht lesen lassen, erscheinen mit dem Grund statt mit Metadaten.
     *
     * @param profile Name des Profils für die Kennungen
     */
    public static List<Entry> list(Connection con, String profile) throws SQLException {
        String user;
        try (PreparedStatement ps = con.prepareStatement("SELECT USER FROM dual"); ResultSet rs = ps.executeQuery()) {
            rs.next();
            user = rs.getString(1);
        }
        Map<List<String>, List<long[]>> tables = new LinkedHashMap<>();
        Map<List<String>, String> rdts = new LinkedHashMap<>();
        try (PreparedStatement ps = con.prepareStatement("SELECT owner, table_name, column_name, rdt_table_name, raster_id FROM all_sdo_geor_sysdata"
                + " ORDER BY CASE WHEN owner = USER THEN 0 ELSE 1 END, owner, table_name, column_name, raster_id"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                List<String> t = List.of(rs.getString(1), rs.getString(2), rs.getString(3));
                tables.computeIfAbsent(t, k -> new ArrayList<>()).add(new long[] {rs.getLong(5)});
                rdts.putIfAbsent(List.of(rs.getString(1), rs.getString(2), rs.getString(3), Long.toString(rs.getLong(5))), rs.getString(4));
            }
        }
        List<Entry> out = new ArrayList<>();
        for (List<String> t : tables.keySet()) {
            String owner = t.get(0).equals(user) ? "" : t.get(0);
            entries(con, profile, owner, t.get(0), t.get(1), t.get(2), rdts, out);
        }
        return out;
    }

    private static void entries(Connection con, String profile, String owner, String realOwner, String table, String column,
                                Map<List<String>, String> rdts, List<Entry> out) {
        GeoRasterKey probe = new GeoRasterKey(profile, owner, table, column, "X", 0, "");
        String col = GeoRasterKey.quote(column);
        String named = has(con, realOwner, table, "NAME") ? "t.\"NAME\"" : "NULL";
        String pk = primaryKey(con, realOwner, table);
        String keyed = pk != null ? "TO_CHAR(t." + GeoRasterKey.quote(pk) + ")" : "NULL";
        String sql = "SELECT t." + col + ".rasterDataTable, t." + col + ".rasterID, XMLSERIALIZE(DOCUMENT t." + col + ".metadata AS CLOB), " + named + ", "
                + keyed + " FROM " + probe.qualifiedTable() + " t WHERE t." + col + " IS NOT NULL ORDER BY 2";
        try (PreparedStatement ps = con.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String rdt = rs.getString(1);
                long id = rs.getLong(2);
                String xml = GeoRasterSource.text(rs.getClob(3));
                String name = rs.getString(4);
                String keyValue = rs.getString(5);
                String label = name != null && !name.isBlank() ? name.strip() : keyValue != null ? table + " · " + pk + " " + keyValue : table + " · " + id;
                GeoRasterKey key = new GeoRasterKey(profile, owner, table, column, rdt == null ? "" : rdt, id, label);
                if (xml == null || rdt == null) {
                    out.add(new Entry(key, label, null, "leer, noch ohne Metadaten"));
                    continue;
                }
                try {
                    GeoRasterInfo info = GeoRasterInfo.parse(xml);
                    String c = info.getCompression();
                    String problem = c.equals("NONE") || c.equals("DEFLATE") ? "" : "mit " + c + " gepackt, nicht lesbar";
                    out.add(new Entry(key, label, info, problem));
                } catch (GeoTiffException ex) {
                    out.add(new Entry(key, label, null, ex.getMessage()));
                }
            }
        } catch (SQLException ex) {
            String rdt = rdts.getOrDefault(List.of(realOwner, table, column, "0"), "");
            out.add(new Entry(new GeoRasterKey(profile, owner, table, column, rdt, 0, table), table, null, "nicht lesbar: " + ex.getMessage().strip()));
        }
    }

    private static boolean has(Connection con, String owner, String table, String column) {
        try (PreparedStatement ps = con.prepareStatement("SELECT COUNT(*) FROM all_tab_columns WHERE owner = ? AND table_name = ? AND column_name = ?")) {
            ps.setString(1, owner);
            ps.setString(2, table);
            ps.setString(3, column);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        } catch (SQLException ex) {
            return false;
        }
    }

    /** Die einzige Spalte des Primärschlüssels, oder {@code null}. */
    private static String primaryKey(Connection con, String owner, String table) {
        try (PreparedStatement ps = con.prepareStatement("SELECT cc.column_name FROM all_constraints c JOIN all_cons_columns cc"
                + " ON cc.owner = c.owner AND cc.constraint_name = c.constraint_name WHERE c.owner = ? AND c.table_name = ? AND c.constraint_type = 'P'")) {
            ps.setString(1, owner);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                String found = rs.next() ? rs.getString(1) : null;
                return rs.next() ? null : found;
            }
        } catch (SQLException ex) {
            return null;
        }
    }
}
