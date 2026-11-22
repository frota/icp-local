package io.github.frota.pkilocal.app;

import io.github.frota.pkilocal.feature.rootca.RootCertificateService;
import io.github.frota.pkilocal.feature.rootca.RootRepository;
import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.ui.MainWindow;
import io.github.frota.pkilocal.ui.ThemeManager;

import javax.swing.*;
import io.github.frota.pkilocal.feature.icpbrasil.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import static io.github.frota.pkilocal.ui.Messages.text;

/** Composition root: create and connect services here, without a DI container. */
public final class Application {

    private static final Logger LOG = Logger.getLogger(Application.class.getName());

    private Application() {
    }

    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            LOG.log(Level.SEVERE, "Uncaught exception on " + thread.getName(), error);
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, text("error.unexpected"), text("error.title"), JOptionPane.ERROR_MESSAGE));
        });

        SwingUtilities.invokeLater(() -> {
            try {
                AppSettings settings = new AppSettings(Preferences.userNodeForPackage(Application.class));
                ThemeManager themes = new ThemeManager(settings);
                themes.install();
                RootRepository roots = new RootRepository(java.nio.file.Path.of(System.getProperty("user.home"), ".icp-local"));
                var intermediates = new io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository(roots.directory().getParent());
                new MainWindow(settings, themes, roots, new RootCertificateService(),
                        intermediates, new io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService(),
                        new io.github.frota.pkilocal.feature.website.WebsiteRepository(roots.directory().getParent()),
                        new io.github.frota.pkilocal.feature.website.WebsiteCertificateService(),
                        new io.github.frota.pkilocal.feature.website.WebsiteIssuerService(roots, intermediates),
                        new IcpRepository(roots.directory().getParent(), HolderType.CPF),
                        new IcpRepository(roots.directory().getParent(), HolderType.CNPJ), new IcpCertificateService(),
                        new io.github.frota.pkilocal.feature.pdfsign.PdfSigningService(),
                        new io.github.frota.pkilocal.feature.pdfsign.P12IdentitySource()).show();
            } catch (RuntimeException ex) {
                LOG.log(Level.SEVERE, "Application startup failed", ex);
                JOptionPane.showMessageDialog(null, text("error.startup"), text("error.title"), JOptionPane.ERROR_MESSAGE);
            }
        });
    }

}
