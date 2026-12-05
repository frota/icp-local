package io.github.frota.pkilocal.feature.icpbrasil;

import io.github.frota.pkilocal.feature.website.WebsiteIssuerService;
import net.miginfocom.swing.MigLayout;
import io.github.frota.pkilocal.ui.datetime.DateTimeField;
import io.github.frota.pkilocal.ui.datetime.ValidityDuration;
import io.github.frota.pkilocal.ui.datetime.ValidityDurationPanel;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Instant;
import java.util.*;
import java.util.List;

import static io.github.frota.pkilocal.ui.Messages.text;

final class IcpForm extends JDialog {

    private final JPanel fields = new JPanel(new MigLayout("insets 20, fillx, wrap 2, hidemode 3", "[160:pref][grow,fill]"));
    private final Map<String, JComponent> inputs = new HashMap<>();
    private final JTextField name = new JTextField(32), cn = new JTextField(32), socialName = new JTextField(32);
    private final JTextField document = new JTextField(), birthDate = new JTextField(), email = new JTextField();
    private final JTextField responsibleName = new JTextField(), responsibleCpf = new JTextField(), responsibleBirthDate = new JTextField();
    private final JComboBox<CertificateType> type;
    private final JTextField policy = new JTextField(), cps = new JTextField(), caIssuers = new JTextField(), ocsp = new JTextField();
    private final JTextArea crl = new JTextArea(2, 32);
    private final HolderType holder;
    private final Map<String, JLabel> labels = new HashMap<>();
    private final JLabel typeHint = new JLabel();
    private final JComboBox<IcpProfile> profile = new JComboBox<>(IcpProfile.values());
    private final DateTimeField start = new DateTimeField(text("icp.form.start"), Instant.now());
    private final DateTimeField end = new DateTimeField(text("icp.form.end"), new ValidityDuration(1, ValidityDuration.Unit.YEARS).applyTo(start.value()));
    private final ValidityDurationPanel duration = new ValidityDurationPanel(1, 5);
    private final JPasswordField password = new JPasswordField(), confirmation = new JPasswordField();
    private final JLabel error = new JLabel(" ");
    private final JButton create = new JButton(text("icp.create")), cancel = new JButton(text("icp.cancel"));
    private final JProgressBar progress = new JProgressBar();
    private final Runnable cancelTask;
    private final JComboBox<WebsiteIssuerService.Choice> issuer = new JComboBox<>();
    private final JPasswordField issuerPassword = new JPasswordField();
    private final JLabel issuerInfo = new JLabel(), signature = new JLabel();
    private boolean busy, closing;

    record Submission(IcpRequest request, char[] password, char[] issuerPassword) {

    }

