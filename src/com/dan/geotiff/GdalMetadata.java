package com.dan.geotiff;

import java.io.StringReader;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/** Die Angaben, die GDAL und QGIS zusätzlich in eine Datei schreiben: Bandnamen, Einheiten, Skalierung. */
public final class GdalMetadata {

    private final Map<String, String> items = new LinkedHashMap<>();
    private final Map<Integer, Map<String, String>> bands = new TreeMap<>();

    private GdalMetadata() { }

    static GdalMetadata parse(String xml) {
        GdalMetadata m = new GdalMetadata();
        if (xml == null || xml.isBlank()) {
            return m;
        }
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(null);
            NodeList list = b.parse(new InputSource(new StringReader(xml))).getElementsByTagName("Item");
            for (int i = 0; i < list.getLength(); i++) {
                Element e = (Element) list.item(i);
                if (!e.getAttribute("domain").isEmpty()) {
                    continue;
                }
                String role = e.getAttribute("role");
                String key = role.isEmpty() ? e.getAttribute("name") : role;
                String value = e.getTextContent().trim();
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
}
