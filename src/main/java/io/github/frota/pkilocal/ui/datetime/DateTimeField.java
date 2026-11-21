package io.github.frota.pkilocal.ui.datetime;

import javax.swing.*;
import java.awt.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static io.github.frota.pkilocal.ui.Messages.text;

/** Read-only date display with an explicit calendar editor. */
public final class DateTimeField extends JPanel {

    private final JTextField display = new JTextField(20);
    private final JButton edit = new JButton(new ImageIcon(DateTimeField.class.getResource("/icons/calendar.png")));
    private final ZoneId zone;
    private Instant value;

    public DateTimeField(String title, Instant initial) {
        this(title, initial, ZoneId.systemDefault());
    }

    public DateTimeField(String title, Instant initial, ZoneId zone) {
        super(new BorderLayout(6, 0));
        this.zone = zone;
        display.setEditable(false);
        display.setName("date.display");
        edit.setName("date.edit");
        display.getAccessibleContext().setAccessibleName(title);
        edit.getAccessibleContext().setAccessibleName(text("date.editTitle", title));
        edit.setToolTipText(text("date.editTitle", title));
        add(display, BorderLayout.CENTER);
        add(edit, BorderLayout.EAST);
        edit.addActionListener(event -> {
            var dialog = new DateTimeDialog(SwingUtilities.getWindowAncestor(this), title, value, zone);
            dialog.setVisible(true);
            if (dialog.result() != null)
                setValue(dialog.result());
        });
        setValue(initial);
    }

    public Instant value() {
        return value;
    }

    public void setValue(Instant value) {
        Instant checked = ValidityDuration.validate(value, zone);
        Instant previous = this.value;
        this.value = checked;
        display.setText(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss", Locale.forLanguageTag("pt-BR")).withZone(zone).format(checked));
        display.setCaretPosition(0);
        display.setToolTipText(text("date.zone", zone.getId()));
        firePropertyChange("value", previous, checked);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (display != null) {
            display.setEnabled(enabled);
            edit.setEnabled(enabled);
        }
    }

    @Override
    public boolean requestFocusInWindow() {
        return edit.requestFocusInWindow();
    }

    private static final class CalendarIcon implements Icon {

        public int getIconWidth() {
            return 16;
        }

        public int getIconHeight() {
            return 16;
        }

        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.translate(x, y);
                g.setColor(component.isEnabled() ? component.getForeground() : UIManager.getColor("Label.disabledForeground"));
                g.drawRoundRect(1, 3, 13, 11, 2, 2);
                g.drawLine(1, 6, 14, 6);
                g.drawLine(4, 1, 4, 4);
                g.drawLine(11, 1, 11, 4);
                for (int row = 8; row <= 11; row += 3)
                    for (int col = 4; col <= 10; col += 3)
                        g.fillRect(col, row, 1, 1);
            } finally {
                g.dispose();
            }
        }

    }

}
