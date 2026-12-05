package io.github.frota.pkilocal.ui;

import io.github.frota.pkilocal.feature.icpbrasil.*;

import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.settings.AppSettings;
import io.github.frota.pkilocal.settings.Theme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.Serial;
import java.util.EnumMap;

import static io.github.frota.pkilocal.ui.Messages.text;

public final class MainWindow {

    private final JFrame frame = new JFrame(text("app.title"));
    private final AppSettings settings;
    private final ThemeManager themes;
    private final RootController roots;
    private final io.github.frota.pkilocal.feature.intermediateca.IntermediateController intermediates;
    private final io.github.frota.pkilocal.feature.website.WebsiteController websites;
    private final IcpController cpf, cnpj;
    private final io.github.frota.pkilocal.feature.pdfsign.PdfSignController pdfSigner;
    private Rectangle normalBounds;

    public MainWindow(AppSettings settings, ThemeManager themes) {
        this(settings, themes, new RootRepository(java.nio.file.Path.of(System.getProperty("user.home"), ".icp-local")), new RootCertificateService());
    }

    public MainWindow(AppSettings settings, ThemeManager themes, RootRepository repository, RootCertificateService certificates) {
        this(settings, themes, repository, certificates,
                new io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository(repository.directory().getParent()),
                new io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService());
    }

    public MainWindow(AppSettings settings, ThemeManager themes, RootRepository repository, RootCertificateService certificates,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository intermediateRepository,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService intermediateCertificates) {
        this(settings, themes, repository, certificates, intermediateRepository, intermediateCertificates,
                new io.github.frota.pkilocal.feature.website.WebsiteRepository(repository.directory().getParent()),
                new io.github.frota.pkilocal.feature.website.WebsiteCertificateService(),
                new io.github.frota.pkilocal.feature.website.WebsiteIssuerService(repository, intermediateRepository));
    }

    public MainWindow(AppSettings settings, ThemeManager themes, RootRepository repository, RootCertificateService certificates,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository intermediateRepository,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService intermediateCertificates,
            io.github.frota.pkilocal.feature.website.WebsiteRepository websiteRepository,
            io.github.frota.pkilocal.feature.website.WebsiteCertificateService websiteCertificates,
            io.github.frota.pkilocal.feature.website.WebsiteIssuerService websiteIssuers) {
        this(settings, themes, repository, certificates, intermediateRepository, intermediateCertificates, websiteRepository, websiteCertificates, websiteIssuers,
                new IcpRepository(repository.directory().getParent(), HolderType.CPF), new IcpRepository(repository.directory().getParent(), HolderType.CNPJ), new IcpCertificateService());
    }

    public MainWindow(AppSettings settings, ThemeManager themes, RootRepository repository, RootCertificateService certificates,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository intermediateRepository,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService intermediateCertificates,
            io.github.frota.pkilocal.feature.website.WebsiteRepository websiteRepository,
            io.github.frota.pkilocal.feature.website.WebsiteCertificateService websiteCertificates,
            io.github.frota.pkilocal.feature.website.WebsiteIssuerService websiteIssuers,
            IcpRepository cpfRepository, IcpRepository cnpjRepository, IcpCertificateService icpCertificates) {
        this(settings, themes, repository, certificates, intermediateRepository, intermediateCertificates,
                websiteRepository, websiteCertificates, websiteIssuers, cpfRepository, cnpjRepository, icpCertificates,
                new io.github.frota.pkilocal.feature.pdfsign.PdfSigningService(), new io.github.frota.pkilocal.feature.pdfsign.P12IdentitySource());
    }

