package io.github.frota.pkilocal.feature.intermediateca;

import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.ui.datetime.DateTimeField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import javax.swing.*;
import java.awt.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="desktop.smoke", matches="true")
class IntermediateDesktopSmokeTest {

    @Test
    void formLimitsExpiryAndSupportsThemes() throws Exception {
        var now = Instant.now().minusSeconds(60);
        var material = new RootCertificateService().generate(new RootRequest("Root", "Root CN", "BR", "Test", "", now,
                now.atOffset(ZoneOffset.UTC).plusYears(2).toInstant(), RootProfile.EC_512, java.util.List.of(), "", ""));
        SwingUtilities.invokeAndWait(() -> {
            for (var look : new javax.swing.LookAndFeel[]{new com.formdev.flatlaf.FlatLightLaf(), new com.formdev.flatlaf.FlatDarkLaf()}) {
                try {
                    UIManager.setLookAndFeel(look);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
                JFrame owner = new JFrame(); owner.add(new JPanel()); owner.pack();
                IntermediateForm form = new IntermediateForm(owner.getContentPane(), java.util.List.of(new RootEntry(UUID.randomUUID(), "Root", now, material.certificate(), null)), submission -> fail("Unexpected submission"), () -> {
                });
                try {
                    var end = named(form, "intermediate.end", DateTimeField.class);
                    assertEquals(material.certificate().getNotAfter().toInstant(), end.value());
                    named(form, "duration.apply", JButton.class).doClick();
                    assertEquals(material.certificate().getNotAfter().toInstant(), end.value());
                    assertEquals(IntermediateProfile.EC_384, named(form, "intermediate.profile", JComboBox.class).getSelectedItem());
                    named(form, "intermediate.profile", JComboBox.class).setSelectedItem(IntermediateProfile.RSA_2048);
                    assertEquals("SHA384withECDSA", named(form, "intermediate.signature", JLabel.class).getText());
                } finally {
                    form.dispose();
                    owner.dispose();
                }
            }
        });
    }

    private static <T extends Component> T named(Container parent, String name, Class<T> type) {
        for (Component child : parent.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child)) return type.cast(child);
            if (child instanceof Container container) {
                T result = named(container, name, type); if (result != null) return result;
            }
        }
        return null;
    }

}
