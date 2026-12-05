package io.github.frota.pkilocal.feature.intermediateca;

import javax.swing.*;
import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.settings.CrlType;
import io.github.frota.pkilocal.ui.DirectoryOpener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.*;

import static io.github.frota.pkilocal.ui.Messages.text;

/** Coordinates UI on the EDT; all repository and cryptographic work runs in workers. */
public final class IntermediateController {

    private static final Logger LOG = Logger.getLogger(IntermediateController.class.getName());
    private final IntermediatePanel panel;
    private final io.github.frota.pkilocal.feature.rootca.RootRepository issuers;
    private final IntermediateRepository repository;
    private final IntermediateCertificateService certificates;
    private final Consumer<String> status;
    private final AppSettings settings;
    private SwingWorker<List<IntermediateEntry>, Void> worker;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private IntermediateForm form;
    private Runnable afterClose;

    public IntermediateController(IntermediatePanel panel, IntermediateRepository repository, IntermediateCertificateService certificates, io.github.frota.pkilocal.feature.rootca.RootRepository issuers, AppSettings settings, Consumer<String> status) {
        this.panel = panel;
        this.issuers = issuers;
        this.repository = repository;
        this.certificates = certificates;
        this.status = status;
        this.settings = settings;
        panel.create.addActionListener(e -> openForm());
        panel.refresh.addActionListener(e -> refresh());
        panel.rename.addActionListener(e -> rename());
        panel.delete.addActionListener(e -> delete());
        panel.export.addActionListener(e -> export());
        panel.openFolder.addActionListener(e -> openFolder());
        refresh();
    }

    public boolean isRunning() {
        return worker != null;
    }

    public void cancel() {
        cancelled.set(true);
    }

    public void cancelThen(Runnable callback) {
        afterClose = callback;
        cancel();
    }

    private void openFolder() {
        var entry = panel.selected();
        if (entry == null || isRunning())
            return;
        run(() -> {
            try {
                new DirectoryOpener().open(repository.directory(entry.id()));
            } catch (Exception ex) {
                throw new java.io.IOException("certificate.error.openFolder", ex);
            }
            return entry.id();
        }, null, entry.id());
    }

    private void refresh() {
        IntermediateEntry selected = panel.selected();
        run(() -> null, null, selected == null ? null : selected.id());
    }

    private void openForm() {
        if (isRunning())
            return;
        loadIssuers();
    }

    private void showForm(List<io.github.frota.pkilocal.feature.rootca.RootEntry> available) {
        if (available.isEmpty()) {
            JOptionPane.showMessageDialog(panel, text("intermediate.noIssuers"));
            return;
        }
        form = new IntermediateForm(panel, available, submission -> {
            var request = submission.request();
            var password = submission.password();
            var issuerPassword = submission.issuerPassword();
            form.setBusy(true);
            run(() -> {
                try {
                    var material = certificates.generate(request, issuers.unlock(request.issuerId(), issuerPassword));
                    if (cancelled.get())
                        throw new CancellationException();
                    var id = repository.create(request, material, password, cancelled::get);
                    settings.saveCrlUrls(CrlType.INTERMEDIATE_CA, request.crlUrls());
                    return id;
                } finally {
                    Arrays.fill(password, '\0');
                    Arrays.fill(issuerPassword, '\0');
                }
            }, () -> {
                form.dispose();
            }, null);
        }, this::cancel);
        form.setCrlUrls(settings.crlUrls(CrlType.INTERMEDIATE_CA));
        form.setVisible(true);
        form = null;
    }

    private void loadIssuers() {
        final java.util.List<io.github.frota.pkilocal.feature.rootca.RootEntry> available = new ArrayList<>();
        run(() -> {
            for (var entry : issuers.list()) {
                if (entry.damaged()) continue;
                try {
                    var cert = entry.certificate(); cert.checkValidity();
                    if (cert.getBasicConstraints() < 1 || cert.getKeyUsage() == null || !cert.getKeyUsage()[5]) continue;
                    IntermediateCertificateService.signature(cert); available.add(entry);
                } catch (Exception ignored) {
                }
            }
            return null;
        }, () -> SwingUtilities.invokeLater(() -> showForm(available)), null);
    }

    private void rename() {
        IntermediateEntry entry = panel.selected();
        if (entry == null || isRunning())
            return;
        String name = (String) JOptionPane.showInputDialog(panel, text("intermediate.renamePrompt"), text("intermediate.rename"), JOptionPane.PLAIN_MESSAGE, null, null,
                entry.name());
        if (name == null)
            return;
        run(() -> {
            repository.rename(entry.id(), name);
            return entry.id();
        }, null, entry.id());
    }

