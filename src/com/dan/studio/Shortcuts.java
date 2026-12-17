package com.dan.studio;

import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.util.Map;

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
            Map.entry("PAGE_UP", "Bild↑"), Map.entry("PAGE_DOWN", "Bild↓"));

    private final Window window;
    private Tasten keys;

    Shortcuts(Window window) {
        this.window = window;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this);
    }

    void use(Befehle commands) {
        keys = Tasten.anmelden(commands);
        keys.abmelden(); // gerufen wird es von hier, damit es nicht in jedem Fenster gilt
    }

    void dispose() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this);
    }

    @Override
    public boolean dispatchKeyEvent(java.awt.event.KeyEvent e) {
        return keys != null && KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == window && keys.dispatchKeyEvent(e);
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
