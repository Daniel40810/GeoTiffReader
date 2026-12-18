package com.dan.geotiff;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Die Angaben, die GDAL und QGIS zusätzlich in eine Datei schreiben: Bandnamen, Einheiten, Skalierung. */
public final class GdalMetadata {

    private final Map<String, String> items = new LinkedHashMap<>();
    private final Map<Integer, Map<String, String>> bands = new TreeMap<>();

    private GdalMetadata() { }

    /**
     * Angaben, die nicht aus einer Datei stammen, etwa aus einem GeoRaster. Jedes Feld hat einen Eintrag je Band; leere
     * Texte, Faktor 1 und Versatz 0 bedeuten „nicht angegeben“.
     *
     * @param colours Farbe, für die das Band steht ({@code Red}, {@code Green}, {@code Blue}), oder leer
     */
    public static GdalMetadata of(String[] descriptions, String[] colours, String[] units, double[] scales, double[] offsets) {
        GdalMetadata m = new GdalMetadata();
        for (int b = 0; b < descriptions.length; b++) {
            Map<String, String> v = new LinkedHashMap<>();
            put(v, "description", descriptions[b]);
            put(v, "colorinterp", colours[b]);
            put(v, "unittype", units[b]);
            if (scales[b] != 1) {
                v.put("scale", Double.toString(scales[b]));
            }
            if (offsets[b] != 0) {
                v.put("offset", Double.toString(offsets[b]));
            }
            if (!v.isEmpty()) {
                m.bands.put(b, v);
            }
        }
        return m;
    }

    private static void put(Map<String, String> m, String key, String value) {
        if (value != null && !value.isEmpty()) {
            m.put(key, value);
        }
    }

    static GdalMetadata parse(String xml) {
        GdalMetadata m = new GdalMetadata();
        if (xml == null || xml.isBlank()) {
            return m;
        }
        try {
            NodeList list = Sidecar.parseXml(xml).getElementsByTagName("Item");
            for (int i = 0; i < list.getLength(); i++) {
                Element e = (Element) list.item(i);
                if (!e.getAttribute("domain").isEmpty()) {
                    continue;
                }
                String role = e.getAttribute("role");
                String key = role.isEmpty() ? e.getAttribute("name") : role;
                // GDAL maskiert den Text zweimal; das XML nimmt die erste Stufe ab, hier folgt die zweite
                String value = unescape(e.getTextContent().trim());
                String sample = e.getAttribute("sample");
                if (sample.isEmpty()) {
                    m.items.put(key, value);
                } else {
                    m.bands.computeIfAbsent(Integer.valueOf(sample), k -> new LinkedHashMap<>()).put(key, value);
                }
            }
        } catch (Exception ex) {
            // Zusatzangaben sind entbehrlich: Ein fehlerhafter Text darf das Öffnen nicht verhindern
            m.items.clear();
            m.bands.clear();
        }
        return m;
    }

    /** Dieselben Angaben aus einer {@code .aux.xml}-Datei. */
    static GdalMetadata ofPam(Element root) {
        GdalMetadata m = new GdalMetadata();
        for (Element e : children(root)) {
            if (e.getTagName().equals("Metadata")) {
                items(e, m.items);
            } else if (e.getTagName().equals("PAMRasterBand")) {
                Map<String, String> b = new LinkedHashMap<>();
                for (Element v : children(e)) {
                    String key = switch (v.getTagName()) {
                        case "NoDataValue" -> "nodata";
                        case "Description" -> "description";
                        case "UnitType" -> "unittype";
                        case "ColorInterp" -> "colorinterp";
                        case "Offset" -> "offset";
                        case "Scale" -> "scale";
                        default -> "";
                    };
                    if (!key.isEmpty()) {
                        b.put(key, v.getTextContent().trim());
                    } else if (v.getTagName().equals("ColorTable")) {
                        b.put("colortable", colourTable(v));
                    } else if (v.getTagName().equals("Metadata")) {
                        items(v, b);
                    }
                }
                try {
                    m.bands.put(Integer.parseInt(e.getAttribute("band")) - 1, b);
                } catch (NumberFormatException ex) {
                    // ohne Bandnummer nicht zuzuordnen
                }
            }
        }
        return m;
    }

    private static void items(Element metadata, Map<String, String> into) {
        if (metadata.getAttribute("domain").isEmpty()) {
            for (Element i : children(metadata)) {
                if (i.getTagName().equals("MDI")) {
                    into.putIfAbsent(i.getAttribute("key"), i.getTextContent().trim());
                }
            }
        }
    }

    /** Die Einträge einer Farbtabelle als Text, Farben durch Komma getrennt. */
    private static String colourTable(Element table) {
        StringBuilder sb = new StringBuilder();
        for (Element e : children(table)) {
            int rgb = 0;
            for (String c : new String[] {"c1", "c2", "c3"}) {
                rgb = rgb << 8 | Math.max(0, Math.min(255, (int) number(e.getAttribute(c), 0)));
            }
            sb.append(sb.isEmpty() ? "" : ",").append(rgb);
        }
        return sb.toString();
    }

    /** Farbtabelle aus einer {@code .aux.xml}-Datei, 0xRRGGBB je Wert, oder {@code null}. */
    int[] getColourTable() {
        String s = band(0, "colortable");
        return s == null || s.isEmpty() ? null : java.util.Arrays.stream(s.split(",")).mapToInt(Integer::parseInt).toArray();
    }

    private static List<Element> children(Element e) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element c) {
                out.add(c);
            }
        }
        return out;
    }

    /** Beide Angaben zusammen; wo sie sich widersprechen, gilt {@code over}. */
    GdalMetadata overlaidBy(GdalMetadata over) {
        GdalMetadata m = new GdalMetadata();
        m.items.putAll(items);
        m.items.putAll(over.items);
        for (Map<Integer, Map<String, String>> from : List.of(bands, over.bands)) {
            from.forEach((b, v) -> m.bands.computeIfAbsent(b, k -> new LinkedHashMap<>()).putAll(v));
        }
        return m;
    }

    /** NoData-Wert aus einer {@code .aux.xml}-Datei oder {@code null}. */
    String getNoData() {
        for (Map<String, String> b : bands.values()) {
            if (b.containsKey("nodata")) {
                return b.get("nodata");
            }
        }
        return null;
    }

    /** Angaben zur ganzen Datei. */
    public Map<String, String> getItems() { return items; }

    private String band(int band, String key) {
        Map<String, String> b = bands.get(band);
        return b == null ? null : b.get(key);
    }

    /** Name eines Bandes (ab 0) oder leer. */
    public String getDescription(int band) {
        String s = band(band, "description");
        return s == null ? "" : s;
    }

    /** Farbe, für die das Band steht ({@code Red}, {@code Alpha} …), oder leer. */
    public String getColour(int band) {
        String s = band(band, "colorinterp");
        return s == null ? "" : s;
    }

    /** Einheit der Werte oder leer. */
    public String getUnit(int band) {
        String s = band(band, "unittype");
        return s == null ? "" : s;
    }

    /** Faktor, mit dem die gespeicherten Werte zu nehmen sind (1, wenn nicht angegeben). */
    public double getScale(int band) {
        double v = number(band(band, "scale"), 1);
        return v == 0 ? 1 : v;
    }

    public double getOffset(int band) {
        return number(band(band, "offset"), 0);
    }

    private static double number(String s, double fallback) {
        try {
            return s == null ? fallback : Double.parseDouble(s);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String unescape(String s) {
        return s.indexOf('&') < 0 ? s : s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }
}
