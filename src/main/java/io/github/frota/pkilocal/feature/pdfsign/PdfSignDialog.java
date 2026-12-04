package io.github.frota.pkilocal.feature.pdfsign;

import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static io.github.frota.pkilocal.ui.Messages.text;

final class PdfSignDialog extends JDialog {

    final JTextField pdf = new JTextField(), p12 = new JTextField();
    final JPasswordField password = new JPasswordField();
    final JButton choosePdf = new JButton(text("pdf.browse")), chooseP12 = new JButton(text("pdf.browse"));
    final JButton load = new JButton(text("pdf.load")), sign = new JButton(text("pdf.sign")), cancel = new JButton(text("pdf.cancel"));
    final JComboBox<SigningIdentity> identities = new JComboBox<>();
    final JCheckBox visibleStamp = new JCheckBox(text("pdf.stamp.enable"));
    final JCheckBox showDocument = new JCheckBox(text("pdf.stamp.showDocument"));
    final JTextArea extra = new JTextArea(4, 18);
    final JButton image = new JButton(text("pdf.image.choose")), clearImage = new JButton(text("pdf.image.clear"));
    final JLabel imageName = new JLabel(text("pdf.image.default"));
    final JSpinner page = new JSpinner(new SpinnerNumberModel(1, 1, 1, 1));
    final JComboBox<String> zoom = new JComboBox<>(new String[]{"75%", "100%", "150%", "200%"});
    final JButton previewButton = new JButton(text("pdf.preview.load"));
    final PdfPreviewPanel preview = new PdfPreviewPanel();
    private final JLabel details = new JLabel(" "), status = new JLabel(text("status.ready"));
    private final JProgressBar progress = new JProgressBar();
    private boolean busy;

    PdfSignDialog(Window owner) {
        super(owner, text("pdf.title"), ModalityType.APPLICATION_MODAL);
        setName("pdf.dialog");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        JPanel content = new JPanel(new MigLayout("insets 16, fill, wrap 1", "[grow,fill]", "[][][grow,fill][]"));
        setContentPane(content);
        JPanel files = new JPanel(new MigLayout("insets 0, fillx, wrap 3", "[][grow,fill][]"));
        files.add(new JLabel(text("pdf.input"))); files.add(pdf); files.add(choosePdf);
        files.add(new JLabel(text("pdf.p12"))); files.add(p12); files.add(chooseP12);
        files.add(new JLabel(text("pdf.password"))); files.add(password); files.add(load);
        files.add(new JLabel(text("pdf.certificate"))); files.add(identities, "span 2, growx");
        files.add(details, "span 3, growx");
        content.add(files);
        JPanel navigation = new JPanel(new MigLayout("insets 0", "[][][][][]"));
        navigation.add(previewButton);
        navigation.add(new JLabel(text("pdf.page"))); navigation.add(page, "w 75!");
        navigation.add(new JLabel(text("pdf.zoom"))); navigation.add(zoom);
        content.add(navigation);
        JPanel center = new JPanel(new MigLayout("insets 0, fill", "[grow,fill][260!,fill]", "[grow,fill]"));
        center.add(new JScrollPane(preview));
        JPanel options = new JPanel(new MigLayout("insets 8, fillx, wrap 1", "[grow,fill]"));
        options.add(visibleStamp);
        options.add(new JLabel("<html>" + text("pdf.stamp.hint") + "</html>"));
        options.add(showDocument, "gaptop 8");
        options.add(new JLabel(text("pdf.extra")), "gaptop 12");
        extra.setLineWrap(true); extra.setWrapStyleWord(true);
        options.add(new JScrollPane(extra), "h 100!");
        options.add(image, "gaptop 12"); options.add(imageName); options.add(clearImage);
        center.add(options, "aligny top");
        content.add(center);
        JPanel footer = new JPanel(new MigLayout("insets 0, fillx", "[grow,fill][][]", "[][]"));
        footer.add(status); footer.add(sign); footer.add(cancel);
        progress.setIndeterminate(true); progress.setVisible(false);
        footer.add(progress, "span 3, growx, h 6!");
        content.add(footer);
        pdf.setName("pdf.input"); p12.setName("pdf.p12"); password.setName("pdf.password");
        load.setName("pdf.load"); sign.setName("pdf.sign"); visibleStamp.setName("pdf.stamp");
        showDocument.setName("pdf.stamp.showDocument");
        extra.setName("pdf.extra"); page.setName("pdf.page"); zoom.setName("pdf.zoom");
        identities.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                String label = value instanceof SigningIdentity identity
                        ? PdfSigningService.holder(identity.certificate()) + " — " + identity.alias() : "";
                return super.getListCellRendererComponent(list, label, index, selected, focus);
            }
        });
        identities.addActionListener(e -> updateIdentity());
        setMinimumSize(new Dimension(820, 600));
        Rectangle screen = owner == null ? GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds() : owner.getGraphicsConfiguration().getBounds();
        setSize(Math.min(1120, screen.width - 40), Math.min(850, screen.height - 60));
        setLocationRelativeTo(owner);
        refreshEnabled();
    }

    SigningIdentity selectedIdentity() {
        return (SigningIdentity) identities.getSelectedItem();
    }

    void setBusy(boolean value, String message) {
        busy = value;
        status.setText(message);
        progress.setVisible(value);
        refreshEnabled();
    }

    void refreshEnabled() {
        for (JComponent component : new JComponent[]{pdf, p12, password, choosePdf, chooseP12, load, identities,
                previewButton, visibleStamp, page, zoom, preview})
            component.setEnabled(!busy);
        boolean stamp = !busy && visibleStamp.isSelected();
        var identity = selectedIdentity();
        showDocument.setEnabled(stamp && identity != null && !StampName.from(identity.certificate()).document().isEmpty());
        extra.setEnabled(stamp); image.setEnabled(stamp); clearImage.setEnabled(stamp);
        sign.setEnabled(!busy && selectedIdentity() != null && (!visibleStamp.isSelected() || preview.hasPage()));
    }

    void updateIdentity() {
        SigningIdentity identity = selectedIdentity();
        if (identity == null) {
            details.setText(" ");
        } else {
            var certificate = identity.certificate();
            String expiry = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault()).format(certificate.getNotAfter().toInstant());
            details.setText(text("pdf.certificate.details", certificate.getIssuerX500Principal().getName(), expiry));
            details.setToolTipText(certificate.getSubjectX500Principal().getName());
        }
        refreshEnabled();
    }

    static void changed(javax.swing.text.JTextComponent field, Runnable callback) {
        field.getDocument().addDocumentListener(new DocumentListener() {

            @Override
            public void insertUpdate(DocumentEvent e) {
                callback.run();
            }
            @Override
            public void removeUpdate(DocumentEvent e) {
                callback.run();
            }
            @Override
            public void changedUpdate(DocumentEvent e) {
                callback.run();
            }

        });
    }

}
