package io.github.frota.pkilocal.feature.intermediateca;

import io.github.frota.pkilocal.feature.rootca.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.security.*;
import static org.junit.jupiter.api.Assertions.*;

class IntermediateTest {

    @TempDir
    Path directory;

    IntermediateRequest request(UUID issuer, IntermediateProfile profile, Instant start, Instant end) {
        return new IntermediateRequest("Intermediate", "Intermediate CN", "BR", "Test", "", start, end, profile,
                List.of("https://example.com/crl"), "2.16.76.1.1.0", "https://example.com/cps", issuer);
    }

    @Test
    void allCombinationsAndRepositoryLifecycle() throws Exception {
        Instant start = Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var roots = new RootRepository(directory.resolve("data"));
        var repository = new IntermediateRepository(directory.resolve("data"));
        for (var rootProfile : RootProfile.values()) {
            var rootRequest = new RootRequest("Root", "Root CN", "BR", "Test", "", start.minusSeconds(60),
                    start.atOffset(ZoneOffset.UTC).plusYears(20).toInstant(), rootProfile, List.of(), "", "");
            var root = new RootCertificateService().generate(rootRequest);
            UUID rootId = roots.create(rootRequest, root, "root-password".toCharArray(), () -> false);
            assertThrows(RootRepository.InvalidPasswordException.class, () -> roots.unlock(rootId, "wrong".toCharArray()));
            var issuer = roots.unlock(rootId, "root-password".toCharArray());
            for (var profile : IntermediateProfile.values()) {
                Instant maximum = IntermediateCertificateService.maximum(start, root.certificate());
                var request = request(rootId, profile, start, maximum);
                var material = new IntermediateCertificateService().generate(request, issuer);
                var cert = material.certificate();
                cert.verify(root.certificate().getPublicKey(), RootCertificateService.PROVIDER);
                assertEquals(0, cert.getBasicConstraints());
                assertEquals(root.certificate().getSubjectX500Principal(), cert.getIssuerX500Principal());
                assertEquals(switch (rootProfile) {
                    case RSA_4096 -> "1.2.840.113549.1.1.11";
                    case EC_512 -> "1.2.840.10045.4.3.3";
                    case ML_DSA_87 -> "2.16.840.1.101.3.4.3.19";
                }, cert.getSigAlgOID());
                assertTrue(cert.getKeyUsage()[5]); assertTrue(cert.getKeyUsage()[6]);
                if (profile == IntermediateProfile.RSA_2048) {
                    assertEquals(2048, ((java.security.interfaces.RSAPublicKey) cert.getPublicKey()).getModulus().bitLength());
                } else if (profile == IntermediateProfile.EC_384) {
                    assertEquals(384, ((java.security.interfaces.ECPublicKey) cert.getPublicKey()).getParams().getCurve().getField().getFieldSize());
                }
                if (profile == IntermediateProfile.ML_DSA_65) {
                    assertEquals("ML-DSA-65", cert.getPublicKey().getAlgorithm());
                    var info = org.bouncycastle.asn1.x509.SubjectPublicKeyInfo.getInstance(cert.getPublicKey().getEncoded());
                    assertEquals("2.16.840.1.101.3.4.3.18", info.getAlgorithm().getAlgorithm().getId());
                    assertNull(info.getAlgorithm().getParameters());
                }
                assertThrows(IllegalArgumentException.class, () -> new IntermediateCertificateService().generate(request(rootId, profile, start, maximum.plusSeconds(1)), issuer));
                assertThrows(IllegalArgumentException.class, () -> new IntermediateCertificateService().generate(request(rootId, profile, start.minusSeconds(61), maximum), issuer));
                assertThrows(java.util.concurrent.CancellationException.class, () -> repository.create(request, material, "secret".toCharArray(), () -> true));
                UUID id = repository.create(request, material, "secret".toCharArray(), () -> false);
                var entry = repository.list().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
                assertFalse(entry.damaged());
                var reopened = new IntermediateRepository(directory.resolve("data"));
                var unlocked = reopened.unlock(id, "secret".toCharArray());
                assertEquals(cert, unlocked.chain().get(0));
                io.github.frota.pkilocal.feature.website.WebsiteIssuerService.verifyKey(unlocked.privateKey(), cert);
                assertThrows(IntermediateRepository.InvalidPasswordException.class, () -> reopened.unlock(id, "wrong".toCharArray()));
                for (var format : List.of(IntermediateRepository.ExportFormat.PEM, IntermediateRepository.ExportFormat.DER)) {
                    var exported = directory.resolve("intermediate-" + format);
                    reopened.export(entry, format, exported, null, true);
                    try (var input = Files.newInputStream(exported)) {
                        assertEquals(cert, java.security.cert.CertificateFactory.getInstance("X.509", RootCertificateService.PROVIDER).generateCertificate(input));
                    }
                }
                Path output = directory.resolve("export.p12");
                repository.export(entry, IntermediateRepository.ExportFormat.PKCS12, output, "secret".toCharArray(), true);
                KeyStore store = KeyStore.getInstance("PKCS12", RootCertificateService.PROVIDER);
                try (var input = Files.newInputStream(output)) {
                    store.load(input, "secret".toCharArray());
                }
                assertEquals(2, store.getCertificateChain("intermediate").length);
                assertThrows(IntermediateRepository.InvalidPasswordException.class, () -> repository.export(entry, IntermediateRepository.ExportFormat.PKCS12, output, "wrong".toCharArray(), true));
                assertThrows(java.io.IOException.class, () -> roots.export(roots.list().get(0), RootRepository.ExportFormat.PEM, repository.directory().resolve("bad.pem"), null, false));
                repository.rename(id, "Renamed");
                assertEquals("Renamed", repository.list().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow().name());
                repository.delete(id);
            }
            roots.delete(rootId);
        }
    }

    @Test
    void issuerExpiryAndLeapYearLimit() throws Exception {
        Instant start = Instant.parse("2024-02-29T12:00:00Z");
        var root = new RootCertificateService().generate(new RootRequest("R", "R", "BR", "", "", start,
                Instant.parse("2030-01-01T00:00:00Z"), RootProfile.EC_512, List.of(), "", ""));
        assertEquals(root.certificate().getNotAfter().toInstant(), IntermediateCertificateService.maximum(start, root.certificate()));
    }

}
