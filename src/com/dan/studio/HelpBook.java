package com.dan.studio;

import java.awt.Color;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dan.raster.Formula;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;

/**
 * Der Inhalt der Hilfe: Kapitel aus {@code hilfe.txt}, dazu die Tastenliste aus dem Befehlsregister und die Funktionen des
 * Rasterrechners, damit beides nie veraltet.
 * <p>
 * Aufbau von {@code hilfe.txt}: {@code @ kennung | Titel | Stichwörter} beginnt ein Kapitel. Absätze trennt eine Leerzeile;
 * {@code - } beginnt einen Punkt einer Liste, {@code | } eine Zeile einer Tabelle (die erste ist die Überschrift),
 * {@code > } einen Hinweis. Im Text stehen {@code `Taste`}, {@code **fett**} und {@code [Text](kennung)} für einen Verweis.
 * {@code {{tasten}}} und {@code {{funktionen}}} stehen für die erzeugten Teile.
 */
final class HelpBook {

    /** Ein Kapitel, wie es in {@code hilfe.txt} steht. */
    record Chapter(String id, String title, String keywords, List<String> lines) {
        @Override
        public String toString() {
            return title;
        }
    }

    /** Die Maus, wie sie im Gelände und auf der Karte wirkt. */
    static final String[][] MOUSE = {
        {"Ziehen auf der Karte", "verschieben"},
        {"Ziehen im Gelände", "drehen und neigen; auch mit den Pfeiltasten"},
        {"Ziehen mit der rechten Taste oder mit Umschalt", "verschieben; auch Umschalt und Pfeiltasten"},
        {"Mausrad", "auf die Stelle unter dem Mauszeiger zoomen"},
        {"Plus, Minus", "auf die Bildmitte zoomen"},
        {"Doppelklick ins Bild", "alles zeigen"},
        {"Doppelklick auf eine Ebene", "auf diese Ebene zoomen"},
        {"Beim Messen: Klick", "Punkt setzen; Doppelklick oder rechte Taste schließt ab"},
        {"Beim Messen: ziehen", "Rechteck aufziehen, sonst die Ansicht bewegen"},
        {"Ecke einer Messung ziehen", "verschieben, auch nachträglich"},
        {"Ebene in der Liste ziehen", "Reihenfolge ändern"},
        {"Rechte Maustaste auf einer Ebene", "ihr Menü mit den Auswertungen"},
        {"Klick auf die Koordinate unten", "ihre Schreibweise wechseln"},
        {"Dateien auf das Fenster ziehen", "öffnen"},
    };

    /** Ein schmaler Abstand nach Tabellen und Hinweisen; ein leerer Absatz wäre in Swing eine ganze Zeile hoch. */
    private static final String GAP = "<p style='margin:0;font-size:5pt'>&nbsp;</p>";

    private static final Pattern INLINE = Pattern.compile("`([^`]+)`|\\*\\*([^*]+)\\*\\*|\\[([^\\]]+)\\]\\(([a-z0-9_-]+)\\)");

    private final List<Chapter> chapters;

    private HelpBook(List<Chapter> chapters) {
        this.chapters = List.copyOf(chapters);
    }

