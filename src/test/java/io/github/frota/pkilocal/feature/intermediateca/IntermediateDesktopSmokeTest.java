package io.github.frota.pkilocal.feature.intermediateca;

import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.ui.datetime.DateTimeField;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import javax.swing.*;
import java.awt.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="desktop.smoke", matches="true")
class IntermediateDesktopSmokeTest {

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(RootProfile.class)
    void formLimitsExpiryAndSupportsThemes(RootProfile rootProfile) throws Exception {
        var now = Instant.now().minusSeconds(60);
        var material = new RootCertificateService().generate(new RootRequest("Root", "Root CN", "BR", "Test", "", now,
                now.atOffset(ZoneOffset.UTC).plusYears(2).toInstant(), rootProfile, java.util.List.of(), "", ""));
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
                    var profiles = named(form, "intermediate.profile", JComboBox.class);
                    assertEquals(3, profiles.getItemCount());
                    for (var profile : IntermediateProfile.values()) {
                        profiles.setSelectedItem(profile);
                        assertEquals(profile, profiles.getSelectedItem());
                        assertEquals(switch (rootProfile) {
                            case RSA_4096 -> "SHA256withRSA";
                            case EC_512 -> "SHA384withECDSA";
                            case ML_DSA_87 -> "ML-DSA-87";
                        }, named(form, "intermediate.signature", JLabel.class).getText());
                    }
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
