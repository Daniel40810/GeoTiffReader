package com.dan.studio;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/** Name, Version, Jahr und Urheber aus {@code version.properties}; {@code build.xml} liest dieselbe Datei für die {@code .exe}. */
public final class AppInfo {

    private static final Properties VALUES = new Properties();

    static {
        try (InputStream in = AppInfo.class.getResourceAsStream("version.properties")) {
            if (in != null) {
                VALUES.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (IOException ex) {
            // bleibt bei den Werten unten
        }
    }

    private AppInfo() { }

    public static String name() { return VALUES.getProperty("name", "GeoTIFF Studio"); }

    public static String version() { return VALUES.getProperty("version", "?"); }

    public static String year() { return VALUES.getProperty("jahr", ""); }

    public static String author() { return VALUES.getProperty("urheber", ""); }

    /** Etwa „© 2026 Daniel. Alle Rechte vorbehalten.“ */
    public static String copyright() { return "© " + year() + " " + author() + ". Alle Rechte vorbehalten."; }
}
