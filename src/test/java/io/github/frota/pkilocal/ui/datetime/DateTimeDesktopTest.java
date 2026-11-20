package io.github.frota.pkilocal.ui.datetime;

import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.settings.Theme;
import io.github.frota.pkilocal.support.InMemoryPreferences;
import io.github.frota.pkilocal.ui.ThemeManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "desktop.smoke", matches = "true")
class DateTimeDesktopTest {

    @Test
    void calendarCommitsOnlyOnOkSupportsShortcutsKeyboardAndThemes() throws Exception {
        Instant initial = Instant.parse("2024-01-31T15:16:17Z");
        DateTimeField[] field = new DateTimeField[1];
        ThemeManager[] themes = new ThemeManager[1];
        JFrame frame = edt(() -> {
            themes[0] = new ThemeManager(new AppSettings(new InMemoryPreferences()));
            themes[0].install();
            JFrame owner = new JFrame("Calendar desktop test");
            field[0] = new DateTimeField("Início da validade", initial, ZoneId.of("America/Sao_Paulo"));
            owner.add(field[0]);
            owner.setSize(420, 120);
            owner.setLocationRelativeTo(null);
            owner.setVisible(true);
            return owner;
        });
        try {
            open(field[0]);
            edt(() -> {
                var dialog = active();
                assertFalse(named(field[0], "date.display", JTextField.class).isEditable());
                named(dialog, "date.month", JComboBox.class).setSelectedIndex(1);
                assertEquals(Boolean.TRUE, named(dialog, "date.day.29", JLabel.class).getClientProperty("date.selected"));
                assertTrue(find(dialog, JLabel.class).stream().noneMatch(b -> "date.day.30".equals(b.getName())));
                assertTrue(find(dialog, JToggleButton.class).isEmpty());
                assertTrue(find(dialog, JButton.class).stream().noneMatch(b -> "date.previous".equals(b.getName()) || "date.next".equals(b.getName())));
                click(named(dialog, "date.day.28", JLabel.class));
                assertEquals(Boolean.TRUE, named(dialog, "date.day.28", JLabel.class).getClientProperty("date.selected"));
                click(named(dialog, "date.day.29", JLabel.class));
                JLabel blank = find(dialog, JLabel.class).stream().filter(l -> l.getName() != null && l.getName().startsWith("date.blank.")).findFirst()
                        .orElseThrow();
                click(blank);
                JLabel selectedDay = named(dialog, "date.day.29", JLabel.class);
                assertEquals(Boolean.TRUE, selectedDay.getClientProperty("date.selected"));
                assertEquals(Color.BLUE, selectedDay.getBackground());
                assertEquals(Color.WHITE, selectedDay.getForeground());
                assertEquals(Color.WHITE, named(dialog, "date.day.1", JLabel.class).getBackground());
                assertEquals(new Color(51, 119, 204), named(dialog, "date.day.1", JLabel.class).getForeground());
                assertEquals(new Color(51, 119, 204), named(dialog, "date.weekday.0", JLabel.class).getBackground());
                named(dialog, "date.hour", JSpinner.class).setValue(23);
                named(dialog, "date.minute", JSpinner.class).setValue(58);
                named(dialog, "date.second", JSpinner.class).setValue(59);
                snapshot(dialog, "calendar-light");
                named(dialog, "date.ok", JButton.class).doClick();
                return null;
            });
            Instant chosen = Instant.parse("2024-03-01T02:58:59Z");
            assertEquals(chosen, edt(field[0]::value));
            open(field[0]);
            edt(() -> {
                named(active(), "date.month", JComboBox.class).setSelectedIndex(6);
                named(active(), "date.cancel", JButton.class).doClick();
                return null;
            });
            assertEquals(chosen, edt(field[0]::value));
            open(field[0]);
            edt(() -> {
                active().dispatchEvent(new WindowEvent(active(), WindowEvent.WINDOW_CLOSING));
                return null;
            });
            assertEquals(chosen, edt(field[0]::value));
            open(field[0]);
            edt(() -> {
                var dialog = active();
                Object key = dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke("ESCAPE"));
                dialog.getRootPane().getActionMap().get(key).actionPerformed(new ActionEvent(dialog, 0, "escape"));
                return null;
            });
            assertEquals(chosen, edt(field[0]::value));
            open(field[0]);
            edt(() -> {
                var dialog = active();
                named(dialog, "date.endYear", JButton.class).doClick();
                assertEquals(11, named(dialog, "date.month", JComboBox.class).getSelectedIndex());
                assertEquals(23, named(dialog, "date.hour", JSpinner.class).getValue());
                named(dialog, "date.startYear", JButton.class).doClick();
                assertEquals(0, named(dialog, "date.month", JComboBox.class).getSelectedIndex());
                assertEquals(0, named(dialog, "date.hour", JSpinner.class).getValue());
                JPanel calendar = named(dialog, "date.calendar", JPanel.class);
                calendar.getActionMap().get("RIGHT").actionPerformed(new ActionEvent(calendar, 0, "right"));
                assertEquals(Boolean.TRUE, named(dialog, "date.day.2", JLabel.class).getClientProperty("date.selected"));
                assertEquals("RIGHT", calendar.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke("RIGHT")));
                named(dialog, "date.now", JButton.class).doClick();
                assertEquals(LocalDate.now(ZoneId.of("America/Sao_Paulo")).getYear(), named(dialog, "date.year", JSpinner.class).getValue());
                themes[0].select(Theme.DARK);
                int today = LocalDate.now(ZoneId.of("America/Sao_Paulo")).getDayOfMonth();
                JLabel unselected = named(dialog, "date.day." + (today == 1 ? 2 : 1), JLabel.class);
                assertEquals(Color.DARK_GRAY, unselected.getBackground());
                assertEquals(Color.LIGHT_GRAY, unselected.getForeground());
                assertEquals(Color.BLUE, named(dialog, "date.day." + today, JLabel.class).getBackground());
                assertEquals(Color.WHITE, named(dialog, "date.weekday.0", JLabel.class).getForeground());
                snapshot(dialog, "calendar-dark");
                named(dialog, "date.cancel", JButton.class).doClick();
                field[0].setEnabled(false);
                assertFalse(named(field[0], "date.edit", JButton.class).isEnabled());
                field[0].setEnabled(true);
                assertTrue(named(field[0], "date.edit", JButton.class).isEnabled());
                themes[0].select(Theme.LIGHT);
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

    @Test
    void durationControlsClampAndApplyExplicitly() throws Exception {
        edt(() -> {
            var duration = new ValidityDurationPanel();
            JSpinner quantity = named(duration, "duration.quantity", JSpinner.class);
            JComboBox<?> unit = named(duration, "duration.unit", JComboBox.class);
            int[] calls = {
                    0
            };
            duration.onApply(() -> calls[0]++);
            quantity.setValue(99);
            unit.setSelectedItem(ValidityDuration.Unit.MONTHS);
            assertEquals(12, quantity.getValue());
            assertEquals(0, calls[0]);
            quantity.setValue(3);
            unit.setSelectedItem(ValidityDuration.Unit.WEEKS);
            assertEquals(3, quantity.getValue());
            assertEquals(0, calls[0]);
            named(duration, "duration.apply", JButton.class).doClick();
            assertEquals(1, calls[0]);
            assertEquals(new ValidityDuration(3, ValidityDuration.Unit.WEEKS), duration.value());
            duration.setEnabled(false);
            assertFalse(named(duration, "duration.apply", JButton.class).isEnabled());
            return null;
        });
    }

    private static void open(DateTimeField field) throws Exception {
        SwingUtilities.invokeLater(() -> named(field, "date.edit", JButton.class).doClick());
        await(() -> active() != null);
    }

    private static DateTimeDialog active() {
        for (Window window : Window.getWindows())
            if (window instanceof DateTimeDialog dialog && dialog.isShowing())
                return dialog;
        return null;
    }

    private static void snapshot(Component component, String name) throws Exception {
        if (component instanceof Container container)
            container.validate();
        Path folder = Path.of("target", "desktop-preview");
        Files.createDirectories(folder);
        var image = new java.awt.image.BufferedImage(component.getWidth(), component.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            component.paint(graphics);
        } finally {
            graphics.dispose();
        }
        javax.imageio.ImageIO.write(image, "png", folder.resolve(name + ".png").toFile());
    }

    private static void click(JLabel label) {
        label.dispatchEvent(new MouseEvent(label, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 2, 2, 1, false, MouseEvent.BUTTON1));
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
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!edt(condition::getAsBoolean)) {
            if (System.nanoTime() > deadline)
                fail("Calendar operation timed out");
            Thread.sleep(30);
        }
    }

}