    public MainWindow(AppSettings settings, ThemeManager themes, RootRepository repository, RootCertificateService certificates,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository intermediateRepository,
            io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService intermediateCertificates,
            io.github.frota.pkilocal.feature.website.WebsiteRepository websiteRepository,
            io.github.frota.pkilocal.feature.website.WebsiteCertificateService websiteCertificates,
            io.github.frota.pkilocal.feature.website.WebsiteIssuerService websiteIssuers,
            IcpRepository cpfRepository, IcpRepository cnpjRepository, IcpCertificateService icpCertificates,
            io.github.frota.pkilocal.feature.pdfsign.PdfSigningService pdfSigningService,
            io.github.frota.pkilocal.feature.pdfsign.P12IdentitySource p12IdentitySource) {
        this.settings = settings;
        this.themes = themes;

        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.setMinimumSize(new Dimension(720, 480));
        frame.setSize(1000, 680);
        frame.setLocationRelativeTo(null);
        settings.windowBounds().ifPresent(this::restoreBounds);
        normalBounds = frame.getBounds();

        JLabel status = new JLabel(text("status.ready"));
        status.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        RootPanel rootPanel = new RootPanel();
        roots = new RootController(rootPanel, repository, certificates, settings, status::setText);

        var intermediatePanel = new io.github.frota.pkilocal.feature.intermediateca.IntermediatePanel();
        intermediates = new io.github.frota.pkilocal.feature.intermediateca.IntermediateController(intermediatePanel,
                intermediateRepository, intermediateCertificates, repository, settings, status::setText);
        var websitePanel = new io.github.frota.pkilocal.feature.website.WebsitePanel();
        websites = new io.github.frota.pkilocal.feature.website.WebsiteController(websitePanel,
                websiteRepository, websiteCertificates, websiteIssuers, settings, status::setText);
        var cpfPanel = new IcpPanel(HolderType.CPF);
        var cnpjPanel = new IcpPanel(HolderType.CNPJ);
        cpf = new IcpController(HolderType.CPF, cpfPanel, cpfRepository, icpCertificates, websiteIssuers, settings, status::setText);
        cnpj = new IcpController(HolderType.CNPJ, cnpjPanel, cnpjRepository, icpCertificates, websiteIssuers, settings, status::setText);
        pdfSigner = new io.github.frota.pkilocal.feature.pdfsign.PdfSignController(pdfSigningService, p12IdentitySource, status::setText);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(text("tab.home"), home());
        tabs.addTab(text("tab.roots"), rootPanel);
        tabs.addTab(text("tab.intermediates"), intermediatePanel);
        tabs.addTab(text("tab.websites"), websitePanel);
        tabs.addTab(text("icp.title.CPF"), cpfPanel);
        tabs.addTab(text("icp.title.CNPJ"), cnpjPanel);
        tabs.addTab(text("tab.tools"), new io.github.frota.pkilocal.feature.tools.ToolsPanel(() -> pdfSigner.open(frame.getRootPane())));
        tabs.addTab(text("tab.settings"), new SettingsPanel(themes));
        frame.add(tabs, BorderLayout.CENTER);
        frame.add(status, BorderLayout.SOUTH);
        frame.setJMenuBar(menu());
        frame.addWindowListener(new WindowAdapter() {

            @Override
            public void windowClosing(WindowEvent event) {
                close();
            }

        });
        frame.addComponentListener(new java.awt.event.ComponentAdapter() {

            @Override
            public void componentMoved(java.awt.event.ComponentEvent event) {
                rememberNormalBounds();
            }

            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                rememberNormalBounds();
            }

        });
    }

    public void show() {
        frame.setVisible(true);
    }

    private JPanel home() {
        JPanel panel = new JPanel(new MigLayout("insets 24, fillx, wrap 1", "[grow,fill]"));
        JLabel title = new JLabel(text("home.title"));
        title.putClientProperty("FlatLaf.styleClass", "h1");
        panel.add(title, "gapbottom 12");
        panel.add(new JLabel(text("home.description")));
        panel.add(new JLabel(text("home.extension")), "gaptop 12");
        return panel;
    }

    private JMenuBar menu() {
        JMenuBar bar = new JMenuBar();
        JMenu file = new JMenu(text("menu.file"));
        file.setMnemonic(KeyEvent.VK_A);
        Action exit = new AbstractAction(text("menu.exit")) {

            @Serial
            private static final long serialVersionUID = 5200439159089642438L;

            @Override
            public void actionPerformed(ActionEvent event) {
                close();
            }

        };
        exit.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_Q, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
        file.add(new JMenuItem(exit));
        bar.add(file);

        JMenu view = new JMenu(text("menu.view"));
        view.setMnemonic(KeyEvent.VK_E);
        JMenu themeMenu = new JMenu(text("menu.theme"));
        ButtonGroup group = new ButtonGroup();
        EnumMap<Theme, JRadioButtonMenuItem> items = new EnumMap<>(Theme.class);
        for (Theme theme : Theme.values()) {
            Action action = new AbstractAction(text(theme == Theme.DARK ? "theme.dark" : "theme.light")) {

                @Serial
                private static final long serialVersionUID = 5385695475209501644L;

                @Override
                public void actionPerformed(ActionEvent event) {
                    themes.select(theme);
                }

            };
            action.putValue(Action.SELECTED_KEY, themes.theme() == theme);
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(action);
            items.put(theme, item);
            group.add(item);
            themeMenu.add(item);
        }
        themes.addListener(event -> items.get(themes.theme()).setSelected(true));
        view.add(themeMenu);
        bar.add(view);

        JMenu help = new JMenu(text("menu.help"));
        help.setMnemonic(KeyEvent.VK_J);
        help.add(new JMenuItem(new AbstractAction(text("menu.about")) {

            @Serial
            private static final long serialVersionUID = -5634883753316837929L;

            @Override
            public void actionPerformed(ActionEvent event) {
                JOptionPane.showMessageDialog(frame, text("about.description"), text("menu.about"), JOptionPane.INFORMATION_MESSAGE);
            }

        }));
        bar.add(help);
        return bar;
    }

    private void close() {
        if (roots.isRunning() || intermediates.isRunning() || websites.isRunning() || cpf.isRunning() || cnpj.isRunning() || pdfSigner.isRunning()) {
            int answer = JOptionPane.showConfirmDialog(frame, text("exit.running"), text("menu.exit"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.YES_OPTION)
                return;

            if (pdfSigner.isRunning()) {
                pdfSigner.cancelThen(this::close);
                return;
            }
            if (cpf.isRunning()) {
                cpf.cancelThen(this::close);
                return;
            }
            if (cnpj.isRunning()) {
                cnpj.cancelThen(this::close);
                return;
            }
            if (websites.isRunning()) {
                websites.cancelThen(this::close);
                return;
            }
            if (intermediates.isRunning()) {
                intermediates.cancelThen(this::close);
                return;
            }
            if (roots.isRunning()) {
                roots.cancelThen(this::close);
                return;
            }
        }

        settings.saveWindowBounds(normalBounds);
        frame.dispose();
    }

    private void rememberNormalBounds() {
        if (frame.getExtendedState() == JFrame.NORMAL)
            normalBounds = frame.getBounds();
    }

    private void restoreBounds(Rectangle saved) {
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration config = device.getDefaultConfiguration();
            Rectangle usable = new Rectangle(config.getBounds());
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
            usable.x += insets.left;
            usable.y += insets.top;
            usable.width -= insets.left + insets.right;
            usable.height -= insets.top + insets.bottom;
            if (usable.intersects(saved)) {
                int width = Math.min(saved.width, usable.width);
                int height = Math.min(saved.height, usable.height);
                frame.setBounds(Math.max(usable.x, Math.min(saved.x, usable.x + usable.width - width)),
                        Math.max(usable.y, Math.min(saved.y, usable.y + usable.height - height)), width, height);
                return;
            }
        }
        // The saved monitor is unavailable: keep the centered default window
    }

}
