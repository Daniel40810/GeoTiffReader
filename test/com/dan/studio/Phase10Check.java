package com.dan.studio;

import java.awt.Window;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.swing.JDialog;

import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;

/**
 * Prüflauf der Phase 10 (Version 1.0), in NetBeans mit Umschalt+F6.
 * <p>
 * Ohne Fenster: die Hilfe (Kapitel, Verweise, jede genannte Taste gibt es, jeder Befehl ist erklärt, die Suche findet),
 * Version und Urheber aus einer Quelle für Programm, {@code build.xml} und {@code LICENSE}, die README mit ihren Bildern,
 * {@code .gitignore} und {@code lib/}. Im Programm: Hilfe, Tastenliste und Über-Fenster über Menü und Taste.
 * <p>
 * Ob alle Maßstäbe erfüllt sind, zeigt {@link Gesamtpruefung}: Sie ruft die Prüfläufe aller Phasen nacheinander auf.
 */
final class Phase10Check extends Bench {

    private static final Path ROOT = Path.of(".");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\(([a-z0-9_-]+)\\)");
    private static final Pattern KEY = Pattern.compile("`([^`]+)`");
    /** Tasten, die keine Befehle sind, sondern in den Ansichten, Feldern oder beim Messen gelten. */
    private static final Set<String> VIEW_KEYS = Set.of("+", "-", "Eingabe", "Rücktaste", "Esc");

    private Phase10Check() { }

    public static void main(String[] args) throws Exception {
        run("Phase10Check", () -> {
            System.out.println("Hilfe");
            HelpBook book = HelpBook.load();
            chapters(book);
            launch();
            Befehle commands = window.getCommands();
            keysExist(book, commands);
            explained(book, commands);
            search(book, commands);
            System.out.println("\nVersion, Urheber und Lizenz");
            version();
            System.out.println("\nREADME, Werkbuch und Repository");
            readme();
            repository();
            System.out.println("\nIm Programm");
            program(commands);
        });
    }

    // ------------------------------------------------------------------ Hilfe

    private static void chapters(HelpBook book) {
        Set<String> ids = new HashSet<>();
        List<String> twice = new ArrayList<>();
        List<String> empty = new ArrayList<>();
        List<String> broken = new ArrayList<>();
        for (HelpBook.Chapter c : book.chapters()) {
            if (!ids.add(c.id())) {
                twice.add(c.id());
            }
            if (c.title().isBlank() || c.keywords().isBlank() || c.lines().stream().noneMatch(l -> !l.isBlank())) {
                empty.add(c.id());
            }
        }
        for (HelpBook.Chapter c : book.chapters()) {
            for (String line : c.lines()) {
                Matcher m = LINK.matcher(line);
                while (m.find()) {
                    if (!ids.contains(m.group(2))) {
                        broken.add(c.id() + " → " + m.group(2));
                    }
                }
            }
        }
        report(book.chapters().size() + " Kapitel, jedes mit Titel, Stichwörtern und Text, keine Kennung doppelt", book.chapters().size() >= 20 && twice.isEmpty()
                && empty.isEmpty(), twice + " " + empty);
        report("Jeder Verweis zwischen den Kapiteln führt zu einem vorhandenen", broken.isEmpty(), broken);
        boolean generated = book.find("tasten").lines().contains("{{tasten}}") && book.find("rechner").lines().contains("{{funktionen}}");
        report("Tastenliste und Funktionen des Rasterrechners entstehen aus dem Programm selbst", generated, "Platzhalter fehlen");
    }

    /** Jede Taste, die der Hilfetext nennt, gibt es als Befehl oder in den Ansichten. */
    private static void keysExist(HelpBook book, Befehle commands) {
        Set<String> known = new HashSet<>(VIEW_KEYS);
        for (int i = 1; i <= 9; i++) {
            known.add("Strg+" + i); // die zuletzt geöffneten Dateien; diese Befehle gibt es erst, wenn es solche Dateien gibt
        }
        for (Befehl b : commands.alle()) {
            if (b.taste != null) {
                known.add(Shortcuts.label(b.taste));
            }
        }
        Set<String> unknown = new TreeSet<>();
        int n = 0;
        for (HelpBook.Chapter c : book.chapters()) {
            for (String line : c.lines()) {
                Matcher m = KEY.matcher(line);
                while (m.find()) {
                    String k = m.group(1);
                    if (!isKey(k)) {
                        continue;
                    }
                    n++;
                    if (!known.contains(k)) {
                        unknown.add(c.id() + ": " + k);
                    }
                }
            }
        }
        report(n + " Tasten im Hilfetext, jede ist wirklich belegt", unknown.isEmpty() && n > 80, unknown);
    }

    private static boolean isKey(String k) {
        return k.matches("(Strg|Alt|Umschalt)\\+.+") || k.matches("F\\d{1,2}") || Set.of("Entf", "Pos1", "Esc", "Eingabe", "Rücktaste", "+", "-").contains(k);
    }

