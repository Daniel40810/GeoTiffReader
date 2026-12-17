package com.dan.raster;

/**
 * Verteilung der Werte eines Bandes: Anzahl, Grenzen und ein Histogramm, aus
 * dem sich Perzentile ablesen lassen, ohne die Zellen zu sortieren.
 * <p>
 * Die Klassen folgen der Darstellung von Kommazahlen: Jede ist 1/2048 so breit
 * wie ihr Wert, gleich ob die Werte bei 0,001 oder bei einer Million liegen.
 * Innerhalb einer Klasse wird geradlinig verteilt. Vorkenntnisse über den
 * Wertebereich sind deshalb nicht nötig, und zwei Teile lassen sich addieren.
 */
public final class ValueDistribution {

    /** So viele Bits fallen weg; Vorzeichen, Exponent und elf Bits der Mantisse bleiben. */
    private static final int SHIFT = 12;
    private static final int CLASSES = 1 << 32 - SHIFT;
    /** Danach wird das schnelle Zählfeld in das große übertragen, bevor es überlaufen kann. */
    private static final int FLUSH = 1 << 30;

    private final int[] quick = new int[CLASSES];
    private long[] total;
    private int pending;
    private long count;
    private long lowest;
    private float min = Float.POSITIVE_INFINITY;
    private float max = Float.NEGATIVE_INFINITY;

    public static ValueDistribution of(float... values) {
        ValueDistribution d = new ValueDistribution();
        d.add(values, values.length);
        return d;
    }

    /** Nimmt Werte auf; {@code NaN} und unendliche zählen nicht. */
    void add(float[] values, int n) {
        int used = 0;
        for (int i = 0; i < n; i++) {
            float v = values[i];
            if (!(Math.abs(v) <= Float.MAX_VALUE)) {
                continue;
            }
            used++;
            if (v <= min) {
                lowest = v < min ? 1 : lowest + 1;
                min = v;
            }
            if (v > max) {
                max = v;
            }
            quick[key(v)]++;
        }
        count += used;
        pending += used;
        if (pending > FLUSH) {
            flush();
        }
    }

    private void flush() {
        if (total == null) {
            total = new long[CLASSES];
        }
        for (int i = 0; i < CLASSES; i++) {
            total[i] += quick[i];
            quick[i] = 0;
        }
        pending = 0;
    }

    void add(ValueDistribution o) {
        if (o.count == 0) {
            return;
        }
        if (count + o.count > FLUSH || total != null || o.total != null) {
            flush();
            for (int i = 0; i < CLASSES; i++) {
                total[i] += o.at(i);
            }
        } else {
            for (int i = 0; i < CLASSES; i++) {
                quick[i] += o.quick[i];
            }
            pending += (int) o.count;
        }
        count += o.count;
        lowest = min < o.min ? lowest : min > o.min ? o.lowest : lowest + o.lowest;
        min = Math.min(min, o.min);
        max = Math.max(max, o.max);
    }

    private long at(int i) {
        return total == null ? quick[i] : total[i] + quick[i];
    }

    /** Klasse eines Wertes; größere Werte haben größere Nummern. */
    private static int key(float v) {
        int bits = Float.floatToRawIntBits(v + 0f); // macht aus -0 die gewöhnliche 0
        return (bits < 0 ? ~bits : bits ^ 0x80000000) >>> SHIFT;
    }

    private static float value(int key) {
        return Float.intBitsToFloat(key < 0 ? key ^ 0x80000000 : ~key);
    }

    private float lower(int i) {
        return Math.max(min, value(i << SHIFT));
    }

    private float upper(int i) {
        return Math.min(max, value(i << SHIFT | (1 << SHIFT) - 1));
    }

    /** Zellen mit einem gültigen Wert. */
    public long getCount() { return count; }

    /** Kleinster Wert, genau; 0 ohne gültige Zellen. */
    public float getMin() { return count == 0 ? 0 : min; }

    /** Größter Wert, genau; 0 ohne gültige Zellen. */
    public float getMax() { return count == 0 ? 0 : max; }

    /** Der Wert, unter dem {@code percent} Prozent der Zellen liegen; auf 1/2000 des Wertes genau. */
    public float percentile(double percent) {
        if (count == 0) {
            return 0;
        }
        double rank = percent / 100 * (count - 1);
        long below = 0;
        int last = key(max);
        for (int i = key(min); i <= last; i++) {
            long n = at(i);
            if (below + n > rank) {
                double part = (rank - below + 0.5) / n;
                float a = lower(i);
                return Math.min(max, (float) (a + (upper(i) - (double) a) * part));
            }
            below += n;
        }
        return max;
    }

    /**
     * Geht von {@code from} in Schritten von höchstens {@code gap} zum nächstgrößeren vorkommenden Wert und liefert den
     * letzten so erreichbaren. Was weiter abgesetzt liegt, sind Ausreißer.
     */
    public float climb(float from, double gap) {
        float at = from;
        int last = key(max);
        for (int i = key(Math.max(min, Math.min(max, from))); i <= last; i++) {
            if (at(i) > 0) {
                if (lower(i) - (double) at > gap) {
                    return at;
                }
                at = Math.max(at, upper(i));
            }
        }
        return Math.max(at, from);
    }

    /** Wie {@link #climb}, zu den kleineren Werten hin. */
    public float descend(float from, double gap) {
        float at = from;
        int last = key(min);
        for (int i = key(Math.max(min, Math.min(max, from))); i >= last; i--) {
            if (at(i) > 0) {
                if (at - (double) upper(i) > gap) {
                    return at;
                }
                at = Math.min(at, lower(i));
            }
        }
        return Math.min(at, from);
    }

    /** Werte, die Programme als „keine Daten“ schreiben, ohne es in der Datei zu vermerken. */
    private static final float[] SENTINELS = {-9999, -99999, -32768, -32767};

    /** {@code true}: Unter den Werten ist einer, der nach „keine Daten“ aussieht; sicher ist das erst mit {@link #guessNoData}. */
    static boolean mayHideNoData(float[] values, int n) {
        for (int i = 0; i < n; i++) {
            float v = values[i];
            if (v <= -9999 && (v == -9999 || v == -99999 || v == -32768 || v == -32767 || v <= -1e30f)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Erkennt einen nicht vermerkten NoData-Wert: Er muss zu den üblichen gehören, der kleinste Wert sein und mit großem
     * Abstand vom Rest liegen.
     *
     * @return der Wert oder {@code null}
     */
    public Float guessNoData() {
        if (count == 0) {
            return null;
        }
        boolean usual = min <= -1e30f;
        for (float s : SENTINELS) {
            usual |= min == s;
        }
        int k = key(min);
        if (!usual || at(k) != lowest) {
            return null; // Nachbarwerte in derselben Klasse: der kleinste Wert steht nicht allein
        }
        int last = key(max);
        for (int i = k + 1; i <= last; i++) {
            if (at(i) > 0) {
                return value(i << SHIFT) - (double) min >= 1000 ? min : null;
            }
        }
        return null;
    }
}
