package io.github.frota.pkilocal.feature.pdfsign;

import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class StampRendererTest {

    @Test
    void documentVisibilityAndSocialNameUseTheCertificateNameParts() {
        var plain = StampName.from("Equipe: Atendimento", "");
        assertEquals("Equipe: Atendimento", plain.display(false));
        assertEquals(plain.display(false), plain.display(true));

        var person = StampName.from("Nome Civil:52998224725", "Nome Social");
        assertEquals("Nome Social", person.display(false));
        assertEquals("Nome Social:52998224725", person.display(true));
        assertEquals("Nome Civil", person.civilName());

        for (String document : new String[]{"04252011000110", "12ABC34501DE35", "12.ABC.345/01DE-35"}) {
            var company = StampName.from("Empresa:" + document, "");
            assertEquals("Empresa", company.display(false));
            assertEquals("Empresa:" + document, company.display(true));
            assertTrue(company.civilName().isEmpty());
        }
    }

    @Test
    void logoFitsAtLeftAndIsCenteredWithoutChangingTheCanvas() {
        var logo = new BufferedImage(240, 120, BufferedImage.TYPE_INT_RGB);
        var graphics = logo.createGraphics();
        graphics.setColor(Color.BLUE);
        graphics.fillRect(0, 0, 240, 120);
        graphics.dispose();
        var name = StampName.from("Maria:52998224725", "");
        var time = Instant.parse("2026-12-02T23:38:19Z");
        var stamp = StampRenderer.render(name, false, time, "", logo);
        assertEquals(440, stamp.getWidth());
        assertEquals(120, stamp.getHeight());
        assertEquals(Color.BLUE.getRGB(), stamp.getRGB(0, 30));
        assertEquals(Color.BLUE.getRGB(), stamp.getRGB(119, 89));
        assertNotEquals(Color.BLUE.getRGB(), stamp.getRGB(119, 90));
        assertNotEquals(Color.BLUE.getRGB(), stamp.getRGB(120, 60));

        var defaultLogo = StampRenderer.defaultLogo();
        assertEquals(120, defaultLogo.getWidth());
        assertEquals(120, defaultLogo.getHeight());
        var withoutLogo = StampRenderer.render(name, false, time, "", null);
        assertNotEquals(stamp.getRGB(5, 60), withoutLogo.getRGB(5, 60));
    }
}