    /** Jeder Befehl im Menü steht mit Taste in der Tastenliste und ist erklärt: im Hilfetext oder mit eigener Erklärung. */
    private static void explained(HelpBook book, Befehle commands) {
        String all = String.join("\n", book.chapters().stream().filter(c -> !c.id().equals("tasten")).flatMap(c -> c.lines().stream()).toList());
        String keys = book.plain(book.find("tasten"), commands);
        List<String> missing = new ArrayList<>();
        List<String> silent = new ArrayList<>();
        int menu = 0;
        for (Befehl b : commands.alle()) {
            if (!b.imMenue()) {
                continue;
            }
            menu++;
            String label = b.taste == null ? null : Shortcuts.label(b.taste);
            if (label == null || !keys.contains(label) || !keys.contains(b.name)) {
                missing.add(b.name);
            }
            boolean inText = label != null && all.contains("`" + label + "`");
            if (!inText && (b.hilfe() == null || b.hilfe().isBlank())) {
                silent.add(b.name + " (" + label + ")");
            }
        }
        report("Alle " + menu + " Befehle der Menüs stehen mit ihrer Taste in der Tastenliste der Hilfe", missing.isEmpty(), missing);
        report("Jeder davon ist erklärt: im Hilfetext mit seiner Taste oder mit eigener Erklärung in der Liste", silent.isEmpty(), silent);
    }

    private static void search(HelpBook book, Befehle commands) {
        List<String> wrong = new ArrayList<>();
        String[][] cases = {
            {"Höhenlinien", "hoehenlinien"}, {"hohenlinien", "hoehenlinien"}, {"strg+t", "export"}, {"passwort", "oracle"},
            {"volumen halde", "volumen"}, {"BigTIFF", "formate"}, {"wurzel", "rechner"}, {"Über", "ueber"}, {"kartenblatt pdf", "export"},
        };
        for (String[] c : cases) {
            List<HelpBook.Chapter> found = book.search(c[0], commands);
            if (found.isEmpty() || !found.get(0).id().equals(c[1])) {
                wrong.add(c[0] + " → " + (found.isEmpty() ? "nichts" : found.get(0).id()));
            }
        }
        boolean nothing = book.search("xylophon", commands).isEmpty();
        boolean all = book.search("  ", commands).size() == book.chapters().size();
        boolean sameLength = HelpBook.fold("Größe Übersicht ÄÖÜ é").length() == "Größe Übersicht ÄÖÜ é".length();
        report("Die Suche findet zuerst das passende Kapitel, auch ohne Umlaute; Unbekanntes findet nichts, leer zeigt alles", wrong.isEmpty() && nothing
                && all && sameLength, wrong + " " + nothing + " " + all + " " + sameLength);
    }

    // ------------------------------------------------------------------ Version