    IcpForm(Component owner, HolderType holder, java.util.List<WebsiteIssuerService.Choice> issuers, java.util.function.Consumer<Submission> submit,
            Runnable cancelTask) {
        super(SwingUtilities.getWindowAncestor(owner), text("icp.form.title", holder), ModalityType.APPLICATION_MODAL);
        this.cancelTask = cancelTask;
        this.holder = holder;
        ((AbstractDocument) document.getDocument()).setDocumentFilter(new BrazilianDocumentFilter(holder));
        ((AbstractDocument) responsibleCpf.getDocument()).setDocumentFilter(new BrazilianDocumentFilter(HolderType.CPF));
        type = new JComboBox<>(holder.types());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        issuer.setRenderer(new DefaultListCellRenderer() {

            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof WebsiteIssuerService.Choice entry ? entry.toString() : "", index, selected,
                    focus);
            }

        });
        issuers.forEach(issuer::addItem);
        field("issuer", issuer);
        field("issuerInfo", issuerInfo);
        field("issuerPassword", issuerPassword);
        heading("identity");
        field("name", name);
        field("holderName", cn);
        if (holder == HolderType.CPF)
            field("socialName", socialName);
        field("document", document);
        labels.get("holderName").setText(text("icp.form.holderName." + holder));
        labels.get("document").setText(text("icp.form.document." + holder));
        field("type", type);
        fields.add(typeHint, "span 2");
        field("birthDate", birthDate);
        field("responsibleName", responsibleName);
        field("responsibleCpf", responsibleCpf);
        field("responsibleBirthDate", responsibleBirthDate);
        field("email", email);

        heading("validitySection");
        field("start", start);
        field("duration", duration);
        inputs.put("validity", start);
        field("end", end);
        JLabel durationHint = new JLabel(text("date.applyHint"));
        durationHint.putClientProperty("FlatLaf.styleClass", "small");
        fields.add(durationHint, "span 2");
        heading("crypto");
        profile.setSelectedItem(IcpProfile.EC_256);
        field("profile", profile);
        field("signature", signature);
        JCheckBox advanced = new JCheckBox(text("icp.form.advanced"));
        fields.add(advanced, "span 2");
        field("policy", policy);
        field("cps", cps);
        field("crl", new JScrollPane(crl));
        field("caIssuers", caIssuers);
        field("ocsp", ocsp);
        JLabel policyHint = new JLabel(text("icp.form.policyHint"));
        fields.add(policyHint, "span 2");
        policyHint.setVisible(false);
        java.util.List<String> advancedKeys = List.of("policy", "cps", "crl", "caIssuers", "ocsp");
        advancedKeys.forEach(key -> visible(key, false));
        advanced.addActionListener(e -> {
            advancedKeys.forEach(key -> visible(key, advanced.isSelected()));
            policyHint.setVisible(advanced.isSelected());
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
                    throw IcpRequest.invalid("password");
                if (issuerSecret.length == 0)
                    throw IcpRequest.invalid("issuerPassword");
                IcpRequest request = new IcpRequest(name.getText(), holder, selectedType(), cn.getText(), socialName.getText(), document.getText(),
                    holder == HolderType.CPF ? date(birthDate, "birthDate") : null,
                    responsibleName.getText(), responsibleCpf.getText(), holder == HolderType.CNPJ && !selectedType().seal() ? date(responsibleBirthDate,
                    "responsibleBirthDate") : null,
                    email.getText(), start.value(), end.value(), (IcpProfile) profile.getSelectedItem(), selectedIssuer().reference(),
                    policy.getText(), cps.getText(), List.of(crl.getText().split("\\R")), caIssuers.getText(), ocsp.getText());
                try {
                    IcpCertificateService.validateValidity(request, selectedIssuer().chain());
                } catch (Exception invalid) {
                    throw IcpRequest.invalid("validity");
                }
                submit.accept(new Submission(request, secret, issuerSecret));
                issuerSecret = null;
                secret = null; // ownership transfers to the worker, which clears it in finally
            } catch (IllegalArgumentException ex) {
                showValidation(ex.getMessage());
            } finally {
                if (secret != null)
                    Arrays.fill(secret, '\0');
                if (issuerSecret != null)
                    Arrays.fill(issuerSecret, '\0');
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
        type.addActionListener(e -> updateType());
        start.addPropertyChangeListener("value", e -> adjustEnd());
        updateType();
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
        issuerInfo.setText("<html>" + cert.getSubjectX500Principal().getName().replace("&", "&amp;").replace("<", "&lt;") + "<br>"
            + cert.getNotBefore() + " — " + cert.getNotAfter() + "</html>");
        signature.setText(IcpCertificateService.signature(cert));
        adjustEnd();
    }

    private void adjustEnd() {
        var maximum = IcpCertificateService.maximum(start.value(), selectedType(), selectedIssuer().chain());
        if (end.value().isAfter(maximum)) {
            end.setValue(maximum);
            error.setText(text("icp.validityAdjusted"));
        } else {
            error.setText(" ");
        }
    }

    private CertificateType selectedType() {
        return (CertificateType) type.getSelectedItem();
    }

    private static java.time.LocalDate date(JTextField field, String key) {
        try {
            return java.time.LocalDate.parse(field.getText().strip(),
                java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT));
        } catch (java.time.format.DateTimeParseException ex) {
            throw IcpRequest.invalid(key);
        }
    }

    private void visible(String key, boolean value) {
        labels.get(key).setVisible(value);
        for (Component component : fields.getComponents())
            if (component instanceof JComponent c && key.equals(c.getClientProperty("icp.row")))
                c.setVisible(value);
    }

    private void updateType() {
        duration.setMaximumYears(selectedType().maximumYears());
        visible("birthDate", holder == HolderType.CPF);
        for (String key : List.of("responsibleName", "responsibleCpf", "responsibleBirthDate"))
            visible(key, holder == HolderType.CNPJ && !selectedType().seal());
        visible("email", !selectedType().seal());
        policy.setText(selectedType().defaultPolicy());
        typeHint.setText(text(selectedType().simulatedHardware() ? "icp.simulation" : "icp.localHint"));
        adjustEnd();
        fields.revalidate();
        fields.repaint();
    }

    private void heading(String key) {
        JLabel label = new JLabel(text("icp.form." + key));
        label.putClientProperty("FlatLaf.styleClass", "h3");
        fields.add(label, "span 2, gaptop 12, gapbottom 4");
    }

    private void field(String key, JComponent component) {
        component.setName("icp." + key);
        JComponent input = component instanceof JScrollPane scroll && scroll.getViewport().getView() instanceof JComponent view ? view : component;
        JLabel label = new JLabel(text("icp.form." + key));
        label.setLabelFor(input);
        labels.put(key, label);
        fields.add(label);
        fields.add(component);
        inputs.put(key, input);
        component.putClientProperty("icp.row", key);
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
        crl.setText(String.join("\n", urls));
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
