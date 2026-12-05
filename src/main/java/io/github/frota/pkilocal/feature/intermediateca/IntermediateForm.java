package io.github.frota.pkilocal.feature.intermediateca;

import net.miginfocom.swing.MigLayout;
import io.github.frota.pkilocal.ui.datetime.DateTimeField;
import io.github.frota.pkilocal.ui.datetime.ValidityDuration;
import io.github.frota.pkilocal.ui.datetime.ValidityDurationPanel;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.function.BiConsumer;

import static io.github.frota.pkilocal.ui.Messages.text;

final class IntermediateForm extends JDialog {

    private final JPanel fields = new JPanel(new MigLayout("insets 20, fillx, wrap 2", "[160:pref][grow,fill]"));
    private final Map<String, JComponent> inputs = new HashMap<>();
    private final JTextField name = new JTextField(32),
            cn = new JTextField(32),
            country = new JTextField("BR"),
            organization = new JTextField("ICP-Local"),
            unit = new JTextField(),
            oid = new JTextField(),
            cps = new JTextField();
    private final JTextArea crls = new JTextArea(3, 32);
    private final JComboBox<IntermediateProfile> profile = new JComboBox<>(IntermediateProfile.values());
    private final DateTimeField start = new DateTimeField(text("intermediate.form.start"), Instant.now());
    private final DateTimeField end = new DateTimeField(text("intermediate.form.end"), new ValidityDuration(10, ValidityDuration.Unit.YEARS).applyTo(start.value()));
    private final ValidityDurationPanel duration = new ValidityDurationPanel(10, 10);
    private final JPasswordField password = new JPasswordField(), confirmation = new JPasswordField();
    private final JLabel error = new JLabel(" ");
    private final JToggleButton advanced = new JToggleButton(text("intermediate.form.advanced"));
    private final JButton create = new JButton(text("intermediate.create")), cancel = new JButton(text("intermediate.cancel"));
    private final JProgressBar progress = new JProgressBar();
    private final Runnable cancelTask;
    private final JComboBox<io.github.frota.pkilocal.feature.rootca.RootEntry> issuer = new JComboBox<>();
    private final JPasswordField issuerPassword = new JPasswordField();
    private final JLabel issuerInfo = new JLabel(), signature = new JLabel();
    private boolean busy, closing;
    record Submission(IntermediateRequest request, char[] password, char[] issuerPassword) {
    }

    private String previousName = "";

