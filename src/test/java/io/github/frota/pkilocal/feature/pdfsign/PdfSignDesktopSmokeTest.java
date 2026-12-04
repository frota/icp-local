package io.github.frota.pkilocal.feature.pdfsign;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

import static io.github.frota.pkilocal.ui.Messages.text;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "desktop.smoke", matches = "true")
class PdfSignDesktopSmokeTest {

    @TempDir
    Path directory;

    @Test
    void modalSignsWithAndWithoutStampRecoversFromErrorsAndClosesWorkersInBothThemes() throws Exception {
        PdfSigningServiceTest.keys();
        Path p12 = directory.resolve("identity.p12"), input = directory.resolve("original.pdf"), image = directory.resolve("logo.png");
        PdfSigningServiceTest.writeP12(p12, Map.of("rsa", PdfSigningServiceTest.rsa), Map.of("rsa", PdfSigningServiceTest.rsaCertificate));
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage()); doc.addPage(new PDPage()); doc.save(input.toFile());
        }
        BufferedImage logo = new BufferedImage(100, 50, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = logo.createGraphics(); g.setColor(Color.BLUE); g.fillRect(0, 0, 100, 50); g.dispose();
        ImageIO.write(logo, "png", image.toFile());
        try {
            for (boolean dark : List.of(false, true)) {
                JFrame frame = edt(() -> {
                    UIManager.setLookAndFeel(dark ? new FlatDarkLaf() : new FlatLightLaf());
                    JFrame owner = new JFrame(); owner.add(new JPanel()); owner.setSize(1000, 700); owner.setVisible(true); return owner;
                });
                PdfSignController controller = edt(() -> new PdfSignController(new PdfSigningService(), new P12IdentitySource(), ignored -> {
                }));
                SwingUtilities.invokeLater(() -> controller.open(frame.getRootPane()));
                await(() -> onEdt(() -> current() != null));
                PdfSignDialog form = edt(PdfSignDesktopSmokeTest::current);
                edt(() -> {
                    form.pdf.setText(input.toString()); form.p12.setText(p12.toString()); form.password.setText("wrong"); form.load.doClick();
                    return null;
                });
                await(() -> onEdt(() -> optionPane() != null));
                edt(() -> {
                    dismissOption();
                    return null;
                });
                await(() -> onEdt(() -> !controller.isRunning() && form.load.isEnabled()));
                edt(() -> {
                    assertFalse(form.sign.isEnabled());
                    form.password.setText("test-password");
                    form.load.doClick();
                    return null;
                });
                await(() -> onEdt(() -> !controller.isRunning() && form.identities.getItemCount() == 1));
                edt(() -> {
                    assertTrue(form.sign.isEnabled());
                    form.previewButton.doClick();
                    return null;
                });
                await(() -> onEdt(() -> !controller.isRunning() && form.preview.hasPage()));
                if (dark) {
                    edt(() -> {
                        form.visibleStamp.doClick();
                        assertEquals(text("pdf.image.default"), form.imageName.getText());
                        form.clearImage.doClick();
                        assertEquals(text("pdf.image.none"), form.imageName.getText());
                        assertTrue(form.showDocument.isEnabled());
                        assertFalse(form.showDocument.isSelected());
                        form.showDocument.doClick();
                        form.extra.setText("Aprovação — área financeira");
                        return null;
                    });
                    SwingUtilities.invokeLater(form.image::doClick);
                    selectFile(image);
                    await(() -> onEdt(() -> !controller.isRunning() && form.imageName.getText().equals("logo.png")));
                    edt(() -> {
                        var before = form.preview.stamp(0, "", null, false);
                        form.preview.dispatchEvent(new MouseEvent(form.preview, MouseEvent.MOUSE_PRESSED, 0, 0, 40, 40, 1, false));
                        form.preview.dispatchEvent(new MouseEvent(form.preview, MouseEvent.MOUSE_DRAGGED, 0, 0, 90, 100, 0, false));
                        form.preview.dispatchEvent(new MouseEvent(form.preview, MouseEvent.MOUSE_RELEASED, 0, 0, 90, 100, 1, false));
                        var after = form.preview.stamp(0, "", null, false);
                        assertTrue(after.x() > before.x()); assertTrue(after.y() > before.y());
                        int handleX = 12 + Math.round((after.x() + after.width()) * .75f) - 3;
                        int handleY = 12 + Math.round((after.y() + after.height()) * .75f) - 3;
                        form.preview.dispatchEvent(new MouseEvent(form.preview, MouseEvent.MOUSE_PRESSED, 0, 0, handleX, handleY, 1, false));
                        form.preview.dispatchEvent(new MouseEvent(form.preview, MouseEvent.MOUSE_DRAGGED, 0, 0, handleX + 50, handleY + 50, 0, false));
                        form.preview.dispatchEvent(new MouseEvent(form.preview, MouseEvent.MOUSE_RELEASED, 0, 0, handleX + 50, handleY + 50, 1, false));
                        var resized = form.preview.stamp(0, "", null, false);
                        assertTrue(resized.width() > after.width());
                        assertEquals(440f / 120, resized.width() / resized.height(), .001f);
                        form.zoom.setSelectedIndex(1);
                        return null;
                    });
                    await(() -> onEdt(() -> !controller.isRunning() && form.preview.hasPage()));
                    edt(() -> {
                        form.page.setValue(2);
                        return null;
                    });
                    await(() -> onEdt(() -> !controller.isRunning() && form.preview.hasPage()));
                }
                Path screenshots = Path.of("target", "desktop-preview"); Files.createDirectories(screenshots);
                edt(() -> {
                    BufferedImage screenshot = new BufferedImage(form.getWidth(), form.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = screenshot.createGraphics();
                    try {
                        form.paint(graphics);
                    } finally {
                        graphics.dispose();
                    }
                    ImageIO.write(screenshot, "png", screenshots.resolve("pdf-sign-" + (dark ? "dark" : "light") + ".png").toFile());
                    return null;
                });
                Path output = directory.resolve("signed-" + dark + ".pdf");
                SwingUtilities.invokeLater(form.sign::doClick);
                selectFile(output);
                await(() -> onEdt(() -> optionPane() != null));
                assertTrue(Files.exists(output), "Success should publish the signed PDF");
                PdfSigningServiceTest.verify(output, 1);
                edt(() -> {
                    dismissOption();
                    assertEquals(0, form.password.getPassword().length);
                    return null;
                });
                await(() -> onEdt(() -> !controller.isRunning()));
                CountDownLatch closed = new CountDownLatch(1);
                edt(() -> {
                    form.previewButton.doClick();
                    assertTrue(controller.isRunning());
                    controller.cancelThen(closed::countDown);
                    assertFalse(form.sign.isEnabled());
                    return null;
                });
                assertTrue(closed.await(15, TimeUnit.SECONDS));
                edt(() -> {
                    assertFalse(form.isDisplayable()); assertFalse(controller.isRunning());
                    assertEquals(0, form.password.getPassword().length); frame.dispose(); return null;
                });
            }
        } finally {
            edt(() -> {
                for (Window window : Window.getWindows()) window.dispose();
                return null;
            });
        }
    }

    private static void selectFile(Path path) throws Exception {
        await(() -> onEdt(() -> fileChooser() != null));
        edt(() -> {
            JFileChooser chooser = fileChooser();
            chooser.setSelectedFile(path.toFile());
            chooser.approveSelection();
            return null;
        });
    }

    private static PdfSignDialog current() {
        for (Window window : Window.getWindows())
            if (window instanceof PdfSignDialog dialog && dialog.isShowing()) return dialog;
        return null;
    }

    private static JFileChooser fileChooser() {
        for (Window window : Window.getWindows()) {
            if (!window.isShowing()) continue;
            JFileChooser chooser = find(window, JFileChooser.class);
            if (chooser != null) return chooser;
        }
        return null;
    }

    private static JOptionPane optionPane() {
        for (Window window : Window.getWindows()) {
            if (!window.isShowing()) continue;
            JOptionPane pane = find(window, JOptionPane.class);
            if (pane != null) return pane;
        }
        return null;
    }

    private static void dismissOption() {
        JOptionPane pane = optionPane();
        assertNotNull(pane);
        pane.setValue(pane.getOptions() == null ? JOptionPane.OK_OPTION : text("pdf.close"));
    }

    private static <T> T find(Container root, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) return type.cast(child);
            if (child instanceof Container container) {
                T result = find(container, type); if (result != null) return result;
            }
        }
        return null;
    }

    private static <T> T edt(Callable<T> call) throws Exception {
        FutureTask<T> task = new FutureTask<>(call); SwingUtilities.invokeAndWait(task); return task.get(15, TimeUnit.SECONDS);
    }

    private static boolean onEdt(Callable<Boolean> call) {
        try {
            return edt(call);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(25);
        assertTrue(condition.getAsBoolean(), "Timed out waiting for desktop flow");
    }

}
