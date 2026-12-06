package io.github.frota.pkilocal.feature.rootca;

import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.settings.CrlType;
import io.github.frota.pkilocal.settings.Theme;
import io.github.frota.pkilocal.support.InMemoryPreferences;
import io.github.frota.pkilocal.ui.ThemeManager;
import io.github.frota.pkilocal.ui.datetime.DateTimeField;
import io.github.frota.pkilocal.ui.datetime.ValidityDuration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static io.github.frota.pkilocal.ui.Messages.text;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "desktop.smoke", matches = "true")
class RootDesktopSmokeTest {

    @TempDir
    Path directory;

    @Test
    void createsViewsFiltersAndCancelsRootsWithoutBlockingEdt() throws Exception {
        var repository = new RootRepository(directory);
        var settings = new AppSettings(new InMemoryPreferences());
        var customCrls = List.of("https://custom.example/root.crl");
        RootController[] controller = new RootController[1];
        RootPanel[] panel = new RootPanel[1];
        JFrame frame = edt(() -> {
            var themes = new ThemeManager(new AppSettings(new InMemoryPreferences()));
            themes.install();
            JFrame window = new JFrame("Root desktop test");
            panel[0] = new RootPanel();
            controller[0] = new RootController(panel[0], repository, new RootCertificateService(), settings, s -> {
            });
            window.setContentPane(panel[0]);
            window.setSize(1100, 760);
            window.setLocationRelativeTo(null);
            window.setVisible(true);
            return window;
        });
        try {
            await(() -> !controller[0].isRunning());
            SwingUtilities.invokeLater(() -> panel[0].create.doClick());
            await(() -> activeForm() != null);
            edt(() -> {
                RootForm form = activeForm();
                assertEquals(String.join("\n", CrlType.ROOT_CA.defaults()), crls(form).getText());
                form.setCrlUrls(customCrls);
                DateTimeField start = named(form, "root.start", DateTimeField.class);
                DateTimeField end = named(form, "root.end", DateTimeField.class);
                Instant originalEnd = end.value();
                start.setValue(Instant.parse("9999-01-01T12:00:00Z"));
                named(form, "duration.apply", JButton.class).doClick();
                assertEquals(originalEnd, end.value()); // failed calculation preserves the prior date
                start.setValue(Instant.parse("2026-01-31T12:00:00Z"));
                named(form, "duration.unit", JComboBox.class).setSelectedItem(ValidityDuration.Unit.MONTHS);
                named(form, "duration.quantity", JSpinner.class).setValue(1);
                assertEquals(originalEnd, end.value());
                named(form, "duration.apply", JButton.class).doClick();
                assertEquals(Instant.parse("2026-02-28T12:00:00Z"), end.value());
                end.setValue(Instant.parse("2036-07-15T12:34:56Z"));
                start.setValue(Instant.parse("2026-02-01T12:34:56Z"));
                named(form, "duration.quantity", JSpinner.class).setValue(3); // intentionally not applied
                named(form, "root.name", JTextField.class).setText("Raiz gráfica São Paulo");
                assertEquals("Raiz gráfica São Paulo", named(form, "root.cn", JTextField.class).getText());
                var profiles = named(form, "root.profile", JComboBox.class);
                assertEquals(RootProfile.RSA_4096, profiles.getSelectedItem());
                assertEquals(3, profiles.getItemCount());
                profiles.setSelectedItem(RootProfile.ML_DSA_87);
                assertEquals(RootProfile.ML_DSA_87, profiles.getSelectedItem());
                named(form, "root.password", JPasswordField.class).setText("senha de teste");
                named(form, "root.confirmation", JPasswordField.class).setText("diferente");
                button(form, "root.create").doClick();
                assertFalse(controller[0].isRunning());
                assertTrue(find(form, JLabel.class).stream().anyMatch(l -> l.getText().contains(text("root.validation.password"))));
                named(form, "root.confirmation", JPasswordField.class).setText("senha de teste");
                snapshot(form, "root-form-light");
                button(form, "root.create").doClick();
                assertTrue(controller[0].isRunning());
                assertFalse(panel[0].create.isEnabled());
                assertFalse(named(start, "date.edit", JButton.class).isEnabled());
                assertFalse(named(end, "date.edit", JButton.class).isEnabled());
                assertFalse(named(form, "duration.apply", JButton.class).isEnabled());
                assertTrue(frame.isShowing());
                return null;
            });
            await(() -> !controller[0].isRunning() && activeForm() == null);
            assertEquals(customCrls, settings.crlUrls(CrlType.ROOT_CA));
            edt(() -> {
                assertEquals(1, panel[0].table.getRowCount());
                assertEquals("Raiz gráfica São Paulo", panel[0].selected().name());
                assertEquals(Instant.parse("2026-02-01T12:34:56Z"), panel[0].selected().certificate().getNotBefore().toInstant());
                assertEquals(Instant.parse("2036-07-15T12:34:56Z"), panel[0].selected().certificate().getNotAfter().toInstant());
                String detail = named(panel[0], "rootDetails", JTextArea.class).getText();
                assertTrue(detail.contains("ML-DSA-87"));
                assertTrue(detail.contains("SHA-256"));
                assertTrue(find(panel[0], JSplitPane.class).get(0).getBottomComponent().getHeight() >= 140);
                assertTrue(panel[0].delete.getWidth() < 200);
                snapshot(panel[0], "root-panel-light");
                var search = named(panel[0], "rootSearch", JTextField.class);
                search.setText("inexistente");
                assertEquals(0, panel[0].table.getRowCount());
                search.setText("são paulo");
                assertEquals(1, panel[0].table.getRowCount());
                search.setText("");
                return null;
            });
            assertEquals(1, repository.list().size());
            SwingUtilities.invokeLater(() -> panel[0].create.doClick());
            await(() -> activeForm() != null);
            edt(() -> {
                var form = activeForm();
                assertEquals(String.join("\n", customCrls), crls(form).getText());
                form.setCrlUrls(List.of());
                named(form, "root.name", JTextField.class).setText("Raiz cancelada");
                named(form, "root.password", JPasswordField.class).setText("senha");
                named(form, "root.confirmation", JPasswordField.class).setText("senha");
                button(form, "root.create").doClick();
                form.dispatchEvent(new WindowEvent(form, WindowEvent.WINDOW_CLOSING));
                assertTrue(controller[0].isRunning());
                return null;
            });
            await(() -> !controller[0].isRunning() && activeForm() == null);
            assertEquals(1, repository.list().size());
            edt(() -> {
                assertEquals(customCrls, settings.crlUrls(CrlType.ROOT_CA));
                assertTrue(panel[0].create.isEnabled());
                // Verify that a theme update can still update the new UI.
                var themes = new ThemeManager(new AppSettings(new InMemoryPreferences()));
                themes.select(Theme.DARK);
                snapshot(panel[0], "root-panel-dark");
                themes.select(Theme.LIGHT);
                return null;
            });
        } finally {
            edt(() -> {
                for (Window window : Window.getWindows())
                    window.dispose();
                return null;
            });
        }
    }