    /** Liest {@code hilfe.txt} aus dem Programm. */
    static HelpBook load() {
        try (InputStream in = HelpBook.class.getResourceAsStream("hilfe.txt")) {
            if (in == null) {
                throw new IOException("hilfe.txt fehlt im Programm");
            }
            return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static HelpBook parse(List<String> text) {
        List<Chapter> out = new ArrayList<>();
        String id = null;
        String title = null;
        String keys = null;
        List<String> lines = new ArrayList<>();
        for (String line : text) {
            if (line.startsWith("@ ")) {
                if (id != null) {
                    out.add(new Chapter(id, title, keys, List.copyOf(lines)));
                }
                String[] head = line.substring(2).split("\\|", -1);
                id = head[0].strip();
                title = head.length > 1 ? head[1].strip() : id;
                keys = head.length > 2 ? head[2].strip() : "";
                lines.clear();
            } else if (id != null) {
                lines.add(line.stripTrailing());
            }
        }
        if (id != null) {
            out.add(new Chapter(id, title, keys, List.copyOf(lines)));
        }
        return new HelpBook(out);
    }

    List<Chapter> chapters() { return chapters; }

    Chapter find(String id) {
        return chapters.stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ Suchen

    /**
     * Kleinbuchstaben ohne Akzente, Zeichen für Zeichen: Umlaute zählen wie a, o und u. Die Länge bleibt dieselbe, damit
     * eine Fundstelle im gefalteten Text auch im angezeigten an derselben Stelle liegt.
     */
    static String fold(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            String low = String.valueOf(c).toLowerCase(Locale.GERMAN);
            char l = low.length() == 1 ? low.charAt(0) : c;
            String base = Normalizer.normalize(String.valueOf(l), Normalizer.Form.NFD);
            out.append(base.isEmpty() ? l : base.charAt(0));
        }
        return out.toString();
    }

    /** Die Wörter einer Suche, gefaltet. */
    static List<String> words(String query) {
        return Arrays.stream(fold(query).split("[\\s,;]+")).filter(w -> !w.isBlank()).toList();
    }

    /**
     * Die Kapitel, in denen jedes Wort der Suche vorkommt. Vorn stehen die mit allen Wörtern im Titel, dann in den
     * Stichwörtern, dann im Text; jeweils zuerst die, in denen es ganze Wörter sind. Eine leere Suche liefert alle Kapitel.
     */
    List<Chapter> search(String query, Befehle commands) {
        List<String> words = words(query);
        if (words.isEmpty()) {
            return chapters;
        }
        List<List<Chapter>> ranks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ranks.add(new ArrayList<>());
        }
        for (Chapter c : chapters) {
            String title = fold(c.title());
            String keys = title + " " + fold(c.keywords());
            String all = keys + " " + fold(plain(c, commands));
            String[] places = {title, keys, all};
            for (int p = 0; p < places.length; p++) {
                String place = places[p];
                if (words.stream().allMatch(w -> whole(place, w))) {
                    ranks.get(2 * p).add(c);
                    break;
                }
                if (words.stream().allMatch(place::contains)) {
                    ranks.get(2 * p + 1).add(c);
                    break;
                }
            }
        }
        List<Chapter> out = new ArrayList<>();
        ranks.forEach(out::addAll);
        return out;
    }

    /** Ob {@code word} in {@code text} als ganzes Wort steht. */
    private static boolean whole(String text, String word) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])").matcher(text).find();
    }

    /** Der Text eines Kapitels ohne Auszeichnung, mit den erzeugten Teilen. */
    String plain(Chapter c, Befehle commands) {
        String html = html(c, commands, Look.text(), Look.quiet(), Look.deep());
        return html.replaceAll("<[^>]+>", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&nbsp;", " ");
    }

    // ------------------------------------------------------------------ Darstellen

    /** Das Kapitel als HTML für {@link javax.swing.JEditorPane}, in den Farben des Themas. */
    String html(Chapter c, Befehle commands) {
        return html(c, commands, Look.text(), Look.quiet(), Look.deep());
    }

    private String html(Chapter c, Befehle commands, Color text, Color quiet, Color back) {
        StringBuilder sb = new StringBuilder();
        sb.append("<html><head><style>")
                .append("body{font-family:SansSerif;font-size:13pt;color:").append(hex(text)).append(";background-color:").append(hex(back))
                .append(";margin:4px 14px 14px 8px}")
                .append("h1{font-size:19pt;color:").append(hex(Look.GOLD)).append(";margin:6px 0 10px 0}")
                .append("h2{font-size:14pt;color:").append(hex(Look.GOLD)).append(";margin:10px 0 4px 0}")
                .append("p{margin:0 0 9px 0}ul{margin:0 0 9px 20px}li{margin:0 0 4px 0}")
                .append("a{color:").append(hex(Look.primary())).append("}")
                .append("span.k{font-family:Monospaced;color:").append(hex(Look.GOLD)).append("}")
                .append("td{font-size:12pt;vertical-align:top}td.h{color:").append(hex(Look.GOLD)).append(";font-weight:bold}")
                .append("td.q{color:").append(hex(quiet)).append("}")
                .append("</style></head><body>");
        sb.append("<h1>").append(escape(c.title())).append("</h1>");
        List<String> block = new ArrayList<>();
        for (String line : c.lines()) {
            if (line.isBlank()) {
                flush(block, sb, back);
            } else if (line.strip().equals("{{tasten}}")) {
                flush(block, sb, back);
                keys(sb, commands, back);
            } else if (line.strip().equals("{{funktionen}}")) {
                flush(block, sb, back);
                functions(sb, back);
            } else {
                block.add(line);
            }
        }
        flush(block, sb, back);
        return sb.append("</body></html>").toString();
    }

    /** Ein Absatz, eine Liste, eine Tabelle oder ein Hinweis. */
    private static void flush(List<String> block, StringBuilder sb, Color back) {
        if (block.isEmpty()) {
            return;
        }
        String first = block.get(0);
        if (first.startsWith("- ")) {
            sb.append("<ul>");
            for (String l : block) {
                sb.append("<li>").append(inline(l.startsWith("- ") ? l.substring(2) : l)).append("</li>");
            }
            sb.append("</ul>");
        } else if (first.startsWith("| ")) {
            List<String[]> rows = new ArrayList<>();
            for (String l : block) {
                rows.add(Arrays.stream(l.substring(2).split(" \\| ", -1)).map(String::strip).toArray(String[]::new));
            }
            table(sb, rows, back);
        } else if (first.startsWith("> ")) {
            sb.append("<table width='100%' cellspacing='0' cellpadding='8'><tr><td bgcolor='").append(hex(mix(back, Look.GOLD, 0.12)))
                    .append("'>");
            sb.append(inline(String.join(" ", block.stream().map(l -> l.startsWith("> ") ? l.substring(2) : l).toList())));
            sb.append("</td></tr></table>").append(GAP);
        } else {
            sb.append("<p>").append(inline(String.join(" ", block))).append("</p>");
        }
        block.clear();
    }

    private static void table(StringBuilder sb, List<String[]> rows, Color back) {
        sb.append("<table cellspacing='0' cellpadding='5' width='100%'>");
        for (int r = 0; r < rows.size(); r++) {
            sb.append("<tr>");
            String[] cells = rows.get(r);
            for (int i = 0; i < cells.length; i++) {
                String bg = r == 0 ? "" : " bgcolor='" + hex(mix(back, Look.text(), r % 2 == 0 ? 0.03 : 0.07)) + "'";
                sb.append("<td").append(r == 0 ? " class='h'" : i > 0 && cells.length > 2 && i == cells.length - 1 ? " class='q'" : "").append(bg).append(">")
                        .append(inline(cells[i])).append("</td>");
            }
            sb.append("</tr>");
        }
        sb.append("</table>").append(GAP);
    }

    /** Tasten, Fettes und Verweise im Text. */
    static String inline(String s) {
        StringBuilder out = new StringBuilder();
        Matcher m = INLINE.matcher(s);
        int at = 0;
        while (m.find()) {
            out.append(escape(s.substring(at, m.start())));
            if (m.group(1) != null) {
                out.append("<span class='k'>").append(escape(m.group(1))).append("</span>");
            } else if (m.group(2) != null) {
                out.append("<b>").append(inline(m.group(2))).append("</b>");
            } else {
                out.append("<a href='kapitel:").append(m.group(4)).append("'>").append(escape(m.group(3))).append("</a>");
            }
            at = m.end();
        }
        return out.append(escape(s.substring(at))).toString();
    }

    /** Maus und alle Befehle der Menüs mit Taste und Erklärung, so wie das Programm sie gerade kennt. */
    private static void keys(StringBuilder sb, Befehle commands, Color back) {
        sb.append("<h2>Maus</h2>");
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Eingabe", "Wirkung"});
        for (String[] m : MOUSE) {
            rows.add(new String[] {m[0], m[1]});
        }
        table(sb, rows, back);
        if (commands == null) {
            return;
        }
        for (String group : commands.gruppen()) {
            List<Befehl> shown = commands.inGruppe(group).stream().filter(Befehl::imMenue).toList();
            if (shown.isEmpty()) {
                continue;
            }
            sb.append("<h2>Menü ").append(escape(group.replace("/", " › "))).append("</h2>");
            rows = new ArrayList<>();
            rows.add(new String[] {"Taste", "Befehl", "Was er tut"});
            for (Befehl b : shown) {
                String help = b.hilfe() == null ? "" : b.hilfe();
                rows.add(new String[] {b.taste == null ? "" : "`" + Shortcuts.label(b.taste) + "`", b.name.replace("`", "'"), help.replace("`", "'")});
            }
            table(sb, rows, back);
        }
    }

    /** Die Funktionen des Rasterrechners, wie {@link Formula} sie kennt. */
    private static void functions(StringBuilder sb, Color back) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Funktion", "Wirkung"});
        for (Map.Entry<String, String> f : Formula.functions().entrySet()) {
            rows.add(new String[] {"`" + f.getKey() + "`", f.getValue()});
        }
        table(sb, rows, back);
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    private static Color mix(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
}
