package com.dan.raster;

/** Eine verkleinerte (oder bei Faktor 1 die volle) Fassung des Bandes im Speicher, in der Zellfolge der Datei. */
record MemoryLevel(int factor, int width, int height, float[] values) {
}
