package io.github.frota.pkilocal.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.settings.Theme;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;

public final class ThemeManager {

    private final AppSettings settings;
    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private Theme theme;

    public ThemeManager(AppSettings settings) {
        this.settings = settings;
        theme = settings.theme();
    }

    public void install() {
        boolean installed = theme == Theme.DARK ? FlatDarkLaf.setup() : FlatLightLaf.setup();
        if (!installed)
            throw new IllegalStateException("Unable to install FlatLaf");
    }

    public Theme theme() {
        return theme;
    }

    public void select(Theme next) {
        if (next == theme)
            return;

        Theme previous = theme;
        theme = next;
        try {
            install();
        } catch (RuntimeException ex) {
            theme = previous;
            throw ex;
        }

        settings.saveTheme(next);
        FlatLaf.updateUI();
        changes.firePropertyChange("theme", previous, next);
    }

    public void addListener(PropertyChangeListener listener) {
        changes.addPropertyChangeListener(listener);
    }

}
