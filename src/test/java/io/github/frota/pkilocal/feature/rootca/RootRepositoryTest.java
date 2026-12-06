package io.github.frota.pkilocal.feature.rootca;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.io.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.CancellationException;
import static org.junit.jupiter.api.Assertions.*;

class RootRepositoryTest {

    @TempDir
    Path directory;
    static RootRequest request;
    static RootCertificateService.Material material;
    private final char[] password = "uma senha de teste".toCharArray();

    @BeforeAll
    static void generateMaterial() throws Exception {
        request = RootCertificateServiceTest.request(RootProfile.EC_512);
        material = new RootCertificateService().generate(request);
    }

    @Test
    void persistsReopensRenamesExportsAndDeletes() throws Exception {
        var repository = new RootRepository(directory.resolve("data"));
        assertTrue(repository.list().isEmpty());
        UUID id = repository.create(request, material, password, () -> false);
        var reopened = new RootRepository(directory.resolve("data"));
        RootEntry entry = reopened.list().get(0);
        assertFalse(entry.damaged());
        assertEquals(request.name(), entry.name());
        assertEquals(material.certificate(), entry.certificate());
        RootCertificateServiceTest.assertNamedBrainpool(entry.certificate());
        byte[] p12 = Files.readAllBytes(repository.directory().resolve(id.toString()).resolve("identity.p12"));
        reopened.rename(id, "Novo nome de exibição");
        assertEquals("Novo nome de exibição", reopened.list().get(0).name());
        assertArrayEquals(p12, Files.readAllBytes(repository.directory().resolve(id.toString()).resolve("identity.p12")));
        for (var format : RootRepository.ExportFormat.values()) {
            Path target = directory.resolve("export-" + format);
            reopened.export(entry, format, target, password, false);
            assertTrue(Files.size(target) > 0);
            if (format == RootRepository.ExportFormat.PKCS12) {
                // Exercise the JDK reader as well as BC: BC also accepts explicit parameters.
                var jdkStore = KeyStore.getInstance("PKCS12", "SUN");
                try (var input = Files.newInputStream(target)) {
                    jdkStore.load(input, password);
                }
                assertTrue(jdkStore.isKeyEntry("root"));
                var jdkKey = (java.security.PrivateKey) jdkStore.getKey("root", password);
                assertArrayEquals(material.keys().getPrivate().getEncoded(), jdkKey.getEncoded());
                assertEquals(material.certificate(), jdkStore.getCertificate("root"));
                RootCertificateServiceTest.assertNamedBrainpool((X509Certificate) jdkStore.getCertificate("root"));
                var jdkSigner = java.security.Signature.getInstance("SHA512withECDSA", RootCertificateService.PROVIDER);
                jdkSigner.initSign(jdkKey);
                jdkSigner.update(new byte[] {
                        1, 2, 3
                });
                byte[] jdkSignature = jdkSigner.sign();
                jdkSigner.initVerify(jdkStore.getCertificate("root").getPublicKey());
                jdkSigner.update(new byte[] {
                        1, 2, 3
                });
                assertTrue(jdkSigner.verify(jdkSignature));
                var store = KeyStore.getInstance("PKCS12", RootCertificateService.PROVIDER);
                try (var input = Files.newInputStream(target)) {
                    store.load(input, password);
                }
                assertEquals(material.keys().getPrivate(), store.getKey("root", password));
                assertEquals(material.certificate(), store.getCertificate("root"));
                var certificate = (X509Certificate) store.getCertificate("root");
                RootCertificateServiceTest.assertNamedBrainpool(certificate);
                var signer = java.security.Signature.getInstance("SHA512withECDSA", RootCertificateService.PROVIDER);
                byte[] message = "PKCS12 round trip".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                signer.initSign((java.security.PrivateKey) store.getKey("root", password));
                signer.update(message);
                byte[] signature = signer.sign();
                signer.initVerify(certificate.getPublicKey());
                signer.update(message);
                assertTrue(signer.verify(signature));
            } else {
                try (var input = Files.newInputStream(target)) {
                    var certificate = (X509Certificate) CertificateFactory.getInstance("X.509", "SUN").generateCertificate(input);
                    assertEquals(material.certificate(), certificate);
                    RootCertificateServiceTest.assertNamedBrainpool(certificate);
                }
            }
        }
        reopened.delete(id);
        assertTrue(reopened.list().isEmpty());
    }

