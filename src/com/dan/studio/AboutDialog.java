package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;

import com.dan.fDialog.FDialog;
import com.dan.flabel.FLabel;

/**
 * Fenster „Über GeoTIFF Studio“: Symbol, Name, Version und Urheber, die Quellen fremder Daten und Bibliotheken und die
 * Umgebung, in der das Programm gerade läuft. „Kopieren“ legt alles als Text in die Zwischenablage, etwa für eine
 * Fehlermeldung.
 */
final class AboutDialog {

    final FDialog dialog;
    private final Studio studio;

    private AboutDialog(Window owner, Studio studio) {
        this.studio = studio;
        dialog = Dialogs.window(owner, "Über " + AppInfo.name(), 780, 700, false);
    }

    static AboutDialog show(Window owner, Studio studio) {
        AboutDialog d = new AboutDialog(owner, studio);
        d.build();
        Dialogs.show(d.dialog);
        return d;
    }

    /** Woher fremde Daten und Bibliotheken stammen. */
    static Map<String, String> sources() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Koordinatensysteme", "Abgeleitet aus dem EPSG-Register der IOGP (epsg.org), Fassung 12.029, über die Datenbank von PROJ (proj.org)");
        m.put("Oberfläche", "FStyle und Steuerhaus, vom selben Urheber");
        m.put("Oracle", "Oracle JDBC (ojdbc11) für die Verbindung zur Datenbank, unter den Oracle Free Use Terms and Conditions");
        m.put("Laufzeit", "Java " + System.getProperty("java.version") + " von " + System.getProperty("java.vendor"));
        return m;
    }

    /** Wo und womit das Programm gerade läuft. */
    Map<String, String> environment() {
        Map<String, String> m = new LinkedHashMap<>();
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) >> 20;
        m.put("Einstellungen", studio.settings.getFolder().getAbsolutePath());
        m.put("Programm", program());
        m.put("Speicher", String.format(Locale.GERMANY, "%,d MB belegt, höchstens %,d MB", used, rt.maxMemory() >> 20));
        m.put("System", System.getProperty("os.name") + " " + System.getProperty("os.version") + ", " + rt.availableProcessors() + " Prozessorkerne");
        return m;
    }

    private static String program() {
        try {
            return new File(AboutDialog.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsolutePath();
        } catch (Exception ex) {
            return "unbekannt";
        }
    }

    /** Alles als Text, wie „Kopieren“ es ablegt. */
    String text() {
        StringBuilder sb = new StringBuilder(AppInfo.name()).append(' ').append(AppInfo.version()).append('\n').append(AppInfo.copyright()).append("\n\n");
        sources().forEach((k, v) -> sb.append(k).append(": ").append(v).append('\n'));
        sb.append('\n');
        environment().forEach((k, v) -> sb.append(k).append(": ").append(v).append('\n'));
        return sb.toString();
    }

    private void build() {
        BufferedImage icon = AppIcon.paint(112, AppIcon.DEFAULT);
        JLabel symbol = new JLabel(new ImageIcon(icon));
        JPanel title = new JPanel();
        title.setLayout(new javax.swing.BoxLayout(title, javax.swing.BoxLayout.Y_AXIS));
        title.setOpaque(false);
        FLabel name = Dialogs.label(AppInfo.name(), Look.GOLD);
        name.setFont(Look.bold(26f));
        title.add(javax.swing.Box.createVerticalStrut(10));
        title.add(name);
        title.add(javax.swing.Box.createVerticalStrut(6));
        title.add(Dialogs.label("Version " + AppInfo.version(), Look.text()));
        title.add(Dialogs.label(AppInfo.copyright(), Look.text()));
        title.add(javax.swing.Box.createVerticalStrut(6));
        title.add(Dialogs.label("GeoTIFF als Karte und 3D-Gelände: auswerten, messen, umrechnen, exportieren", Look.quiet()));
        JPanel head = new JPanel(new BorderLayout(18, 0));
        head.setOpaque(false);
        head.add(symbol, BorderLayout.WEST);
        head.add(title, BorderLayout.CENTER);

        JEditorPane body = new JEditorPane();
        body.setEditable(false);
        body.setContentType("text/html");
        body.setBorder(BorderFactory.createEmptyBorder());
        body.setBackground(Look.deep());
        body.setText(html());
        com.dan.ftable.FScrollPane scroll = new com.dan.ftable.FScrollPane(body);
        scroll.setPreferredSize(new Dimension(720, 420));

        JPanel pane = dialog.getComponentPane();
        pane.add(head, BorderLayout.NORTH);
        pane.add(scroll, BorderLayout.CENTER);
        pane.add(Dialogs.buttons(Dialogs.button("Einstellungsordner öffnen", this::openFolder), Dialogs.button("Kopieren", () -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text()), null);
            studio.say("Angaben zum Programm kopiert", Studio.Tone.INFO);
        }), Dialogs.button("Schließen", dialog::dispose)), BorderLayout.SOUTH);
        body.setCaretPosition(0);
    }

    private String html() {
        String gold = String.format("#%02x%02x%02x", Look.GOLD.getRed(), Look.GOLD.getGreen(), Look.GOLD.getBlue());
        String quiet = String.format("#%02x%02x%02x", Look.quiet().getRed(), Look.quiet().getGreen(), Look.quiet().getBlue());
        String text = String.format("#%02x%02x%02x", Look.text().getRed(), Look.text().getGreen(), Look.text().getBlue());
        StringBuilder sb = new StringBuilder("<html><body style='font-family:SansSerif;font-size:12pt;color:" + text + ";margin:6px 10px'>");
        sb.append("<p>Das Programm und sein Quelltext sind urheberrechtlich geschützt. Ohne Erlaubnis des Urhebers darf es weder ganz noch")
                .append(" in Teilen vervielfältigt, verändert oder weitergegeben werden. Für fremde Bestandteile gelten deren eigene Bedingungen.</p>");
        section(sb, "Quellen", sources(), gold, quiet);
        section(sb, "Umgebung", environment(), gold, quiet);
        return sb.append("</body></html>").toString();
    }

    private static void section(StringBuilder sb, String title, Map<String, String> rows, String gold, String quiet) {
        sb.append("<p style='color:").append(gold).append(";font-weight:bold;font-size:13pt;margin-top:10px'>").append(title).append("</p>");
        sb.append("<table cellspacing='0' cellpadding='4'>");
        rows.forEach((k, v) -> sb.append("<tr><td valign='top' style='color:").append(quiet).append("' width='150'>").append(HelpBook.escape(k))
                .append("</td><td>").append(HelpBook.escape(v)).append("</td></tr>"));
        sb.append("</table>");
    }

    private void openFolder() {
        File folder = studio.settings.getFolder();
        try {
            folder.mkdirs();
            Desktop.getDesktop().open(folder);
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException ex) {
            studio.say("Der Ordner ließ sich nicht öffnen: " + folder, Studio.Tone.ERROR);
        }
    }
}
