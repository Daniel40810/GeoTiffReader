package com.dan.studio;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;

import com.dan.f3dterrain.Exaggeration;
import com.dan.f3dterrain.F3DRenderer;
import com.dan.fbutton.FButton;
import com.dan.fcheckbox.FCheckBox;
import com.dan.flabel.FLabel;
import com.dan.fslider.FSlider;

/** Wie das Gelände im Bild steht: Überhöhung, Licht, gemeinsame Farbskala. */
final class DisplayPanel {

    final JPanel heights = column();
    final JPanel light = column();
    final JPanel colours = column();

    private final Studio studio;
    private final FLabel factor = Dialogs.label("", Look.text());
    private final FSlider slider = new FSlider();
    private final FButton trueScale = new FButton();
    private final FButton suggest = new FButton();
    private final FCheckBox hillshade = new FCheckBox("Schummerung");
    private final FLabel azimuthLabel = Dialogs.label("", Look.quiet());
    private final FSlider azimuth = new FSlider(0, 360, 315);
    private final FLabel altitudeLabel = Dialogs.label("", Look.quiet());
    private final FSlider altitude = new FSlider(0, 90, 45);
    private final FCheckBox common = new FCheckBox("Für alle Ebenen gemeinsam");
    private boolean syncing;

    DisplayPanel(Studio studio) {
        this.studio = studio;
        F3DRenderer r = studio.canvas.getRenderer();

        trueScale.setText("1-fach");
        trueScale.setToolTipText("Maßstäblich: Höhen im selben Maßstab wie Breite und Tiefe");
        suggest.setText("Passend");
        suggest.setToolTipText("Der Faktor, mit dem dieses Gelände gut zu erkennen ist");
        JPanel buttons = new JPanel(new GridLayout(1, 2, 8, 0));
        buttons.setOpaque(false);
        buttons.add(trueScale);
        buttons.add(suggest);
        stack(heights, factor, slider, buttons);
        stack(light, hillshade, azimuthLabel, azimuth, altitudeLabel, altitude);
        common.setToolTipText("Gleiche Höhen haben dann in allen sichtbaren Ebenen dieselbe Farbe");
        stack(colours, common);

        slider.addChangeListener(e -> {
            if (!syncing) {
                int v = slider.getValue();
                studio.scene.setExaggeration(Math.abs(v) <= 3 ? 1 : Exaggeration.fromSlider(v)); // rastet bei „maßstäblich“ ein
            }
        });
        trueScale.addActionListener(e -> studio.scene.setExaggeration(1));
        suggest.addActionListener(e -> studio.scene.setExaggeration(studio.scene.getSuggestedExaggeration()));
        hillshade.addActionListener(e -> change(() -> r.setHillshadeEnabled(hillshade.isSelected())));
        azimuth.addChangeListener(e -> change(() -> r.setHillshadeAzimuth(azimuth.getValue())));
        altitude.addChangeListener(e -> change(() -> r.setHillshadeAltitude(altitude.getValue())));
        common.addActionListener(e -> change(() -> studio.scene.setCommonRange(common.isSelected())));
        sync();
    }

    private void change(Runnable r) {
        if (!syncing) {
            r.run();
            studio.canvas.markDirty();
            sync();
        }
    }

    /** Übernimmt den Stand der Ansicht in die Regler. */
    void sync() {
        syncing = true;
        try {
            F3DRenderer r = studio.canvas.getRenderer();
            float e = studio.scene.getExaggeration();
            boolean scaled = studio.scene.isScaled();
            boolean any = !studio.layers.getVisible().isEmpty();
            factor.setText(!any ? "–" : scaled ? Exaggeration.format(e) : "Höhen frei skaliert");
            factor.setToolTipText(!any || scaled ? null : "Die Werte sind keine Höhen in Metern, oder die Größe der Zellen ist unbekannt");
            if (!slider.getValueIsAdjusting()) {
                int[] range = Exaggeration.sliderRange(studio.scene.getSuggestedExaggeration());
                int v = Exaggeration.toSlider(e);
                slider.setMinimum(Math.min(range[0], v));
                slider.setMaximum(Math.max(range[1], v));
                slider.setValue(v);
            }
            slider.setEnabled(any);
            trueScale.setEnabled(any && scaled);
            suggest.setEnabled(any);
            hillshade.setSelected(r.isHillshadeEnabled());
            azimuth.setValue(Math.round(r.getHillshadeAzimuth()));
            altitude.setValue(Math.round(r.getHillshadeAltitude()));
            azimuth.setEnabled(r.isHillshadeEnabled());
            altitude.setEnabled(r.isHillshadeEnabled());
            azimuthLabel.setText("Licht aus " + direction(r.getHillshadeAzimuth()) + ", " + Math.round(r.getHillshadeAzimuth()) + "°");
            altitudeLabel.setText("Höhe über dem Horizont: " + Math.round(r.getHillshadeAltitude()) + "°");
            common.setSelected(studio.scene.isCommonRange());
        } finally {
            syncing = false;
        }
    }

    private static String direction(float azimuth) {
        String[] names = {"Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten"};
        return names[Math.floorMod(Math.round(azimuth / 45), 8)];
    }

    private static JPanel column() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        return p;
    }

    private static void stack(JPanel p, JComponent... parts) {
        for (JComponent c : parts) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            p.add(c);
            p.add(Box.createVerticalStrut(6));
        }
    }
}
