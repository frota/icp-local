package io.github.frota.pkilocal.feature.website;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class WebsiteRequestTest {

    private WebsiteRequest request(String cn, List<String> dns, List<String> ips) {
        return new WebsiteRequest(" Website ", cn, dns, ips, Instant.parse("2026-01-01T00:00:00.123Z"),
                Instant.parse("2027-01-01T00:00:00Z"), WebsiteProfile.EC_256,
                new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, UUID.randomUUID()));
    }
    @Test
    void normalizesIdentityAndAddsCnToSan() {
        var request = request(" EXAMPLE.com ", List.of("example.com", "EXAMPLE.COM.", "*.Example.com", "ação.example", "localhost", ""), List.of("::1", "0:0:0:0:0:0:0:1", "127.0.0.1"));
        assertEquals("Website", request.name());
        assertEquals("example.com", request.commonName());
        assertEquals(List.of("example.com", "*.example.com", "xn--ao-siap.example", "localhost"), request.dnsNames());
        assertEquals(List.of("0:0:0:0:0:0:0:1", "127.0.0.1"), request.ipAddresses());
        assertEquals(0, request.notBefore().getNano());
        assertEquals(List.of("127.0.0.1"), request("127.0.0.1", null, null).ipAddresses());
        assertEquals(List.of("*.example.com"), request("*.example.com", null, null).dnsNames());
        assertThrows(UnsupportedOperationException.class, () -> request.dnsNames().add("other.example"));
    }
    @Test
    void rejectsInvalidHostsAndIntervals() {
        for (String name : List.of("", "https://example.com", "example.com:443", "a b.com", "a..com", "foo.*.com", "*", "-a.example", "a-.example", "256.1.1.1", "::gg", "fe80::1%eth0", "a".repeat(64) + ".com", "a\n.example"))
            assertThrows(IllegalArgumentException.class, () -> request(name, null, null), name);
        assertThrows(IllegalArgumentException.class, () -> request("example.com", List.of("bad name"), null));
        for (String ip : List.of("localhost", "127.0.0.1/24", "[::1]", "fe80::1%1", "::gg", "999.1.1.1"))
            assertThrows(IllegalArgumentException.class, () -> request("example.com", null, List.of(ip)), ip);
        var valid = request("localhost", null, null);
        assertThrows(IllegalArgumentException.class, () -> new WebsiteRequest("W", "localhost", null, null, valid.notBefore(), valid.notBefore().plusNanos(1), valid.profile(), valid.issuer()));
        assertThrows(IllegalArgumentException.class, () -> new WebsiteRequest("W", "localhost", null, null, valid.notBefore(), valid.notAfter(), valid.profile(), null));
        assertThrows(IllegalArgumentException.class, () -> WebsiteRequest.validName("bad\nname"));
    }

    private WebsiteRequest withCrls(List<String> urls) {
        var valid = request("example.com", null, null);
        return new WebsiteRequest(valid.name(), valid.commonName(), valid.dnsNames(), valid.ipAddresses(),
                valid.notBefore(), valid.notAfter(), valid.profile(), valid.issuer(), urls);
    }

    @Test
    void validatesAndNormalizesOptionalCrls() {
        assertTrue(withCrls(null).crlUrls().isEmpty());
        assertTrue(withCrls(List.of("", "  ")).crlUrls().isEmpty());
        var valid = withCrls(List.of(" https://example.com/a.crl ", "", "https://example.com/a.crl", "http://example.com/b.crl"));
        assertEquals(List.of("https://example.com/a.crl", "http://example.com/b.crl"), valid.crlUrls());
        assertThrows(UnsupportedOperationException.class, () -> valid.crlUrls().add("http://example.com/c.crl"));
        for (String url : List.of("ftp://example.com/a.crl", "invalid", "/relative", "https://user:pass@example.com/a.crl",
                "http://example.com/a.crl#fragment", "http://example.com/a b.crl")) {
            var error = assertThrows(IllegalArgumentException.class, () -> withCrls(List.of(url)), url);
            assertEquals("website.validation.crl", error.getMessage());
        }
    }

}
