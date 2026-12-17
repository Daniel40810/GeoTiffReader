package com.dan.studio;

import java.util.function.Supplier;

import com.dan.ficons.FIconButtonStyler;
import com.dan.ficons.FIconComponent;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;

/** Ein Symbol, das einen Befehl ausführt; Hinweis und Taste kommen aus dem Register. */
final class CommandButton extends FIconComponent {

    private static final long serialVersionUID = 1L;

    private final transient Supplier<Befehle> register;
    private final String id;

    CommandButton(StudioIcon icon, String id, Supplier<Befehle> register) {
        this.register = register;
        this.id = id;
        setIcon(icon);
        FIconButtonStyler.toolbar().apply(this);
        addActionListener(e -> command().ausfuehren());
        setToolTipText("");
    }

    private Befehl command() {
        return register.get().finde(id);
    }

    /** Ein Schalter, der an ist, leuchtet. */
    @Override
    protected void paintComponent(java.awt.Graphics g) {
        boolean on = command().istSchalter() && command().an();
        if (on != isActive()) {
            setActive(on);
        }
        super.paintComponent(g);
    }

    @Override
    public String getToolTipText(java.awt.event.MouseEvent e) {
        Befehl b = command();
        return b.taste == null ? b.name : b.name + " (" + Shortcuts.label(b.taste) + ")";
    }
}
