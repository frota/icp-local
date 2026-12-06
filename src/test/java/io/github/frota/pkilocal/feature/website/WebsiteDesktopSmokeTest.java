package io.github.frota.pkilocal.feature.website;

import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.settings.CrlType;
import io.github.frota.pkilocal.support.InMemoryPreferences;

import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository;
import io.github.frota.pkilocal.ui.datetime.DateTimeField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="desktop.smoke", matches="true")
class WebsiteDesktopSmokeTest {

    @TempDir
    Path directory;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(RootProfile.class)
    void formFollowsThemesClipsExpiryValidatesAndCancels(RootProfile rootProfile) throws Exception {
        Instant now = Instant.now().minusSeconds(60);
        var root = new RootCertificateService().generate(
                new RootRequest("Root", "Root CN", "BR", "", "", now,
                now.atOffset(ZoneOffset.UTC).plusYears(2).toInstant(), rootProfile, List.of(), "", ""));
        var choice = new WebsiteIssuerService.Choice(new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, UUID.randomUUID()), "Root", List.of(root.certificate()));
        onEdt(() -> {
            for (var look : new LookAndFeel[]{new com.formdev.flatlaf.FlatLightLaf(), new com.formdev.flatlaf.FlatDarkLaf()}) {
                UIManager.setLookAndFeel(look);
                JFrame owner = new JFrame(); owner.add(new JPanel()); owner.pack();
                java.util.concurrent.atomic.AtomicInteger cancelled = new java.util.concurrent.atomic.AtomicInteger();
                java.util.concurrent.atomic.AtomicReference<WebsiteForm.Submission> submitted = new java.util.concurrent.atomic.AtomicReference<>();
                WebsiteForm form = new WebsiteForm(owner.getContentPane(), List.of(choice), submitted::set, cancelled::incrementAndGet);
                try {
                    assertEquals(root.certificate().getNotAfter().toInstant(), named(form, "website.end", DateTimeField.class).value());
                    named(form, "duration.apply", JButton.class).doClick();
                    assertEquals(root.certificate().getNotAfter().toInstant(), named(form, "website.end", DateTimeField.class).value());
                    var profile = named(form, "website.profile", JComboBox.class);
                    assertEquals(WebsiteProfile.EC_256, profile.getSelectedItem());
                    profile.setSelectedItem(WebsiteProfile.RSA_2048);
                    assertEquals(switch (rootProfile) {
                            case RSA_4096 -> "SHA256withRSA";
                            case EC_512 -> "SHA256withECDSA";
                            case ML_DSA_87 -> "ML-DSA-87";
                        }, named(form, "website.signature", JLabel.class).getText());
                    fill(form);
                    var end = named(form, "website.end", DateTimeField.class);
                    end.setValue(root.certificate().getNotAfter().toInstant().plusSeconds(1));
                    button(form, "website.create").doClick();
                    assertNull(submitted.get());
                    end.setValue(root.certificate().getNotAfter().toInstant());
                    form.pack();
                    form.setSize(740, 800);
                    form.validate();
                    var preview = new java.awt.image.BufferedImage(form.getRootPane().getWidth(), form.getRootPane().getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
                    var graphics = preview.createGraphics();
                    try {
                        form.getRootPane().printAll(graphics);
                    } finally {
                        graphics.dispose();
                    }
                    Path previews = Path.of("target", "desktop-preview");
                    java.nio.file.Files.createDirectories(previews);
                    javax.imageio.ImageIO.write(preview, "png", previews.resolve("website-" + (look.isNativeLookAndFeel() ? "native" : look.getName().toLowerCase(Locale.ROOT).replace(' ', '-')) + ".png").toFile());
                    button(form, "website.create").doClick();
                    assertEquals(List.of("example.com"), submitted.get().request().dnsNames());
                    Arrays.fill(submitted.get().password(), '\0'); Arrays.fill(submitted.get().issuerPassword(), '\0');
                    form.setBusy(true);
                    assertFalse(button(form, "website.create").isEnabled());
                    form.dispatchEvent(new WindowEvent(form, WindowEvent.WINDOW_CLOSING));
                    assertEquals(1, cancelled.get());
                    form.setBusy(false);
                    assertFalse(form.isDisplayable());
                    assertEquals(0, named(form, "website.password", JPasswordField.class).getPassword().length);
                } finally {
                    form.dispose();
                    owner.dispose();
                }
            }
            return null;
        });
    }

