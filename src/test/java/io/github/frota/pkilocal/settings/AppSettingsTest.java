package io.github.frota.pkilocal.settings;

import io.github.frota.pkilocal.support.InMemoryPreferences;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppSettingsTest {

    private Preferences node;
    private AppSettings settings;

    @BeforeEach
    void createIsolatedNode() {
        node = new InMemoryPreferences().node("settings-test");
        settings = new AppSettings(node);
    }

    @AfterEach
    void removeIsolatedNode() throws BackingStoreException {
        node.removeNode();
    }

    @Test
    void defaultsToLightWithoutSavedWindow() {
        assertEquals(Theme.LIGHT, settings.theme());
        assertTrue(settings.windowBounds().isEmpty());
    }

    @Test
    void restoresSettingsAcrossInstances() throws BackingStoreException {
        Rectangle bounds = new Rectangle(-900, 80, 960, 640);
        settings.saveTheme(Theme.DARK);
        settings.saveWindowBounds(bounds);
        node.flush();
        AppSettings restored = new AppSettings(node);
        assertEquals(Theme.DARK, restored.theme());
        assertEquals(bounds, restored.windowBounds().orElseThrow());
    }

    @Test
    void ignoresInvalidSavedValues() {
        node.put("theme", "unknown");
        node.putInt("window.width", 1);
        node.putInt("window.height", 1);
        assertEquals(Theme.LIGHT, settings.theme());
        assertTrue(settings.windowBounds().isEmpty());
    }

    @Test
    void restoresCrlListsIndependentlyAndUsesDefaultsForEmptyLists() {
        for (CrlType type : CrlType.values())
            assertEquals(type.defaults(), settings.crlUrls(type));
        int index = 0;
        for (CrlType type : CrlType.values())
            settings.saveCrlUrls(type, List.of("https://custom.example/" + index++ + ".crl", "https://backup.example/" + index + ".crl"));
        AppSettings restored = new AppSettings(node);
        index = 0;
        for (CrlType type : CrlType.values())
            assertEquals(List.of("https://custom.example/" + index++ + ".crl", "https://backup.example/" + index + ".crl"), restored.crlUrls(type));
        for (CrlType type : CrlType.values()) {
            restored.saveCrlUrls(type, List.of());
            assertEquals(type.defaults(), new AppSettings(node).crlUrls(type));
        }
    }

}
