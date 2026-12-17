package com.dan.layer;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.ColorAdminException;
import com.dan.fdal.color.ColorDTO;
import com.dan.fdal.color.ConnectionProvider;
import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Analysis;
import com.dan.raster.Raster;

import java.awt.Color;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Farbpaletten: einige sind eingebaut, weitere kommen aus dem Schema
 * COLOR_ADMIN, sobald Oracle erreichbar ist. Das Programm läuft also auch ohne
 * Datenbank.
 * <p>
 * Die eingebauten tragen den Zusatz „(eingebaut)“, damit in Auswahl und Titel
 * immer zu sehen ist, woher die Farben stammen.
 */
public final class Palettes {

    private static final String SUFFIX = " (eingebaut)";
    /** {@link PaletteDTO#colorAt} wählt diskret aus, 256 Stufen wirken stufenlos. */
    private static final int STEPS = 256;

    /** Die eingebaute Höhenpalette: Wasser, Niederung, Grün, Sand, Ocker, Weinrot, Gipfel. */
    public static final String BUILT_IN_NAME = "Elevation" + SUFFIX;

    /** Für Graustufenbilder. */
    public static final String GREY_NAME = "Graustufen" + SUFFIX;

    private static final String DEVIATION = "Abweichung";
    private static final String STEEPNESS = "Steilheit";
    private static final String DIRECTION = "Himmelsrichtung";

    private static final Map<String, PaletteDTO> BUILT_IN = new LinkedHashMap<>();

    static {
        add("Elevation", "Höhen von der Küste bis zum Gipfel", 0x0F4C5C, 0x1F7A72, 0x5E9E5A, 0xB9C46A, 0xEBD58C, 0xD9964A, 0xA63D40, 0x6B1F33, 0xF6EFE6);
        add("Atlas", "Höhenfarben wie im Schulatlas", 0x2E7D4F, 0x6FAE5C, 0xB7D07A, 0xF0E6A0, 0xDDB56C, 0xB5834A, 0x8A5A3A, 0xA89A90, 0xFFFFFF);
        add("Meerestiefe", "Vom Tiefblau bis zur hellen Küste", 0x081D3A, 0x0E3A66, 0x1B5E93, 0x2F86B5, 0x5FB0CB, 0x9FD4DA, 0xDDF1E9);
        add("Viridis", "Gleichmäßig heller, auch bei Farbenblindheit lesbar", 0x440154, 0x472D7B, 0x3B528B, 0x2C728E, 0x21918C, 0x28AE80, 0x5EC962, 0xADDC30, 0xFDE725);
        add("Glut", "Von Schwarz über Rot bis Hellgelb", 0x05040F, 0x3B0F55, 0x7A1C6D, 0xB5325C, 0xE4573C, 0xF98E25, 0xFBC83B, 0xFCFDBF);
        add("Graustufen", "Von Schwarz bis Weiß", 0x000000, 0xFFFFFF);
        add(DEVIATION, "Blau unter, rot über der Mitte", 0x2B5C9E, 0x7FA9D1, 0xD6E3EE, 0xF7F4EE, 0xF1CDBB, 0xD87B63, 0xA4262C);
        add(STEEPNESS, "Von hellgrünem Flachland bis zur dunklen Wand", 0xEDF4DC, 0xC9DE93, 0xF3D55B, 0xEE9A48, 0xD4533F, 0x8E2A4F, 0x3A1238);
        add(DIRECTION, "Im Kreis: Norden blau, Osten grün, Süden gelb, Westen rot", 0x3F6FB5, 0x35A3A0, 0x6BB94E, 0xC6CE45, 0xF3BE3A, 0xE2763C, 0xC6405F, 0x8350A5, 0x3F6FB5);
    }

    /** Die Palette, in der sich das Ergebnis einer Auswertung am besten lesen lässt. */
    public static String nameFor(Analysis a) {
        return switch (a.kind()) {
            case HILLSHADE -> GREY_NAME;
            case SLOPE, ROUGHNESS -> STEEPNESS + SUFFIX;
            case ASPECT -> DIRECTION + SUFFIX;
            case POSITION, CURVATURE -> DEVIATION + SUFFIX;
        };
    }

    /** Die Palette, die sich bei diesem Raster anbietet, oder {@code null} für die übliche. */
    static String nameFor(Raster r) {
        return r.getMetadata().getAppearance().greyImage() ? GREY_NAME : ElevationClipRange.isTwoSided(r) ? DEVIATION + SUFFIX : null;
    }

    private Palettes() { }

    public static PaletteDTO builtIn() {
        return BUILT_IN.get(BUILT_IN_NAME);
    }

    public static List<String> builtInNames() {
        return List.copyOf(BUILT_IN.keySet());
    }

    /**
     * Lädt eine Palette. Eingebaute brauchen keinen Datenbankzugriff.
     *
     * @return Palette oder {@code null}, wenn es sie nicht gibt
     * @throws ColorAdminException bei Datenbankfehlern
     */
    public static PaletteDTO load(ColorAdminDAO dao, String name) {
        PaletteDTO own = BUILT_IN.get(name);
        return own != null ? own : dao.findPaletteByName(name);
    }

    /** Wie {@link #load}, liefert aber die eingebaute Palette, wenn Oracle nicht antwortet oder die Palette fehlt. */
    public static PaletteDTO loadOrBuiltIn(ColorAdminDAO dao, String name) {
        try {
            PaletteDTO palette = load(dao, name);
            if (palette != null) {
                return palette;
            }
            System.err.println("[Paletten] Palette '" + name + "' nicht in COLOR_ADMIN - nutze eingebaute Palette");
        } catch (ColorAdminException e) {
            System.err.println("[Paletten] Oracle nicht erreichbar (" + e.getMessage() + ") - nutze eingebaute Palette");
        }
        return builtIn();
    }

    /** Namen aller Paletten in COLOR_ADMIN, alphabetisch. */
    public static List<String> names(ConnectionProvider provider) {
        List<String> names = new ArrayList<>();
        String sql = "SELECT DISTINCT palette_name FROM ca_palette_v ORDER BY palette_name";
        try (Connection conn = provider.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                names.add(rs.getString(1));
            }
        } catch (SQLException e) {
            throw new ColorAdminException("Fehler beim Laden der Palettennamen", e);
        }
        return names;
    }

    private static void add(String title, String description, int... stops) {
        String name = title + SUFFIX;
        List<ColorDTO> colors = new ArrayList<>(STEPS);
        for (int i = 0; i < STEPS; i++) {
            float pos = i / (float) (STEPS - 1) * (stops.length - 1);
            int k = Math.min(stops.length - 2, (int) pos);
            float f = pos - k;
            int r = mix(stops[k] >> 16, stops[k + 1] >> 16, f);
            int g = mix(stops[k] >> 8, stops[k + 1] >> 8, f);
            int b = mix(stops[k], stops[k + 1], f);
            float[] hsb = Color.RGBtoHSB(r, g, b, null);
            String hex = String.format("#%02X%02X%02X", r, g, b);
            colors.add(new ColorDTO(-1 - i, name + " " + i, r, g, b, 255, hex, hex + "FF", hsb[0], hsb[1], hsb[2], null));
        }
        BUILT_IN.put(name, new PaletteDTO(-1 - BUILT_IN.size(), name, description, colors));
    }

    private static int mix(int a, int b, float f) {
        return Math.round((a & 0xFF) * (1f - f) + (b & 0xFF) * f);
    }
}
