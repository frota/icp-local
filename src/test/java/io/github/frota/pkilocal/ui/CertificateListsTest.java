package io.github.frota.pkilocal.ui;

import io.github.frota.pkilocal.feature.icpbrasil.*;
import io.github.frota.pkilocal.feature.intermediateca.*;
import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.feature.website.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CertificateListsTest {

    @TempDir
    Path data;

    @Test
    void resolvesIndividualDirectoryForEveryCollectionWithoutCreatingIt() throws Exception {
        UUID id = UUID.randomUUID();
        RootRepository roots = new RootRepository(data);
        IntermediateRepository intermediates = new IntermediateRepository(data);
        WebsiteRepository websites = new WebsiteRepository(data);
        IcpRepository cpf = new IcpRepository(data, HolderType.CPF);
        IcpRepository cnpj = new IcpRepository(data, HolderType.CNPJ);
        assertEquals(roots.directory().resolve(id.toString()), roots.directory(id));
        assertEquals(intermediates.directory().resolve(id.toString()), intermediates.directory(id));
        assertEquals(websites.directory().resolve(id.toString()), websites.directory(id));
        assertEquals(cpf.directory().resolve(id.toString()), cpf.directory(id));
        assertEquals(cnpj.directory().resolve(id.toString()), cnpj.directory(id));
        try (var children = Files.list(data)) {
            assertEquals(0, children.count());
        }
    }

    @Test
    void folderCommandRemainsAvailableForDamagedEntriesAndIsDisabledWhileBusyInAllLists() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            UUID id = UUID.randomUUID();
            try {
                check(new RootPanel(), new RootEntry(id, "Root", null, null, "damaged"), id);
                check(new IntermediatePanel(), new IntermediateEntry(id, "Intermediate", null, null, "damaged"), id);
                check(new WebsitePanel(), new WebsiteEntry(id, "Website", null, null, "damaged"), id);
                IcpEntry entry = new IcpEntry(id, "ICP", null, null, null, "damaged");
                check(new IcpPanel(HolderType.CPF), entry, id);
                check(new IcpPanel(HolderType.CNPJ), entry, id);
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError(ex);
            }
        });
    }

    private static void check(JPanel panel, Object entry, UUID id) throws ReflectiveOperationException {
        JMenuItem openFolder = field(panel, "openFolder", JMenuItem.class);
        assertFalse(openFolder.isEnabled());
        var showEntries = panel.getClass().getDeclaredMethod("showEntries", List.class, UUID.class);
        showEntries.setAccessible(true);
        showEntries.invoke(panel, List.of(entry), id);
        assertTrue(openFolder.isEnabled());
        assertTrue(field(panel, "delete", JButton.class).isEnabled());
        assertFalse(field(panel, "rename", JButton.class).isEnabled());
        assertFalse(field(panel, "export", JButton.class).isEnabled());
        var setBusy = panel.getClass().getDeclaredMethod("setBusy", boolean.class);
        setBusy.setAccessible(true);
        setBusy.invoke(panel, true);
        assertFalse(openFolder.isEnabled());
        setBusy.invoke(panel, false);
        assertTrue(openFolder.isEnabled());
        field(panel, "table", JTable.class).clearSelection();
        assertFalse(openFolder.isEnabled());
    }

    private static <T> T field(Object owner, String name, Class<T> type) throws ReflectiveOperationException {
        var field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(owner));
    }

}
