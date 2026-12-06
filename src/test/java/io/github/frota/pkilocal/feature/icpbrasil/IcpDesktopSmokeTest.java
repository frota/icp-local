package io.github.frota.pkilocal.feature.icpbrasil;

import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.support.InMemoryPreferences;

import io.github.frota.pkilocal.feature.website.WebsiteIssuerService;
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

@EnabledIfSystemProperty(named = "desktop.smoke", matches = "true")
class IcpDesktopSmokeTest {

    @TempDir
    Path directory;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(RootProfile.class)
    void formFollowsThemesClipsExpiryValidatesAndCancels(RootProfile rootProfile) throws Exception {
        Instant now = Instant.now().minusSeconds(60);
        var root = new RootCertificateService().generate(new RootRequest("Root", "Root CN", "BR", "", "", now,
            now.atOffset(ZoneOffset.UTC).plusYears(2).toInstant(), rootProfile, List.of(), "", ""));
        var choice = new WebsiteIssuerService.Choice(new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, UUID.randomUUID()), "Root",
            List.of(root.certificate()));
        onEdt(() -> {
            for (HolderType holder : HolderType.values())
                for (var look : new LookAndFeel[]{
                    new com.formdev.flatlaf.FlatLightLaf(), new com.formdev.flatlaf.FlatDarkLaf()
                }) {
                    UIManager.setLookAndFeel(look);
                    JFrame owner = new JFrame();
                    owner.add(new JPanel());
                    owner.pack();
                    java.util.concurrent.atomic.AtomicInteger cancelled = new java.util.concurrent.atomic.AtomicInteger();
                    java.util.concurrent.atomic.AtomicReference<IcpForm.Submission> submitted = new java.util.concurrent.atomic.AtomicReference<>();
                    IcpForm form = new IcpForm(owner.getContentPane(), holder, List.of(choice), submitted::set, cancelled::incrementAndGet);
                    try {
                        var document = named(form, "icp.document", JTextField.class);
                        document.setText(holder == HolderType.CPF ? "529.982.247-25" : "12.abc.345/01de-35");
                        String expectedDocument = holder == HolderType.CPF ? "52998224725" : "12ABC34501DE35";
                        assertEquals(expectedDocument, document.getText());
                        document.setCaretPosition(document.getText().length());
                        document.replaceSelection("1");
                        assertEquals(expectedDocument, document.getText());
                        document.selectAll();
                        document.replaceSelection("invalid!");
                        assertEquals(expectedDocument, document.getText());
                        var responsibleCpf = named(form, "icp.responsibleCpf", JTextField.class);
                        responsibleCpf.setText("529.982.247-25");
                        assertEquals("52998224725", responsibleCpf.getText());
                        responsibleCpf.selectAll();
                        responsibleCpf.replaceSelection("123456789012");
                        assertEquals("52998224725", responsibleCpf.getText());
                        responsibleCpf.replaceSelection("abc");
                        assertEquals("52998224725", responsibleCpf.getText());
                        named(form, "icp.type", JComboBox.class).setSelectedItem(CertificateType.A3);
                        assertEquals(1,
                            java.time.temporal.ChronoUnit.YEARS.between(named(form, "icp.start", DateTimeField.class).value().atOffset(ZoneOffset.UTC),
                                named(form, "icp.end", DateTimeField.class).value().atOffset(ZoneOffset.UTC)));
                        named(form, "duration.quantity", JSpinner.class).setValue(5);
                        named(form, "duration.apply", JButton.class).doClick();
                        assertEquals(root.certificate().getNotAfter().toInstant(), named(form, "icp.end", DateTimeField.class).value());
                        named(form, "duration.apply", JButton.class).doClick();
                        assertEquals(root.certificate().getNotAfter().toInstant(), named(form, "icp.end", DateTimeField.class).value());
                        var profile = named(form, "icp.profile", JComboBox.class);
                        assertEquals(IcpProfile.EC_256, profile.getSelectedItem());
                        profile.setSelectedItem(IcpProfile.RSA_2048);
                        assertEquals(switch (rootProfile) {
                            case RSA_4096 -> "SHA256withRSA";
                            case EC_512 -> "SHA256withECDSA";
                            case ML_DSA_87 -> "ML-DSA-87";
                        }, named(form, "icp.signature", JLabel.class).getText());
                        fill(form, holder);
                        var start = named(form, "icp.start", DateTimeField.class);
                        Instant initial = start.value();
                        start.setValue(initial.minusSeconds(1));
                        assertEquals(root.certificate().getNotAfter().toInstant(), named(form, "icp.end", DateTimeField.class).value());
                        start.setValue(initial);
                        var end = named(form, "icp.end", DateTimeField.class);
                        end.setValue(root.certificate().getNotAfter().toInstant().plusSeconds(1));
                        button(form, "icp.create").doClick();
                        assertNull(submitted.get());
                        end.setValue(root.certificate().getNotAfter().toInstant());
                        form.pack();
                        form.setSize(740, 800);
                        form.validate();
                        var preview = new java.awt.image.BufferedImage(form.getRootPane().getWidth(), form.getRootPane().getHeight(),
                            java.awt.image.BufferedImage.TYPE_INT_RGB);
                        var graphics = preview.createGraphics();
                        try {
                            form.getRootPane().printAll(graphics);
                        } finally {
                            graphics.dispose();
                        }
                        Path previews = Path.of("target", "desktop-preview");
                        java.nio.file.Files.createDirectories(previews);
                        javax.imageio.ImageIO.write(preview, "png", previews.resolve("icp-" + holder.directory() + "-" + (look.isNativeLookAndFeel() ?
                            "native" : look.getName().toLowerCase(Locale.ROOT).replace(' ', '-')) + ".png").toFile());
                        button(form, "icp.create").doClick();
                        assertEquals(holder, submitted.get().request().holder());
                        assertEquals(holder == HolderType.CPF ? "Ágata Conceição" : "", submitted.get().request().socialName());
                        assertEquals(holder == HolderType.CPF ? "52998224725" : "12ABC34501DE35", submitted.get().request().document());
                        if (holder == HolderType.CNPJ) {
                            named(form, "icp.type", JComboBox.class).setSelectedItem(CertificateType.SE_S);
                            assertEquals(1, ((SpinnerNumberModel) named(form, "duration.quantity", JSpinner.class).getModel()).getMaximum());
                            assertFalse(named(form, "icp.responsibleCpf", JTextField.class).isVisible());
                            named(form, "icp.responsibleCpf", JTextField.class).setText("invalid but hidden");
                            button(form, "icp.create").doClick();
                            assertEquals("", submitted.get().request().responsibleCpf());
                            Arrays.fill(submitted.get().password(), '\0');
                            Arrays.fill(submitted.get().issuerPassword(), '\0');
                        }
                        Arrays.fill(submitted.get().password(), '\0');
                        Arrays.fill(submitted.get().issuerPassword(), '\0');
                        form.setBusy(true);
                        assertFalse(button(form, "icp.create").isEnabled());
                        form.dispatchEvent(new WindowEvent(form, WindowEvent.WINDOW_CLOSING));
                        assertEquals(1, cancelled.get());
                        form.setBusy(false);
                        assertFalse(form.isDisplayable());
                        assertEquals(0, named(form, "icp.password", JPasswordField.class).getPassword().length);
                    } finally {
                        form.dispose();
                        owner.dispose();
                    }
                }
            return null;
        });
    }

    @Test
    void cpfControllerCreatesAndCancelsWithoutBlockingTheEdt() throws Exception {
        controllerFlow(HolderType.CPF);
    }

    @Test
    void cnpjControllerCreatesAndCancelsWithoutBlockingTheEdt() throws Exception {
        controllerFlow(HolderType.CNPJ);
    }

    private void controllerFlow(HolderType holder) throws Exception {
        Instant start = Instant.now().minusSeconds(60);
        var roots = new RootRepository(directory.resolve("data"));
        var rootRequest = new RootRequest("Root", "Root CN", "BR", "", "", start, start.atOffset(ZoneOffset.UTC).plusYears(6).toInstant(), RootProfile.EC_512
            , List.of(), "", "");
        roots.create(rootRequest, new RootCertificateService().generate(rootRequest), "secret".toCharArray(), () -> false);
        var repository = new IcpRepository(directory.resolve("data"), holder);
        JFrame frame = onEdt(() -> {
            JFrame f = new JFrame();
            f.add(new IcpPanel(holder));
            f.setSize(900, 700);
            f.setVisible(true);
            return f;
        });
        IcpPanel panel = onEdt(() -> (IcpPanel) frame.getContentPane().getComponent(0));
        IcpController controller = onEdt(() -> new IcpController(holder, panel, repository, new IcpCertificateService(),
            new WebsiteIssuerService(roots, new IntermediateRepository(directory.resolve("data"))), new AppSettings(new InMemoryPreferences()), ignored -> {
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
                fill(form, holder);
                button(form, "icp.create").doClick();
                return null;
            });
            await(() -> onEdtUnchecked(() -> !controller.isRunning() && currentForm() == null));
            assertEquals(1, repository.list().size());
            onEdt(() -> {
                assertEquals(1, panel.table.getRowCount());
                assertNotNull(panel.selected());
                String details = named(panel, holder.directory() + "Details", JTextArea.class).getText();
                assertEquals(holder == HolderType.CPF, details.lines().anyMatch("Nome social: Ágata Conceição"::equals));
                panel.create.doClick();
                return null;
            });
            await(() -> onEdtUnchecked(() -> currentForm() != null));
            CountDownLatch finished = new CountDownLatch(1);
            onEdt(() -> {
                var form = currentForm();
                fill(form, holder);
                button(form, "icp.create").doClick();
                form.dispatchEvent(new WindowEvent(form, WindowEvent.WINDOW_CLOSING));
                controller.cancelThen(finished::countDown);
                return null;
            });
            assertTrue(finished.await(15, TimeUnit.SECONDS));
            await(() -> onEdtUnchecked(() -> currentForm() == null));
            assertEquals(1, repository.list().size());
        } finally {
            onEdt(() -> {
                for (Window window : Window.getWindows())
                    window.dispose();
                return null;
            });
        }
    }

    private static void fill(IcpForm form, HolderType holder) {
        named(form, "icp.name", JTextField.class).setText("Local identity");
        named(form, "icp.holderName", JTextField.class).setText("Test Holder");
        var socialName = named(form, "icp.socialName", JTextField.class);
        if (holder == HolderType.CPF) {
            assertNotNull(socialName);
            assertTrue(socialName.isVisible());
            socialName.setText(" Ágata Conceição ");
        } else {
            assertNull(socialName);
        }
        named(form, "icp.document", JTextField.class).setText(holder == HolderType.CPF ? "52998224725" : "12ABC34501DE35");
        named(form, "icp.birthDate", JTextField.class).setText("12/05/1990");
        named(form, "icp.responsibleName", JTextField.class).setText("Responsible Person");
        named(form, "icp.responsibleCpf", JTextField.class).setText("52998224725");
        named(form, "icp.responsibleBirthDate", JTextField.class).setText("12/05/1990");
        named(form, "icp.password", JPasswordField.class).setText("secret");
        named(form, "icp.confirmation", JPasswordField.class).setText("secret");
        named(form, "icp.issuerPassword", JPasswordField.class).setText("secret");
    }

    private static IcpForm currentForm() {
        for (Window window : Window.getWindows())
            if (window instanceof IcpForm form && form.isShowing())
                return form;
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
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeAndWait(task);
        return task.get();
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
