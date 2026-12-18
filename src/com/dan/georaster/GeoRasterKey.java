package com.dan.georaster;

import java.util.Locale;

/**
 * Woran ein GeoRaster zu finden ist: Verbindungsprofil, Besitzer, Tabelle, Spalte, Rasterdatentabelle und Raster-ID.
 * Der Name ist nur zur Anzeige da und gehört nicht zur Kennung.
 * <p>
 * Als Text: {@code Profil|BESITZER|TABELLE|SPALTE|RDT|ID|Name}. Eine bloße Zahl ist die Nummer (RID) in
 * {@code GR_SIMPLE}, wie sie Projekte vor Phase 9 speicherten.
 *
 * @param profile Name des Verbindungsprofils; leer = das aktive
 * @param owner   Besitzer der Tabelle; leer = der angemeldete Benutzer
 * @param rasterId Raster-ID in der Rasterdatentabelle; bei einer alten Nummer die RID und {@code rdt} leer
 */
public record GeoRasterKey(String profile, String owner, String table, String column, String rdt, long rasterId, String name) {

    public GeoRasterKey {
        profile = clean(profile);
        owner = clean(owner).toUpperCase(Locale.ROOT);
        table = clean(table);
        column = clean(column);
        rdt = clean(rdt);
        name = clean(name);
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('|', '/').strip();
    }

    /** {@code true}: eine Nummer aus einem alten Projekt, die erst über die RID in {@code GR_SIMPLE} aufzulösen ist. */
    public boolean isLegacy() { return rdt.isEmpty(); }

    /** Name zur Anzeige: der gespeicherte oder Tabelle und Nummer. */
    public String title() {
        return !name.isEmpty() ? name : isLegacy() ? "GeoRaster " + rasterId : table + " " + rasterId;
    }

    /** Dasselbe Raster unter einem anderen Profil. */
    public GeoRasterKey withProfile(String p) {
        return new GeoRasterKey(p, owner, table, column, rdt, rasterId, name);
    }

    /** Die Textform zum Speichern. */
    public String text() {
        return String.join("|", profile, owner, table, column, rdt, Long.toString(rasterId), name);
    }

    /** @throws IllegalArgumentException wenn der Text keine Kennung ist */
    public static GeoRasterKey parse(String s) {
        String t = s == null ? "" : s.strip();
        if (t.matches("\\d+")) {
            return new GeoRasterKey("", "", "GR_SIMPLE", "RASTER", "", Long.parseLong(t), "");
        }
        String[] f = t.split("\\|", -1);
        if (f.length < 6 || f[2].isEmpty() || f[3].isEmpty()) {
            throw new IllegalArgumentException("Keine Kennung eines GeoRasters: " + s);
        }
        try {
            return new GeoRasterKey(f[0], f[1], f[2], f[3], f[4], Long.parseLong(f[5]), f.length > 6 ? f[6] : "");
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Keine Kennung eines GeoRasters: " + s, ex);
        }
    }

    /** {@code "BESITZER"."TABELLE"}, oder nur die Tabelle, wenn kein Besitzer genannt ist. */
    String qualifiedTable() {
        return owner.isEmpty() ? quote(table) : quote(owner) + "." + quote(table);
    }

    String qualifiedRdt() {
        return owner.isEmpty() ? quote(rdt) : quote(owner) + "." + quote(rdt);
    }

    /** Ein Name in Anführungszeichen, so wie er im Katalog steht. */
    static String quote(String name) {
        if (name.isEmpty() || name.indexOf('"') >= 0 || name.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Unzulässiger Name in Oracle: " + name);
        }
        return '"' + name + '"';
    }
}
