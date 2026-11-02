package io.github.frota.pkilocal.ui;

import io.github.frota.pkilocal.settings.Theme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;

import static io.github.frota.pkilocal.ui.Messages.text;

public final class SettingsPanel extends JPanel {

    public SettingsPanel(ThemeManager themes) {
        super(new MigLayout("insets 24, wrap 2", "[][240!]"));

        JComboBox<Theme> theme = new JComboBox<>(Theme.values());
        theme.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                setText(value == Theme.DARK ? text("theme.dark") : text("theme.light"));
                return this;
            }
        });
        theme.setSelectedItem(themes.theme());
        theme.addActionListener(event -> themes.select((Theme) theme.getSelectedItem()));
        themes.addListener(event -> theme.setSelectedItem(themes.theme()));
        JLabel label = new JLabel(text("settings.theme"));
        label.setLabelFor(theme);
        add(label);
        add(theme, "growx");
        add(new JLabel(text("settings.description")), "span 2, gaptop 16");
    }

}
