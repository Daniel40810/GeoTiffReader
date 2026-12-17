package com.dan.studio;

import java.util.ArrayList;
import java.util.List;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;

/** Koordinatensysteme, die sich für eine Gegend zur Wahl anbieten. */
final class CrsOffer {

    private static final int HITS = 60;

    private CrsOffer() { }

    /**
     * Ohne Suchtext die gebräuchlichen Systeme der Gegend, sonst die Treffer, solche für die Gegend zuerst.
     *
     * @param centre Länge und Breite oder {@code null}, wenn der Ort unbekannt ist
     * @param own    das System des Rasters; ohne Suchtext fehlt es in der Liste
     */
    static List<Crs> of(String text, double[] centre, Crs own) {
        List<Crs> list = new ArrayList<>();
        if (text.isBlank()) {
            list.addAll(centre == null ? List.of(CrsRegistry.wgs84()) : CrsRegistry.suitable(centre[0], centre[1]));
            list.removeIf(c -> own != null && c.getCode() == own.getCode());
            return list;
        }
        if (centre != null) {
            list.addAll(CrsRegistry.search(text, centre[0], centre[1], HITS));
        }
        for (Crs c : CrsRegistry.search(text, Double.NaN, Double.NaN, HITS)) {
            if (list.size() < HITS && !list.contains(c)) {
                list.add(c);
            }
        }
        return list;
    }
}