    @Test
    void controllerCreatesAndCancelsWithoutBlockingTheEdt() throws Exception {
        Instant start = Instant.now().minusSeconds(60);
        var roots = new RootRepository(directory.resolve("data"));
        var rootRequest = new RootRequest("Root", "Root CN", "BR", "", "", start, start.atOffset(ZoneOffset.UTC).plusYears(6).toInstant(), RootProfile.EC_512, List.of(), "", "");
        roots.create(rootRequest, new RootCertificateService().generate(rootRequest), "secret".toCharArray(), () -> false);
        var repository = new WebsiteRepository(directory.resolve("data"));
        JFrame frame = onEdt(() -> {
            JFrame f = new JFrame();
            f.add(new WebsitePanel());
            f.setSize(900, 700);
            f.setVisible(true);
            return f;
        });
        WebsitePanel panel = onEdt(() -> (WebsitePanel) frame.getContentPane().getComponent(0));
        var settings = new AppSettings(new InMemoryPreferences());
        var customCrls = List.of("http://custom.example/one.crl", "https://custom.example/two.crl");
        WebsiteController controller = onEdt(() -> new WebsiteController(panel, repository, new WebsiteCertificateService(),
                new WebsiteIssuerService(roots, new IntermediateRepository(directory.resolve("data"))), settings, ignored -> {
                }));
        try {
            await(() -> onEdtUnchecked(() -> !controller.isRunning()));
            onEdt(() -> {
                panel.create.doClick();
                return null;
            });
            await(() -> onEdtUnchecked(() -> currentForm() != null));
            onEdt(() -> {
                var form = currentForm();
                assertEquals(String.join("\n", CrlType.WEBSITE.defaults()), crls(form).getText());
                form.setCrlUrls(customCrls);
                fill(form);
                button(form, "website.create").doClick();
                return null;
            });
            await(() -> onEdtUnchecked(() -> !controller.isRunning() && currentForm() == null));
            assertEquals(1, repository.list().size());
            assertEquals(customCrls, settings.crlUrls(CrlType.WEBSITE));
            onEdt(() -> {
                assertEquals(1, panel.table.getRowCount());
                assertNotNull(panel.selected());
                panel.create.doClick(); return null;
            });
            await(() -> onEdtUnchecked(() -> currentForm() != null));
            CountDownLatch finished = new CountDownLatch(1);
            onEdt(() -> {
                var form = currentForm(); fill(form);
                assertEquals(String.join("\n", customCrls), crls(form).getText());
                form.setCrlUrls(List.of());
                button(form, "website.create").doClick();
                form.dispatchEvent(new WindowEvent(form, WindowEvent.WINDOW_CLOSING));
                controller.cancelThen(finished::countDown);
                return null;
            });
            assertTrue(finished.await(15, TimeUnit.SECONDS));
            await(() -> onEdtUnchecked(() -> currentForm() == null));
            assertEquals(1, repository.list().size());
            assertEquals(customCrls, settings.crlUrls(CrlType.WEBSITE));
            onEdt(() -> { panel.create.doClick(); return null; });
            await(() -> onEdtUnchecked(() -> currentForm() != null));
            onEdt(() -> {
                var form = currentForm();
                assertEquals(String.join("\n", customCrls), crls(form).getText());
                fill(form);
                form.setCrlUrls(List.of());
                button(form, "website.create").doClick();
                return null;
            });
            await(() -> onEdtUnchecked(() -> !controller.isRunning() && currentForm() == null));
            assertEquals(2, repository.list().size());
            assertEquals(1, repository.list().stream().filter(entry ->
                    entry.certificate().getExtensionValue("2.5.29.31") == null).count());
            assertEquals(CrlType.WEBSITE.defaults(), settings.crlUrls(CrlType.WEBSITE));
            onEdt(() -> { panel.create.doClick(); return null; });
            await(() -> onEdtUnchecked(() -> currentForm() != null));
            onEdt(() -> {
                assertEquals(String.join("\n", CrlType.WEBSITE.defaults()), crls(currentForm()).getText());
                button(currentForm(), "website.cancel").doClick();
                return null;
            });
        } finally {
            onEdt(() -> {
                for (Window window : Window.getWindows()) window.dispose();
                return null;
            });
        }
    }

    private static void fill(WebsiteForm form) {
        named(form, "website.name", JTextField.class).setText("Website");
        named(form, "website.cn", JTextField.class).setText("Example.COM");
        named(form, "website.password", JPasswordField.class).setText("secret");
        named(form, "website.confirmation", JPasswordField.class).setText("secret");
        named(form, "website.issuerPassword", JPasswordField.class).setText("secret");
    }

    private static JTextArea crls(WebsiteForm form) {
        return (JTextArea) named(form, "website.crl", JScrollPane.class).getViewport().getView();
    }

    private static WebsiteForm currentForm() {
        for (Window window : Window.getWindows()) if (window instanceof WebsiteForm form && form.isShowing()) return form;
        return null;
    }

    private static JButton button(Container root, String key) {
        return findButton(root, io.github.frota.pkilocal.ui.Messages.text(key));
    }

    private static JButton findButton(Container root, String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && button.getText().equals(text))
                return button;
            if (child instanceof Container c) {
                JButton result = findButton(c, text);
                if (result != null)
                    return result;
            }
        }
        return null;
    }

    private static <T extends Component> T named(Container root, String name, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child))
                return type.cast(child);
            if (child instanceof Container c) {
                T result = named(c, name, type);
                if (result != null)
                    return result;
            }
        }
        return null;
    }

    private static <T> T onEdt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action); SwingUtilities.invokeAndWait(task); return task.get();
    }

    private static boolean onEdtUnchecked(Callable<Boolean> action) {
        try {
            return onEdt(action);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline)
            Thread.sleep(25);
        assertTrue(condition.getAsBoolean(), "Timed out waiting for UI");
    }

}
