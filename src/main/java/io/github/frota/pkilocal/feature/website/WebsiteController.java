package io.github.frota.pkilocal.feature.website;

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
public final class WebsiteController {

    private static final Logger LOG = Logger.getLogger(WebsiteController.class.getName());
    private final WebsitePanel panel;
    private final WebsiteIssuerService issuers;
    private final WebsiteRepository repository;
    private final WebsiteCertificateService certificates;
    private final Consumer<String> status;
    private final AppSettings settings;
    private SwingWorker<List<WebsiteEntry>, Void> worker;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private WebsiteForm form;
    private Runnable afterClose;

    public WebsiteController(WebsitePanel panel, WebsiteRepository repository, WebsiteCertificateService certificates, WebsiteIssuerService issuers, AppSettings settings, Consumer<String> status) {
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
        WebsiteEntry selected = panel.selected();
        run(() -> null, null, selected == null ? null : selected.id());
    }

    private void openForm() {
        if (isRunning())
            return;
        loadIssuers();
    }

    private void showForm(List<WebsiteIssuerService.Choice> available) {
        if (available.isEmpty()) {
            JOptionPane.showMessageDialog(panel, text("website.noIssuers"));
            return;
        }
        form = new WebsiteForm(panel, available, submission -> {
            var request = submission.request();
            var password = submission.password();
            var issuerPassword = submission.issuerPassword();
            form.setBusy(true);
            run(() -> {
                try {
                    var material = certificates.generate(request, issuers.unlock(request.issuer(), issuerPassword));
                    if (cancelled.get())
                        throw new CancellationException();
                    var id = repository.create(request, material, password, cancelled::get);
                    settings.saveCrlUrls(CrlType.WEBSITE, request.crlUrls());
                    return id;
                } finally {
                    Arrays.fill(password, '\0');
                    Arrays.fill(issuerPassword, '\0');
                }
            }, () -> {
                form.dispose();
            }, null);
        }, this::cancel);
        form.setCrlUrls(settings.crlUrls(CrlType.WEBSITE));
        form.setVisible(true);
        form = null;
    }

    private void loadIssuers() {
        final java.util.List<WebsiteIssuerService.Choice> available = new ArrayList<>();
        run(() -> {
            available.addAll(issuers.list());
            return null;
        }, () -> SwingUtilities.invokeLater(() -> showForm(available)), null);
    }

    private void rename() {
        WebsiteEntry entry = panel.selected();
        if (entry == null || isRunning())
            return;
        String name = (String) JOptionPane.showInputDialog(panel, text("website.renamePrompt"), text("website.rename"), JOptionPane.PLAIN_MESSAGE, null, null,
                entry.name());
        if (name == null)
            return;
        run(() -> {
            repository.rename(entry.id(), name);
            return entry.id();
        }, null, entry.id());
    }