    private void delete() {
        IntermediateEntry entry = panel.selected();
        if (entry == null || isRunning())
            return;
        if (JOptionPane.showConfirmDialog(panel, text("intermediate.deletePrompt", entry.name()), text("intermediate.delete"), JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
            return;
        run(() -> {
            repository.delete(entry.id());
            return null;
        }, null, null);
    }

    private void export() {
        IntermediateEntry entry = panel.selected();
        if (entry == null || isRunning())
            return;
        String[] choices = {
                text("intermediate.export.pem"), text("intermediate.export.der"), text("intermediate.export.pkcs12")
        };
        int choice = JOptionPane.showOptionDialog(panel, text("intermediate.exportPrompt"), text("intermediate.export"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, choices, choices[0]);
        if (choice < 0)
            return;
        var format = IntermediateRepository.ExportFormat.values()[choice];
        String extension = new String[] {
                "pem", "cer", "p12"
        }[choice];
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(text("intermediate.export"));
        chooser.setFileFilter(new FileNameExtensionFilter(choices[choice], extension));
        chooser.setSelectedFile(new java.io.File("root-" + entry.id().toString().substring(0, 8) + "." + extension));
        if (chooser.showSaveDialog(panel) != JFileChooser.APPROVE_OPTION)
            return;
        Path destination = chooser.getSelectedFile().toPath();
        if (!destination.getFileName().toString().contains("."))
            destination = destination.resolveSibling(destination.getFileName() + "." + extension);
        Path target = destination;
        // Existence checks and export are in the worker; the chooser handles user navigation.
        char[] password;
        if (format == IntermediateRepository.ExportFormat.PKCS12) {
            JPasswordField input = new JPasswordField(24);
            JPanel prompt = new JPanel(new java.awt.BorderLayout(0, 8));
            JLabel label = new JLabel(text("intermediate.passwordPrompt"));
            label.setLabelFor(input);
            prompt.add(label, java.awt.BorderLayout.NORTH);
            prompt.add(input);
            int answer = JOptionPane.showConfirmDialog(panel, prompt, text("intermediate.export"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            password = input.getPassword();
            input.setText("");
            if (answer != JOptionPane.OK_OPTION) {
                Arrays.fill(password, '\0');
                return;
            }
        } else {
            password = new char[0];
        }
        run(() -> {
            try {
                boolean replace = false;
                if (Files.exists(target)) {
                    FutureTask<Boolean> confirmation = new FutureTask<>(() -> JOptionPane.showConfirmDialog(panel, text("intermediate.replacePrompt", target),
                            text("intermediate.export"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION);
                    SwingUtilities.invokeLater(confirmation);
                    replace = confirmation.get();
                    if (!replace)
                        throw new CancellationException();
                }
                if (cancelled.get())
                    throw new CancellationException();
                repository.export(entry, format, target, password, replace);
                return entry.id();
            } finally {
                Arrays.fill(password, '\0');
            }
        }, null, entry.id());
    }

    private void run(Callable<UUID> action, Runnable success, UUID selection) {
        if (isRunning())
            return;
        cancelled.set(false);
        panel.setBusy(true);
        status.accept(text("status.running"));
        worker = new SwingWorker<>() {

            private UUID selected = selection;

            @Override
            protected List<IntermediateEntry> doInBackground() throws Exception {
                UUID result = action.call();
                if (result != null)
                    selected = result;
                return repository.list();
            }

            @Override
            protected void done() {
                try {
                    panel.showEntries(get(), selected);
                    status.accept(text("status.completed"));
                    if (success != null)
                        success.run();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    report(ex);
                } catch (ExecutionException ex) {
                    if (ex.getCause() instanceof CancellationException) {
                        status.accept(text("status.cancelled"));
                    } else {
                        report(ex.getCause());
                    }
                } finally {
                    worker = null;
                    panel.setBusy(false);
                    if (form != null)
                        form.setBusy(false);
                    if (afterClose != null) {
                        Runnable callback = afterClose;
                        afterClose = null;
                        callback.run();
                    }
                }
            }

        };
        worker.execute();
    }

    private void report(Throwable ex) {
        LOG.log(Level.WARNING, "Intermediate CA operation failed", ex);
        status.accept(text("status.error"));
        if (afterClose != null)
            return;
        String key = "certificate.error.openFolder".equals(ex.getMessage()) ? "certificate.error.openFolder"
                : ex instanceof IllegalArgumentException && ex.getMessage() != null && ex.getMessage().startsWith("intermediate.validation.") ? ex.getMessage()
                : ex instanceof IntermediateRepository.InvalidPasswordException || ex instanceof io.github.frota.pkilocal.feature.rootca.RootRepository.InvalidPasswordException ? "intermediate.error.password" : "intermediate.error.operation";
        if (form != null && key.startsWith("intermediate.validation.")) {
            form.showValidation(key);
        } else {
            JOptionPane.showMessageDialog(form == null ? panel : form, text(key), text("error.title"), JOptionPane.ERROR_MESSAGE);
        }
    }

}