    @Test
    void mlDsaRootSurvivesReopenUnlockAndEveryExportFormat() throws Exception {
        var request = RootCertificateServiceTest.request(RootProfile.ML_DSA_87);
        var material = new RootCertificateService().generate(request);
        var repository = new RootRepository(directory.resolve("data"));
        UUID id = repository.create(request, material, password, () -> false);
        var reopened = new RootRepository(directory.resolve("data"));
        var entry = reopened.list().get(0);
        assertFalse(entry.damaged());
        assertEquals(material.certificate(), entry.certificate());
        assertThrows(RootRepository.InvalidPasswordException.class, () -> reopened.unlock(id, "wrong".toCharArray()));
        var issuer = reopened.unlock(id, password);
        io.github.frota.pkilocal.feature.website.WebsiteIssuerService.verifyKey(issuer.privateKey(), issuer.certificate());
        for (var format : RootRepository.ExportFormat.values()) {
            Path target = directory.resolve("ml-dsa-" + format);
            reopened.export(entry, format, target, password, false);
            if (format == RootRepository.ExportFormat.PKCS12) {
                var store = KeyStore.getInstance("PKCS12", RootCertificateService.PROVIDER);
                try (var input = Files.newInputStream(target)) {
                    store.load(input, password);
                }
                assertEquals(material.certificate(), store.getCertificate("root"));
                io.github.frota.pkilocal.feature.website.WebsiteIssuerService.verifyKey(
                        (java.security.PrivateKey) store.getKey("root", password), (X509Certificate) store.getCertificate("root"));
            } else {
                try (var input = Files.newInputStream(target)) {
                    var cert = (X509Certificate) CertificateFactory.getInstance("X.509", RootCertificateService.PROVIDER).generateCertificate(input);
                    assertEquals(material.certificate(), cert);
                    cert.verify(cert.getPublicKey(), RootCertificateService.PROVIDER);
                }
            }
        }
        var other = new RootCertificateService().generate(request);
        assertThrows(java.security.InvalidKeyException.class, () ->
                io.github.frota.pkilocal.feature.website.WebsiteIssuerService.verifyKey(other.keys().getPrivate(), material.certificate()));
        // A replaced private key must also fail the repository's challenge, even with the correct password.
        var store = KeyStore.getInstance("PKCS12", RootCertificateService.PROVIDER);
        store.load(null, password);
        store.setKeyEntry("root", other.keys().getPrivate(), password, new java.security.cert.Certificate[]{material.certificate()});
        try (var output = Files.newOutputStream(reopened.directory(id).resolve("identity.p12"))) {
            store.store(output, password);
        }
        assertThrows(RootRepository.InvalidPasswordException.class, () -> reopened.unlock(id, password));
    }

    @Test
    void rejectsWrongPasswordAndProtectsLiveCollectionAndExistingExports() throws Exception {
        var repository = new RootRepository(directory.resolve("data"));
        UUID id = repository.create(request, material, password, () -> false);
        RootEntry entry = repository.list().get(0);
        Path target = directory.resolve("export.p12");
        assertThrows(RootRepository.InvalidPasswordException.class,
                () -> repository.export(entry, RootRepository.ExportFormat.PKCS12, target, "wrong".toCharArray(), false));
        assertFalse(Files.exists(target));
        Files.writeString(target, "existing content");
        assertThrows(FileAlreadyExistsException.class, () -> repository.export(entry, RootRepository.ExportFormat.PEM, target, password, false));
        assertEquals("existing content", Files.readString(target));
        repository.export(entry, RootRepository.ExportFormat.PEM, target, password, true);
        assertTrue(Files.readString(target).contains("BEGIN CERTIFICATE"));
        Path liveFile = repository.directory().resolve(id.toString()).resolve("certificate.pem");
        assertThrows(IOException.class, () -> repository.export(entry, RootRepository.ExportFormat.PEM, liveFile, password, true));
        assertFalse(repository.list().get(0).damaged());
    }

    @Test
    void cancelledCreationAndWriteFailuresDoNotPublishPartialRecords() throws Exception {
        var repository = new RootRepository(directory.resolve("data"));
        assertThrows(CancellationException.class, () -> repository.create(request, material, password, () -> true));
        assertTrue(repository.list().isEmpty());
        try (var files = Files.list(repository.directory())) {
            assertEquals(0, files.count());
        }
        Path obstacle = directory.resolve("file-instead-of-directory");
        Files.writeString(obstacle, "blocked");
        var blocked = new RootRepository(obstacle);
        assertThrows(IOException.class, () -> blocked.create(request, material, password, () -> false));
        assertEquals("blocked", Files.readString(obstacle));
    }

    @Test
    void isolatesDamagedRecordsAndKeepsNamesOutOfPaths() throws Exception {
        var repository = new RootRepository(directory.resolve("data"));
        UUID healthy = repository.create(request, material, password, () -> false);
        UUID damaged = UUID.randomUUID();
        Path broken = repository.directory().resolve(damaged.toString());
        Files.createDirectory(broken);
        Files.writeString(broken.resolve("metadata.properties"), "version=999\n");
        assertEquals(2, repository.list().size());
        assertTrue(repository.list().stream().anyMatch(e -> e.id().equals(damaged) && e.damaged()));
        assertTrue(repository.list().stream().anyMatch(e -> e.id().equals(healthy) && !e.damaged()));
        repository.rename(healthy, "../../nome de exibição");
        assertTrue(Files.isDirectory(repository.directory().resolve(healthy.toString())));
        repository.delete(damaged);
        assertEquals(1, repository.list().size());
    }

}
