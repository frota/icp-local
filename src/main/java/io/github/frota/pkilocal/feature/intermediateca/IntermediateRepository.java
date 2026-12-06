package io.github.frota.pkilocal.feature.intermediateca;

import io.github.frota.pkilocal.crypto.SignatureAlgorithms;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

public final class IntermediateRepository {

    private final Path roots;

    public IntermediateRepository(Path dataDirectory) {
        roots = dataDirectory.toAbsolutePath().normalize().resolve("intermediates");
    }

    public Path directory() {
        return roots;
    }

    public record Issuer(java.security.PrivateKey privateKey, List<X509Certificate> chain) {
        public Issuer {
            chain = List.copyOf(chain);
        }
    }

    /** Public chain can be inspected without unlocking the issuer's private key. */
    public List<X509Certificate> issuerChain(UUID id) throws Exception {
        var entry = list().stream().filter(e -> e.id().equals(id) && !e.damaged()).findFirst()
                .orElseThrow(() -> IntermediateRequest.invalid("issuer"));
        try (InputStream input = Files.newInputStream(path(id).resolve("issuer.pem"))) {
            var issuer = (X509Certificate) CertificateFactory.getInstance("X.509", IntermediateCertificateService.PROVIDER).generateCertificate(input);
            return List.of(entry.certificate(), issuer);
        }
    }

    public Issuer unlock(UUID id, char[] password) throws Exception {
        var chain = issuerChain(id);
        try {
            if (password == null || password.length == 0) throw new IllegalArgumentException("Empty password");
            KeyStore store = KeyStore.getInstance("PKCS12", IntermediateCertificateService.PROVIDER);
            try (var input = Files.newInputStream(path(id).resolve("identity.p12"))) {
                store.load(input, password);
            }
            var storedChain = store.getCertificateChain("intermediate");
            if (storedChain == null || !chain.equals(Arrays.asList(storedChain))) throw new java.security.KeyStoreException("Chain mismatch");
            if (!(store.getKey("intermediate", password) instanceof java.security.PrivateKey key)) throw new java.security.KeyStoreException("Missing private key");
            var signature = java.security.Signature.getInstance(SignatureAlgorithms.forKey(chain.get(0).getPublicKey(), "SHA256withECDSA"), IntermediateCertificateService.PROVIDER);
            byte[] challenge = new byte[32]; new java.security.SecureRandom().nextBytes(challenge);
            signature.initSign(key); signature.update(challenge); byte[] signed = signature.sign();
            signature.initVerify(chain.get(0).getPublicKey()); signature.update(challenge);
            if (!signature.verify(signed)) throw new java.security.KeyStoreException("Key mismatch");
            return new Issuer(key, chain);
        } catch (Exception ex) {
            throw new InvalidPasswordException(ex);
        }
    }

    public Path directory(UUID id) throws IOException {
        return path(id);
    }

