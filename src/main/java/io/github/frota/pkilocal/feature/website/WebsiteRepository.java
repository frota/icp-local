package io.github.frota.pkilocal.feature.website;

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

public final class WebsiteRepository {

    private final Path websites;

    public WebsiteRepository(Path dataDirectory) {
        websites = dataDirectory.toAbsolutePath().normalize().resolve("websites");
    }

    public Path directory() {
        return websites;
    }

    public Path directory(UUID id) throws IOException {
        return path(id);
    }

    public List<WebsiteEntry> list() throws IOException {
        if (!Files.exists(websites))
            return List.of();
        List<WebsiteEntry> entries = new ArrayList<>();
        try (var paths = Files.list(websites)) {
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
                        certificate = (X509Certificate) CertificateFactory.getInstance("X.509", WebsiteCertificateService.PROVIDER).generateCertificate(input);
                    }
                    if (certificate.getBasicConstraints() != -1)
                        throw new IOException("Invalid website certificate");
                    List<X509Certificate> chain = readChain(path);
                    WebsiteIssuerService.validateChain(chain, false);
                    if (!certificate.getIssuerX500Principal().equals(chain.get(0).getSubjectX500Principal())) throw new IOException("Issuer mismatch");
                    certificate.verify(chain.get(0).getPublicKey(), WebsiteCertificateService.PROVIDER);
                    if (!Files.isRegularFile(path.resolve("identity.p12"), LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Missing PKCS12");
                    entries.add(new WebsiteEntry(id, name, created, certificate, null));
                } catch (Exception ex) {
                    entries.add(new WebsiteEntry(id, id.toString(), null, null, ex.getClass().getSimpleName()));
                }
            }
        }
        entries.sort(Comparator.comparing(WebsiteEntry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    public UUID create(WebsiteRequest request, WebsiteCertificateService.Material material, char[] password, BooleanSupplier cancelled) throws Exception {
        if (password == null || password.length == 0)
            throw WebsiteRequest.invalid("password");
        Files.createDirectories(websites);
        UUID id = UUID.randomUUID();
        Path staging = Files.createTempDirectory(websites, ".creating-");
        try {
            KeyStore store = KeyStore.getInstance("PKCS12", WebsiteCertificateService.PROVIDER);
            store.load(null, password);
            List<X509Certificate> chain = new ArrayList<>();
            chain.add(material.certificate()); chain.addAll(material.issuers());
            store.setKeyEntry("website", material.keys().getPrivate(), password, chain.toArray(java.security.cert.Certificate[]::new));
            try (OutputStream output = Files.newOutputStream(staging.resolve("identity.p12"))) {
                store.store(output, password);
            }
            Files.writeString(staging.resolve("certificate.pem"), WebsiteCertificateService.pem(material.certificate()), StandardCharsets.UTF_8);
            Properties metadata = new Properties();
            metadata.setProperty("version", "1");
            metadata.setProperty("issuerId", request.issuer().id().toString());
            metadata.setProperty("issuerType", request.issuer().type().name());
            StringBuilder issuerPem = new StringBuilder();
            for (var issuer : material.issuers()) issuerPem.append(WebsiteCertificateService.pem(issuer));
            Files.writeString(staging.resolve("issuers.pem"), issuerPem.toString(), StandardCharsets.UTF_8);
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

    private static List<X509Certificate> readChain(Path directory) throws Exception {
        try (InputStream input = Files.newInputStream(directory.resolve("issuers.pem"))) {
            var certificates = CertificateFactory.getInstance("X.509", WebsiteCertificateService.PROVIDER).generateCertificates(input);
            return certificates.stream().map(c -> (X509Certificate) c).toList();
        }
    }

    private java.security.PrivateKey unlock(WebsiteEntry entry, char[] password) throws Exception {
        try {
            if (password == null || password.length == 0)
                throw new IllegalArgumentException("Empty password");

            KeyStore store = KeyStore.getInstance("PKCS12", WebsiteCertificateService.PROVIDER);
            try (var input = Files.newInputStream(path(entry.id()).resolve("identity.p12"))) {
                store.load(input, password);
            }

            if (!entry.certificate().equals(store.getCertificate("website")))
                throw new IOException("Identity mismatch");

            List<X509Certificate> chain = new ArrayList<>();
            chain.add(entry.certificate()); chain.addAll(readChain(path(entry.id())));
            var storedChain = store.getCertificateChain("website");
            if (storedChain == null || !chain.equals(Arrays.asList(storedChain)))
                throw new IOException("Chain mismatch");

            var key = (java.security.PrivateKey) store.getKey("website", password);
            WebsiteIssuerService.verifyKey(key, entry.certificate());
            return key;
        } catch (Exception ex) {
            throw new InvalidPasswordException(ex);
        }
    }

    public void rename(UUID id, String name) throws IOException {
        if (name == null || name.isBlank() || name.strip().length() > 255 || name.chars().anyMatch(Character::isISOControl))
            throw WebsiteRequest.invalid("name");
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
        PEM, DER, PKCS12, PRIVATE_KEY, CHAIN, FULLCHAIN
    }

    public void export(WebsiteEntry entry, ExportFormat format, Path destination, char[] password, boolean replace) throws Exception {
        export(entry, format, destination, password, null, replace);
    }

    public void export(WebsiteEntry entry, ExportFormat format, Path destination, char[] password, char[] exportPassword, boolean replace) throws Exception {
        Path target = destination.toAbsolutePath().normalize();
        // Exports may not overwrite the live collection, even via a directory symlink.
        Path parent = target.getParent().toRealPath();
        if (Files.exists(websites) && parent.startsWith(websites.toRealPath().getParent()))
            throw new IOException("Export destination is inside the website collection");
        byte[] data;
        if (format == ExportFormat.PKCS12) {
            unlock(entry, password);
            data = Files.readAllBytes(path(entry.id()).resolve("identity.p12"));
        } else if (format == ExportFormat.PRIVATE_KEY) {
            var identity = unlock(entry, password);
            java.io.StringWriter output = new java.io.StringWriter();
            try (var writer = new org.bouncycastle.openssl.jcajce.JcaPEMWriter(output)) {
                if (exportPassword != null) {
                    if (exportPassword.length == 0) throw WebsiteRequest.invalid("password");
                    var encryptor = new org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder(org.bouncycastle.openssl.PKCS8Generator.AES_256_CBC)
                            .setProvider(WebsiteCertificateService.PROVIDER).setRandom(new java.security.SecureRandom())
                            .setPRF(org.bouncycastle.openssl.PKCS8Generator.PRF_HMACSHA256)
                            .setIterationCount(100000).setPassword(exportPassword).build();
                    writer.writeObject(new org.bouncycastle.openssl.jcajce.JcaPKCS8Generator(identity, encryptor));
                } else {
                    writer.writeObject(new org.bouncycastle.util.io.pem.PemObject("PRIVATE KEY", identity.getEncoded()));
                }
            }
            data = output.toString().getBytes(StandardCharsets.UTF_8);
        } else if (format == ExportFormat.CHAIN || format == ExportFormat.FULLCHAIN) {
            var chain = readChain(path(entry.id()));
            StringBuilder output = new StringBuilder();
            if (format == ExportFormat.FULLCHAIN) output.append(WebsiteCertificateService.pem(entry.certificate()));
            for (int i = 0; i < chain.size() - (format == ExportFormat.FULLCHAIN ? 1 : 0); i++)
                output.append(WebsiteCertificateService.pem(chain.get(i)));
            data = output.toString().getBytes(StandardCharsets.UTF_8);
        } else {
            data = format == ExportFormat.DER ? entry.certificate().getEncoded()
                    : WebsiteCertificateService.pem(entry.certificate()).getBytes(StandardCharsets.UTF_8);
        }
        Path temporary = Files.createTempFile(parent, ".website-export-", ".tmp");
        try {
            Files.write(temporary, data);
            if (replace) {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(temporary, target); // no replacement when the chooser did not authorize it
            }
        } finally {
            Files.deleteIfExists(temporary);
            Arrays.fill(data, (byte) 0);
        }
    }

    public void delete(UUID id) throws IOException {
        removeDirectory(path(id));
    }

    private Path path(UUID id) throws IOException {
        Path result = websites.resolve(id.toString());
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
            metadata.store(writer, "ICP Local website identity");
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
