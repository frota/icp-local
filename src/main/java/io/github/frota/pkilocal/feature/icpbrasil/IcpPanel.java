package io.github.frota.pkilocal.feature.icpbrasil;


import net.miginfocom.swing.MigLayout;
import io.github.frota.pkilocal.ui.CertificateContextMenu;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.asn1.ASN1OctetString;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;

import static io.github.frota.pkilocal.ui.Messages.text;

public final class IcpPanel extends JPanel {

    final JButton create = new JButton(text("icp.create")), refresh = new JButton(text("icp.refresh")), rename = new JButton(text("icp.rename")),
        export = new JButton(text("icp.export")), delete = new JButton(text("icp.delete"));
    private final JTextField search = new JTextField(22);
    private final JTextArea details = new JTextArea();
    private final JLabel summary = new JLabel(text("icp.empty"));
    private final JProgressBar progress = new JProgressBar();
    private final IcpTable model = new IcpTable();
    final JTable table = new JTable(model);
    final JMenuItem openFolder = new JMenuItem(text("certificate.openFolder"));
    private final HolderType holder;
    private boolean busy;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZoneId.systemDefault());

    public IcpPanel(HolderType holder) {
        super(new BorderLayout(0, 12));
        this.holder = holder;
        setBorder(BorderFactory.createEmptyBorder(20, 20, 16, 20));
        JPanel header = new JPanel(new MigLayout("insets 0, fillx, wrap 1", "[grow,fill]"));
        JLabel title = new JLabel(text("icp.title." + holder));
        title.putClientProperty("FlatLaf.styleClass", "h1");
        header.add(title);
        header.add(new JLabel(text("icp.description." + holder)));
        JPanel toolbar = new JPanel(new MigLayout("insets 8 0, fillx, wrap 5", "[][][][][grow]"));
        toolbar.add(create);
        toolbar.add(refresh);
        toolbar.add(export);
        toolbar.add(rename);
        toolbar.add(delete);
        JLabel searchLabel = new JLabel(text("icp.search"));
        searchLabel.setLabelFor(search);
        toolbar.add(searchLabel, "gaptop 4");
        toolbar.add(search, "span 4, growx, gaptop 4");
        header.add(toolbar);
        add(header, BorderLayout.NORTH);
        new CertificateContextMenu(table, export, rename, delete, openFolder);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(28);
        table.setFillsViewportHeight(true);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(200);
        table.getColumnModel().getColumn(1).setPreferredWidth(150);
        table.getColumnModel().getColumn(2).setPreferredWidth(240);
        table.getColumnModel().getColumn(3).setPreferredWidth(160);
        table.getColumnModel().getColumn(4).setPreferredWidth(100);
        table.setName(holder.directory() + "Table");
        search.setName(holder.directory() + "Search");
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        details.setMargin(new Insets(12, 12, 12, 12));
        details.setName(holder.directory() + "Details");
        details.setFont(UIManager.getFont("Label.font"));
        JPanel detailPanel = new JPanel(new BorderLayout(0, 8));
        JLabel detailTitle = new JLabel(text("icp.details"));
        detailTitle.putClientProperty("FlatLaf.styleClass", "h3");
        detailPanel.add(detailTitle, BorderLayout.NORTH);
        detailPanel.add(new JScrollPane(details));
        JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setMinimumSize(new Dimension(100, 100));
        detailPanel.setMinimumSize(new Dimension(100, 140));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableScroll, detailPanel);
        split.setResizeWeight(.42);
        split.setBorder(BorderFactory.createEmptyBorder());
        add(split, BorderLayout.CENTER);
        SwingUtilities.invokeLater(() -> split.setDividerLocation(.42));
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.add(summary);
        progress.setIndeterminate(true);
        progress.setPreferredSize(new Dimension(140, 16));
        progress.setVisible(false);
        footer.add(progress, BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                selectionChanged();
        });
        search.getDocument().addDocumentListener(new DocumentListener() {

            public void insertUpdate(DocumentEvent e) {
                filter();
            }

            public void removeUpdate(DocumentEvent e) {
                filter();
            }

            public void changedUpdate(DocumentEvent e) {
                filter();
            }

        });
        selectionChanged();
    }

    private void filter() {
        @SuppressWarnings("unchecked")
        var sorter = (TableRowSorter<IcpTable>) table.getRowSorter();
        sorter.setRowFilter(search.getText().isBlank() ? null : RowFilter.regexFilter("(?iu)" + Pattern.quote(search.getText()), 0));
        selectionChanged();
    }

    IcpEntry selected() {
        int row = table.getSelectedRow();
        return row < 0 ? null : model.entries.get(table.convertRowIndexToModel(row));
    }

    void showEntries(List<IcpEntry> entries, UUID select) {
        model.entries = entries;
        model.fireTableDataChanged();
        summary.setText(entries.isEmpty() ? text("icp.empty") : text("icp.count", entries.size()));
        for (int i = 0; select != null && i < entries.size(); i++)
            if (entries.get(i).id().equals(select)) {
                int view = table.convertRowIndexToView(i);
                if (view >= 0)
                    table.setRowSelectionInterval(view, view);
                break;
            }
        selectionChanged();
    }

    void setBusy(boolean value) {
        busy = value;
        create.setEnabled(!value);
        refresh.setEnabled(!value);
        progress.setVisible(value);
        selectionChanged();
    }

    private void selectionChanged() {
        IcpEntry entry = selected();
        boolean usable = entry != null && !entry.damaged() && !busy;
        rename.setEnabled(usable);
        export.setEnabled(usable);
        delete.setEnabled(entry != null && !busy);
        openFolder.setEnabled(entry != null && !busy);
        details.setText(entry == null ? text("icp.select") : describe(entry));
        details.setCaretPosition(0);
    }

    private String describe(IcpEntry entry) {
        if (entry.damaged())
            return text("icp.damagedDetail", entry.id(), entry.problem());
        try {
            var cert = entry.certificate();
            StringBuilder result = new StringBuilder();
            append(result, "name", entry.name());
            append(result, "type", entry.type());
            append(result, "subject", cert.getSubjectX500Principal().getName());
            if (holder == HolderType.CPF) {
                String socialName = socialName(cert);
                if (!socialName.isEmpty())
                    append(result, "socialName", socialName);
            }
            append(result, "issuer", cert.getIssuerX500Principal().getName());
            append(result, "serial", cert.getSerialNumber().toString(16).toUpperCase(Locale.ROOT));
            append(result, "start", DATE.format(cert.getNotBefore().toInstant()));
            append(result, "end", DATE.format(cert.getNotAfter().toInstant()));
            append(result, "key", keyDescription(entry));
            append(result, "signature", cert.getSigAlgName());
            append(result, "fingerprint", HexFormat.ofDelimiter(":").withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded())));
            append(result, "constraints", text("icp.caConstraints"));
            var policies =
                CertificatePolicies.getInstance(ASN1OctetString.getInstance(cert.getExtensionValue(Extension.certificatePolicies.getId())).getOctets());
            append(result, "policy", policies.getPolicyInformation()[0].getPolicyIdentifier());
            if (entry.type().simulatedHardware())
                append(result, "simulation", text("icp.simulation"));
            append(result, "extensions", cert.toString());
            for (String oid : List.of(Extension.subjectKeyIdentifier.getId(), Extension.authorityKeyIdentifier.getId())) {
                byte[] value = cert.getExtensionValue(oid);
                if (value != null)
                    append(result, oid.equals(Extension.subjectKeyIdentifier.getId()) ? "ski" : "aki",
                        HexFormat.ofDelimiter(":").withUpperCase()
                            .formatHex(oid.equals(Extension.subjectKeyIdentifier.getId())
                                ? SubjectKeyIdentifier.getInstance(ASN1OctetString.getInstance(value).getOctets()).getKeyIdentifier()
                                : AuthorityKeyIdentifier.getInstance(ASN1OctetString.getInstance(value).getOctets()).getKeyIdentifier()));
            }
            append(result, "created", DATE.format(entry.created()));
            append(result, "id", entry.id());
            return result.toString();
        } catch (Exception ex) {
            return text("icp.damagedDetail", entry.id(), ex.getClass().getSimpleName());
        }
    }

    private static String socialName(X509Certificate certificate) {
        byte[] extension = certificate.getExtensionValue(Extension.subjectAlternativeName.getId());
        if (extension == null)
            return "";
        try {
            var names = GeneralNames.getInstance(ASN1OctetString.getInstance(extension).getOctets());
            for (var name : names.getNames()) {
                if (name.getTagNo() != GeneralName.otherName)
                    continue;
                var other = OtherName.getInstance(name.getName());
                if (IcpCertificateService.SOCIAL_NAME_OID.equals(other.getTypeID())) {
                    byte[] value = ASN1OctetString.getInstance(other.getValue()).getOctets();
                    String decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(value)).toString().strip();
                    return decoded.chars().anyMatch(Character::isISOControl) ? "" : decoded;
                }
            }
        } catch (IllegalArgumentException | IllegalStateException | CharacterCodingException ex) {
            return "";
        }
        return "";
    }

    private static void append(StringBuilder result, String key, Object value) {
        result.append(text("icp.detail." + key)).append(": ").append(value).append('\n');
    }

    private static String keyDescription(IcpEntry entry) {
        var key = entry.certificate().getPublicKey();
        if (key instanceof RSAPublicKey rsa)
            return "RSA " + rsa.getModulus().bitLength();
        if (key instanceof ECPublicKey ec)
            return "EC Brainpool P256r1 (" + ec.getParams().getCurve().getField().getFieldSize() + " bits)";
        return key.getAlgorithm();
    }

    private static String state(IcpEntry entry) {
        if (entry.damaged())
            return text("icp.state.damaged");
        Instant now = Instant.now();
        if (now.isBefore(entry.certificate().getNotBefore().toInstant()))
            return text("icp.state.future");
        return text(now.isAfter(entry.certificate().getNotAfter().toInstant()) ? "icp.state.expired" : "icp.state.valid");
    }

    private static final class IcpTable extends AbstractTableModel {

        private List<IcpEntry> entries = List.of();

        public int getRowCount() {
            return entries.size();
        }

        public int getColumnCount() {
            return 5;
        }

        public String getColumnName(int column) {
            return text("icp.column." + new String[]{
                "name", "type", "algorithm", "expiry", "state"
            }[column]);
        }

        public Object getValueAt(int row, int column) {
            IcpEntry entry = entries.get(row);
            return switch (column) {
                case 0 -> entry.name();
                case 1 -> entry.damaged() ? "\u2014" : entry.type().toString();
                case 2 -> entry.damaged() ? "—" : keyDescription(entry);
                case 3 -> entry.damaged() ? "—" : DATE.format(entry.certificate().getNotAfter().toInstant());
                default -> state(entry);
            };
        }

    }

}