    public List<IntermediateEntry> list() throws IOException {
        if (!Files.exists(roots))
            return List.of();
        List<IntermediateEntry> entries = new ArrayList<>();
        try (var paths = Files.list(roots)) {
            for (Path path : paths.filter(p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).toList()) {
                UUID id;
                try {
                    id = UUID.fromString(path.getFileName().toString());
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                try {
                    Properties metadata = readMetadata(path);
                    if (!"1".equals(metadata.getProperty("version")))
                        throw new IOException("Unsupported metadata version");
                    String name = metadata.getProperty("name");
                    if (name == null || name.isBlank())
                        throw new IOException("Missing name");
                    Instant created = Instant.parse(metadata.getProperty("created"));
                    X509Certificate certificate;
                    try (InputStream input = Files.newInputStream(path.resolve("certificate.pem"))) {
                        certificate = (X509Certificate) CertificateFactory.getInstance("X.509", IntermediateCertificateService.PROVIDER).generateCertificate(input);
                    }
                    if (certificate.getBasicConstraints() < 0)
                        throw new IOException("Invalid root certificate");
                    try (InputStream input = Files.newInputStream(path.resolve("issuer.pem"))) {
                        X509Certificate issuer = (X509Certificate) CertificateFactory.getInstance("X.509", IntermediateCertificateService.PROVIDER).generateCertificate(input);
                        if (!certificate.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())) throw new IOException("Issuer mismatch");
                        certificate.verify(issuer.getPublicKey(), IntermediateCertificateService.PROVIDER);
                    }
                    if (!Files.isRegularFile(path.resolve("identity.p12"), LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Missing PKCS12");
                    entries.add(new IntermediateEntry(id, name, created, certificate, null));
                } catch (Exception ex) {
                    entries.add(new IntermediateEntry(id, id.toString(), null, null, ex.getClass().getSimpleName()));
                }
            }
        }
        entries.sort(Comparator.comparing(IntermediateEntry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    public UUID create(IntermediateRequest request, IntermediateCertificateService.Material material, char[] password, BooleanSupplier cancelled) throws Exception {
        if (password == null || password.length == 0)
            throw IntermediateRequest.invalid("password");
        Files.createDirectories(roots);
        UUID id = UUID.randomUUID();
        Path staging = Files.createTempDirectory(roots, ".creating-");
        try {
            KeyStore store = KeyStore.getInstance("PKCS12", IntermediateCertificateService.PROVIDER);
            store.load(null, password);
            store.setKeyEntry("intermediate", material.keys().getPrivate(), password, new java.security.cert.Certificate[] {
                    material.certificate(), material.issuer()
            });
            try (OutputStream output = Files.newOutputStream(staging.resolve("identity.p12"))) {
                store.store(output, password);
            }
            Files.writeString(staging.resolve("certificate.pem"), IntermediateCertificateService.pem(material.certificate()), StandardCharsets.UTF_8);
            Properties metadata = new Properties();
            metadata.setProperty("version", "1");
            metadata.setProperty("issuerId", request.issuerId().toString());
            Files.writeString(staging.resolve("issuer.pem"), IntermediateCertificateService.pem(material.issuer()), StandardCharsets.UTF_8);
            metadata.setProperty("name", request.name());
            metadata.setProperty("created", Instant.now().toString());
            writeMetadata(staging.resolve("metadata.properties"), metadata);
            if (cancelled.getAsBoolean())
                throw new CancellationException();
            // Both directories are on the same filesystem. Never expose a partial identity.
            Files.move(staging, path(id), StandardCopyOption.ATOMIC_MOVE);
            return id;
        } finally {
            if (Files.exists(staging))
                removeDirectory(staging);
        }
    }

    public void rename(UUID id, String name) throws IOException {
        if (name == null || name.isBlank() || name.strip().length() > 255 || name.chars().anyMatch(Character::isISOControl))
            throw IntermediateRequest.invalid("name");
        Path directory = path(id);
        Properties metadata = readMetadata(directory);
        metadata.setProperty("name", name.strip());
        Path temporary = Files.createTempFile(directory, ".metadata-", ".tmp");
        try {
            writeMetadata(temporary, metadata);
            Files.move(temporary, directory.resolve("metadata.properties"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public enum ExportFormat {
        PEM, DER, PKCS12
    }

    public void export(IntermediateEntry entry, ExportFormat format, Path destination, char[] password, boolean replace) throws Exception {
        Path target = destination.toAbsolutePath().normalize();
        // Exports may not overwrite the live collection, even via a directory symlink.
        Path parent = target.getParent().toRealPath();
        if (Files.exists(roots) && parent.startsWith(roots.toRealPath().getParent()))
            throw new IOException("Export destination is inside the root collection");
        byte[] data;
        if (format == ExportFormat.PKCS12) {
            if (password == null || password.length == 0)
                throw new InvalidPasswordException(new IllegalArgumentException("Empty password"));
            data = Files.readAllBytes(path(entry.id()).resolve("identity.p12"));
            try {
                KeyStore store = KeyStore.getInstance("PKCS12", IntermediateCertificateService.PROVIDER);
                store.load(new ByteArrayInputStream(data), password);
                var key = store.getKey("intermediate", password);
                if (!(key instanceof java.security.PrivateKey) || !entry.certificate().equals(store.getCertificate("intermediate")))
                    throw new java.security.KeyStoreException("Identity does not match certificate");
            } catch (Exception ex) {
                throw new InvalidPasswordException(ex);
            }
        } else {
            data = format == ExportFormat.DER ? entry.certificate().getEncoded()
                    : IntermediateCertificateService.pem(entry.certificate()).getBytes(StandardCharsets.UTF_8);
        }
        Path temporary = Files.createTempFile(parent, ".root-export-", ".tmp");
        try {
            Files.write(temporary, data);
            if (replace) {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(temporary, target); // no replacement when the chooser did not authorize it
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public void delete(UUID id) throws IOException {
        removeDirectory(path(id));
    }

    private Path path(UUID id) throws IOException {
        Path result = roots.resolve(id.toString());
        if (Files.isSymbolicLink(result))
            throw new IOException("Symbolic identity directory");
        return result;
    }

    private static Properties readMetadata(Path directory) throws IOException {
        Properties result = new Properties();
        try (Reader reader = Files.newBufferedReader(directory.resolve("metadata.properties"), StandardCharsets.UTF_8)) {
            result.load(reader);
        }
        return result;
    }

    private static void writeMetadata(Path file, Properties metadata) throws IOException {
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            metadata.store(writer, "ICP Local root identity");
        }
    }

    private static void removeDirectory(Path directory) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS))
            return;
        // walk does not follow symbolic links; deletion stays under this identity/staging directory.
        try (var files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList())
                Files.delete(file);
        }
    }

    public static final class InvalidPasswordException extends IOException {

        InvalidPasswordException(Throwable cause) {
            super("Cannot unlock identity", cause);
        }

    }

}
