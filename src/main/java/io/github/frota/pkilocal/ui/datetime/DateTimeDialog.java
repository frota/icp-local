package io.github.frota.pkilocal.ui.datetime;

import net.miginfocom.swing.MigLayout;
import com.formdev.flatlaf.FlatLaf;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.time.*;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import static io.github.frota.pkilocal.ui.Messages.text;

/** Draft selection stays local to this modal until OK is pressed. */
public final class DateTimeDialog extends JDialog {

    private final ZoneId zone;
    private final ZoneOffset preferredOffset;
    private final JComboBox<String> month = new JComboBox<>();
    private final JSpinner year = new JSpinner(new SpinnerNumberModel(2026, 1950, 9999, 1));
    private final JSpinner hour = number("hour", 23), minute = number("minute", 59), second = number("second", 59);
    private final CalendarPanel calendar;
    private final JLabel error = new JLabel(" ");
    private LocalDate selected;
    private Instant result;
    private boolean updating;

    public DateTimeDialog(Window owner, String title, Instant initial, ZoneId zone) {
        super(owner, text("date.editTitle", title), ModalityType.DOCUMENT_MODAL);
        this.zone = zone;
        var local = ValidityDuration.validate(initial, zone).atZone(zone);
        preferredOffset = local.getOffset();
        selected = local.toLocalDate();
        setName("date.dialog");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel body = new JPanel(new MigLayout("insets panel, fillx, wrap 1", "[grow,fill]"));
        JPanel dateTime = new JPanel(new MigLayout("insets panel, fillx, wrap 1", "[grow,fill]"));
        dateTime.setBorder(BorderFactory.createEtchedBorder());
        dateTime.setToolTipText(text("date.zone", zone.getId()));
        JPanel navigation = new JPanel(new MigLayout("insets 0, alignx center", "[pref][80!]"));
        Locale locale = Locale.forLanguageTag("pt-BR");
        for (Month value : Month.values())
            month.addItem(value.getDisplayName(TextStyle.FULL, locale));

        month.setName("date.month");
        year.setName("date.year");
        month.getAccessibleContext().setAccessibleName(text("date.month"));
        year.getAccessibleContext().setAccessibleName(text("date.year"));
        year.setEditor(new JSpinner.NumberEditor(year, "0000"));
        navigation.add(month);
        navigation.add(year, "growx");
        dateTime.add(navigation, "alignx center, growx 0");
        calendar = new CalendarPanel(locale);
        installCalendarKeys(calendar);
        dateTime.add(calendar, "growx");
        JPanel clock = new JPanel(new MigLayout("insets 0", "[60!]2[]2[60!]2[]2[60!]"));
        clock.add(hour, "growx");
        clock.add(new JLabel(":"));
        clock.add(minute, "growx");
        clock.add(new JLabel(":"));
        clock.add(second, "growx");
        clock.setToolTipText(text("date.zone", zone.getId()));
        dateTime.add(clock, "alignx center, growx 0");
        JPanel shortcuts = new JPanel(new MigLayout("insets 0, alignx center", "[][][]"));
        shortcut(shortcuts, "startYear", () -> setDraft(LocalDateTime.of((Integer) year.getValue(), 1, 1, 0, 0)));
        shortcut(shortcuts, "now", () -> setDraft(LocalDateTime.now(zone)));
        shortcut(shortcuts, "endYear", () -> setDraft(LocalDateTime.of((Integer) year.getValue(), 12, 31, 23, 59, 59)));
        dateTime.add(shortcuts, "alignx center, growx 0, gaptop unrel");
        body.add(dateTime);
        error.setForeground(UIManager.getColor("Component.error.focusedBorderColor"));
        error.setName("date.error");
        body.add(error, "w 0:pref, hidemode 3");
        error.setVisible(false);
        JPanel buttons = new JPanel(new MigLayout("insets 0, alignx right", "[sg buttons][sg buttons]"));
        JButton ok = new JButton(text("date.ok")), cancel = new JButton(text("root.cancel"));
        ok.setName("date.ok");
        cancel.setName("date.cancel");
        if (System.getProperty("os.name", "").startsWith("Windows")) {
            buttons.add(ok);
            buttons.add(cancel);
        } else {
            buttons.add(cancel);
            buttons.add(ok);
        }
        body.add(buttons, "gaptop unrel");
        setContentPane(body);
        month.addActionListener(e -> changeMonth());
        year.addChangeListener(e -> changeMonth());
        ok.addActionListener(e -> confirm());
        cancel.addActionListener(e -> dispose());
        getRootPane().setDefaultButton(ok);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDraft(local.toLocalDateTime());
        pack();
        setMinimumSize(getSize());
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    public Instant result() {
        return result;
    }

    private static JSpinner number(String name, int maximum) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(0, 0, maximum, 1));
        spinner.setEditor(new JSpinner.NumberEditor(spinner, "00"));
        spinner.setName("date." + name);
        spinner.getAccessibleContext().setAccessibleName(text("date." + name));
        return spinner;
    }

    private void shortcut(JPanel panel, String key, Runnable action) {
        JButton button = new JButton(text("date." + key));
        button.setName("date." + key);
        button.addActionListener(e -> {
            try {
                year.commitEdit();
                action.run();
                error.setVisible(false);
            } catch (java.text.ParseException | IllegalArgumentException ex) {
                showError("date.error.input");
            }
        });
        button.setMargin(new Insets(2, 2, 2, 2));
        panel.add(button);
    }

    private void setDraft(LocalDateTime date) {
        updating = true;
        try {
            selected = date.toLocalDate();
            month.setSelectedIndex(date.getMonthValue() - 1);
            year.setValue(date.getYear());
            hour.setValue(date.getHour());
            minute.setValue(date.getMinute());
            second.setValue(date.getSecond());
        } finally {
            updating = false;
        }
        render();
    }

    private void changeMonth() {
        if (updating)
            return;

        YearMonth target = YearMonth.of((Integer) year.getValue(), month.getSelectedIndex() + 1);
        selected = target.atDay(Math.min(selected.getDayOfMonth(), target.lengthOfMonth()));
        render();
    }

    private void moveMonth(int amount) {
        try {
            year.commitEdit();
            moveTo(selected.plusMonths(amount));
        } catch (java.text.ParseException ex) {
            showError("date.error.input");
        }
    }

    private void moveTo(LocalDate date) {
        if (date.getYear() < 1950 || date.getYear() > 9999)
            return;

        updating = true;
        try {
            selected = date;
            month.setSelectedIndex(date.getMonthValue() - 1);
            year.setValue(date.getYear());
        } finally {
            updating = false;
        }
        render();
    }

    private void render() {
        calendar.refresh();
    }

    private void installCalendarKeys(JPanel calendar) {
        bind(calendar, "LEFT", () -> moveTo(selected.minusDays(1)));
        bind(calendar, "RIGHT", () -> moveTo(selected.plusDays(1)));
        bind(calendar, "UP", () -> moveTo(selected.minusDays(7)));
        bind(calendar, "DOWN", () -> moveTo(selected.plusDays(7)));
        bind(calendar, "PAGE_UP", () -> moveMonth(-1));
        bind(calendar, "PAGE_DOWN", () -> moveMonth(1));
        bind(calendar, "HOME", () -> moveTo(selected.withDayOfMonth(1)));
        bind(calendar, "END", () -> moveTo(selected.with(TemporalAdjusters.lastDayOfMonth())));
    }

    private void bind(JPanel calendar, String key, Runnable action) {
        calendar.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key);
        calendar.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key), key);
        calendar.getActionMap().put(key, new AbstractAction() {

            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
                calendar.requestFocusInWindow();
            }

        });
    }

    private void confirm() {
        try {
            year.commitEdit();
            hour.commitEdit();
            minute.commitEdit();
            second.commitEdit();
            result = ValidityDuration.resolve(selected.atTime((Integer) hour.getValue(), (Integer) minute.getValue(), (Integer) second.getValue()), zone,
                    preferredOffset);
            dispose();
        } catch (java.text.ParseException ex) {
            showError("date.error.input");
        } catch (IllegalArgumentException ex) {
            showError(ex.getMessage());
        }
    }

    private void showError(String key) {
        error.setText("<html>" + text(key) + "</html>");
        error.setVisible(true);
        pack();
    }

    /** Flat label cells and the same calendar palette used by KSE. */
    private final class CalendarPanel extends JPanel {

        private static final Color HEADER_BLUE = new Color(51, 119, 204);
        private final JLabel[] headers = new JLabel[7];
        private final JLabel[] days = new JLabel[42];

        CalendarPanel(Locale locale) {
            super(new MigLayout("insets 0, fill, wrap 7, gap 0 2", "[sg day,grow,fill]".repeat(7)));
            setName("date.calendar");
            setFocusable(true);
            setToolTipText(text("date.zone", zone.getId()));
            getAccessibleContext().setAccessibleName(text("date.calendar"));
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLoweredBevelBorder(), BorderFactory.createEmptyBorder(2, 2, 2, 2)));
            for (int i = 0; i < headers.length; i++) {
                headers[i] = new JLabel(DayOfWeek.of(i + 1).getDisplayName(TextStyle.SHORT, locale), SwingConstants.CENTER);
                headers[i].setOpaque(true);
                headers[i].setName("date.weekday." + i);
                add(headers[i]);
            }
            for (int i = 0; i < days.length; i++) {
                JLabel day = new JLabel(" ", SwingConstants.CENTER);
                day.setOpaque(true);
                days[i] = day;
                add(day);
                day.addMouseListener(new MouseAdapter() {

                    @Override
                    public void mouseClicked(MouseEvent event) {
                        if (day.getClientProperty("date.value") instanceof LocalDate value) {
                            selected = value;
                            refresh();
                        }
                        requestFocusInWindow();
                    }

                });
            }
            refresh();
        }

        @Override
        public void updateUI() {
            super.updateUI();
            if (days != null && days[0] != null)
                refresh();
        }

        void refresh() {
            boolean dark = FlatLaf.isLafDark();
            Color background = dark ? Color.DARK_GRAY : Color.WHITE;
            Color foreground = dark ? Color.LIGHT_GRAY : HEADER_BLUE;
            setBackground(background);
            for (JLabel header : headers) {
                header.setBackground(HEADER_BLUE);
                header.setForeground(Color.WHITE);
            }
            YearMonth current = YearMonth.from(selected);
            int offset = current.atDay(1).getDayOfWeek().getValue() - 1;
            for (int i = 0; i < days.length; i++) {
                int number = i - offset + 1;
                boolean valid = number >= 1 && number <= current.lengthOfMonth();
                boolean chosen = valid && number == selected.getDayOfMonth();
                JLabel day = days[i];
                day.setText(valid ? Integer.toString(number) : " ");
                day.setName(valid ? "date.day." + number : "date.blank." + i);
                day.putClientProperty("date.value", valid ? current.atDay(number) : null);
                day.putClientProperty("date.selected", chosen);
                day.setBackground(chosen ? Color.BLUE : background);
                day.setForeground(chosen ? Color.WHITE : foreground);
                day.getAccessibleContext().setAccessibleName(valid ? current.atDay(number).toString() : "");
                day.getAccessibleContext().setAccessibleDescription(chosen ? text("date.selected") : "");
            }
            getAccessibleContext().setAccessibleDescription(selected.toString());
            repaint();
        }

    }

}
