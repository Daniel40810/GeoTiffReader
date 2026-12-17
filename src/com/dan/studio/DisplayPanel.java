package com.dan.studio;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;

import com.dan.fbutton.FButton;
import com.dan.fcheckbox.FCheckBox;
import com.dan.flabel.FLabel;
import com.dan.fslider.FSlider;
import com.dan.layer.Exaggeration;
import com.dan.layer.Stage;

/** Was für beide Ansichten gilt: Überhöhung, Licht, gemeinsame Farbskala, Einblendungen. */
final class DisplayPanel {

    final JPanel heights = column();
    final JPanel light = column();
    final JPanel colours = column();
    final JPanel extras = column();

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
    private final FCheckBox legend = new FCheckBox("Legende");
    private final FCheckBox scale = new FCheckBox("Maßstab");
    private final FCheckBox north = new FCheckBox("Nordpfeil");
    private boolean syncing;

    DisplayPanel(Studio studio) {
        this.studio = studio;
        Stage stage = studio.stage;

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
        stack(extras, legend, scale, north);

        slider.addChangeListener(e -> {
            if (!syncing) {
                int v = slider.getValue();
                stage.setExaggeration(Math.abs(v) <= 3 ? 1 : Exaggeration.fromSlider(v)); // rastet bei „maßstäblich“ ein
            }
        });
        trueScale.addActionListener(e -> stage.setExaggeration(1));
        suggest.addActionListener(e -> stage.setExaggeration(stage.getSuggestedExaggeration()));
        hillshade.addActionListener(e -> change(() -> stage.setLight(hillshade.isSelected(), stage.getAzimuth(), stage.getAltitude())));
        azimuth.addChangeListener(e -> change(() -> stage.setLight(stage.isLight(), azimuth.getValue(), stage.getAltitude())));
        altitude.addChangeListener(e -> change(() -> stage.setLight(stage.isLight(), stage.getAzimuth(), altitude.getValue())));
        common.addActionListener(e -> change(() -> stage.setCommonRange(common.isSelected())));
        legend.addActionListener(e -> change(() -> studio.settings.setShown(StudioSettings.Extra.LEGEND, legend.isSelected())));
        scale.addActionListener(e -> change(() -> studio.settings.setShown(StudioSettings.Extra.SCALE, scale.isSelected())));
        north.addActionListener(e -> change(() -> studio.settings.setShown(StudioSettings.Extra.NORTH, north.isSelected())));
        sync();
    }

    private void change(Runnable r) {
        if (!syncing) {
            r.run();
            studio.repaintViews();
            sync();
        }
    }

    /** Übernimmt den Stand der Ansicht in die Regler. */
    void sync() {
        syncing = true;
        try {
            Stage r = studio.stage;
            float e = r.getExaggeration();
            boolean scaled = r.isScaled();
            boolean any = !studio.layers.getVisible().isEmpty() && !r.isFlat();
            factor.setText(!any ? r.getFrame() == null ? "–" : "Kein Relief im Bild" : scaled ? Exaggeration.format(e) : "Höhen frei skaliert");
            factor.setToolTipText(!any || scaled ? null : "Die Werte sind keine Höhen in Metern, oder die Größe der Zellen ist unbekannt");
            if (!slider.getValueIsAdjusting()) {
                int[] range = Exaggeration.sliderRange(r.getSuggestedExaggeration());
                int v = Exaggeration.toSlider(e);
                slider.setMinimum(Math.min(range[0], v));
                slider.setMaximum(Math.max(range[1], v));
                slider.setValue(v);
            }
            slider.setEnabled(any);
            trueScale.setEnabled(any && scaled);
            suggest.setEnabled(any);
            hillshade.setSelected(r.isLight());
            azimuth.setValue(Math.round(r.getAzimuth()));
            altitude.setValue(Math.round(r.getAltitude()));
            azimuth.setEnabled(r.isLight());
            altitude.setEnabled(r.isLight());
            azimuthLabel.setText("Licht aus " + direction(r.getAzimuth()) + ", " + Math.round(r.getAzimuth()) + "°");
            altitudeLabel.setText("Höhe über dem Horizont: " + Math.round(r.getAltitude()) + "°");
            common.setSelected(r.isCommonRange());
            legend.setSelected(studio.settings.isShown(StudioSettings.Extra.LEGEND));
            scale.setSelected(studio.settings.isShown(StudioSettings.Extra.SCALE));
            north.setSelected(studio.settings.isShown(StudioSettings.Extra.NORTH));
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
