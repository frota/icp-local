package io.github.frota.pkilocal.feature.demo;

import net.miginfocom.swing.MigLayout;

import javax.swing.*;

import static io.github.frota.pkilocal.ui.Messages.text;

public final class DemoPanel extends JPanel {

    private final JTextField name = new JTextField(28);
    private final JSpinner steps = new JSpinner(new SpinnerNumberModel(30, 1, 100, 1));
    private final JButton run = new JButton(text("demo.run"));
    private final JButton cancel = new JButton(text("demo.cancel"));
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JTextArea result = new JTextArea(5, 35);

    public DemoPanel() {
        super(new MigLayout("insets 24, fillx, wrap 2", "[][grow,fill]"));
        add(new JLabel(text("demo.description")), "span 2, wrap, gapbottom 20");
        JLabel nameLabel = new JLabel(text("demo.name"));
        nameLabel.setLabelFor(name);
        add(nameLabel);
        add(name);
        JLabel stepsLabel = new JLabel(text("demo.steps"));
        stepsLabel.setLabelFor(steps);
        add(stepsLabel);
        add(steps, "w 100!, alignx left");
        JPanel buttons = new JPanel(new MigLayout("insets 0"));
        buttons.add(run);
        buttons.add(cancel);
        add(buttons, "span 2, gapy 12");
        progress.setStringPainted(true);
        add(progress, "span 2, growx");
        result.setEditable(false);
        result.setLineWrap(true);
        result.setWrapStyleWord(true);
        result.setOpaque(false);
        add(result, "span 2, growx, gapy 12");
        setRunning(false);
    }

    public DemoRequest request() {
        try {
            steps.commitEdit();
        } catch (java.text.ParseException ex) {
            throw new IllegalArgumentException("demo.validation.steps", ex);
        }
        return new DemoRequest(name.getText(), ((Number) steps.getValue()).intValue());
    }

    public void onRun(Runnable handler) {
        run.addActionListener(event -> handler.run());
    }

    public void onCancel(Runnable handler) {
        cancel.addActionListener(event -> handler.run());
    }

    public void setProgress(int value) {
        progress.setValue(value);
    }

    public void showResult(String value) {
        result.setText(value);
    }

    public void setRunning(boolean running) {
        name.setEnabled(!running);
        steps.setEnabled(!running);
        run.setEnabled(!running);
        cancel.setEnabled(running);
    }

}
