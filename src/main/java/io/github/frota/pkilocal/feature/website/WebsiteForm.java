package io.github.frota.pkilocal.feature.website;

import net.miginfocom.swing.MigLayout;
import io.github.frota.pkilocal.ui.datetime.DateTimeField;
import io.github.frota.pkilocal.ui.datetime.ValidityDuration;
import io.github.frota.pkilocal.ui.datetime.ValidityDurationPanel;
import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Instant;
import java.util.*;
import java.util.List;

import static io.github.frota.pkilocal.ui.Messages.text;

final class WebsiteForm extends JDialog {

    private final JPanel fields = new JPanel(new MigLayout("insets 20, fillx, wrap 2", "[160:pref][grow,fill]"));
    private final Map<String, JComponent> inputs = new HashMap<>();
    private final JTextField name = new JTextField(32), cn = new JTextField(32);
    private final JTextArea dns = new JTextArea(3, 32), ips = new JTextArea(3, 32);
    private final JTextArea crls = new JTextArea(3, 32);
    private final JComboBox<WebsiteProfile> profile = new JComboBox<>(WebsiteProfile.values());
    private final DateTimeField start = new DateTimeField(text("website.form.start"), Instant.now());
    private final DateTimeField end = new DateTimeField(text("website.form.end"), new ValidityDuration(5, ValidityDuration.Unit.YEARS).applyTo(start.value()));
    private final ValidityDurationPanel duration = new ValidityDurationPanel(5, 5);
    private final JPasswordField password = new JPasswordField(), confirmation = new JPasswordField();
    private final JLabel error = new JLabel(" ");
    private final JButton create = new JButton(text("website.create")), cancel = new JButton(text("website.cancel"));
    private final JProgressBar progress = new JProgressBar();
    private final Runnable cancelTask;
    private final JComboBox<WebsiteIssuerService.Choice> issuer = new JComboBox<>();
    private final JPasswordField issuerPassword = new JPasswordField();
    private final JLabel issuerInfo = new JLabel(), signature = new JLabel();
    private boolean busy, closing;

    record Submission(WebsiteRequest request, char[] password, char[] issuerPassword) {
    }

    WebsiteForm(Component owner, java.util.List<WebsiteIssuerService.Choice> issuers, java.util.function.Consumer<Submission> submit, Runnable cancelTask) {
        super(SwingUtilities.getWindowAncestor(owner), text("website.form.title"), ModalityType.APPLICATION_MODAL);
        this.cancelTask = cancelTask;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        issuer.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof WebsiteIssuerService.Choice entry ? entry.toString() : "", index, selected, focus);
            }
        });
        issuers.forEach(issuer::addItem);
        field("issuer", issuer); field("issuerInfo", issuerInfo); field("issuerPassword", issuerPassword);
        heading("identity");
        field("name", name);
        field("cn", cn);

        heading("validitySection");
        field("start", start);
        field("duration", duration);
        inputs.put("validity", start);
        field("end", end);
        JLabel durationHint = new JLabel(text("date.applyHint"));
        durationHint.putClientProperty("FlatLaf.styleClass", "small");
        fields.add(durationHint, "span 2");
        heading("crypto");
        profile.setSelectedItem(WebsiteProfile.EC_256);
        field("profile", profile);
        field("signature", signature);
        heading("extensions");
        field("dns", new JScrollPane(dns));
        field("ip", new JScrollPane(ips));
        fields.add(new JLabel(text("website.form.sanHint")), "span 2");
        heading("revocation");
        field("crl", new JScrollPane(crls));
        fields.add(new JLabel(text("website.form.crlHint")), "span 2");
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
                    throw WebsiteRequest.invalid("password");
                if (issuerSecret.length == 0)
                    throw WebsiteRequest.invalid("issuerPassword");
                WebsiteRequest request = new WebsiteRequest(
                        name.getText(), cn.getText(), List.of(dns.getText().split("\\R")), List.of(ips.getText().split("\\R")), start.value(),
                        end.value(), (WebsiteProfile) profile.getSelectedItem(), selectedIssuer().reference(), List.of(crls.getText().split("\\R")));
                try {
                    WebsiteCertificateService.validateValidity(request, selectedIssuer().chain());
                } catch (Exception invalid) {
                    throw WebsiteRequest.invalid("validity");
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

    private WebsiteIssuerService.Choice selectedIssuer() {
        return (WebsiteIssuerService.Choice) issuer.getSelectedItem();
    }

    private void updateIssuer() {
        issuerPassword.setText("");
        var cert = selectedIssuer().certificate();
        issuerInfo.setText("<html>" + cert.getSubjectX500Principal().getName().replace("&", "&amp;").replace("<", "&lt;") + "<br>" + cert.getNotBefore() + " — " + cert.getNotAfter() + "</html>");
        signature.setText(WebsiteCertificateService.signature(cert));
        adjustEnd();
    }

    private void adjustEnd() {
        var maximum = WebsiteCertificateService.maximum(start.value(), selectedIssuer().chain());
        if (end.value().isAfter(maximum)) {
            end.setValue(maximum);
            error.setText(text("website.validityAdjusted"));
        } else {
            error.setText(" ");
        }
    }

    private void heading(String key) {
        JLabel label = new JLabel(text("website.form." + key));
        label.putClientProperty("FlatLaf.styleClass", "h3");
        fields.add(label, "span 2, gaptop 12, gapbottom 4");
    }

    private void field(String key, JComponent component) {
        component.setName("website." + key);
        JComponent input = component instanceof JScrollPane scroll && scroll.getViewport().getView() instanceof JComponent view ? view : component;
        JLabel label = new JLabel(text("website.form." + key));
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
