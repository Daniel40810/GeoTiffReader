package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Window;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.swing.JPanel;
import javax.swing.JTextArea;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcombobox.FComboBox;
import com.dan.ftextfield.FTextfield;
import com.dan.georaster.Profile;

/**
 * Fenster „Verbindungen“: Profile für Oracle anlegen, ändern, entfernen und prüfen. Das gewählte Profil gilt danach für
 * Laden, Speichern und Paletten. Passwörter stehen hier nicht; sie werden beim ersten Verbinden erfragt.
 */
final class ConnectionDialog {

    private final Studio studio;
    private final OracleLink link;
    final FDialog dialog;
    private final FComboBox choice = new FComboBox();
    private final FTextfield name = new FTextfield();
    private final FTextfield host = new FTextfield();
    private final FTextfield port = new FTextfield();
    private final FTextfield service = new FTextfield();
    private final FTextfield user = new FTextfield();
    /** Antwort der Datenbank oder Grund, warum etwas nicht geht: bricht um und hält drei Zeilen Platz, damit sich nichts verschiebt. */
    final JTextArea status = new JTextArea(3, 10) {
        private static final long serialVersionUID = 1L;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(super.getPreferredSize().width, getRowHeight() * getRows());
        }
    };
    private final List<Profile> profiles;
    private final List<Profile> saved;
    private final Background<String> work = new Background<>();
    private int current = -1;
    private boolean filling;

    private ConnectionDialog(Window owner, Studio studio, OracleLink link) {
        this.studio = studio;
        this.link = link;
        saved = link.profiles();
        profiles = new ArrayList<>(saved);
        dialog = Dialogs.window(owner, "Verbindungen zu Oracle", 720, 600, false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setEditable(false);
        status.setFocusable(false);
        status.setOpaque(false);
        status.setBorder(null);
        status.setFont(Dialogs.label("", Look.text()).getFont());
    }

    static ConnectionDialog show(Window owner, Studio studio, OracleLink link) {
        ConnectionDialog d = new ConnectionDialog(owner, studio, link);
        d.open();
        return d;
    }

    private void open() {
        for (FTextfield f : new FTextfield[] {name, host, port, service, user}) {
            f.setPreferredSize(new Dimension(300, 40));
        }
        JPanel grid = Dialogs.grid();
        int row = 0;
        JPanel pick = new JPanel(new BorderLayout(6, 0));
        pick.setOpaque(false);
        pick.add(choice, BorderLayout.CENTER);
        pick.add(Dialogs.buttons(Dialogs.button("Neu", this::add), Dialogs.button("Entfernen", this::remove)), BorderLayout.EAST);
        Dialogs.row(grid, row++, Dialogs.label("Profil", Look.quiet()), pick);
        Dialogs.row(grid, row++, Dialogs.label("Name", Look.quiet()), name);
        Dialogs.row(grid, row++, Dialogs.label("Rechner", Look.quiet()), host);
        Dialogs.row(grid, row++, Dialogs.label("Port", Look.quiet()), port);
        Dialogs.row(grid, row++, Dialogs.label("Dienst", Look.quiet()), service);
        Dialogs.row(grid, row++, Dialogs.label("Benutzer", Look.quiet()), user);
        Dialogs.row(grid, row, Dialogs.label("", Look.quiet()), status);
        refill(profiles.indexOf(link.active()));
        choice.addActionListener(e -> {
            if (!filling && choice.getSelectedIndex() >= 0 && choice.getSelectedIndex() != current) {
                if (keep() != null) {
                    current = choice.getSelectedIndex();
                    show(profiles.get(current));
                } else {
                    refill(current);
                }
            }
        });
        JPanel top = new JPanel(new BorderLayout(0, 8));
        top.setOpaque(false);
        top.add(grid, BorderLayout.NORTH);
        JPanel notes = new JPanel(new java.awt.GridLayout(2, 1, 0, 2));
        notes.setOpaque(false);
        notes.add(Dialogs.label("Das gewählte Profil gilt für Laden, Speichern und Paletten.", Look.quiet()));
        notes.add(Dialogs.label("Das Passwort wird je Programmlauf erfragt und nie gespeichert.", Look.quiet()));
        top.add(notes, BorderLayout.SOUTH);
        FButton test = Dialogs.button("Verbindung prüfen", this::test);
        FButton cancel = Dialogs.button("Abbrechen", dialog::dispose);
        FButton ok = Dialogs.button("Übernehmen", () -> {
            if (apply()) {
                dialog.dispose();
            }
        });
        dialog.getComponentPane().add(top, BorderLayout.CENTER);
        dialog.getComponentPane().add(Dialogs.buttons(test, cancel, ok), BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(ok);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                work.cancel();
            }
        });
        Dialogs.show(dialog);
    }

    /** Füllt die Auswahl neu und zeigt Profil {@code index}. */
    private void refill(int index) {
        filling = true;
        choice.removeAllItems();
        for (Profile p : profiles) {
            choice.addItem(p.name());
        }
        current = Math.max(0, Math.min(index, profiles.size() - 1));
        choice.setSelectedIndex(current);
        filling = false;
        show(profiles.get(current));
    }

    private void show(Profile p) {
        name.setText(p.name());
        host.setText(p.host());
        port.setText(Integer.toString(p.port()));
        service.setText(p.service());
        user.setText(p.user());
    }

    /** Übernimmt die Felder ins gerade gezeigte Profil; {@code null}, wenn sie so nicht gehen (der Grund steht im Fenster). */
    private Profile keep() {
        String n = name.getText().strip();
        if (n.isEmpty()) {
            fail("Das Profil braucht einen Namen");
            return null;
        }
        for (int i = 0; i < profiles.size(); i++) {
            if (i != current && profiles.get(i).name().equals(n)) {
                fail("Ein Profil „" + n + "“ gibt es schon");
                return null;
            }
        }
        if (service.getText().isBlank() || user.getText().isBlank()) {
            fail("Dienst und Benutzer sind nötig, etwa PDBORCL und DB02");
            return null;
        }
        int number;
        try {
            number = Integer.parseInt(port.getText().strip());
        } catch (NumberFormatException ex) {
            number = -1;
        }
        if (number < 1 || number > 65535) {
            fail("Der Port ist eine Zahl von 1 bis 65535, meist 1521");
            return null;
        }
        Profile p = new Profile(n, host.getText(), number, service.getText(), user.getText());
        profiles.set(current, p);
        say("", Look.quiet());
        if (!n.equals(choice.getItemAt(current))) {
            refill(current);
        }
        return p;
    }

    private void add() {
        if (keep() == null) {
            return;
        }
        if (profiles.size() >= StudioSettings.MAX_PROFILES) {
            fail("Mehr als " + StudioSettings.MAX_PROFILES + " Profile gehen nicht");
            return;
        }
        profiles.add(new Profile(unique("Neues Profil"), "localhost", 1521, "PDBORCL", ""));
        refill(profiles.size() - 1);
    }

    private String unique(String base) {
        String n = base;
        for (int i = 2; ; i++) {
            String candidate = n;
            if (profiles.stream().noneMatch(p -> p.name().equals(candidate))) {
                return n;
            }
            n = base + " " + i;
        }
    }

    private void remove() {
        if (profiles.size() <= 1) {
            fail("Ein Profil bleibt immer");
            return;
        }
        profiles.remove(current);
        refill(Math.min(current, profiles.size() - 1));
    }

    /** Speichert alle Profile und macht das gezeigte zum aktiven. Geänderte Profile vergessen ihr Passwort. */
    boolean apply() {
        Profile shown = keep();
        if (shown == null) {
            return false;
        }
        for (Profile old : saved) {
            Profile now = profiles.stream().filter(p -> p.name().equals(old.name())).findFirst().orElse(null);
            if (now == null || !Objects.equals(now, old)) {
                link.forget(old.name());
            }
        }
        studio.settings.setProfiles(profiles);
        studio.settings.setActiveProfile(shown.name());
        studio.settings.save();
        return true;
    }

    private void test() {
        if (!apply()) {
            return;
        }
        Profile p = link.active();
        say("Verbinde mit " + p.describe() + " …", Look.quiet());
        work.run((cancelled, progress) -> {
            try (Connection con = link.connect(p.name())) {
                String version = one(con, "SELECT product || ' ' || version_full FROM product_component_version WHERE product LIKE 'Oracle%'");
                String spatial = one(con, "SELECT SDO_VERSION FROM dual");
                String count = one(con, "SELECT COUNT(*) FROM all_sdo_geor_sysdata");
                return "Verbunden: " + version + "\nSpatial " + spatial + " · " + count + " GeoRaster lesbar";
            }
        }, done -> say(done, Look.text()), this::fail, n -> { });
    }

    private static String one(Connection con, String sql) {
        try (PreparedStatement ps = con.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getString(1) : "?";
        } catch (java.sql.SQLException ex) {
            return "nicht feststellbar";
        }
    }

    void fail(String reason) {
        say(reason, new Color(0xE0, 0x6C, 0x6C));
    }

    private void say(String text, Color colour) {
        status.setForeground(colour);
        status.setText(text);
        status.setToolTipText(text.isBlank() ? null : text); // ganz, auch wenn drei Zeilen nicht reichen
    }

    /** Für Prüfläufe: Felder setzen, als hätte der Benutzer sie getippt. */
    void choose(String n, String h, int p, String s, String u) {
        name.setText(n);
        host.setText(h);
        port.setText(Integer.toString(p));
        service.setText(s);
        user.setText(u);
    }
}
