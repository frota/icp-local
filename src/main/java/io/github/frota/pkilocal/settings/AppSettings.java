package io.github.frota.pkilocal.settings;

import java.awt.*;
import java.util.Optional;
import java.util.List;
import java.util.prefs.Preferences;

/** Persistent settings; the node is injected so tests never change user settings. */
public final class AppSettings {

    private final Preferences preferences;

    public AppSettings(Preferences preferences) {
        this.preferences = preferences;
    }

    public Theme theme() {
        try {
            return Theme.valueOf(preferences.get("theme", Theme.LIGHT.name()));
        } catch (IllegalArgumentException ex) {
            return Theme.LIGHT;
        }
    }

    public void saveTheme(Theme theme) {
        preferences.put("theme", theme.name());
    }

    public List<String> crlUrls(CrlType type) {
        List<String> saved = preferences.get("crl." + type.name(), "").lines()
                .map(String::strip).filter(value -> !value.isEmpty()).distinct().toList();
        return saved.isEmpty() ? type.defaults() : saved;
    }

    /** Called only after certificate creation succeeds; an empty list restores defaults on the next opening. */
    public void saveCrlUrls(CrlType type, List<String> urls) {
        preferences.put("crl." + type.name(), String.join("\n", urls));
    }

    public Optional<Rectangle> windowBounds() {
        int width = preferences.getInt("window.width", 0);
        int height = preferences.getInt("window.height", 0);
        if (width < 720 || height < 480)
            return Optional.empty();

        return Optional.of(new Rectangle(preferences.getInt("window.x", 0), preferences.getInt("window.y", 0), width, height));
    }

    public void saveWindowBounds(Rectangle bounds) {
        preferences.putInt("window.x", bounds.x);
        preferences.putInt("window.y", bounds.y);
        preferences.putInt("window.width", bounds.width);
        preferences.putInt("window.height", bounds.height);
    }

}
