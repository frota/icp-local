package io.github.frota.pkilocal.ui;

import org.junit.jupiter.api.Test;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CertificateContextMenuTest {

    @Test
    void targetsClickedRowAfterSortingAndFilteringAndIgnoresEmptySpace() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTable table = new JTable(new DefaultTableModel(new Object[][]{{"C"}, {"A"}, {"B"}}, new Object[]{"Name"}));
            table.setSize(400, 300);
            TableRowSorter<?> sorter = new TableRowSorter<>(table.getModel());
            table.setRowSorter(sorter);
            sorter.toggleSortOrder(0);
            sorter.setRowFilter(RowFilter.regexFilter("A|C"));
            table.setRowSelectionInterval(0, 0);
            AtomicInteger shown = new AtomicInteger();
            var menu = new CertificateContextMenu(table, new JButton(), new JButton(), new JButton(), new JMenuItem()) {
                @Override
                public void show(Component source, int x, int y) {
                    assertEquals("C", table.getValueAt(table.getSelectedRow(), 0));
                    shown.incrementAndGet();
                }
            };
            popup(table, MouseEvent.MOUSE_PRESSED, table.getRowHeight() + 2, true);
            popup(table, MouseEvent.MOUSE_RELEASED, table.getRowHeight() + 2, true);
            assertEquals(1, shown.get());
            assertEquals(0, table.convertRowIndexToModel(table.getSelectedRow()));
            menu.setVisible(false);
            popup(table, MouseEvent.MOUSE_PRESSED, 250, true);
            popup(table, MouseEvent.MOUSE_RELEASED, 250, true);
            assertEquals(1, shown.get());
            popup(table, MouseEvent.MOUSE_PRESSED, table.getRowHeight() + 2, false);
            popup(table, MouseEvent.MOUSE_RELEASED, table.getRowHeight() + 2, true);
            assertEquals(2, shown.get());
        });
    }

    @Test
    void reusesButtonCommandsAndTracksEnabledState() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JButton export = new JButton("Exportar"), rename = new JButton("Renomear"), delete = new JButton("Excluir");
            AtomicInteger invoked = new AtomicInteger();
            JButton[] buttons = {export, rename, delete};
            JMenuItem openFolder = new JMenuItem("Abrir pasta");
            var menu = new CertificateContextMenu(new JTable(), export, rename, delete, openFolder);
            assertSame(openFolder, menu.getComponent(4));
            for (int i = 0; i < buttons.length; i++) {
                JButton button = buttons[i];
                button.addActionListener(e -> invoked.incrementAndGet());
                JMenuItem item = (JMenuItem) menu.getComponent(i);
                assertEquals(button.getText(), item.getText());
                item.doClick(0);
                button.setEnabled(false);
                assertFalse(item.isEnabled());
                item.doClick(0);
                button.setEnabled(true);
                assertTrue(item.isEnabled());
            }
            assertEquals(3, invoked.get());
        });
    }

    private static void popup(JTable table, int id, int y, boolean trigger) {
        MouseEvent event = new MouseEvent(table, id, System.currentTimeMillis(), 0, 4, y, 1, trigger, MouseEvent.BUTTON3);
        for (var listener : table.getMouseListeners()) {
            // Dispatch only to our handler: native table handlers can require a display.
            if (!listener.getClass().getName().startsWith(CertificateContextMenu.class.getName() + "$"))
                continue;
            if (id == MouseEvent.MOUSE_PRESSED) {
                listener.mousePressed(event);
            } else {
                listener.mouseReleased(event);
            }
        }
    }

}