    private static RootForm activeForm() {
        for (Window window : Window.getWindows())
            if (window instanceof RootForm form && form.isShowing())
                return form;
        return null;
    }

    private static JTextArea crls(RootForm form) {
        return (JTextArea) named(form, "root.crl", JScrollPane.class).getViewport().getView();
    }

    private static void snapshot(Component component, String name) throws Exception {
        Path folder = Path.of("target", "desktop-preview");
        java.nio.file.Files.createDirectories(folder);
        var image = new java.awt.image.BufferedImage(component.getWidth(), component.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            component.paint(graphics);
        } finally {
            graphics.dispose();
        }
        javax.imageio.ImageIO.write(image, "png", folder.resolve(name + ".png").toFile());
    }

    private static JButton button(Container root, String key) {
        return find(root, JButton.class).stream().filter(b -> b.getText().equals(text(key))).findFirst().orElseThrow();
    }

    private static <T extends Component> T named(Container root, String name, Class<T> type) {
        return find(root, type).stream().filter(c -> name.equals(c.getName())).findFirst().orElseThrow();
    }

    private static <T> List<T> find(Container root, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child))
                result.add(type.cast(child));
            if (child instanceof Container container)
                result.addAll(find(container, type));
        }
        return result;
    }

    private static <T> T edt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (!edt(condition::getAsBoolean)) {
            if (System.nanoTime() > deadline)
                fail("Desktop operation timed out");
            Thread.sleep(30);
        }
    }

}