    private void delete() {
        WebsiteEntry entry = panel.selected();
        if (entry == null || isRunning())
            return;
        if (JOptionPane.showConfirmDialog(panel, text("website.deletePrompt", entry.name()), text("website.delete"), JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
            return;
        run(() -> {
            repository.delete(entry.id());
            return null;
        }, null, null);
    }

    private void export() {
        WebsiteEntry entry = panel.selected();
        if (entry == null || isRunning())
            return;
        String[] choices = {
                text("website.export.pem"), text("website.export.der"), text("website.export.pkcs12"), text("website.export.key"), text("website.export.chain"), text("website.export.fullchain")
        };
        String selectedFormat = (String) JOptionPane.showInputDialog(panel, text("website.exportPrompt"), text("website.export"),
                JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
        if (selectedFormat == null)
            return;
        int choice = Arrays.asList(choices).indexOf(selectedFormat);
        var format = WebsiteRepository.ExportFormat.values()[choice];
        String extension = new String[] {
                "pem", "cer", "p12", "pem", "pem", "pem"
        }[choice];
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(text("website.export"));
        chooser.setFileFilter(new FileNameExtensionFilter(choices[choice], extension));
        String suffix = switch (format) {
            case PRIVATE_KEY -> "-key";
            case CHAIN -> "-chain";
            case FULLCHAIN -> "-fullchain";
            default -> "";
        };
        chooser.setSelectedFile(new java.io.File("website-" + entry.id().toString().substring(0, 8) + suffix + "." + extension));
        if (chooser.showSaveDialog(panel) != JFileChooser.APPROVE_OPTION)
            return;
        Path destination = chooser.getSelectedFile().toPath();
        if (!destination.getFileName().toString().contains("."))
            destination = destination.resolveSibling(destination.getFileName() + "." + extension);
        Path target = destination;
        // Existence checks and export are in the worker; the chooser handles user navigation.
        char[] password;
        if ((format == WebsiteRepository.ExportFormat.PKCS12 || format == WebsiteRepository.ExportFormat.PRIVATE_KEY)) {
            JPasswordField input = new JPasswordField(24);
            JPanel prompt = new JPanel(new java.awt.BorderLayout(0, 8));
            JLabel label = new JLabel(text("website.passwordPrompt"));
            label.setLabelFor(input);
            prompt.add(label, java.awt.BorderLayout.NORTH);
            prompt.add(input);
            int answer = JOptionPane.showConfirmDialog(panel, prompt, text("website.export"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            password = input.getPassword();
            input.setText("");
            if (answer != JOptionPane.OK_OPTION) {
                Arrays.fill(password, '\0');
                return;
            }
        } else {
            password = new char[0];
        }
        char[] protectedPassword = null;
        if (format == WebsiteRepository.ExportFormat.PRIVATE_KEY) {
            String[] protection = {text("website.export.encrypted"), text("website.export.unencrypted")};
            int selected = JOptionPane.showOptionDialog(
                    panel, text("website.export.protection"), text("website.export"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, protection, protection[0]);
            if (selected < 0) {
                Arrays.fill(password, '\0');
                return;
            }
            if (selected == 0) {
                JPasswordField secret = new JPasswordField(), repeated = new JPasswordField();
                JPanel fields = new JPanel(new java.awt.GridLayout(0, 1, 4, 4));
                fields.add(new JLabel(text("website.export.newPassword"))); fields.add(secret);
                fields.add(new JLabel(text("website.form.confirmation"))); fields.add(repeated);
                int answer = JOptionPane.showConfirmDialog(panel, fields, text("website.export"), JOptionPane.OK_CANCEL_OPTION);
                char[] candidate = secret.getPassword(), confirmation = repeated.getPassword();
                secret.setText(""); repeated.setText("");
                boolean valid = candidate.length > 0 && Arrays.equals(candidate, confirmation);
                Arrays.fill(confirmation, '\0');
                if (answer != JOptionPane.OK_OPTION || !valid) {
                    Arrays.fill(candidate, '\0'); Arrays.fill(password, '\0');
                    if (answer == JOptionPane.OK_OPTION) JOptionPane.showMessageDialog(panel, text("website.validation.password"));
                    return;
                }
                protectedPassword = candidate;
            }
        }
        final char[] exportPassword = protectedPassword;
        run(() -> {
            try {
                boolean replace = false;
                if (Files.exists(target)) {
                    FutureTask<Boolean> confirmation = new FutureTask<>(() -> JOptionPane.showConfirmDialog(panel, text("website.replacePrompt", target),
                            text("website.export"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION);
                    SwingUtilities.invokeLater(confirmation);
                    replace = confirmation.get();
                    if (!replace)
                        throw new CancellationException();
                }
                if (cancelled.get())
                    throw new CancellationException();
                repository.export(entry, format, target, password, exportPassword, replace);
                return entry.id();
            } finally {
                Arrays.fill(password, '\0');
                if (exportPassword != null) Arrays.fill(exportPassword, '\0');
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
            protected List<WebsiteEntry> doInBackground() throws Exception {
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
        LOG.log(Level.WARNING, "Website CA operation failed", ex);
        status.accept(text("status.error"));
        if (afterClose != null)
            return;
        String key = "certificate.error.openFolder".equals(ex.getMessage()) ? "certificate.error.openFolder"
                : ex instanceof IllegalArgumentException && ex.getMessage() != null && ex.getMessage().startsWith("website.validation.") ? ex.getMessage()
                : ex instanceof WebsiteRepository.InvalidPasswordException || ex instanceof io.github.frota.pkilocal.feature.rootca.RootRepository.InvalidPasswordException || ex instanceof io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository.InvalidPasswordException ? "website.error.password" : "website.error.operation";
        if (form != null && key.startsWith("website.validation.")) {
            form.showValidation(key);
        } else {
            JOptionPane.showMessageDialog(form == null ? panel : form, text(key), text("error.title"), JOptionPane.ERROR_MESSAGE);
        }
    }

}
