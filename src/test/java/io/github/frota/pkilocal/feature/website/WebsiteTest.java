package io.github.frota.pkilocal.feature.website;

import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.feature.intermediateca.*;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.*;
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.security.interfaces.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CancellationException;
import static org.junit.jupiter.api.Assertions.*;

class WebsiteTest {

    @TempDir
    Path directory;
    private static final char[] PASSWORD = "test-password".toCharArray();
    private static final Instant START = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);

    private WebsiteRequest request(WebsiteIssuerService.Reference issuer, WebsiteProfile profile, Instant start, Instant end) {
        return new WebsiteRequest("Website", "Example.COM", List.of("example.com", "*.example.com", "localhost"),
                List.of("127.0.0.1", "::1"), start, end, profile, issuer);
    }
    private RootRequest rootRequest(RootProfile profile, Instant start, Instant end) {
        return new RootRequest("Root", "Root CN", "BR", "Test", "", start, end, profile, List.of(), "", "");
    }
    private UUID createRoot(RootRepository repository, RootProfile profile) throws Exception {
        var request = rootRequest(profile, START.minusSeconds(60), START.atOffset(ZoneOffset.UTC).plusYears(20).toInstant());
        return repository.create(request, new RootCertificateService().generate(request), PASSWORD, () -> false);
    }

    @Test
    void includesExplicitCrlDistributionPointsInWebsiteCertificate() throws Exception {
        var roots = new RootRepository(directory);
        UUID root = createRoot(roots, RootProfile.EC_512);
        var issuers = new WebsiteIssuerService(roots, new IntermediateRepository(directory));
        var reference = new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, root);
        var original = request(reference, WebsiteProfile.EC_256, START, START.plusSeconds(86400));
        var urls = List.of("http://example.com/example.crl", "https://backup.example/website.crl");
        var request = new WebsiteRequest(original.name(), original.commonName(), original.dnsNames(), original.ipAddresses(),
                original.notBefore(), original.notAfter(), original.profile(), original.issuer(), urls);
        var certificate = new WebsiteCertificateService().generate(request, issuers.unlock(reference, PASSWORD)).certificate();
        var extension = certificate.getExtensionValue(Extension.cRLDistributionPoints.getId());
        var points = org.bouncycastle.asn1.x509.CRLDistPoint.getInstance(
                org.bouncycastle.asn1.ASN1OctetString.getInstance(extension).getOctets()).getDistributionPoints();
        assertEquals(urls.size(), points.length);
        for (int i = 0; i < points.length; i++) {
            var names = org.bouncycastle.asn1.x509.GeneralNames.getInstance(points[i].getDistributionPoint().getName()).getNames();
            assertEquals(org.bouncycastle.asn1.x509.GeneralName.uniformResourceIdentifier, names[0].getTagNo());
            assertEquals(urls.get(i), names[0].getName().toString());
        }
        assertFalse(certificate.getCriticalExtensionOIDs().contains(Extension.cRLDistributionPoints.getId()));
    }

    @Test
    void allIssuerAndSubjectCombinationsAndExports() throws Exception {
        var roots = new RootRepository(directory.resolve("data"));
        var intermediates = new IntermediateRepository(directory.resolve("data"));
        var repository = new WebsiteRepository(directory.resolve("data"));
        var issuers = new WebsiteIssuerService(roots, intermediates);
        var certificates = new WebsiteCertificateService();
        assertTrue(issuers.list().isEmpty());
        for (var rootProfile : RootProfile.values()) {
            UUID rootId = createRoot(roots, rootProfile);
            List<WebsiteIssuerService.Reference> references = new ArrayList<>();
            references.add(new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, rootId));
            for (var profile : IntermediateProfile.values()) {
                var request = new IntermediateRequest("Intermediate", "Intermediate CN", "BR", "Test", "", START,
                        START.atOffset(ZoneOffset.UTC).plusYears(8).toInstant(), profile, List.of(), "", "", rootId);
                var material = new IntermediateCertificateService().generate(request, roots.unlock(rootId, PASSWORD));
                UUID id = intermediates.create(request, material, PASSWORD, () -> false);
                references.add(new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.INTERMEDIATE, id));
                assertThrows(IntermediateRepository.InvalidPasswordException.class, () -> intermediates.unlock(id, "wrong".toCharArray()));
            }
            assertEquals(1 + IntermediateProfile.values().length, issuers.list().size());
            for (var reference : references) {
                var issuer = issuers.unlock(reference, PASSWORD);
                int chainSize = reference.type() == WebsiteIssuerService.Type.ROOT ? 2 : 3;
                for (var profile : WebsiteProfile.values()) {
                    var request = request(reference, profile, START, WebsiteCertificateService.maximum(START, issuer.chain()));
                    var material = certificates.generate(request, issuer);
                    var certificate = material.certificate();
                    certificate.verify(issuer.certificate().getPublicKey(), WebsiteCertificateService.PROVIDER);
                    assertEquals(-1, certificate.getBasicConstraints());
                    assertTrue(certificate.getCriticalExtensionOIDs().containsAll(Set.of(Extension.basicConstraints.getId(), Extension.keyUsage.getId())));
                    assertEquals(List.of("1.3.6.1.5.5.7.3.1"), certificate.getExtendedKeyUsage());
                    assertEquals(switch (issuer.certificate().getPublicKey().getAlgorithm()) {
                        case "RSA" -> "1.2.840.113549.1.1.11";
                        case "EC", "ECDSA" -> "1.2.840.10045.4.3.2";
                        case "ML-DSA-65" -> "2.16.840.1.101.3.4.3.18";
                        case "ML-DSA-87" -> "2.16.840.1.101.3.4.3.19";
                        default -> throw new AssertionError("Unexpected issuer key");
                    }, certificate.getSigAlgOID());
                    assertTrue(certificate.getKeyUsage()[0]);
                    assertEquals(profile == WebsiteProfile.RSA_2048, certificate.getKeyUsage()[2]);
                    assertFalse(certificate.getKeyUsage()[5]);
                    if (profile == WebsiteProfile.EC_256) {
                        assertEquals(256, ((ECPublicKey) certificate.getPublicKey()).getParams().getCurve().getField().getFieldSize());
                        assertEquals("1.2.840.10045.3.1.7", org.bouncycastle.asn1.x509.SubjectPublicKeyInfo.getInstance(certificate.getPublicKey().getEncoded()).getAlgorithm().getParameters().toString());
                    } else {
                        assertEquals(2048, ((RSAPublicKey) certificate.getPublicKey()).getModulus().bitLength());
                    }
                    assertEquals(5, certificate.getSubjectAlternativeNames().size());
                    assertTrue(certificate.getSubjectAlternativeNames().contains(List.of(2, "example.com")));
                    assertNull(certificate.getExtensionValue(Extension.cRLDistributionPoints.getId()));
                    assertNull(certificate.getExtensionValue(Extension.authorityInfoAccess.getId()));
                    assertNull(certificate.getExtensionValue(Extension.certificatePolicies.getId()));
                    assertNull(certificate.getExtensionValue("1.3.6.1.4.1.11129.2.4.2"));
                    assertThrows(CancellationException.class, () -> repository.create(request, material, PASSWORD, () -> true));
                    UUID id = repository.create(request, material, PASSWORD, () -> false);
                    var entry = repository.list().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
                    assertFalse(entry.damaged());
                    verifyExports(repository, entry, material, chainSize);
                    repository.rename(id, "Renamed");
                    assertEquals("Renamed", repository.list().get(0).name());
                    repository.delete(id);
                }
            }
            for (var reference : references) if (reference.type() == WebsiteIssuerService.Type.INTERMEDIATE) intermediates.delete(reference.id());
            roots.delete(rootId);
        }
        try (var files = Files.list(repository.directory())) {
            assertEquals(0, files.count());
        }
    }

    private void verifyExports(WebsiteRepository repository, WebsiteEntry entry, WebsiteCertificateService.Material material, int chainSize) throws Exception {
        Path output = directory.resolve("export.pem");
        for (var format : WebsiteRepository.ExportFormat.values()) {
            repository.export(entry, format, output, PASSWORD, true);
            if (format == WebsiteRepository.ExportFormat.PRIVATE_KEY) {
                try (var parser = new PEMParser(Files.newBufferedReader(output))) {
                    assertArrayEquals(material.keys().getPrivate().getEncoded(), ((PrivateKeyInfo) parser.readObject()).getEncoded());
                }
            } else if (format == WebsiteRepository.ExportFormat.PKCS12) {
                var store = KeyStore.getInstance("PKCS12", WebsiteCertificateService.PROVIDER);
                try (var input = Files.newInputStream(output)) {
                    store.load(input, PASSWORD);
                }
                assertEquals(chainSize, store.getCertificateChain("website").length);
                assertEquals(entry.certificate(), store.getCertificate("website"));
                WebsiteIssuerService.verifyKey((PrivateKey) store.getKey("website", PASSWORD), entry.certificate());
            } else {
                try (var input = Files.newInputStream(output)) {
                    var chain = CertificateFactory.getInstance("X.509").generateCertificates(input);
                    assertEquals(format == WebsiteRepository.ExportFormat.CHAIN || format == WebsiteRepository.ExportFormat.FULLCHAIN ? chainSize - 1 : 1, chain.size());
                    assertEquals(format == WebsiteRepository.ExportFormat.CHAIN ? material.issuers().get(0) : material.certificate(), chain.iterator().next());
                }
            }
        }
        repository.export(entry, WebsiteRepository.ExportFormat.PRIVATE_KEY, output, PASSWORD, "export-password".toCharArray(), true);
        try (var parser = new PEMParser(Files.newBufferedReader(output))) {
            var encrypted = (PKCS8EncryptedPrivateKeyInfo) parser.readObject();
            var decryptor = new JceOpenSSLPKCS8DecryptorProviderBuilder().setProvider(WebsiteCertificateService.PROVIDER).build("export-password".toCharArray());
            assertArrayEquals(material.keys().getPrivate().getEncoded(), encrypted.decryptPrivateKeyInfo(decryptor).getEncoded());
            assertThrows(Exception.class, () -> encrypted.decryptPrivateKeyInfo(new JceOpenSSLPKCS8DecryptorProviderBuilder().setProvider(WebsiteCertificateService.PROVIDER).build("wrong".toCharArray())));
        }
        assertThrows(WebsiteRepository.InvalidPasswordException.class, () -> repository.export(entry, WebsiteRepository.ExportFormat.PRIVATE_KEY, output, "wrong".toCharArray(), true));
        assertThrows(WebsiteRepository.InvalidPasswordException.class, () -> repository.export(entry, WebsiteRepository.ExportFormat.PKCS12, output, "wrong".toCharArray(), true));
        byte[] previous = Files.readAllBytes(output);
        assertThrows(FileAlreadyExistsException.class, () -> repository.export(entry, WebsiteRepository.ExportFormat.PEM, output, null, false));
        assertArrayEquals(previous, Files.readAllBytes(output));
        assertThrows(IOException.class, () -> repository.export(entry, WebsiteRepository.ExportFormat.PEM, repository.directory().resolve("invalid.pem"), null, false));
    }

    @Test
    void validityBoundariesAndInvalidIssuers() throws Exception {
        var roots = new RootRepository(directory.resolve("data"));
        UUID id = createRoot(roots, RootProfile.EC_512);
        var reference = new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, id);
        var issuers = new WebsiteIssuerService(roots, new IntermediateRepository(directory.resolve("data")));
        var issuer = issuers.unlock(reference, PASSWORD);
        var service = new WebsiteCertificateService();
        Instant maximum = WebsiteCertificateService.maximum(START, issuer.chain());
        assertEquals(START.atOffset(ZoneOffset.UTC).plusYears(5).toInstant(), maximum);
        assertThrows(IllegalArgumentException.class, () -> service.generate(request(reference, WebsiteProfile.EC_256, START, maximum.plusSeconds(1)), issuer));
        assertThrows(IllegalArgumentException.class, () -> service.generate(request(reference, WebsiteProfile.EC_256, START.minusSeconds(61), maximum), issuer));
        var shortRoot = new RootCertificateService().generate(rootRequest(RootProfile.EC_512, START.minusSeconds(60), START.plusSeconds(600)));
        assertEquals(shortRoot.certificate().getNotAfter().toInstant(), WebsiteCertificateService.maximum(START, List.of(shortRoot.certificate())));
        var shortIssuer = new WebsiteIssuerService.Material(shortRoot.keys().getPrivate(), List.of(shortRoot.certificate()));
        service.generate(request(reference, WebsiteProfile.EC_256, START, START.plusSeconds(600)), shortIssuer);
        assertThrows(IllegalArgumentException.class, () -> service.generate(request(reference, WebsiteProfile.EC_256, START, START.plusSeconds(601)), shortIssuer));
        Instant leapDay = Instant.parse("2024-02-29T12:00:00Z");
        assertEquals(Instant.parse("2029-02-28T12:00:00Z"), WebsiteCertificateService.maximum(leapDay, issuer.chain()));
        var expired = new RootCertificateService().generate(rootRequest(RootProfile.EC_512, START.minusSeconds(600), START.minusSeconds(60)));
        assertThrows(CertificateExpiredException.class, () -> service.generate(request(reference, WebsiteProfile.EC_256, START, maximum), new WebsiteIssuerService.Material(expired.keys().getPrivate(), List.of(expired.certificate()))));
        var future = new RootCertificateService().generate(rootRequest(RootProfile.EC_512, START.plusSeconds(600), maximum));
        assertThrows(CertificateNotYetValidException.class, () -> WebsiteIssuerService.validateChain(List.of(future.certificate()), true));
        assertThrows(GeneralSecurityException.class, () -> service.generate(request(reference, WebsiteProfile.EC_256, START, maximum), new WebsiteIssuerService.Material(shortRoot.keys().getPrivate(), issuer.chain())));
        var leaf = service.generate(request(reference, WebsiteProfile.EC_256, START, maximum), issuer);
        assertThrows(IllegalArgumentException.class, () -> WebsiteIssuerService.validateChain(List.of(leaf.certificate()), true));
    }

    @Test
    void savedChainSurvivesDeletedIssuersAndDamagedRecordsAreIsolated() throws Exception {
        var roots = new RootRepository(directory.resolve("data"));
        var intermediates = new IntermediateRepository(directory.resolve("data"));
        var issuers = new WebsiteIssuerService(roots, intermediates);
        var repository = new WebsiteRepository(directory.resolve("data"));
        UUID rootId = createRoot(roots, RootProfile.EC_512);
        var ir = new IntermediateRequest("Intermediate", "Intermediate", "BR", "", "", START, START.atOffset(ZoneOffset.UTC).plusYears(8).toInstant(), IntermediateProfile.EC_384, List.of(), "", "", rootId);
        UUID intermediateId = intermediates.create(ir, new IntermediateCertificateService().generate(ir, roots.unlock(rootId, PASSWORD)), PASSWORD, () -> false);
        var reference = new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.INTERMEDIATE, intermediateId);
        var issuer = issuers.unlock(reference, PASSWORD);
        var request = request(reference, WebsiteProfile.EC_256, START, WebsiteCertificateService.maximum(START, issuer.chain()));
        var material = new WebsiteCertificateService().generate(request, issuer);
        UUID id = repository.create(request, material, PASSWORD, () -> false);
        intermediates.delete(intermediateId); roots.delete(rootId);
        assertTrue(issuers.list().isEmpty());
        var entry = repository.list().get(0);
        verifyExports(repository, entry, material, 3);
        Path broken = repository.directory().resolve(UUID.randomUUID().toString()); Files.createDirectory(broken);
        assertEquals(2, repository.list().size());
        assertEquals(1, repository.list().stream().filter(WebsiteEntry::damaged).count());
        Files.writeString(repository.directory().resolve(id.toString()).resolve("issuers.pem"), "broken");
        assertTrue(repository.list().stream().allMatch(WebsiteEntry::damaged));
        repository.delete(id);
    }

}
