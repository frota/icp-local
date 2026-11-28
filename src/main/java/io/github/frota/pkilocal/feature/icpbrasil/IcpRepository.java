package io.github.frota.pkilocal.feature.icpbrasil;

import io.github.frota.pkilocal.feature.website.WebsiteIssuerService;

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

public final class IcpRepository {

    private final Path identities;
    private final HolderType holder;

    public IcpRepository(Path dataDirectory, HolderType holder) {
        identities = dataDirectory.toAbsolutePath().normalize().resolve(holder.directory());
        this.holder = java.util.Objects.requireNonNull(holder);
    }

    public Path directory() {
        return identities;
    }

    public Path directory(UUID id) throws IOException {
        return path(id);
    }

    public List<IcpEntry> list() throws IOException {
        if (!Files.exists(identities))
            return List.of();
        List<IcpEntry> entries = new ArrayList<>();
        try (var paths = Files.list(identities)) {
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
                    CertificateType type = CertificateType.valueOf(metadata.getProperty("type"));
                    if (!holder.name().equals(metadata.getProperty("holder")) || holder == HolderType.CPF && type.seal())
                        throw new IOException("Invalid holder/type");
                    Instant created = Instant.parse(metadata.getProperty("created"));
                    X509Certificate certificate;
                    try (InputStream input = Files.newInputStream(path.resolve("certificate.pem"))) {
                        certificate = (X509Certificate) CertificateFactory.getInstance("X.509", IcpCertificateService.PROVIDER).generateCertificate(input);
                    }
                    if (certificate.getBasicConstraints() != -1)
                        throw new IOException("Invalid ICP certificate");
                    byte[] policies = certificate.getExtensionValue(org.bouncycastle.asn1.x509.Extension.certificatePolicies.getId());
                    var parsed =
                        org.bouncycastle.asn1.x509.CertificatePolicies.getInstance(org.bouncycastle.asn1.ASN1OctetString.getInstance(policies).getOctets());
                    if (Arrays.stream(parsed.getPolicyInformation()).noneMatch(p ->
                        p.getPolicyIdentifier().on(new org.bouncycastle.asn1.ASN1ObjectIdentifier(type.policyArc()))))
                        throw new IOException("Certificate type mismatch");
                    List<X509Certificate> chain = readChain(path);
                    WebsiteIssuerService.validateChain(chain, false);
                    if (!certificate.getIssuerX500Principal().equals(chain.get(0).getSubjectX500Principal()))
                        throw new IOException("Issuer mismatch");
                    certificate.verify(chain.get(0).getPublicKey(), IcpCertificateService.PROVIDER);
                    if (!Files.isRegularFile(path.resolve("identity.p12"), LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Missing PKCS12");
                    entries.add(new IcpEntry(id, name, created, certificate, type, null));
                } catch (Exception ex) {
                    entries.add(new IcpEntry(id, id.toString(), null, null, null, ex.getClass().getSimpleName()));
                }
            }
        }
        entries.sort(Comparator.comparing(IcpEntry::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(entries);
    }

    public UUID create(IcpRequest request, IcpCertificateService.Material material, char[] password, BooleanSupplier cancelled) throws Exception {
        if (request.holder() != holder)
            throw IcpRequest.invalid("type");
        if (password == null || password.length == 0)
            throw IcpRequest.invalid("password");
        Files.createDirectories(identities);
        UUID id = UUID.randomUUID();
        Path staging = Files.createTempDirectory(identities, ".creating-");
        try {
            KeyStore store = KeyStore.getInstance("PKCS12", IcpCertificateService.PROVIDER);
            store.load(null, password);
            List<X509Certificate> chain = new ArrayList<>();
            chain.add(material.certificate());
            chain.addAll(material.issuers());
            store.setKeyEntry("icp", material.keys().getPrivate(), password, chain.toArray(java.security.cert.Certificate[]::new));
            try (OutputStream output = Files.newOutputStream(staging.resolve("identity.p12"))) {
                store.store(output, password);
            }
            Files.writeString(staging.resolve("certificate.pem"), IcpCertificateService.pem(material.certificate()), StandardCharsets.UTF_8);
            Properties metadata = new Properties();
            metadata.setProperty("version", "1");
            metadata.setProperty("holder", holder.name());
            metadata.setProperty("type", request.type().name());
            metadata.setProperty("simulatedHardware", Boolean.toString(request.type().simulatedHardware()));
            metadata.setProperty("issuerId", request.issuer().id().toString());
            metadata.setProperty("issuerType", request.issuer().type().name());
            StringBuilder issuerPem = new StringBuilder();
            for (var issuer : material.issuers())
                issuerPem.append(IcpCertificateService.pem(issuer));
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
            var certificates = CertificateFactory.getInstance("X.509", IcpCertificateService.PROVIDER).generateCertificates(input);
            return certificates.stream().map(c -> (X509Certificate) c).toList();
        }
    }

    private java.security.PrivateKey unlock(IcpEntry entry, char[] password) throws Exception {
        try {
            if (password == null || password.length == 0)
                throw new IllegalArgumentException("Empty password");
            KeyStore store = KeyStore.getInstance("PKCS12", IcpCertificateService.PROVIDER);
            try (var input = Files.newInputStream(path(entry.id()).resolve("identity.p12"))) {
                store.load(input, password);
            }
            if (!entry.certificate().equals(store.getCertificate("icp")))
                throw new IOException("Identity mismatch");
            List<X509Certificate> chain = new ArrayList<>();
            chain.add(entry.certificate());
            chain.addAll(readChain(path(entry.id())));
            var storedChain = store.getCertificateChain("icp");
            if (storedChain == null || !chain.equals(Arrays.asList(storedChain)))
                throw new IOException("Chain mismatch");
            var key = (java.security.PrivateKey) store.getKey("icp", password);
            WebsiteIssuerService.verifyKey(key, entry.certificate());
            return key;
        } catch (Exception ex) {
            throw new InvalidPasswordException(ex);
        }
    }

    public void rename(UUID id, String name) throws IOException {
        if (name == null || name.isBlank() || name.strip().length() > 255 || name.chars().anyMatch(Character::isISOControl))
            throw IcpRequest.invalid("name");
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

    public void export(IcpEntry entry, ExportFormat format, Path destination, char[] password, boolean replace) throws Exception {
        export(entry, format, destination, password, null, replace);
    }

    public void export(IcpEntry entry, ExportFormat format, Path destination, char[] password, char[] exportPassword, boolean replace) throws Exception {
        Path target = destination.toAbsolutePath().normalize();
        // Exports may not overwrite the live collection, even via a directory symlink.
        Path parent = target.getParent().toRealPath();
        if (Files.exists(identities) && parent.startsWith(identities.toRealPath().getParent()))
            throw new IOException("Export destination is inside the ICP collection");
        byte[] data;
        if (format == ExportFormat.PKCS12) {
            unlock(entry, password);
            data = Files.readAllBytes(path(entry.id()).resolve("identity.p12"));
        } else if (format == ExportFormat.PRIVATE_KEY) {
            var identity = unlock(entry, password);
            java.io.StringWriter output = new java.io.StringWriter();
            try (var writer = new org.bouncycastle.openssl.jcajce.JcaPEMWriter(output)) {
                if (exportPassword != null) {
                    if (exportPassword.length == 0)
                        throw IcpRequest.invalid("password");
                    var encryptor = new org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder(org.bouncycastle.openssl.PKCS8Generator.AES_256_CBC)
                        .setProvider(IcpCertificateService.PROVIDER).setRandom(new java.security.SecureRandom())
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
            if (format == ExportFormat.FULLCHAIN)
                output.append(IcpCertificateService.pem(entry.certificate()));
            for (int i = 0; i < chain.size() - (format == ExportFormat.FULLCHAIN ? 1 : 0); i++)
                output.append(IcpCertificateService.pem(chain.get(i)));
            data = output.toString().getBytes(StandardCharsets.UTF_8);
        } else {
            data = format == ExportFormat.DER ? entry.certificate().getEncoded()
                : IcpCertificateService.pem(entry.certificate()).getBytes(StandardCharsets.UTF_8);
        }
        Path temporary = Files.createTempFile(parent, ".icp-export-", ".tmp");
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
        Path result = identities.resolve(id.toString());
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
            metadata.store(writer, "ICP Local ICP identity");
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
