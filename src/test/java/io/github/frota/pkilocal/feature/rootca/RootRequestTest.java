package io.github.frota.pkilocal.feature.rootca;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RootRequestTest {

    private RootRequest request(String name, String cn, String country, Instant end, List<String> crls, String oid, String cps) {
        return new RootRequest(name, cn, country, "ICP-Brasil", "", Instant.EPOCH, end, RootProfile.EC_512, crls, oid, cps);
    }

    @Test
    void normalizesInputAndDeduplicatesUrls() {
        var r = request("  Minha raiz  ", " Nome ", "br", Instant.EPOCH.plusSeconds(100), List.of(" https://example.com/crl ", "", "https://example.com/crl"),
                " 1.2.3 ", "");
        assertEquals("Minha raiz", r.name());
        assertEquals("Nome", r.commonName());
        assertEquals("BR", r.country());
        assertEquals(List.of("https://example.com/crl"), r.crlUrls());
        assertEquals("1.2.3", r.policyOid());
        assertThrows(UnsupportedOperationException.class, () -> r.crlUrls().add("https://example.org"));
    }

    @Test
    void rejectsInvalidIdentityDatesAndExtensions() {
        Instant end = Instant.EPOCH.plusSeconds(100);
        assertThrows(IllegalArgumentException.class, () -> request(" ", "CN", "BR", end, List.of(), "", ""));
        assertThrows(IllegalArgumentException.class, () -> request("name", "\n", "BR", end, List.of(), "", ""));
        assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BRA", end, List.of(), "", ""));
        assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BR", Instant.EPOCH, List.of(), "", ""));
        assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BR", Instant.EPOCH.plusNanos(1), List.of(), "", ""));
        assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BR", Instant.EPOCH.minusSeconds(1), List.of(), "", ""));
        for (String url : List.of("ftp://example.com/root.crl", "not a url", "/relative", "https://user:pwd@example.com/crl", "https://example.com/crl#part"))
            assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BR", end, List.of(url), "", ""));
        assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BR", end, List.of(), "banana", ""));
        assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BR", end, List.of(), "", "https://example.com/cps"));
        assertThrows(IllegalArgumentException.class, () -> request("name", "CN", "BR", end, List.of(), "1.2.3", "file:///cps"));
    }

}
