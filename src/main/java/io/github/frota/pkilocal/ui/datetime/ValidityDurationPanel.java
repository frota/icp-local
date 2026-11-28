package io.github.frota.pkilocal.ui.datetime;

import net.miginfocom.swing.MigLayout;
import javax.swing.*;
import java.text.ParseException;
import static io.github.frota.pkilocal.ui.Messages.text;

public final class ValidityDurationPanel extends JPanel {

    private final JSpinner quantity = new JSpinner(new SpinnerNumberModel(20, 1, 100, 1));
    private final JComboBox<ValidityDuration.Unit> unit = new JComboBox<>(ValidityDuration.Unit.values());
    private final JButton apply = new JButton(text("date.apply"));
    private int maximumYears;

    public ValidityDurationPanel() {
        this(20, 100);
    }

    public ValidityDurationPanel(int initialYears, int maximumYears) {
        super(new MigLayout("insets 0", "[90!][pref][pref]"));
        this.maximumYears = maximumYears;
        quantity.setModel(new SpinnerNumberModel(initialYears, 1, maximumYears, 1));
        quantity.setName("duration.quantity");
        unit.setName("duration.unit");
        apply.setName("duration.apply");
        quantity.getAccessibleContext().setAccessibleName(text("date.quantity"));
        unit.getAccessibleContext().setAccessibleName(text("date.unit"));
        apply.setToolTipText(text("date.applyHint"));
        add(quantity, "growx");
        add(unit);
        add(apply);
        unit.addActionListener(event -> {
            try {
                quantity.commitEdit();
            } catch (ParseException ex) {
                /* revert uncommitted editor text below */
            }

            int maximum = unit.getSelectedItem() == ValidityDuration.Unit.YEARS ? this.maximumYears : ((ValidityDuration.Unit) unit.getSelectedItem()).maximum();
            int value = Math.max(1, Math.min(maximum, ((Number) quantity.getValue()).intValue()));
            quantity.setModel(new SpinnerNumberModel(value, 1, maximum, 1));
        });
    }

    /** Updates the year shortcut when the selected certificate profile changes. */
    public void setMaximumYears(int maximumYears) {
        if (maximumYears < 1) throw new IllegalArgumentException("maximumYears");
        this.maximumYears = maximumYears;
        if (unit.getSelectedItem() == ValidityDuration.Unit.YEARS) {
            int value = Math.max(1, Math.min(maximumYears, ((Number) quantity.getValue()).intValue()));
            quantity.setModel(new SpinnerNumberModel(value, 1, maximumYears, 1));
        }
    }

    public ValidityDuration value() {
        try {
            quantity.commitEdit();
        } catch (ParseException ex) {
            quantity.requestFocusInWindow();
            throw new IllegalArgumentException("date.error.duration", ex);
        }

        return new ValidityDuration(((Number) quantity.getValue()).intValue(), (ValidityDuration.Unit) unit.getSelectedItem());
    }

    public void onApply(Runnable action) {
        apply.addActionListener(e -> action.run());
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (quantity != null) {
            quantity.setEnabled(enabled);
            unit.setEnabled(enabled);
            apply.setEnabled(enabled);
        }
    }

}
