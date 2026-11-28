package io.github.frota.pkilocal.ui;

import javax.swing.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** Context commands always target the row under the pointer. */
public class CertificateContextMenu extends JPopupMenu {

    public CertificateContextMenu(JTable table, JButton export, JButton rename, JButton delete, JMenuItem openFolder) {
        add(command(export));
        add(command(rename));
        add(command(delete));
        addSeparator();
        add(openFolder);
        table.addMouseListener(new MouseAdapter() {

            private boolean shownOnPress;

            @Override
            public void mousePressed(MouseEvent event) {
                shownOnPress = false;
                if (event.isPopupTrigger())
                    shownOnPress = showFor(event);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (event.isPopupTrigger() && !shownOnPress)
                    showFor(event);
                shownOnPress = false;
            }

            private boolean showFor(MouseEvent event) {
                int row = table.rowAtPoint(event.getPoint());
                if (row < 0)
                    return false;
                table.setRowSelectionInterval(row, row);
                show(table, event.getX(), event.getY());
                return true;
            }

        });
    }

    private static JMenuItem command(JButton button) {
        JMenuItem item = new JMenuItem(button.getText());
        item.setEnabled(button.isEnabled());
        button.addPropertyChangeListener("enabled", e -> item.setEnabled(button.isEnabled()));
        item.addActionListener(e -> button.doClick(0));
        return item;
    }

}
