package com.dan.geotiff;

/** Zahlentyp einer Zelle: Art und Bits je Wert (bei komplexen Zahlen für beide Teile zusammen). */
public record CellType(Kind kind, int bits) {

    public enum Kind { UNSIGNED, SIGNED, FLOAT, COMPLEX_INT, COMPLEX_FLOAT }

    static CellType of(int bits, int sampleFormat) throws GeoTiffException {
        Kind kind = switch (sampleFormat) {
            case 1, 4 -> Kind.UNSIGNED;
            case 2 -> Kind.SIGNED;
            case 3 -> Kind.FLOAT;
            case 5 -> Kind.COMPLEX_INT;
            case 6 -> Kind.COMPLEX_FLOAT;
            default -> throw new GeoTiffException("Unbekannter Zahlentyp (SampleFormat " + sampleFormat + ")");
        };
        boolean ok = switch (kind) {
            case UNSIGNED -> bits >= 1 && bits <= 32 || bits == 64;
            case SIGNED -> bits == 8 || bits == 16 || bits == 32 || bits == 64;
            case FLOAT -> bits == 16 || bits == 24 || bits == 32 || bits == 64;
            case COMPLEX_INT -> bits == 32 || bits == 64;
            case COMPLEX_FLOAT -> bits == 32 || bits == 64 || bits == 128;
        };
        if (!ok) {
            throw GeoTiffException.unsupported("Zahlentyp mit " + bits + " Bit je Wert wird nicht unterstützt");
        }
        return new CellType(kind, bits);
    }

    public boolean isInteger() {
        return kind == Kind.UNSIGNED || kind == Kind.SIGNED;
    }

    public boolean isComplex() {
        return kind == Kind.COMPLEX_INT || kind == Kind.COMPLEX_FLOAT;
    }

    /** Kleinster darstellbarer Wert ganzzahliger Typen, sonst minus unendlich. */
    public double min() {
        return switch (kind) {
            case UNSIGNED -> 0;
            case SIGNED -> -Math.pow(2, bits - 1);
            default -> Double.NEGATIVE_INFINITY;
        };
    }

    /** Größter darstellbarer Wert ganzzahliger Typen, sonst unendlich. */
    public double max() {
        return switch (kind) {
            case UNSIGNED -> Math.pow(2, bits) - 1;
            case SIGNED -> Math.pow(2, bits - 1) - 1;
            default -> Double.POSITIVE_INFINITY;
        };
    }

    /** Name wie in GDAL und QGIS, etwa {@code Float32}. */
    public String gdalName() {
        return switch (kind) {
            case UNSIGNED -> bits == 8 ? "Byte" : bits == 16 || bits == 32 || bits == 64 ? "UInt" + bits : "UInt, " + bits + " Bit";
            case SIGNED -> "Int" + bits;
            case FLOAT -> "Float" + bits;
            case COMPLEX_INT -> "CInt" + bits / 2;
            case COMPLEX_FLOAT -> "CFloat" + bits / 2;
        };
    }

    /** Für Menschen, etwa „Kommazahl, 32 Bit“. */
    public String description() {
        return switch (kind) {
            case UNSIGNED -> "Ganzzahl ohne Vorzeichen, " + bits + " Bit";
            case SIGNED -> "Ganzzahl mit Vorzeichen, " + bits + " Bit";
            case FLOAT -> "Kommazahl, " + bits + " Bit";
            case COMPLEX_INT, COMPLEX_FLOAT -> "Komplexe Zahl, 2 × " + bits / 2 + " Bit (gelesen wird der Realteil)";
        };
    }
}