    private static void version() throws IOException {
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(ROOT.resolve("src/com/dan/studio/version.properties"), StandardCharsets.UTF_8)) {
            p.load(in);
        }
        String build = Files.readString(ROOT.resolve("build.xml"));
        boolean one = AppInfo.version().equals(p.getProperty("version")) && AppInfo.version().matches("\\d+\\.\\d+\\.\\d+")
                && build.contains("<property file=\"src/com/dan/studio/version.properties\" prefix=\"app\"/>")
                && build.contains("name=\"exe.version\" value=\"${app.version}\"") && !build.matches("(?s).*name=\"exe.version\" value=\"\\d.*");
        report("Version " + AppInfo.version() + " steht an einer Stelle; Programm und .exe lesen sie dort", one, AppInfo.version() + " / " + p);
        String license = Files.readString(ROOT.resolve("LICENSE"));
        boolean rights = license.contains("Alle Rechte vorbehalten") && license.contains(AppInfo.year()) && license.contains(AppInfo.author())
                && license.contains("EPSG") && license.contains("ojdbc11");
        report("LICENSE: " + AppInfo.copyright() + " samt den fremden Bestandteilen", rights, "LICENSE unvollständig");
    }

    // ------------------------------------------------------------------ README und Repository

    private static void readme() throws IOException {
        String readme = Files.readString(ROOT.resolve("README.md"));
        Set<String> used = new LinkedHashSet<>();
        Matcher m = Pattern.compile("docs/bilder/([A-Za-z0-9_.-]+\\.png)").matcher(readme);
        while (m.find()) {
            used.add(m.group(1));
        }
        Set<String> present = new TreeSet<>();
        try (Stream<Path> s = Files.list(ROOT.resolve("docs/bilder"))) {
            s.map(x -> x.getFileName().toString()).filter(x -> x.endsWith(".png")).forEach(present::add);
        }
        Set<String> missing = new TreeSet<>(used);
        missing.removeAll(present);
        Set<String> orphans = new TreeSet<>(present);
        orphans.removeAll(used);
        report(used.size() + " Bilder in der README, jedes vorhanden, keines übrig", missing.isEmpty() && orphans.isEmpty(), "fehlt " + missing + ", übrig " + orphans);
        List<String> wide = new ArrayList<>();
        for (String name : used) {
            if (name.startsWith("symbol_") || name.equals("banner.png")) {
                continue;
            }
            java.awt.image.BufferedImage im = javax.imageio.ImageIO.read(ROOT.resolve("docs/bilder").resolve(name).toFile());
            if (im == null || im.getWidth() != 1600) {
                wide.add(name + " " + (im == null ? "?" : im.getWidth()));
            }
        }
        report("Alle Bilder des Rundgangs einheitlich 1600 Bildpunkte breit, im selben Rahmen", wide.isEmpty(), wide);
        boolean mentions = readme.contains("Version " + AppInfo.version()) && readme.contains("F1") && readme.contains("Hilfe")
                && readme.contains("Alle Rechte vorbehalten") && readme.contains("Phase10Check") && readme.contains("Gesamtpruefung");
        report("README nennt Version, Hilfe, Lizenz und alle Prüfläufe", mentions, "fehlt");
        String werkbuch = Files.readString(ROOT.resolve("docs/WERKBUCH.md"));
        report("Werkbuch: alle zehn Phasen erledigt", Pattern.compile("### Phase \\d+: .* \\(erledigt").matcher(werkbuch).results().count() == 10,
                "nicht alle Phasen als erledigt markiert");
    }

    private static void repository() throws IOException {
        List<String> ignore = Files.readAllLines(ROOT.resolve(".gitignore"));
        report(".gitignore hält build/ und dist/ aus der Versionsverwaltung", ignore.contains("/build/") && ignore.contains("/dist/"), ignore);
        String props = Files.readString(ROOT.resolve("nbproject/project.properties"));
        Set<String> jars = new TreeSet<>();
        try (Stream<Path> s = Files.list(ROOT.resolve("lib"))) {
            s.map(x -> x.getFileName().toString()).filter(x -> x.endsWith(".jar")).forEach(jars::add);
        }
        Set<String> listed = new TreeSet<>();
        Matcher m = Pattern.compile("file\\.reference\\.([A-Za-z0-9_.-]+\\.jar)=").matcher(props);
        while (m.find()) {
            listed.add(m.group(1));
        }
        report("lib/ enthält genau die Bibliotheken, die das Projekt nutzt: " + jars, jars.equals(listed), "lib " + jars + ", Projekt " + listed);
    }

    // ------------------------------------------------------------------ Im Programm

    private static void program(Befehle commands) throws Exception {
        List<String> keys = new ArrayList<>();
        for (String[] k : new String[][] {{"help.help", "F1"}, {"help.keys", "shift F1"}, {"help.about", "ctrl F1"}}) {
            Befehl b = commands.finde(k[0]);
            if (b == null || !k[1].equals(b.taste) || !b.imMenue() || !b.gruppe.equals("Hilfe")) {
                keys.add(k[0]);
            }
        }
        report("Menü Hilfe: Hilfe (F1), Tasten und Maus (Umschalt+F1), Über (Strg+F1)", keys.isEmpty(), keys);

        run("help.help");
        HelpWindow[] h = {null};
        ui(() -> h[0] = HelpWindow.current());
        boolean opened = h[0] != null && h[0].dialog.isVisible() && "start".equals(h[0].currentId()) && h[0].listed().size() == h[0].book().chapters().size();
        ui(() -> h[0].search.setText("Höhenlinien beschriften"));
        int[] hits = {0};
        List<String> listed = new ArrayList<>();
        ui(() -> {
            hits[0] = h[0].hitCount();
            listed.addAll(h[0].listed());
        });
        boolean searched = !listed.isEmpty() && listed.get(0).equals("Höhenlinien") && hits[0] > 0;
        run("help.keys");
        HelpWindow[] again = {null};
        String[] id = {null};
        ui(() -> {
            again[0] = HelpWindow.current();
            id[0] = again[0].currentId();
        });
        boolean once = again[0] == h[0] && "tasten".equals(id[0]);
        report("F1 öffnet die Hilfe am Anfang; die Suche filtert und markiert; Umschalt+F1 holt dasselbe Fenster zur Tastenliste", opened && searched && once,
                opened + " " + searched + " " + listed + " " + hits[0] + " " + once + " " + id[0]);
        ui(() -> h[0].dialog.dispose());

        run("help.about");
        settled();
        String[] text = {""};
        boolean[] shown = {false};
        ui(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof JDialog d && d.isVisible() && d.getTitle() != null && d.getTitle().startsWith("Über")) {
                    shown[0] = true;
                    d.dispose();
                }
            }
            text[0] = new AboutDialogText().get();
        });
        boolean about = shown[0] && text[0].contains(AppInfo.version()) && text[0].contains(AppInfo.copyright())
                && text[0].contains(studio.settings.getFolder().getAbsolutePath()) && text[0].contains("EPSG");
        report("Strg+F1 zeigt Version, Urheber, Quellen und den Ordner der Einstellungen", about, shown[0] + " " + text[0]);
    }

    /** Der Text, den „Kopieren“ im Über-Fenster ablegt. */
    private static final class AboutDialogText {
        String get() {
            AboutDialog d = AboutDialog.show(window.frame, studio);
            String t = d.text();
            d.dialog.dispose();
            return t;
        }
    }
}
