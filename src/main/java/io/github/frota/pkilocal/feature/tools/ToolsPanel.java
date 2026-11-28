package io.github.frota.pkilocal.feature.tools;

import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.Dimension;

import static io.github.frota.pkilocal.ui.Messages.text;

/** Each utility owns its own workflow; this panel is only the entry point. */
public final class ToolsPanel extends JPanel {

    public ToolsPanel(Runnable signPdf) {
        super(new MigLayout("insets 24, fillx, wrap 1", "[grow,fill]"));
        JLabel title = new JLabel(text("tab.tools"));
        title.putClientProperty("FlatLaf.styleClass", "h1");
        add(title);
        add(new JLabel(text("tools.description")), "gaptop 8, gapbottom 20");
        JButton sign = new JButton(text("tools.signPdf"));
        sign.setName("tools.signPdf");
        sign.setPreferredSize(new Dimension(280, 110));
        sign.putClientProperty("FlatLaf.style", "font: +4");
        sign.setToolTipText(text("tools.signPdf.description"));
        sign.addActionListener(e -> signPdf.run());
        add(sign, "w 280!, h 110!");
    }

}
