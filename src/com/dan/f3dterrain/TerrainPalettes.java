package com.dan.f3dterrain;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.ColorAdminException;
import com.dan.fdal.color.ColorDTO;
import com.dan.fdal.color.ConnectionProvider;
import com.dan.fdal.color.PaletteDTO;

import java.awt.Color;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Palettenzugriff für den Terrain-Viewer: COLOR_ADMIN aus Oracle ist die
 * Quelle, eine eingebaute Höhenpalette springt ein, wenn die Datenbank nicht
 * erreichbar ist. So startet die Anwendung auch ohne Oracle mit einem Bild.
 * <p>
 * Die eingebaute Palette trägt bewusst einen eigenen Namen
 * ({@link #BUILT_IN_NAME}), damit in Titel, Auswahl und Status immer sichtbar
 * ist, woher die Farben stammen.
 */
public final class TerrainPalettes {

    /** Anzeigename der eingebauten Palette. */
    public static final String BUILT_IN_NAME = "Elevation (eingebaut)";

    /** Stützfarben von tief nach hoch: Wasser, Niederung, Grün, Sand, Ocker, Weinrot, Gipfel. */
    private static final int[] STOPS = {
        0x0F4C5C, 0x1F7A72, 0x5E9E5A, 0xB9C46A, 0xEBD58C, 0xD9964A, 0xA63D40, 0x6B1F33, 0xF6EFE6
    };

    /** {@link PaletteDTO#colorAt} wählt diskret aus - 128 Stufen wirken stufenlos. */
    private static final int STEPS = 128;

    private static final PaletteDTO BUILT_IN = createBuiltIn();

    private TerrainPalettes() {
        // Utility-Klasse
    }

    public static PaletteDTO builtIn() {
        return BUILT_IN;
    }

    /**
     * Lädt eine Palette aus COLOR_ADMIN. Der Name {@link #BUILT_IN_NAME} wird
     * ohne Datenbankzugriff bedient.
     *
     * @return Palette oder {@code null}, wenn es sie nicht gibt
     * @throws ColorAdminException bei Datenbankfehlern
     */
    public static PaletteDTO load(ColorAdminDAO dao, String name) {
        return BUILT_IN_NAME.equals(name) ? BUILT_IN : dao.findPaletteByName(name);
    }

    /** Wie {@link #load}, liefert aber die eingebaute Palette, wenn Oracle nicht antwortet oder die Palette fehlt. */
    public static PaletteDTO loadOrBuiltIn(ColorAdminDAO dao, String name) {
        try {
            PaletteDTO palette = load(dao, name);
            if (palette != null) {
                return palette;
            }
            System.err.println("[TerrainPalettes] Palette '" + name + "' nicht in COLOR_ADMIN - nutze eingebaute Palette");
        } catch (ColorAdminException e) {
            System.err.println("[TerrainPalettes] Oracle nicht erreichbar (" + e.getMessage() + ") - nutze eingebaute Palette");
        }
        return BUILT_IN;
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

    private static PaletteDTO createBuiltIn() {
        List<ColorDTO> colors = new ArrayList<>(STEPS);
        for (int i = 0; i < STEPS; i++) {
            float pos = i / (float) (STEPS - 1) * (STOPS.length - 1);
            int k = Math.min(STOPS.length - 2, (int) pos);
            float f = pos - k;
            int r = mix(STOPS[k] >> 16, STOPS[k + 1] >> 16, f);
            int g = mix(STOPS[k] >> 8, STOPS[k + 1] >> 8, f);
            int b = mix(STOPS[k], STOPS[k + 1], f);
            float[] hsb = Color.RGBtoHSB(r, g, b, null);
            String hex = String.format("#%02X%02X%02X", r, g, b);
            colors.add(new ColorDTO(-1 - i, BUILT_IN_NAME + " " + i, r, g, b, 255,
                    hex, hex + "FF", hsb[0], hsb[1], hsb[2], null));
        }
        return new PaletteDTO(-1, BUILT_IN_NAME, "Mitgelieferte Höhenpalette (ohne Oracle)", colors);
    }

    private static int mix(int a, int b, float f) {
        return Math.round((a & 0xFF) * (1f - f) + (b & 0xFF) * f);
    }
}
