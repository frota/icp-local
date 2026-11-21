package io.github.frota.pkilocal.ui;

import io.github.frota.pkilocal.feature.demo.DemoService;
import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.feature.demo.DemoPanel;
import org.junit.jupiter.api.io.TempDir;
import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.settings.Theme;
import io.github.frota.pkilocal.support.InMemoryPreferences;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.prefs.Preferences;

import static io.github.frota.pkilocal.ui.Messages.text;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in desktop integration test. Does not touch the application's preference node. */
@EnabledIfSystemProperty(named = "desktop.smoke", matches = "true")
class DesktopSmokeTest {

    @TempDir
    java.nio.file.Path dataDirectory;

    @Test
    void navigatesRunsCancelsAndPersistsTheme() throws Exception {
        Preferences node = new InMemoryPreferences().node("desktop-test");
        try {
            AppSettings settings = new AppSettings(node);
            JFrame frame = onEdt(() -> {
                ThemeManager themes = new ThemeManager(settings);
                themes.install();
                new MainWindow(settings, themes, new DemoService(), new RootRepository(dataDirectory), new RootCertificateService()).show();
                for (Window window : Window.getWindows()) {
                    if (window instanceof JFrame candidate && candidate.isShowing()) {
                        return candidate;
                    }
                }
                throw new AssertionError("No application window");
            });
            onEdt(() -> {
                JTabbedPane tabs = find(frame, JTabbedPane.class).get(0);
                assertEquals(8, tabs.getTabCount());
                assertEquals(text("icp.title.CPF"), tabs.getTitleAt(4));
                assertEquals(text("icp.title.CNPJ"), tabs.getTitleAt(5));
                assertEquals(text("tab.roots"), tabs.getTitleAt(1));
                assertEquals(text("tab.intermediates"), tabs.getTitleAt(2));
                assertEquals(text("tab.websites"), tabs.getTitleAt(3));
                tabs.setSelectedIndex(7);
                find(frame, JComboBox.class).get(0).setSelectedItem(Theme.DARK);
                assertEquals(Theme.DARK, settings.theme());
                javax.swing.JMenu themeMenu = (javax.swing.JMenu) frame.getJMenuBar().getMenu(1).getItem(0);
                themeMenu.getItem(0).doClick();
                assertEquals(Theme.LIGHT, settings.theme());
                assertEquals(Theme.LIGHT, find(frame, JComboBox.class).get(0).getSelectedItem());
                tabs.setSelectedIndex(6);
                find(find(frame, DemoPanel.class).get(0), JTextField.class).get(0).setText("Smoke");
                button(frame, "demo.run").doClick();
                assertFalse(button(frame, "demo.run").isEnabled());
                // Dispatching this event during execution also verifies EDT responsiveness
                tabs.setSelectedIndex(0);
                tabs.setSelectedIndex(6);
                return null;
            });
            await(() -> onEdtUnchecked(() -> button(frame, "demo.run").isEnabled()));
            onEdt(() -> {
                DemoPanel demo = find(frame, DemoPanel.class).get(0);
                assertEquals(100, find(demo, JProgressBar.class).get(0).getValue());
                assertTrue(find(demo, JTextArea.class).get(0).getText().contains("465"));
                button(frame, "demo.run").doClick();
                button(frame, "demo.cancel").doClick();
                return null;
            });
            await(() -> onEdtUnchecked(() -> button(frame, "demo.run").isEnabled()));
            onEdt(() -> {
                assertEquals(text("status.cancelled"), find(find(frame, DemoPanel.class).get(0), JTextArea.class).get(0).getText());
                frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
                assertFalse(frame.isDisplayable());
                assertTrue(settings.windowBounds().isPresent());
                return null;
            });
        } finally {
            onEdt(() -> {
                for (Window window : Window.getWindows()) {
                    window.dispose();
                }
                return null;
            });
            node.removeNode();
        }
    }

    private static JButton button(Container root, String key) {
        return find(root, JButton.class).stream().filter(button -> text(key).equals(button.getText())).findFirst().orElseThrow();
    }

    private static <T> List<T> find(Container root, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (Component component : root.getComponents()) {
            if (type.isInstance(component)) {
                found.add(type.cast(component));
            }
            if (component instanceof Container child) {
                found.addAll(find(child, type));
            }
        }
        return found;
    }

    private static <T> T onEdt(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static <T> T onEdtUnchecked(Callable<T> operation) {
        try {
            return onEdt(operation);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(25);
        }
        assertTrue(condition.getAsBoolean(), "Timed out waiting for UI completion");
    }

}