    IntermediateForm(Component owner, java.util.List<io.github.frota.pkilocal.feature.rootca.RootEntry> issuers, java.util.function.Consumer<Submission> submit, Runnable cancelTask) {
        super(SwingUtilities.getWindowAncestor(owner), text("intermediate.form.title"), ModalityType.APPLICATION_MODAL);
        this.cancelTask = cancelTask;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        issuer.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof io.github.frota.pkilocal.feature.rootca.RootEntry entry ? entry.name() : "", index, selected, focus);
            }
        });
        issuers.forEach(issuer::addItem);
        field("issuer", issuer); field("issuerInfo", issuerInfo); field("issuerPassword", issuerPassword);
        heading("identity");
        field("name", name);
        field("cn", cn);
        field("country", country);
        field("organization", organization);
        field("unit", unit);
        heading("validitySection");
        field("start", start);
        field("duration", duration);
        inputs.put("validity", start);
        field("end", end);
        JLabel durationHint = new JLabel(text("date.applyHint"));
        durationHint.putClientProperty("FlatLaf.styleClass", "small");
        fields.add(durationHint, "span 2");
        heading("crypto");
        profile.setSelectedItem(IntermediateProfile.EC_384);
        field("profile", profile);
        field("signature", signature);
        heading("extensions");
        field("crl", new JScrollPane(crls));
        JLabel hint = new JLabel(text("intermediate.form.crlHint"));
        hint.putClientProperty("FlatLaf.styleClass", "small");
        fields.add(hint, "span 2");
        fields.add(advanced, "span 2, gaptop 6");
        JPanel policies = new JPanel(new MigLayout("insets 0, fillx, wrap 2", "[160:pref][grow,fill]"));
        JLabel oidLabel = new JLabel(text("intermediate.form.policy")), cpsLabel = new JLabel(text("intermediate.form.cps"));
        oidLabel.setLabelFor(oid);
        cpsLabel.setLabelFor(cps);
        policies.add(oidLabel);
        policies.add(oid);
        policies.add(cpsLabel);
        policies.add(cps);
        inputs.put("policy", oid);
        inputs.put("cps", cps);
        fields.add(policies, "span 2, growx, hidemode 3");
        policies.setVisible(false);
        advanced.addActionListener(e -> {
            policies.setVisible(advanced.isSelected());
            fields.revalidate();
        });
        heading("protection");
        field("password", password);
        field("confirmation", confirmation);
        JScrollPane scroll = new JScrollPane(fields);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        add(scroll, BorderLayout.CENTER);
        JPanel footer = new JPanel(new MigLayout("insets 12 20, fillx, wrap 1", "[grow,fill]"));
        error.setForeground(UIManager.getColor("Component.error.focusedBorderColor"));
        footer.add(error);
        progress.setIndeterminate(true);
        progress.setVisible(false);
        footer.add(progress, "hidemode 3");
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(cancel);
        buttons.add(create);
        footer.add(buttons);
        add(footer, BorderLayout.SOUTH);
        name.getDocument().addDocumentListener(new DocumentListener() {

            public void insertUpdate(DocumentEvent e) {
                sync();
            }

            public void removeUpdate(DocumentEvent e) {
                sync();
            }

            public void changedUpdate(DocumentEvent e) {
                sync();
            }

            private void sync() {
                if (cn.getText().equals(previousName))
                    cn.setText(name.getText());
                previousName = name.getText();
            }

        });
        duration.onApply(() -> {
            try {
                end.setValue(duration.value().applyTo(start.value()));
                adjustEnd();
            } catch (IllegalArgumentException ex) {
                error.setText("<html>" + text(ex.getMessage()) + "</html>");
            }
        });
        create.addActionListener(e -> {
            char[] secret = password.getPassword(), repeated = confirmation.getPassword(), issuerSecret = issuerPassword.getPassword();
            try {
                if (secret.length == 0 || !Arrays.equals(secret, repeated))
                    throw IntermediateRequest.invalid("password");
                if (issuerSecret.length == 0) throw IntermediateRequest.invalid("issuerPassword");
                IntermediateRequest request = new IntermediateRequest(name.getText(), cn.getText(), country.getText(), organization.getText(), unit.getText(), start.value(),
                        end.value(), (IntermediateProfile) profile.getSelectedItem(), List.of(crls.getText().split("\\R")), oid.getText(), cps.getText(), selectedIssuer().id());
                try {
                    IntermediateCertificateService.validateValidity(request, selectedIssuer().certificate());
                }
                catch (Exception invalid) {
                    throw IntermediateRequest.invalid("validity");
                }
                submit.accept(new Submission(request, secret, issuerSecret));
                issuerSecret = null;
                secret = null; // ownership transfers to the worker, which clears it in finally
            } catch (IllegalArgumentException ex) {
                showValidation(ex.getMessage());
            } finally {
                if (secret != null)
                    Arrays.fill(secret, '\0');
                if (issuerSecret != null) Arrays.fill(issuerSecret, '\0');
                Arrays.fill(repeated, '\0');
            }
        });
        cancel.addActionListener(e -> requestClose());
        addWindowListener(new WindowAdapter() {

            @Override
            public void windowClosing(WindowEvent e) {
                requestClose();
            }

        });
        issuer.addActionListener(e -> updateIssuer());
        updateIssuer();
        getRootPane().setDefaultButton(create);
        getRootPane().registerKeyboardAction(e -> requestClose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setMinimumSize(new Dimension(620, 450));
        Rectangle screen = getGraphicsConfiguration().getBounds();
        setSize(740, Math.min(850, screen.height - 100));
        setLocationRelativeTo(owner);
    }

    private io.github.frota.pkilocal.feature.rootca.RootEntry selectedIssuer() {
        return (io.github.frota.pkilocal.feature.rootca.RootEntry) issuer.getSelectedItem();
    }

    private void updateIssuer() {
        issuerPassword.setText("");
        var cert = selectedIssuer().certificate();
        issuerInfo.setText("<html>" + cert.getSubjectX500Principal().getName().replace("&", "&amp;").replace("<", "&lt;") + "<br>" + cert.getNotBefore() + " — " + cert.getNotAfter() + "</html>");
        signature.setText(IntermediateCertificateService.signature(cert));
        adjustEnd();
    }

    private void adjustEnd() {
        var maximum = IntermediateCertificateService.maximum(start.value(), selectedIssuer().certificate());
        if (end.value().isAfter(maximum)) {
            end.setValue(maximum);
            error.setText(text("intermediate.validityAdjusted"));
        } else {
            error.setText(" ");
        }
    }

    private void heading(String key) {
        JLabel label = new JLabel(text("intermediate.form." + key));
        label.putClientProperty("FlatLaf.styleClass", "h3");
        fields.add(label, "span 2, gaptop 12, gapbottom 4");
    }

    private void field(String key, JComponent component) {
        component.setName("intermediate." + key);
        JComponent input = component instanceof JScrollPane scroll && scroll.getViewport().getView() instanceof JComponent view ? view : component;
        JLabel label = new JLabel(text("intermediate.form." + key));
        label.setLabelFor(input);
        fields.add(label);
        fields.add(component);
        inputs.put(key, input);
    }

    private void requestClose() {
        if (busy) {
            closing = true;
            cancelTask.run();
            cancel.setEnabled(false);
        } else {
            dispose();
        }
    }

    void setCrlUrls(java.util.List<String> urls) {
        crls.setText(String.join("\n", urls));
    }

    void setBusy(boolean value) {
        busy = value;
        enable(fields, !value);
        create.setEnabled(!value);
        cancel.setEnabled(true);
        progress.setVisible(value);
        if (value)
            error.setText(" ");
        if (!value && closing)
            dispose();
    }

    private static void enable(Container parent, boolean value) {
        for (Component child : parent.getComponents()) {
            child.setEnabled(value);
            if (child instanceof Container c)
                enable(c, value);
        }
    }

    void showValidation(String key) {
        error.setText("<html>" + text(key) + "</html>");
        String field = key.substring(key.lastIndexOf('.') + 1);
        if ((field.equals("policy") || field.equals("cps")) && !advanced.isSelected())
            advanced.doClick();
        JComponent component = inputs.get(field);
        if (component != null) {
            component.requestFocusInWindow();
            component.scrollRectToVisible(new Rectangle(0, 0, component.getWidth(), component.getHeight()));
        }
    }

    @Override
    public void dispose() {
        issuerPassword.setText("");
        password.setText("");
        confirmation.setText("");
        super.dispose();
    }

}
