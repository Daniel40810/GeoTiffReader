package com.dan.geotiff;

import java.io.IOException;

/**
 * Eine Datei lässt sich nicht lesen. Die Meldung ist für den Benutzer
 * formuliert und nennt den Grund.
 */
public class GeoTiffException extends IOException {

    private static final long serialVersionUID = 1L;

    private final boolean unsupported;

    public GeoTiffException(String message) {
        this(message, null, false);
    }

    public GeoTiffException(String message, Throwable cause) {
        this(message, cause, false);
    }

    private GeoTiffException(String message, Throwable cause, boolean unsupported) {
        super(message, cause);
        this.unsupported = unsupported;
    }

    /** Die Datei ist in Ordnung, nutzt aber ein Verfahren, das dieser Leser nicht kennt. */
    static GeoTiffException unsupported(String message) {
        return new GeoTiffException(message, null, true);
    }

    /**
     * {@code true}: Die Datei ist gültig, nur das Verfahren fehlt hier - ein
     * anderes Programm (GDAL) kann sie möglicherweise umwandeln.
     */
    public boolean isUnsupported() {
        return unsupported;
    }
}
