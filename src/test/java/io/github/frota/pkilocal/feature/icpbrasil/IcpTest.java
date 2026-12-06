package io.github.frota.pkilocal.feature.icpbrasil;

import io.github.frota.pkilocal.feature.rootca.*;
import io.github.frota.pkilocal.feature.intermediateca.*;
import io.github.frota.pkilocal.feature.website.WebsiteIssuerService;
import org.bouncycastle.asn1.*;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8DecryptorProviderBuilder;
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;

class IcpTest {

    @TempDir
    Path directory;
    static final char[] PASSWORD = "test-password".toCharArray();
    static final Instant START = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);
    static final LocalDate BIRTH = LocalDate.of(1990, 5, 12);

    static IcpRequest request(HolderType holder, CertificateType type, IcpProfile profile, WebsiteIssuerService.Reference issuer, Instant start, Instant end) {
        return request(holder, type, profile, issuer, start, end, null);
    }

    private static IcpRequest request(HolderType holder, CertificateType type, IcpProfile profile, WebsiteIssuerService.Reference issuer,
                                      Instant start, Instant end, String socialName) {
        return new IcpRequest("Identity", holder, type, "Test Holder", socialName, holder == HolderType.CPF ? "52998224725" : "12.ABC.345/01DE-35",
            BIRTH, "Responsible Person", "52998224725", BIRTH, "test@example.com", start, end, profile, issuer, "", "", List.of(), "", "");
    }

    static RootRequest rootRequest(RootProfile profile, Instant start, Instant end) {
        return new RootRequest("Root", "Local Root", "BR", "Test", "", start, end, profile, List.of(), "", "");
    }

    @Test
    void documentsNormalizeAndRejectInvalidInput() {
        assertEquals("52998224725", BrazilianDocument.normalize("529.982.247-25", HolderType.CPF));
        assertEquals("04252011000110", BrazilianDocument.normalize("04.252.011/0001-10", HolderType.CNPJ));
        assertEquals("12ABC34501DE35", BrazilianDocument.normalize("12.abc.345/01de-35", HolderType.CNPJ));
        for (String value : List.of("00000000000", "11111111111", "52998224724", "x52998224725", "5299822472"))
            assertThrows(IllegalArgumentException.class, () -> BrazilianDocument.normalize(value, HolderType.CPF));
        for (String value : List.of("00000000000000", "12ABC34501DE36", "12ABC34501DE3A", "12ABC34501DÉ35", "12ABC34501DE35!"))
            assertThrows(IllegalArgumentException.class, () -> BrazilianDocument.normalize(value, HolderType.CNPJ));
    }

    @Test
    void everyTypeKeyAndIssuerCombinationHasExpectedX509AndCanReopenPkcs12() throws Exception {
        var roots = new RootRepository(directory.resolve("data"));
        var intermediates = new IntermediateRepository(directory.resolve("data"));
        var issuers = new WebsiteIssuerService(roots, intermediates);
        var service = new IcpCertificateService();
        for (RootProfile rootProfile : RootProfile.values()) {
            var rootRequest = rootRequest(rootProfile, START.minusSeconds(60), START.atOffset(ZoneOffset.UTC).plusYears(15).toInstant());
            UUID root = roots.create(rootRequest, new RootCertificateService().generate(rootRequest), PASSWORD, () -> false);
            var references = new ArrayList<WebsiteIssuerService.Reference>();
            references.add(new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, root));
            for (IntermediateProfile profile : IntermediateProfile.values()) {
                var intermediate = new IntermediateRequest("Intermediate", "Local Intermediate", "BR", "Test", "", START,
                    START.atOffset(ZoneOffset.UTC).plusYears(8).toInstant(), profile, List.of(), "", "", root);
                UUID id = intermediates.create(intermediate, new IntermediateCertificateService().generate(intermediate, roots.unlock(root, PASSWORD)),
                    PASSWORD, () -> false);
                references.add(new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.INTERMEDIATE, id));
            }
            for (var reference : references) {
                var issuer = issuers.unlock(reference, PASSWORD);
                for (HolderType holder : HolderType.values())
                    for (CertificateType type : holder.types())
                        for (IcpProfile key : IcpProfile.values()) {
                            var end = IcpCertificateService.maximum(START, type, issuer.chain());
                            var request = request(holder, type, key, reference, START, end);
                            var material = service.generate(request, issuer);
                            verifyCertificate(request, material.certificate(), issuer.certificate());
                            var repository = new IcpRepository(directory.resolve("data"), holder);
                            UUID id = repository.create(request, material, PASSWORD, () -> false);
                            var reopened =
                                new IcpRepository(directory.resolve("data"), holder).list().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
                            assertFalse(reopened.damaged());
                            assertEquals(type, reopened.type());
                            assertEquals(material.certificate(), reopened.certificate());
                            assertTrue(repository.directory().endsWith(holder.directory()));
                            Path output = directory.resolve("identity.p12");
                            repository.export(reopened, IcpRepository.ExportFormat.PKCS12, output, PASSWORD, true);
                            var store = KeyStore.getInstance("PKCS12", IcpCertificateService.PROVIDER);
                            try (var input = Files.newInputStream(output)) {
                                store.load(input, PASSWORD);
                            }
                            assertEquals(issuer.chain().size() + 1, store.getCertificateChain("icp").length);
                            WebsiteIssuerService.verifyKey((PrivateKey) store.getKey("icp", PASSWORD), reopened.certificate());
                            repository.rename(id, "Renamed");
                            assertEquals("Renamed", repository.list().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow().name());
                            repository.delete(id);
                        }
            }
        }
    }

    private void verifyCertificate(IcpRequest request, X509Certificate certificate, X509Certificate issuer) throws Exception {
        certificate.verify(issuer.getPublicKey(), IcpCertificateService.PROVIDER);
        assertEquals(request.notAfter(), certificate.getNotAfter().toInstant());
        assertEquals(-1, certificate.getBasicConstraints());
        assertTrue(certificate.getCriticalExtensionOIDs().containsAll(Set.of(Extension.basicConstraints.getId(), Extension.keyUsage.getId())));
        assertEquals(switch (issuer.getPublicKey().getAlgorithm()) {
            case "RSA" -> "1.2.840.113549.1.1.11";
            case "EC", "ECDSA" -> "1.2.840.10045.4.3.2";
            case "ML-DSA-65" -> "2.16.840.1.101.3.4.3.18";
            case "ML-DSA-87" -> "2.16.840.1.101.3.4.3.19";
            default -> throw new AssertionError("Unexpected issuer key");
        }, certificate.getSigAlgOID());
        if (request.profile() == IcpProfile.RSA_2048) {
            assertEquals(2048, ((RSAPublicKey) certificate.getPublicKey()).getModulus().bitLength());
        } else {
            assertEquals("1.3.36.3.3.2.8.1.1.7",
                SubjectPublicKeyInfo.getInstance(certificate.getPublicKey().getEncoded()).getAlgorithm().getParameters().toString());
        }
        var policy = CertificatePolicies.getInstance(extension(certificate, Extension.certificatePolicies)).getPolicyInformation()[0];
        assertEquals(request.type().defaultPolicy(), policy.getPolicyIdentifier().getId());
        assertNull(policy.getPolicyQualifiers());
        assertNull(certificate.getExtensionValue(Extension.cRLDistributionPoints.getId()));
        assertNull(certificate.getExtensionValue(Extension.authorityInfoAccess.getId()));
        var subject = X500Name.getInstance(certificate.getSubjectX500Principal().getEncoded());
        var san = otherNames(certificate);
        if (request.type().seal()) {
            assertEquals(request.document(), subject.getRDNs(BCStyle.SERIALNUMBER)[0].getFirst().getValue().toString());
            assertEquals(request.holderName(), subject.getRDNs(BCStyle.CN)[0].getFirst().getValue().toString());
            assertEquals(Set.of("3"), san.keySet());
            assertEquals(request.document(), san.get("3"));
            assertEquals(List.of("1.3.6.1.5.5.7.3.2"), certificate.getExtendedKeyUsage());
            assertFalse(certificate.getKeyUsage()[1]);
            assertFalse(certificate.getKeyUsage()[2]);
            assertEquals("", request.responsibleName());
            assertNull(request.responsibleBirthDate());
            assertEquals("", request.email());
        } else {
            assertTrue(certificate.getKeyUsage()[1]);
            assertEquals(request.profile() == IcpProfile.RSA_2048, certificate.getKeyUsage()[2]);
            assertEquals(List.of("1.3.6.1.5.5.7.3.2", "1.3.6.1.5.5.7.3.4"), certificate.getExtendedKeyUsage());
            String personal = san.get(request.holder() == HolderType.CPF ? "1" : "4");
            assertEquals(55, personal.length());
            assertEquals("1205199052998224725", personal.substring(0, 19));
            assertEquals("0".repeat(26), personal.substring(19, 45));
            assertEquals(" ".repeat(10), personal.substring(45));
            if (request.holder() == HolderType.CPF) {
                assertEquals(41, san.get("5").length());
                assertEquals(12, san.get("6").length());
            } else {
                assertEquals(request.document(), san.get("3"));
                assertEquals(request.responsibleName(), san.get("2"));
            }
        }
        assertTrue(certificate.getKeyUsage()[0]);
        assertFalse(certificate.getKeyUsage()[5]);
    }

    static byte[] extension(X509Certificate certificate, ASN1ObjectIdentifier oid) {
        return ASN1OctetString.getInstance(certificate.getExtensionValue(oid.getId())).getOctets();
    }

    static Map<String, String> otherNames(X509Certificate certificate) {
        Map<String, String> result = new HashMap<>();
        for (var name : GeneralNames.getInstance(extension(certificate, Extension.subjectAlternativeName)).getNames()) {
            if (name.getTagNo() != GeneralName.otherName)
                continue;
            var other = OtherName.getInstance(name.getName());
            String id = other.getTypeID().getId();
            result.put(id.substring(id.lastIndexOf('.') + 1), new String(ASN1OctetString.getInstance(other.getValue()).getOctets(),
                java.nio.charset.StandardCharsets.UTF_8));
        }
        return result;
    }

    @Test
    void socialNameIsOptionalAndSurvivesPkcs12ExportForCpf() throws Exception {
        var root = new RootCertificateService().generate(rootRequest(RootProfile.EC_512, START, START.plusSeconds(3600)));
        var issuer = new WebsiteIssuerService.Material(root.keys().getPrivate(), List.of(root.certificate()));
        var reference = new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, UUID.randomUUID());
        var service = new IcpCertificateService();
        var repository = new IcpRepository(directory.resolve("data"), HolderType.CPF);
        for (var type : HolderType.CPF.types()) {
            var request = request(HolderType.CPF, type, IcpProfile.EC_256, reference, START, START.plusSeconds(60), "  Ágata Conceição  ");
            assertEquals("Ágata Conceição", request.socialName());
            var material = service.generate(request, issuer);
            var subject = X500Name.getInstance(material.certificate().getSubjectX500Principal().getEncoded());
            assertEquals("Test Holder:52998224725", subject.getRDNs(BCStyle.CN)[0].getFirst().getValue().toString());
            assertEquals(List.of("Ágata Conceição"), socialNames(material.certificate()));

            UUID id = repository.create(request, material, PASSWORD, () -> false);
            var reopened = repository.list().stream().filter(entry -> entry.id().equals(id)).findFirst().orElseThrow();
            Path output = directory.resolve(type.name() + ".p12");
            repository.export(reopened, IcpRepository.ExportFormat.PKCS12, output, PASSWORD, false);
            var store = KeyStore.getInstance("PKCS12", IcpCertificateService.PROVIDER);
            try (var input = Files.newInputStream(output)) {
                store.load(input, PASSWORD);
            }
            assertEquals(List.of("Ágata Conceição"), socialNames((X509Certificate) store.getCertificate("icp")));
        }

        var blank = request(HolderType.CPF, CertificateType.A1, IcpProfile.EC_256, reference, START, START.plusSeconds(60), " \t ");
        assertEquals("", blank.socialName());
        assertTrue(socialNames(service.generate(blank, issuer).certificate()).isEmpty());
        var company = request(HolderType.CNPJ, CertificateType.A1, IcpProfile.EC_256, reference, START, START.plusSeconds(60), "Ágata");
        assertEquals("", company.socialName());
        assertTrue(socialNames(service.generate(company, issuer).certificate()).isEmpty());
        for (String invalid : List.of("a".repeat(256), "Nome\u0000Social")) {
            var error = assertThrows(IllegalArgumentException.class, () ->
                request(HolderType.CPF, CertificateType.A1, IcpProfile.EC_256, reference, START, START.plusSeconds(60), invalid));
            assertEquals("icp.validation.socialName", error.getMessage());
        }
    }

    private static List<String> socialNames(X509Certificate certificate) {
        var names = GeneralNames.getInstance(extension(certificate, Extension.subjectAlternativeName));
        return Arrays.stream(names.getNames())
            .filter(name -> name.getTagNo() == GeneralName.otherName)
            .map(name -> OtherName.getInstance(name.getName()))
            .filter(other -> "2.16.76.1.4.3".equals(other.getTypeID().getId()))
            .map(other -> new String(ASN1OctetString.getInstance(other.getValue()).getOctets(), java.nio.charset.StandardCharsets.UTF_8))
            .toList();
    }

    @Test
    void validityCancellationExportAndDamage() throws Exception {
        var roots = new RootRepository(directory.resolve("data"));
        var rootRequest = rootRequest(RootProfile.EC_512, START, START.atOffset(ZoneOffset.UTC).plusMonths(6).toInstant());
        UUID root = roots.create(rootRequest, new RootCertificateService().generate(rootRequest), PASSWORD, () -> false);
        var issuers = new WebsiteIssuerService(roots, new IntermediateRepository(directory.resolve("data")));
        var reference = new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, root);
        var issuer = issuers.unlock(reference, PASSWORD);
        assertThrows(RootRepository.InvalidPasswordException.class, () -> issuers.unlock(reference, "wrong".toCharArray()));
        var request = request(HolderType.CNPJ, CertificateType.SE_S, IcpProfile.EC_256, reference, START, rootRequest.notAfter());
        var service = new IcpCertificateService();
        var material = service.generate(request, issuer);
        assertThrows(IllegalArgumentException.class, () -> service.generate(request(HolderType.CNPJ, CertificateType.SE_S, IcpProfile.EC_256, reference,
            START, rootRequest.notAfter().plusSeconds(1)), issuer));
        assertThrows(IllegalArgumentException.class, () -> service.generate(request(HolderType.CNPJ, CertificateType.SE_S, IcpProfile.EC_256, reference,
            START.minusSeconds(1), rootRequest.notAfter()), issuer));
        var repo = new IcpRepository(directory.resolve("data"), HolderType.CNPJ);
        assertThrows(CancellationException.class, () -> repo.create(request, material, PASSWORD, () -> true));
        assertTrue(repo.list().isEmpty());
        try (var files = Files.list(repo.directory())) {
            assertEquals(0, files.count());
        }
        UUID id = repo.create(request, material, PASSWORD, () -> false);
        var entry = repo.list().get(0);
        // The saved chain must remain usable after removing the issuer's local identity.
        roots.delete(root);
        for (var format : IcpRepository.ExportFormat.values()) {
            Path target = directory.resolve(format.name());
            repo.export(entry, format, target, PASSWORD, true);
            assertTrue(Files.size(target) > 0);
            if (format == IcpRepository.ExportFormat.PEM || format == IcpRepository.ExportFormat.DER
                || format == IcpRepository.ExportFormat.CHAIN || format == IcpRepository.ExportFormat.FULLCHAIN) {
                try (var input = Files.newInputStream(target)) {
                    var exported = java.security.cert.CertificateFactory.getInstance("X.509").generateCertificates(input);
                    assertEquals(1, exported.size());
                    assertEquals(format == IcpRepository.ExportFormat.CHAIN ? issuer.certificate() : material.certificate(), exported.iterator().next());
                }
            }
            assertThrows(FileAlreadyExistsException.class, () -> repo.export(entry, format, target, PASSWORD, false));
        }
        Path key = directory.resolve("encrypted.pem");
        repo.export(entry, IcpRepository.ExportFormat.PRIVATE_KEY, key, PASSWORD, PASSWORD, false);
        try (var parser = new PEMParser(Files.newBufferedReader(key))) {
            var encrypted = (PKCS8EncryptedPrivateKeyInfo) parser.readObject();
            var decryptor = new JceOpenSSLPKCS8DecryptorProviderBuilder().setProvider(IcpCertificateService.PROVIDER).build(PASSWORD);
            assertArrayEquals(material.keys().getPrivate().getEncoded(), encrypted.decryptPrivateKeyInfo(decryptor).getEncoded());
        }
        assertThrows(IcpRepository.InvalidPasswordException.class, () -> repo.export(entry, IcpRepository.ExportFormat.PKCS12, directory.resolve("bad.p12"),
            "wrong".toCharArray(), false));
        assertThrows(java.io.IOException.class, () -> repo.export(entry, IcpRepository.ExportFormat.PEM, repo.directory().resolve("overwrite.pem"), PASSWORD,
            false));
        UUID intact = repo.create(request, material, PASSWORD, () -> false);
        Files.writeString(repo.directory().resolve(id.toString()).resolve("certificate.pem"), "damaged");
        assertEquals(1, repo.list().stream().filter(IcpEntry::damaged).count());
        assertEquals(1, repo.list().stream().filter(e -> !e.damaged()).count());
        repo.delete(id);
        repo.delete(intact);
        assertTrue(repo.list().isEmpty());
    }

    @Test
    void typeLimitsLeapDayAndInvalidRequests() {
        var reference = new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, UUID.randomUUID());
        Instant leap = Instant.parse("2024-02-29T12:00:00Z");
        for (CertificateType type : CertificateType.values()) {
            Instant end = leap.atOffset(ZoneOffset.UTC).plusYears(type.maximumYears()).toInstant();
            assertEquals(end, IcpCertificateService.maximum(leap, type, List.of()));
            assertDoesNotThrow(() -> request(HolderType.CNPJ, type, IcpProfile.RSA_2048, reference, leap, end));
            assertThrows(IllegalArgumentException.class, () -> request(HolderType.CNPJ, type, IcpProfile.RSA_2048, reference, leap, end.plusSeconds(1)));
        }
        assertThrows(IllegalArgumentException.class, () -> request(HolderType.CPF, CertificateType.SE_S, IcpProfile.RSA_2048, reference, START,
            START.plusSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new IcpRequest("test", HolderType.CPF, CertificateType.A1, "Name", "52998224725",
            LocalDate.now().plusDays(1), "", "", null, "", START, START.plusSeconds(60), IcpProfile.EC_256, reference, "", "", List.of(), "", ""));
    }

    @Test
    void customPoliciesAndOptionalIssuerUrlsAreEncoded() throws Exception {
        var root = new RootCertificateService().generate(rootRequest(RootProfile.EC_512, START, START.atOffset(ZoneOffset.UTC).plusYears(5).toInstant()));
        var reference = new WebsiteIssuerService.Reference(WebsiteIssuerService.Type.ROOT, UUID.randomUUID());
        var request = new IcpRequest("test", HolderType.CNPJ, CertificateType.SE_H, "Company", "12ABC34501DE35", null,
            "ignored", "ignored", null, "", START, START.plusSeconds(60), IcpProfile.EC_256, reference,
            "2.16.76.1.2.202.1234", "https://local.test/cps", List.of("https://local.test/a.crl", "https://local.test/b.crl"), "https://local.test/ca.pem",
            "https://local.test/ocsp");
        var certificate = new IcpCertificateService().generate(request, new WebsiteIssuerService.Material(root.keys().getPrivate(),
            List.of(root.certificate()))).certificate();
        assertEquals(2, CRLDistPoint.getInstance(extension(certificate, Extension.cRLDistributionPoints)).getDistributionPoints().length);
        assertEquals(2, AuthorityInformationAccess.getInstance(extension(certificate, Extension.authorityInfoAccess)).getAccessDescriptions().length);
        var policy = CertificatePolicies.getInstance(extension(certificate, Extension.certificatePolicies)).getPolicyInformation()[0];
        assertEquals(request.policyOid(), policy.getPolicyIdentifier().getId());
        assertTrue(policy.getPolicyQualifiers().toString().contains("https://local.test/cps"));
    }

}
