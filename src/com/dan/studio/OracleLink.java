package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.flabel.FLabel;
import com.dan.georaster.Connector;
import com.dan.georaster.Profile;

/**
 * Der Zugang zu Oracle: Verbindungsprofile aus den Einstellungen, Passwörter nur für diesen Programmlauf und nur im
 * Speicher. Fehlt eines, fragt ein kleines Fenster danach, einmal je Profil. Verbindungen werden nie im
 * Oberflächen-Thread aufgebaut.
 */
final class OracleLink implements Connector {

    private final StudioSettings settings;
    private final Supplier<Window> owner;
    private final Map<String, char[]> passwords = new ConcurrentHashMap<>();
    private final List<Runnable> connected = new CopyOnWriteArrayList<>();
    /** Nur ein Passwortfenster auf einmal, auch wenn mehrere Ebenen zugleich eine Verbindung brauchen. */
    private final Object asking = new Object();

    OracleLink(StudioSettings settings, Supplier<Window> owner) {
        this.settings = settings;
        this.owner = owner;
    }

    /** Wird im Oberflächen-Thread gerufen, wenn ein Profil zum ersten Mal in diesem Lauf verbunden ist. */
    void onConnected(Runnable r) {
        connected.add(r);
    }

    List<Profile> profiles() {
        return settings.getProfiles();
    }

    /** Das Profil, mit dem geladen und gespeichert wird. */
    Profile active() {
        Profile p = find(settings.getActiveProfile());
        return p != null ? p : profiles().get(0);
    }

    /** Das Profil mit diesem Namen oder {@code null}. */
    Profile find(String name) {
        return profiles().stream().filter(p -> p.name().equals(name)).findFirst().orElse(null);
    }

    /** {@code true}: Das Passwort ist in diesem Lauf schon bekannt. */
    boolean isKnown(Profile p) {
        return passwords.containsKey(p.name());
    }

    /** Vergisst das Passwort eines Profils, etwa weil es geändert wurde. */
    void forget(String name) {
        char[] pw = passwords.remove(name);
        if (pw != null) {
            Arrays.fill(pw, '\0');
        }
    }

    /** Setzt das Passwort ohne Rückfrage; für Prüfläufe, die es selbst erfragt haben. */
    void remember(String name, char[] password) {
        passwords.put(name, password.clone());
    }

    @Override
    public Connection connect(String name) throws SQLException {
        if (SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Verbindungen zu Oracle nicht im Oberflächen-Thread aufbauen");
        }
        Profile p = name == null || name.isBlank() ? active() : find(name);
        if (p == null) {
            p = active(); // ein umbenanntes oder entferntes Profil: dann das aktive
        }
        synchronized (asking) {
            char[] pw = passwords.get(p.name());
            boolean fresh = pw == null;
            String problem = null;
            for (int attempt = 0; ; attempt++) {
                if (pw == null) {
                    pw = ask(p, problem);
                    if (pw == null) {
                        throw new SQLException("Ohne Passwort keine Verbindung (" + p.describe() + ")");
                    }
                }
                try {
                    Connection c = p.connect(pw);
                    if (fresh) {
                        passwords.put(p.name(), pw);
                        for (Runnable r : connected) {
                            SwingUtilities.invokeLater(r);
                        }
                    }
                    return c;
                } catch (SQLException ex) {
                    if (ex.getErrorCode() != 1017 || attempt >= 2) {
                        throw ex;
                    }
                    // ORA-01017: Benutzer oder Passwort falsch; noch einmal fragen
                    forget(p.name());
                    pw = null;
                    fresh = true;
                    problem = "Benutzername oder Passwort stimmen nicht";
                }
            }
        }
    }

    @Override
    public Connection connectQuietly() throws SQLException {
        Profile p = active();
        char[] pw = passwords.get(p.name());
        return pw == null ? null : p.connect(pw);
    }

    /** Fragt im Oberflächen-Thread nach dem Passwort; {@code null}, wenn niemand es nennt. */
    private char[] ask(Profile p, String problem) {
        char[][] got = {null};
        try {
            SwingUtilities.invokeAndWait(() -> got[0] = PasswordDialog.ask(owner.get(), p, problem));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (InvocationTargetException ex) {
            return null;
        }
        return got[0];
    }

    /** Das kleine Fenster für das Passwort. */
    static final class PasswordDialog {

        private PasswordDialog() { }

        static char[] ask(Window owner, Profile p, String problem) {
            FDialog d = Dialogs.window(owner, "Mit Oracle verbinden", 520, problem == null ? 320 : 360, true);
            MaskedField field = new MaskedField();
            field.setPreferredSize(new Dimension(260, 40));
            char[][] result = {null};
            JPanel grid = Dialogs.grid();
            int row = 0;
            Dialogs.row(grid, row++, Dialogs.label("Profil", Look.quiet()), Dialogs.label(p.name(), Look.text()));
            Dialogs.row(grid, row++, Dialogs.label("Anmeldung", Look.quiet()), Dialogs.label(p.describe(), Look.text()));
            Dialogs.row(grid, row++, Dialogs.label("Passwort", Look.quiet()), field);
            if (problem != null) {
                FLabel warn = Dialogs.label(problem, new java.awt.Color(0xE0, 0x6C, 0x6C));
                Dialogs.row(grid, row, Dialogs.label("", Look.quiet()), warn);
            }
            FButton ok = Dialogs.button("Verbinden", () -> {
                result[0] = field.getPassword();
                d.dispose();
            });
            FButton cancel = Dialogs.button("Abbrechen", d::dispose);
            JPanel top = new JPanel(new BorderLayout());
            top.setOpaque(false);
            top.add(grid, BorderLayout.NORTH);
            top.add(Dialogs.label("Gilt bis zum Ende dieses Programmlaufs; gespeichert wird es nicht.", Look.quiet()), BorderLayout.SOUTH);
            d.getComponentPane().add(top, BorderLayout.CENTER);
            d.getComponentPane().add(Dialogs.buttons(cancel, ok), BorderLayout.SOUTH);
            d.getRootPane().setDefaultButton(ok);
            SwingUtilities.invokeLater(field::requestFocusInWindow);
            Dialogs.show(d);
            return result[0];
        }
    }
}
