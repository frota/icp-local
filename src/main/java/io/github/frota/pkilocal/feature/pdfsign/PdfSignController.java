package io.github.frota.pkilocal.feature.pdfsign;

import io.github.frota.pkilocal.ui.DirectoryOpener;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static io.github.frota.pkilocal.ui.Messages.text;

/** Owns worker lifetimes, cancellation and sensitive material; UI updates always run on the EDT. */
public final class PdfSignController {

    private static final Logger LOG = Logger.getLogger(PdfSignController.class.getName());
    private final PdfSigningService service;
    private final P12IdentitySource identities;
    private final Consumer<String> status;
    private final Set<Job<?>> jobs = new HashSet<>();
    private PdfSignDialog dialog;
    private List<SigningIdentity> loaded = List.of();
    private Job<?> previewJob;
    private BufferedImage image;
    private Path imagePath;
    private Instant stampTime = Instant.now();
    private boolean closing, updatingPage;
    private Runnable afterClose;

    public PdfSignController(PdfSigningService service, P12IdentitySource identities, Consumer<String> status) {
        this.service = service;
        this.identities = identities;
        this.status = status;
    }

    public void open(Component parent) {
        if (dialog != null) {
            dialog.toFront();
            return;
        }
        closing = false;
        image = null;
        imagePath = null;
        stampTime = Instant.now();
        dialog = new PdfSignDialog(SwingUtilities.getWindowAncestor(parent));
        dialog.choosePdf.addActionListener(e -> {
            Path selected = choose(false, "pdf");
            if (selected != null) {
                dialog.pdf.setText(selected.toString());
                requestPreview();
            }
        });
        dialog.chooseP12.addActionListener(e -> {
            Path selected = choose(false, "p12", "pfx");
            if (selected != null)
                dialog.p12.setText(selected.toString());
        });
        PdfSignDialog.changed(dialog.p12, this::invalidateIdentities);
        PdfSignDialog.changed(dialog.password, this::invalidateIdentities);
        PdfSignDialog.changed(dialog.pdf, () -> {
            cancelPreview();
            dialog.preview.showPage(null);
            updatingPage = true;
            dialog.page.setModel(new SpinnerNumberModel(1, 1, 1, 1));
            updatingPage = false;
            dialog.refreshEnabled();
        });
        dialog.load.addActionListener(e -> loadIdentities());
        dialog.previewButton.addActionListener(e -> requestPreview());
        dialog.page.addChangeListener(e -> {
            if (!updatingPage)
                requestPreview();
        });
        dialog.zoom.addActionListener(e -> requestPreview());
        dialog.visibleStamp.addActionListener(e -> {
            dialog.refreshEnabled();
            refreshStamp();
        });
        dialog.identities.addActionListener(e -> refreshStamp());
        PdfSignDialog.changed(dialog.extra, this::refreshStamp);
        dialog.preview.onResize(this::refreshStamp);
        dialog.image.addActionListener(e -> loadImage());
        dialog.clearImage.addActionListener(e -> {
            image = null;
            imagePath = null;
            dialog.imageName.setText(text("pdf.image.none"));
            refreshStamp();
        });
        dialog.sign.addActionListener(e -> sign());
        dialog.cancel.addActionListener(e -> close());
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }
        });
        dialog.setVisible(true);
    }

    public boolean isRunning() {
        return !jobs.isEmpty();
    }

    public void cancelThen(Runnable callback) {
        afterClose = callback;
        close();
    }

    private void close() {
        closing = true;
        for (Job<?> job : jobs)
            job.cancelled.set(true);
        if (dialog != null) {
            dialog.setBusy(true, text("pdf.cancelling"));
            dialog.cancel.setEnabled(false);
        }
        finishClose();
    }

    private void finishClose() {
        if (!closing || !jobs.isEmpty())
            return;
        invalidateIdentities();
        if (dialog != null) {
            dialog.password.setText("");
            dialog.dispose();
            dialog = null;
        }
        image = null;
        imagePath = null;
        status.accept(text("status.ready"));
        Runnable callback = afterClose;
        afterClose = null;
        if (callback != null)
            callback.run();
    }

    private void invalidateIdentities() {
        loaded.forEach(SigningIdentity::close);
        loaded = List.of();
        if (dialog != null)
            dialog.identities.setModel(new DefaultComboBoxModel<>());
    }

    private void loadIdentities() {
        try {
            Path path = Path.of(dialog.p12.getText().strip());
            char[] password = dialog.password.getPassword();
            run(cancelled -> {
                try {
                    return identities.load(path, password, cancelled);
                } finally {
                    Arrays.fill(password, '\0');
                }
            }, result -> {
                invalidateIdentities();
                loaded = result;
                dialog.identities.setModel(new DefaultComboBoxModel<>(result.toArray(SigningIdentity[]::new)));
                dialog.updateIdentity();
                refreshStamp();
            }, result -> result.forEach(SigningIdentity::close), true);
        } catch (Exception ex) {
            error(ex);
        }
    }

    private void loadImage() {
        Path selected = choose(false, "png", "jpg", "jpeg");
        if (selected == null)
            return;
        run(cancelled -> {
            PdfSigningService.checkCancelled(cancelled);
            return PdfSigningService.loadImage(selected);
        }, result -> {
            image = result;
            imagePath = selected;
            dialog.imageName.setText(selected.getFileName().toString());
            dialog.imageName.setToolTipText(selected.toString());
            refreshStamp();
        }, result -> {
        }, true);
    }

    private void cancelPreview() {
        if (previewJob != null)
            previewJob.cancelled.set(true);
        previewJob = null;
    }

    private void requestPreview() {
        if (closing || dialog.pdf.getText().isBlank())
            return;
        try {
            Path path = Path.of(dialog.pdf.getText().strip());
            int page = (Integer) dialog.page.getValue() - 1;
            float zoom = switch (dialog.zoom.getSelectedIndex()) {
                case 0 -> .75f;
                case 2 -> 1.5f;
                case 3 -> 2f;
                default -> 1f;
            };
            cancelPreview();
            dialog.preview.showPage(null);
            dialog.refreshEnabled();
            previewJob = run(cancelled -> service.preview(path, page, zoom, cancelled), result -> {
                updatingPage = true;
                dialog.page.setModel(new SpinnerNumberModel(page + 1, 1, result.pageCount(), 1));
                updatingPage = false;
                dialog.preview.showPage(result);
                dialog.refreshEnabled();
                refreshStamp();
            }, result -> {
            }, false);
        } catch (Exception ex) {
            error(ex);
        }
    }

    private void refreshStamp() {
        if (dialog == null)
            return;
        boolean visible = dialog.visibleStamp.isSelected();
        try {
            var identity = dialog.selectedIdentity();
            var stamp = dialog.preview.stamp((Integer) dialog.page.getValue() - 1, dialog.extra.getText(), image);
            BufferedImage raster = visible ? StampRenderer.render(stamp.width(), stamp.height(),
                    identity == null ? text("pdf.stamp.holder") : PdfSigningService.holder(identity.certificate()), stampTime, stamp.extra(), image) : null;
            dialog.preview.appearance(visible, raster, null);
            dialog.stampFeedback.setText(" ");
            dialog.stampFeedback.setToolTipText(null);
        } catch (IllegalArgumentException ex) {
            dialog.preview.appearance(visible, null, ex.getMessage());
            dialog.stampFeedback.setText(text("pdf.stamp.adjust"));
            dialog.stampFeedback.setToolTipText(message(ex));
        }
    }

    private void sign() {
        try {
            Path input = Path.of(dialog.pdf.getText().strip());
            SigningIdentity identity = dialog.selectedIdentity();
            if (identity == null)
                return;
            stampTime = Instant.now();
            refreshStamp();
            PdfSigningService.Stamp stamp = null;
            if (dialog.visibleStamp.isSelected()) {
                if (!dialog.preview.hasPage())
                    throw new IllegalArgumentException("pdf.error.page");
                stamp = dialog.preview.stamp((Integer) dialog.page.getValue() - 1, dialog.extra.getText(), image);
                StampRenderer.render(stamp.width(), stamp.height(), PdfSigningService.holder(identity.certificate()), stampTime, stamp.extra(), image);
            }
            JFileChooser chooser = chooser("pdf");
            String name = input.getFileName().toString().replaceFirst("(?i)\\.pdf$", "");
            chooser.setSelectedFile(input.toAbsolutePath().resolveSibling(name + "-assinado.pdf").toFile());
            if (chooser.showSaveDialog(dialog) != JFileChooser.APPROVE_OPTION)
                return;
            Path output = chooser.getSelectedFile().toPath();
            if (!output.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                output = output.resolveSibling(output.getFileName() + ".pdf");
            boolean replace = Files.exists(output);
            if (replace && JOptionPane.showConfirmDialog(dialog, text("pdf.replace", output), text("pdf.title"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
                return;
            List<Path> protectedFiles = new ArrayList<>();
            protectedFiles.add(Path.of(dialog.p12.getText().strip()));
            if (imagePath != null)
                protectedFiles.add(imagePath);
            var request = new PdfSigningService.Request(input, output, identity, stamp, stampTime, replace, protectedFiles);
            run(cancelled -> {
                service.sign(request, cancelled);
                return request.output();
            }, result -> {
                dialog.password.setText("");
                showSuccess(result);
            }, result -> {
            }, true);
        } catch (Exception ex) {
            error(ex);
        }
    }

    private void showSuccess(Path output) {
        String[] choices = {text("pdf.open"), text("pdf.openFolder"), text("pdf.close")};
        int answer = JOptionPane.showOptionDialog(dialog, text("pdf.success", output), text("pdf.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, choices, choices[2]);
        if (answer == 0 || answer == 1) {
            run(cancelled -> {
                if (answer == 0) {
                    if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
                        throw new java.io.IOException("pdf.error.open");
                    Desktop.getDesktop().open(output.toFile());
                } else {
                    new DirectoryOpener().open(output.toAbsolutePath().getParent());
                }
                return output;
            }, result -> {
            }, result -> {
            }, true);
        }
    }

    private Path choose(boolean save, String... extensions) {
        JFileChooser chooser = chooser(extensions);
        int answer = save ? chooser.showSaveDialog(dialog) : chooser.showOpenDialog(dialog);
        return answer == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
    }

    private static JFileChooser chooser(String... extensions) {
        JFileChooser chooser = new JFileChooser();
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter(String.join(", ", extensions).toUpperCase(Locale.ROOT), extensions));
        return chooser;
    }

    private void error(Throwable ex) {
        LOG.log(Level.WARNING, "PDF signing operation failed", ex);
        if (dialog != null && !closing)
            JOptionPane.showMessageDialog(dialog, message(ex), text("error.title"), JOptionPane.ERROR_MESSAGE);
    }

    private static String message(Throwable ex) {
        String key = ex.getMessage();
        if (key != null && key.startsWith("pdf.error.")) {
            try {
                return text(key);
            } catch (MissingResourceException ignored) {
                // Fall through to the general localized error.
            }
        }
        return text("pdf.error.general");
    }

    @FunctionalInterface
    private interface Operation<T> {
        T call(BooleanSupplier cancelled) throws Exception;
    }

    private <T> Job<T> run(Operation<T> operation, Consumer<T> success, Consumer<T> discard, boolean blocking) {
        Job<T> job = new Job<>(operation, success, discard, blocking);
        jobs.add(job);
        if (blocking)
            dialog.setBusy(true, text("pdf.working"));
        status.accept(text("pdf.working"));
        job.execute();
        return job;
    }

    private final class Job<T> extends SwingWorker<T, Void> {

        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final Operation<T> operation;
        private final Consumer<T> success, discard;
        private final boolean blocking;

        private Job(Operation<T> operation, Consumer<T> success, Consumer<T> discard, boolean blocking) {
            this.operation = operation;
            this.success = success;
            this.discard = discard;
            this.blocking = blocking;
        }

        @Override
        protected T doInBackground() throws Exception {
            return operation.call(cancelled::get);
        }

        @Override
        protected void done() {
            jobs.remove(this);
            if (blocking && dialog != null && !closing)
                dialog.setBusy(false, text("status.ready"));
            try {
                T result = get();
                if (closing || cancelled.get()) {
                    discard.accept(result);
                } else {
                    success.accept(result);
                }
            } catch (ExecutionException ex) {
                if (!closing && !cancelled.get() && !(ex.getCause() instanceof java.util.concurrent.CancellationException))
                    error(ex.getCause());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                if (jobs.isEmpty())
                    status.accept(text("status.ready"));
                finishClose();
            }
        }

    }

}
