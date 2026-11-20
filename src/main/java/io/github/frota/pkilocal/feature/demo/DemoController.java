package io.github.frota.pkilocal.feature.demo;

import javax.swing.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static io.github.frota.pkilocal.ui.Messages.text;

/** All public methods are called on the Swing event dispatch thread. */
public final class DemoController {

    private static final Logger LOG = Logger.getLogger(DemoController.class.getName());
    private final DemoPanel panel;
    private final DemoService service;
    private final Consumer<String> status;
    private SwingWorker<DemoResult, Void> worker;

    public DemoController(DemoPanel panel, DemoService service, Consumer<String> status) {
        this.panel = panel;
        this.service = service;
        this.status = status;
        panel.onRun(this::start);
        panel.onCancel(this::cancel);
    }

    public boolean isRunning() {
        return worker != null;
    }

    public void cancel() {
        if (worker != null) {
            worker.cancel(true);
        }
    }

    private void start() {
        if (isRunning()) {
            return;
        }
        DemoRequest request;
        try {
            request = panel.request();
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(panel, text(ex.getMessage()), text("validation.title"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        panel.setRunning(true);
        panel.setProgress(0);
        panel.showResult("");
        status.accept(text("status.running"));
        SwingWorker<DemoResult, Void> task = new SwingWorker<>() {

            @Override
            protected DemoResult doInBackground() {
                return service.execute(request, this::isCancelled, this::setProgress);
            }

            @Override
            protected void done() {
                try {
                    DemoResult result = get();
                    panel.setProgress(100);
                    panel.showResult(text("demo.result", result.name(), result.completedSteps(), result.total()));
                    status.accept(text("status.completed"));
                } catch (CancellationException ex) {
                    panel.showResult(text("status.cancelled"));
                    status.accept(text("status.cancelled"));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    reportFailure(ex);
                } catch (ExecutionException ex) {
                    reportFailure(ex.getCause());
                } finally {
                    worker = null;
                    panel.setRunning(false);
                }
            }

        };
        task.addPropertyChangeListener(event -> {
            if ("progress".equals(event.getPropertyName()) && worker == task) {
                panel.setProgress((Integer) event.getNewValue());
            }
        });
        worker = task;
        task.execute();
    }

    private void reportFailure(Throwable failure) {
        LOG.log(Level.SEVERE, "Demo execution failed", failure);
        status.accept(text("status.error"));
        panel.showResult(text("error.operation"));
        JOptionPane.showMessageDialog(panel, text("error.operation"), text("error.title"), JOptionPane.ERROR_MESSAGE);
    }

}
