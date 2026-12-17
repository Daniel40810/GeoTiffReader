package com.dan.raster;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;

/**
 * Eine Formel des Rasterrechners, etwa {@code (b - a) * 0,3048} oder
 * {@code wenn(a > 100; a; leer)}. Gerechnet wird Zelle für Zelle mit doppelter
 * Genauigkeit; wo ein benutztes Raster keine Daten hat, hat auch das Ergebnis
 * keine. Unveränderlich und aus mehreren Threads benutzbar.
 */
public final class Formula {

    /** Die Formel ist nicht zu verstehen; die Meldung sagt, was fehlt. */
    public static final class Mistake extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        private final int position;

        Mistake(String message, int position) {
            super(message);
            this.position = position;
        }

        /** Stelle in der Formel, ab 0. */
        public int getPosition() { return position; }
    }

    /** Für die Einheit des Ergebnisses: Hier passt keine. */
    private static final String NONE = "";

    private final String text;
    private final Node root;
    private final List<String> names;
    private final int depth;
    private final boolean placed;

    private Formula(String text, Node root, List<String> names, boolean placed) {
        this.text = text;
        this.root = root;
        this.names = List.copyOf(names);
        this.placed = placed;
        depth = root.depth();
    }

    /** @throws Mistake wenn die Formel einen Fehler enthält */
    public static Formula parse(String text) {
        Parser p = new Parser(text);
        Node n = p.whole();
        return new Formula(text.strip(), n, p.names, p.placed);
    }

    public String getText() { return text; }

    /** Die benutzten Raster in der Reihenfolge, in der sie vorkommen; {@code x} und {@code y} gehören nicht dazu. */
    public List<String> getNames() { return names; }

    /** {@code true}: Die Formel benutzt die Koordinaten {@code x} und {@code y}. */
    boolean usesPlace() { return placed; }

    /** Ergebnis für einzelne Werte, in der Reihenfolge von {@link #getNames}. */
    public double evaluate(double... values) {
        double[][] in = new double[values.length + 2][1];
        for (int i = 0; i < values.length; i++) {
            in[i][0] = values[i];
        }
        double[] out = new double[1];
        evaluate(in, 1, out);
        return out[0];
    }

    /**
     * Rechnet eine Reihe von Zellen.
     *
     * @param in Werte je Raster in der Reihenfolge von {@link #getNames}, danach die Koordinaten x und y
     */
    void evaluate(double[][] in, int n, double[] out) {
        root.run(new Run(in, names.size(), n, new double[depth][]), 0, out);
    }

    /**
     * Einheit des Ergebnisses, soweit sie sich aus der Formel ergibt: Meter minus Meter sind Meter, Meter durch Meter haben
     * keine.
     */
    public String unit(Map<String, String> units) {
        String u = root.unit(units);
        return u == null ? NONE : u;
    }

    @Override
    public String toString() { return text; }

    // ------------------------------------------------------------------ Rechnen

    /** @param spare Zwischenspeicher je Tiefe */
    private record Run(double[][] in, int rasters, int n, double[][] spare) {
        double[] spare(int level) {
            if (spare[level] == null) {
                spare[level] = new double[n];
            }
            return spare[level];
        }
    }

    private interface Node {
        /** @param level erster freier Zwischenspeicher */
        void run(Run r, int level, double[] out);

        /** Zwischenspeicher, die der Teil der Formel braucht. */
        int depth();

        /** Einheit; {@code null}, wenn es eine reine Zahl ist. */
        String unit(Map<String, String> units);
    }

    private record Constant(double value) implements Node {
        @Override
        public void run(Run r, int level, double[] out) {
            Arrays.fill(out, 0, r.n, value);
        }

        @Override
        public int depth() { return 0; }

        @Override
        public String unit(Map<String, String> units) { return null; }
    }

    /** @param index Nummer des Rasters; −2 und −1 sind die Koordinaten x und y */
    private record Variable(String name, int index) implements Node {
        @Override
        public void run(Run r, int level, double[] out) {
            System.arraycopy(r.in[index < 0 ? r.rasters + 2 + index : index], 0, out, 0, r.n);
        }

        @Override
        public int depth() { return 0; }

        @Override
        public String unit(Map<String, String> units) { return units.getOrDefault(name, NONE); }
    }

    private record Single(Function f, Node a) implements Node {
        @Override
        public void run(Run r, int level, double[] out) {
            a.run(r, level, out);
            DoubleUnaryOperator op = f.one;
            for (int i = 0; i < r.n; i++) {
                out[i] = op.applyAsDouble(out[i]);
            }
        }

        @Override
        public int depth() { return a.depth(); }

        @Override
        public String unit(Map<String, String> units) { return f.keeps ? a.unit(units) : NONE; }
    }

    private enum Rule { SAME, TIMES, DIVIDED, NOTHING }

    private record Pair(DoubleBinaryOperator op, Rule rule, Node a, Node b) implements Node {
        @Override
        public void run(Run r, int level, double[] out) {
            a.run(r, level, out);
            if (b instanceof Constant c) {
                double v = c.value;
                for (int i = 0; i < r.n; i++) {
                    out[i] = op.applyAsDouble(out[i], v);
                }
                return;
            }
            double[] other = r.spare(level);
            b.run(r, level + 1, other);
            for (int i = 0; i < r.n; i++) {
                out[i] = op.applyAsDouble(out[i], other[i]);
            }
        }

        @Override
        public int depth() { return Math.max(a.depth(), 1 + b.depth()); }

        @Override
        public String unit(Map<String, String> units) {
            String p = a.unit(units);
            String q = b.unit(units);
            return switch (rule) {
                case SAME -> p == null ? q : q == null || p.equals(q) ? p : NONE;
                case TIMES -> p == null ? q : q == null || q.isEmpty() ? p : p.isEmpty() ? q : NONE;
                case DIVIDED -> q == null || q.isEmpty() ? p : NONE;
                case NOTHING -> NONE;
            };
        }
    }

    private record Choice(Node condition, Node yes, Node no) implements Node {
        @Override
        public void run(Run r, int level, double[] out) {
            double[] c = r.spare(level);
            double[] other = r.spare(level + 1);
            condition.run(r, level + 2, c);
            yes.run(r, level + 2, out);
            no.run(r, level + 2, other);
            for (int i = 0; i < r.n; i++) {
                out[i] = c[i] != c[i] ? Double.NaN : c[i] != 0 ? out[i] : other[i];
            }
        }

        @Override
        public int depth() { return 2 + Math.max(condition.depth(), Math.max(yes.depth(), no.depth())); }

        @Override
        public String unit(Map<String, String> units) {
            String p = yes.unit(units);
            String q = no.unit(units);
            return p == null ? q : q == null || p.equals(q) ? p : NONE;
        }
    }

    // ------------------------------------------------------------------ Was es gibt

    private static double truth(boolean b) {
        return b ? 1 : 0;
    }

    private static boolean any(double a, double b) {
        return a != a || b != b;
    }

    /** Vergleiche und Verknüpfungen liefern 1 für wahr und 0 für falsch; fehlt ein Wert, fehlt auch das Ergebnis. */
    private enum Operator {
        OR(1, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a != 0 || b != 0), "oder", "or", "||"),
        AND(2, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a != 0 && b != 0), "und", "and", "&&"),
        LESS_EQUAL(3, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a <= b), "<=", "≤"),
        MORE_EQUAL(3, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a >= b), ">=", "≥"),
        UNEQUAL(3, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a != b), "<>", "!=", "≠"),
        LESS(3, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a < b), "<"),
        MORE(3, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a > b), ">"),
        EQUAL(3, Rule.NOTHING, (a, b) -> any(a, b) ? Double.NaN : truth(a == b), "==", "="),
        PLUS(4, Rule.SAME, (a, b) -> a + b, "+"),
        MINUS(4, Rule.SAME, (a, b) -> a - b, "-", "−"),
        TIMES(5, Rule.TIMES, (a, b) -> a * b, "*", "·", "×"),
        DIVIDED(5, Rule.DIVIDED, (a, b) -> a / b, "/", ":", "÷"),
        POWER(6, Rule.NOTHING, (a, b) -> b == 2 ? a * a : a != a ? a : Math.pow(a, b), "^", "**");

        final int rank;
        final Rule rule;
        final DoubleBinaryOperator op;
        final String[] signs;

        Operator(int rank, Rule rule, DoubleBinaryOperator op, String... signs) {
            this.rank = rank;
            this.rule = rule;
            this.op = op;
            this.signs = signs;
        }
    }

    /** Funktionen mit ihren Namen; der erste steht in der Hilfe. */
    private enum Function {
        ABS(v -> Math.abs(v), true, "Betrag", "abs", "betrag"),
        ROOT(v -> Math.sqrt(v), false, "Quadratwurzel", "wurzel", "sqrt"),
        EXP(v -> Math.exp(v), false, "e hoch", "exp"),
        LN(v -> Math.log(v), false, "Natürlicher Logarithmus", "ln"),
        LOG(v -> Math.log10(v), false, "Logarithmus zur Basis 10", "log", "log10", "lg"),
        ROUND(v -> Math.rint(v), true, "Auf ganze Zahlen runden", "runden", "round"),
        FLOOR(v -> Math.floor(v), true, "Abrunden", "abrunden", "floor"),
        CEIL(v -> Math.ceil(v), true, "Aufrunden", "aufrunden", "ceil"),
        SIGN(v -> Math.signum(v), false, "Vorzeichen: −1, 0 oder 1", "vorzeichen", "sign"),
        SIN(v -> Math.sin(v), false, "Sinus, Winkel im Bogenmaß", "sin"),
        COS(v -> Math.cos(v), false, "Kosinus, Winkel im Bogenmaß", "cos"),
        TAN(v -> Math.tan(v), false, "Tangens, Winkel im Bogenmaß", "tan"),
        ASIN(v -> Math.asin(v), false, "Arkussinus", "asin"),
        ACOS(v -> Math.acos(v), false, "Arkuskosinus", "acos"),
        ATAN(v -> Math.atan(v), false, "Arkustangens", "atan"),
        DEGREES(v -> Math.toDegrees(v), false, "Bogenmaß in Grad", "grad", "degrees"),
        RADIANS(v -> Math.toRadians(v), false, "Grad in Bogenmaß", "bogen", "radians"),
        NOT(v -> v != v ? v : truth(v == 0), false, "Nicht: aus 0 wird 1, aus allem anderen 0", "nicht", "not"),
        EMPTY(v -> truth(v != v), false, "1, wo keine Daten sind, sonst 0", "istleer", "isempty", "isnan");

        final DoubleUnaryOperator one;
        /** {@code true}: Das Ergebnis hat dieselbe Einheit. */
        final boolean keeps;
        final String hint;
        final String[] names;

        Function(DoubleUnaryOperator one, boolean keeps, String hint, String... names) {
            this.one = one;
            this.keeps = keeps;
            this.hint = hint;
            this.names = names;
        }
    }

    private enum Join {
        MIN((a, b) -> Math.min(a, b), Rule.SAME, 2, 99, "Kleinster Wert", "min"),
        MAX((a, b) -> Math.max(a, b), Rule.SAME, 2, 99, "Größter Wert", "max"),
        ELSE((a, b) -> a == a ? a : b, Rule.SAME, 2, 99, "Der erste Wert, der nicht leer ist: füllt Lücken des einen Rasters aus dem anderen", "sonst", "coalesce"),
        ATAN2((a, b) -> Math.atan2(a, b), Rule.NOTHING, 2, 2, "Winkel aus zwei Strecken", "atan2"),
        MOD((a, b) -> a - b * Math.floor(a / b), Rule.NOTHING, 2, 2, "Rest der Division", "rest", "mod");

        final DoubleBinaryOperator two;
        final Rule rule;
        final int least;
        final int most;
        final String hint;
        final String[] names;

        Join(DoubleBinaryOperator two, Rule rule, int least, int most, String hint, String... names) {
            this.two = two;
            this.rule = rule;
            this.least = least;
            this.most = most;
            this.hint = hint;
            this.names = names;
        }
    }

    /** Alle Funktionen mit einer kurzen Erklärung, so wie man sie schreibt. */
    public static Map<String, String> functions() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("wenn(Bedingung; dann; sonst)", "Wählt je Zelle einen von zwei Werten");
        for (Join j : Join.values()) {
            out.put(j.names[0] + (j.most == 2 ? "(a; b)" : "(a; b; …)"), j.hint);
        }
        for (Function f : Function.values()) {
            out.put(f.names[0] + "(a)", f.hint);
        }
        out.put("leer", "Keine Daten");
        out.put("pi", "3,14159…");
        out.put("x, y", "Koordinaten der Zellmitte");
        return out;
    }

    // ------------------------------------------------------------------ Verstehen

    private static final class Parser {
        private final String text;
        private final List<String> names = new ArrayList<>();
        private boolean placed;
        private int at;
        private int nesting;

        Parser(String text) {
            this.text = text;
        }

        Node whole() {
            space();
            if (at == text.length()) {
                throw new Mistake("Die Formel ist leer", 0);
            }
            Node n = terms(1);
            if (at < text.length()) {
                char c = text.charAt(at);
                throw mistake(c == ')' ? "Hier ist eine Klammer zu viel geschlossen" : c == ';' || c == ',' ? "Ein Semikolon gehört nur in eine Funktion"
                        : "Vor „" + rest() + "“ fehlt ein Rechenzeichen");
            }
            return n;
        }

        private String rest() {
            return text.length() - at > 12 ? text.substring(at, at + 12) + "…" : text.substring(at);
        }

        private Mistake mistake(String message) {
            return new Mistake(message, at);
        }

        private void space() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
                at++;
            }
        }

        private boolean take(String sign) {
            if (!text.regionMatches(true, at, sign, 0, sign.length())) {
                return false;
            }
            int end = at + sign.length();
            if (Character.isLetter(sign.charAt(0)) && end < text.length() && Character.isLetterOrDigit(text.charAt(end))) {
                return false;
            }
            at = end;
            space();
            return true;
        }

        private Operator operator(int rank) {
            for (Operator o : Operator.values()) {
                for (String s : o.signs) {
                    if (o.rank == rank && !(o == Operator.TIMES && text.startsWith("**", at)) && take(s)) {
                        return o;
                    }
                }
            }
            return null;
        }

        private Node terms(int rank) {
            if (rank == 6) {
                return sign();
            }
            int start = at;
            if (rank == 3 && (take("nicht") || take("not"))) { // bindet schwächer als ein Vergleich
                if (!text.startsWith("(", at)) {
                    Node n = terms(3);
                    return fold(new Single(Function.NOT, n), n);
                }
                at = start;
            }
            Node a = terms(rank + 1);
            for (Operator o = operator(rank); o != null; o = operator(rank)) {
                a = pair(o, a, terms(rank + 1));
            }
            return a;
        }

        private static Node pair(Operator o, Node a, Node b) {
            return fold(new Pair(o.op, o.rule, a, b), a, b);
        }

        /** Was nur aus Zahlen besteht, wird gleich ausgerechnet. */
        private static Node fold(Node n, Node... parts) {
            for (Node p : parts) {
                if (!(p instanceof Constant)) {
                    return n;
                }
            }
            double[] out = new double[1];
            n.run(new Run(new double[0][], 0, 1, new double[n.depth()][]), 0, out);
            return new Constant(out[0]);
        }

        /** Vorzeichen binden schwächer als Potenzen: −2^2 ist −4. */
        private Node sign() {
            if (++nesting > 200) {
                throw mistake("Die Formel ist zu verschachtelt");
            }
            try {
                if (take("-") || take("−")) {
                    Node n = sign();
                    return n instanceof Constant c ? new Constant(-c.value) : new Pair((a, b) -> b - a, Rule.SAME, n, new Constant(0));
                }
                if (take("+")) {
                    return sign();
                }
                if (!text.startsWith("!=", at) && take("!")) {
                    Node n = sign();
                    return fold(new Single(Function.NOT, n), n);
                }
                Node base = value();
                Operator o = operator(6);
                return o == null ? base : pair(o, base, sign()); // von rechts: 2^3^2 = 2^9
            } finally {
                nesting--;
            }
        }

        private Node value() {
            if (at == text.length()) {
                throw mistake("Am Ende fehlt etwas");
            }
            char c = text.charAt(at);
            if (c == '(') {
                take("(");
                Node n = terms(1);
                close();
                return n;
            }
            if (c >= '0' && c <= '9' || (c == ',' || c == '.') && digit(at + 1)) {
                return number();
            }
            if (Character.isLetter(c)) {
                return word();
            }
            throw mistake(c == ')' ? "Vor der schließenden Klammer fehlt etwas" : c == ';' ? "Vor dem Semikolon fehlt etwas" : "„" + c + "“ ist hier nicht zu verstehen");
        }

        private void close() {
            if (!take(")")) {
                throw mistake(at == text.length() ? "Eine Klammer ist nicht geschlossen" : "Vor „" + rest() + "“ fehlt ein Rechenzeichen oder eine Klammer");
            }
        }

        private boolean digit(int i) {
            return i < text.length() && text.charAt(i) >= '0' && text.charAt(i) <= '9';
        }

        /** Mit Komma oder Punkt. Ein Komma gehört nur zur Zahl, wenn auf beiden Seiten gleich eine Ziffer steht. */
        private Node number() {
            int start = at;
            while (digit(at)) {
                at++;
            }
            if (at < text.length() && (text.charAt(at) == '.' || text.charAt(at) == ',' && digit(at + 1))) {
                at++;
                while (digit(at)) {
                    at++;
                }
            }
            if (at < text.length() && (text.charAt(at) == 'e' || text.charAt(at) == 'E')) {
                int sign = at + 1 < text.length() && "+-−".indexOf(text.charAt(at + 1)) >= 0 ? 1 : 0;
                if (digit(at + 1 + sign)) {
                    at += 1 + sign;
                    while (digit(at)) {
                        at++;
                    }
                }
            }
            String s = text.substring(start, at).replace(',', '.').replace('−', '-');
            if (at < text.length() && (text.charAt(at) == '.' || text.charAt(at) == ',' && digit(at + 1))) {
                throw mistake("Eine Zahl hat nur ein Komma; Tausender bitte ohne Punkt schreiben");
            }
            space();
            return new Constant(Double.parseDouble(s));
        }

        private Node word() {
            int start = at;
            while (at < text.length() && (Character.isLetterOrDigit(text.charAt(at)) || text.charAt(at) == '_')) {
                at++;
            }
            String name = text.substring(start, at).toLowerCase(Locale.ROOT);
            space();
            if (at < text.length() && text.charAt(at) == '(') {
                return call(name, start);
            }
            switch (name) {
                case "pi" -> {
                    return new Constant(Math.PI);
                }
                case "leer", "nan", "nodata", "null" -> {
                    return new Constant(Double.NaN);
                }
                case "x", "y" -> {
                    placed = true;
                    return new Variable(name, name.equals("x") ? -2 : -1);
                }
                default -> { }
            }
            if (isFunction(name)) {
                at = start;
                throw mistake("Nach „" + name + "“ fehlt die Klammer");
            }
            if (!names.contains(name)) {
                names.add(name);
            }
            return new Variable(name, names.indexOf(name));
        }

        private static boolean isFunction(String name) {
            return name.equals("wenn") || name.equals("if") || Arrays.stream(Function.values()).anyMatch(f -> List.of(f.names).contains(name))
                    || Arrays.stream(Join.values()).anyMatch(j -> List.of(j.names).contains(name));
        }

        private Node call(String name, int start) {
            if (!isFunction(name)) {
                at = start;
                throw mistake("Die Funktion „" + name + "“ gibt es nicht");
            }
            take("(");
            List<Node> in = new ArrayList<>();
            if (at < text.length() && text.charAt(at) != ')') {
                do {
                    in.add(terms(1));
                } while (take(";") || take(","));
            }
            close();
            int least = 1;
            int most = 1;
            Node out = null;
            if (name.equals("wenn") || name.equals("if")) {
                least = 3;
                most = 3;
                out = in.size() == 3 ? new Choice(in.get(0), in.get(1), in.get(2)) : null;
            }
            for (Function f : Function.values()) {
                if (List.of(f.names).contains(name) && in.size() == 1) {
                    out = new Single(f, in.get(0));
                }
            }
            for (Join j : Join.values()) {
                if (List.of(j.names).contains(name)) {
                    least = j.least;
                    most = j.most;
                    if (in.size() >= least && in.size() <= most) {
                        out = in.get(0);
                        for (Node n : in.subList(1, in.size())) {
                            out = new Pair(j.two, j.rule, out, n);
                        }
                    }
                }
            }
            if (out == null) {
                at = start;
                throw mistake("„" + name + "“ braucht " + (least == most ? least == 1 ? "einen Wert" : least + " Werte" : "mindestens " + least + " Werte")
                        + ", getrennt durch Semikolon; es sind " + in.size());
            }
            return fold(out, in.toArray(new Node[0]));
        }
    }
}
