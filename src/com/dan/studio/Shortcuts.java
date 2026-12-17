package com.dan.studio;

import java.awt.Component;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.Map;
import java.util.function.Predicate;

import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.ui.Tasten;

/**
 * Tasten der Befehle. Sie gelten nur, solange das Hauptfenster vorn ist; in
 * Dialogen behalten Entf, Pos1 und die anderen ihre gewohnte Bedeutung.
 */
final class Shortcuts implements KeyEventDispatcher {

    private static final Map<String, String> NAMES = Map.ofEntries(Map.entry("ctrl", "Strg"), Map.entry("shift", "Umschalt"), Map.entry("alt", "Alt"),
            Map.entry("DELETE", "Entf"), Map.entry("HOME", "Pos1"), Map.entry("UP", "↑"), Map.entry("DOWN", "↓"), Map.entry("LEFT", "←"),
            Map.entry("RIGHT", "→"), Map.entry("PLUS", "Plus"), Map.entry("MINUS", "Minus"), Map.entry("COMMA", "Komma"), Map.entry("PERIOD", "Punkt"),
            Map.entry("PAGE_UP", "Bild↑"), Map.entry("PAGE_DOWN", "Bild↓"), Map.entry("ENTER", "Eingabe"), Map.entry("ESCAPE", "Esc"),
            Map.entry("BACK_SPACE", "Rücktaste"));

    private final Window window;
    private final Predicate<Component> picture;
    private Tasten keys;
    private Befehle commands;

    /** @param picture erkennt die Ansichten, in denen gezeichnet wird */
    Shortcuts(Window window, Predicate<Component> picture) {
        this.window = window;
        this.picture = picture;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this);
    }

    void use(Befehle all) {
        commands = all;
        keys = Tasten.anmelden(all);
        keys.abmelden(); // gerufen wird es von hier, damit es nicht in jedem Fenster gilt
    }

    void dispose() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        return keys != null && KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == window && isOurs(e) && keys.dispatchKeyEvent(e);
    }

    /** Eingabe, Esc und Rücktaste gehören dem Feld oder der Liste, worin der Benutzer gerade ist; nur in einer Ansicht gelten sie dem Messen. */
    private boolean isOurs(KeyEvent e) {
        String id = e.getModifiersEx() != 0 ? null : switch (e.getKeyCode()) {
            case KeyEvent.VK_ENTER -> "measure.finish";
            case KeyEvent.VK_ESCAPE -> "measure.clear";
            case KeyEvent.VK_BACK_SPACE -> "measure.undo";
            default -> null;
        };
        return id == null || picture.test(e.getComponent()) && commands.finde(id).geht();
    }

    /** Eine Taste, wie sie auf der Tastatur steht: {@code ctrl shift S} als „Strg+Umschalt+S“. */
    static String label(String key) {
        StringBuilder sb = new StringBuilder();
        for (String part : key.trim().split("\\s+")) {
            sb.append(sb.isEmpty() ? "" : "+").append(NAMES.getOrDefault(part, part));
        }
        return sb.toString();
    }
}
