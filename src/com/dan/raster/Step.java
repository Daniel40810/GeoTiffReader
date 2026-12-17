package com.dan.raster;

/**
 * Ein Schritt auf dem Weg von einem Band zu dem, was eine Ebene zeigt. Mehrere
 * hintereinander bilden den Rechenweg der Ebene; gespeichert wird nur er, nie
 * sein Ergebnis.
 */
public sealed interface Step permits Analysis, Crop, Resampling { }
