package io.github.frota.pkilocal.feature.pdfsign;

import io.github.frota.pkilocal.feature.rootca.RootCertificateService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.*;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;
import org.apache.pdfbox.pdmodel.interactive.form.*;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DEROctetString;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cms.*;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.math.BigInteger;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PdfSigningServiceTest {

    @TempDir
    Path directory;
    static final char[] PASSWORD = "test-password".toCharArray();
    static final Provider PROVIDER = RootCertificateService.PROVIDER;
    static KeyPair rsa, ec;
    static X509Certificate root, rsaCertificate, ecCertificate;
    final PdfSigningService service = new PdfSigningService();

    @BeforeAll
    static void keys() throws Exception {
        var rsaGenerator = KeyPairGenerator.getInstance("RSA", PROVIDER);
        rsaGenerator.initialize(2048);
        rsa = rsaGenerator.generateKeyPair();
        var ecGenerator = KeyPairGenerator.getInstance("EC", PROVIDER);
        ecGenerator.initialize(new ECGenParameterSpec("brainpoolP256r1"));
        ec = ecGenerator.generateKeyPair();
        root = certificate(rsa, "CN=Local Root", true, KeyUsage.keyCertSign, Instant.now().minusSeconds(60), Instant.now().plusSeconds(86400));
        rsaCertificate = certificate(rsa, "CN=João da Silva:52998224725", false, KeyUsage.digitalSignature,
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(86400));
        ecCertificate = certificate(ec, "CN=Assinatura EC", false, KeyUsage.nonRepudiation, Instant.now().minusSeconds(60), Instant.now().plusSeconds(86400));
    }

    static X509Certificate certificate(KeyPair key, String subject, boolean ca, int usage, Instant start, Instant end) throws Exception {
        return certificate(key, subject, ca, usage, start, end, null);
    }

    private static X509Certificate certificate(KeyPair key, String subject, boolean ca, int usage, Instant start, Instant end, String socialName)
            throws Exception {
        var builder = new JcaX509v3CertificateBuilder(new X500Name("CN=Local Root"), new BigInteger(150, new SecureRandom()),
                Date.from(start), Date.from(end), new X500Name(subject), key.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(ca));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(usage));
        if (socialName != null) {
            var value = new DEROctetString(socialName.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var name = new OtherName(new ASN1ObjectIdentifier("2.16.76.1.4.3"), value);
            builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName(GeneralName.otherName, name)));
        }
        var signer = new JcaContentSignerBuilder("SHA256withRSA").setProvider(PROVIDER).build(rsa.getPrivate());
        return new JcaX509CertificateConverter().setProvider(PROVIDER).getCertificate(builder.build(signer));
    }

    static void writeP12(Path path, Map<String, KeyPair> keys, Map<String, X509Certificate> certificates) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12", PROVIDER);
        store.load(null, PASSWORD);
        for (String alias : keys.keySet())
            store.setKeyEntry(alias, keys.get(alias).getPrivate(), PASSWORD, new java.security.cert.Certificate[]{certificates.get(alias), root});
        store.setCertificateEntry("public-only", root);
        try (var out = Files.newOutputStream(path)) {
            store.store(out, PASSWORD);
        }
    }

    Path p12() throws Exception {
        Path path = directory.resolve("identities.p12");
        writeP12(path, Map.of("rsa", rsa, "ec", ec), Map.of("rsa", rsaCertificate, "ec", ecCertificate));
        return path;
    }

    Path pdf(int rotation) throws Exception {
        Path path = directory.resolve("original-" + rotation + ".pdf");
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(700, 900));
            page.setCropBox(new PDRectangle(31, 47, 600, 800));
            page.setRotation(rotation);
            doc.addPage(page);
            doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(path.toFile());
        }
        return path;
    }

    PdfSigningService.Request request(Path input, Path output, SigningIdentity identity, PdfSigningService.Stamp stamp, boolean replace, Path... protectedFiles) {
        return new PdfSigningService.Request(input, output, identity, stamp, Instant.now(), replace, List.of(protectedFiles));
    }

    static List<SigningIdentity> identities(Path path) throws Exception {
        return new P12IdentitySource().load(path, PASSWORD, () -> false);
    }

    @Test
    void readsSocialAndCivilNamesFromPkcs12Certificate() throws Exception {
        var certificate = certificate(rsa, "CN=Márcia da Silva:52998224725", false, KeyUsage.digitalSignature,
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(86400), "Ágata Conceição");
        Path p12 = directory.resolve("social-name.p12");
        writeP12(p12, Map.of("rsa", rsa), Map.of("rsa", certificate));
        var identities = identities(p12);
        try {
            var name = StampName.from(identities.get(0).certificate());
            assertEquals("Ágata Conceição", name.display(false));
            assertEquals("Ágata Conceição:52998224725", name.display(true));
            assertEquals("Márcia da Silva", name.civilName());
        } finally {
            identities.forEach(SigningIdentity::close);
        }
    }

    @Test
    void p12LoadsPrivateIdentitiesAndReleasesThemWithoutRetainingPassword() throws Exception {
        Path p12 = p12();
        var identities = identities(p12);
        assertEquals(Set.of("rsa", "ec"), new HashSet<>(identities.stream().map(SigningIdentity::alias).toList()));
        for (var identity : identities) {
            assertEquals(2, identity.chain().size());
            assertNotNull(identity.newSigner());
            identity.close();
            assertThrows(IllegalStateException.class, identity::newSigner);
        }
        assertEquals("test-password", new String(PASSWORD));
        assertThrows(Exception.class, () -> new P12IdentitySource().load(p12, "wrong".toCharArray(), () -> false));
        assertThrows(CancellationException.class, () -> new P12IdentitySource().load(p12, PASSWORD, () -> true));
        KeyStore publicOnly = KeyStore.getInstance("PKCS12", PROVIDER);
        publicOnly.load(null, PASSWORD);
        publicOnly.setCertificateEntry("root", root);
        Path empty = directory.resolve("public.p12");
        try (var out = Files.newOutputStream(empty)) {
            publicOnly.store(out, PASSWORD);
        }
        assertThrows(IllegalArgumentException.class, () -> identities(empty));
    }

    @Test
    void rsaAndBrainpoolSignIncrementallyAndDetectTampering() throws Exception {
        Path p12 = p12(), original = pdf(0), input = original;
        var identities = identities(p12);
        try {
            int count = 0;
            byte[] originalBytes = Files.readAllBytes(original);
            for (var identity : identities) {
                Path output = directory.resolve("signed-" + (++count) + ".pdf");
                service.sign(request(input, output, identity, null, false, p12), () -> false);
                assertArrayEquals(Files.readAllBytes(input), Arrays.copyOf(Files.readAllBytes(output), (int) Files.size(input)));
                verify(output, count);
                input = output;
            }
            assertArrayEquals(originalBytes, Files.readAllBytes(original));
            try (PDDocument signed = Loader.loadPDF(input.toFile())) {
                PDSignature signature = signed.getSignatureDictionaries().get(0);
                byte[] content = signature.getSignedContent(Files.readAllBytes(input));
                content[15] ^= 1;
                CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(content),
                        new java.io.ByteArrayInputStream(signature.getContents(Files.readAllBytes(input))));
                var signer = cms.getSignerInfos().getSigners().iterator().next();
                var cert = (org.bouncycastle.cert.X509CertificateHolder) cms.getCertificates().getMatches(signer.getSID()).iterator().next();
                assertThrows(CMSException.class, () -> signer.verify(new JcaSimpleSignerInfoVerifierBuilder().setProvider(PROVIDER).build(cert)));
                for (var field : signed.getDocumentCatalog().getAcroForm().getFieldTree()) {
                    if (field instanceof PDSignatureField sf)
                        assertEquals(0, sf.getWidgets().get(0).getRectangle().getWidth());
                }
            }
        } finally {
            identities.forEach(SigningIdentity::close);
        }
    }

    @SuppressWarnings("unchecked")
    static void verify(Path output, int count) throws Exception {
        byte[] bytes = Files.readAllBytes(output);
        try (PDDocument doc = Loader.loadPDF(output.toFile())) {
            assertEquals(count, doc.getSignatureDictionaries().size());
            for (PDSignature signature : doc.getSignatureDictionaries()) {
                assertEquals("adbe.pkcs7.detached", signature.getSubFilter());
                CMSSignedData cms = new CMSSignedData(new CMSProcessableByteArray(signature.getSignedContent(bytes)),
                        new java.io.ByteArrayInputStream(signature.getContents(bytes)));
                assertEquals(2, cms.getCertificates().getMatches(null).size());
                var signer = cms.getSignerInfos().getSigners().iterator().next();
                var certificate = (org.bouncycastle.cert.X509CertificateHolder) cms.getCertificates().getMatches(signer.getSID()).iterator().next();
                assertTrue(signer.verify(new JcaSimpleSignerInfoVerifierBuilder().setProvider(PROVIDER).build(certificate)));
            }
        }
    }

    @Test
    void stampsMatchVisibleCoordinatesAndOrientationAtEveryRotationAndCropOffset() throws Exception {
        var identities = identities(p12());
        try {
            for (int rotation : new int[]{0, 90, 180, 270}) {
                for (boolean withImage : new boolean[]{false, true}) {
                    Path input = pdf(rotation), output = directory.resolve("stamp-" + rotation + "-" + withImage + ".pdf");
                    BufferedImage logo = new BufferedImage(100, 80, BufferedImage.TYPE_INT_RGB);
                    Graphics2D graphics = logo.createGraphics();
                    graphics.setColor(Color.RED); graphics.fillRect(0, 0, 100, 40);
                    graphics.setColor(Color.BLUE); graphics.fillRect(0, 40, 100, 40); graphics.dispose();
                    var stamp = new PdfSigningService.Stamp(0, 55, 70, 300, "Ação e aprovação", withImage ? logo : null, false);
                    service.sign(request(input, output, identities.get(0), stamp, false), () -> false);
                    verify(output, 1);
                    var preview = service.preview(output, 0, 1, () -> false);
                    BufferedImage rendered = preview.image();
                    assertEquals(rotation % 180 == 0 ? 600 : 800, rendered.getWidth());
                    assertEquals(rotation % 180 == 0 ? 800 : 600, rendered.getHeight());
                    assertEquals(Color.WHITE.getRGB(), rendered.getRGB(50, 65));
                    assertEquals(Color.WHITE.getRGB(), rendered.getRGB(360, 160));
                    if (withImage) {
                        assertEquals(Color.RED.getRGB(), rendered.getRGB(85, 97));
                        assertEquals(Color.BLUE.getRGB(), rendered.getRGB(85, 125));
                    }
                }
            }
        } finally {
            identities.forEach(SigningIdentity::close);
        }
    }

    @Test
    void validationCancellationAndFailuresNeverPublishPartialOutput() throws Exception {
        Path p12 = p12(), input = pdf(0), output = directory.resolve("existing.pdf");
        Files.writeString(output, "keep this output");
        byte[] original = Files.readAllBytes(input);
        var identities = identities(p12);
        try {
            SigningIdentity identity = identities.get(0);
            assertThrows(FileAlreadyExistsException.class, () -> service.sign(request(input, output, identity, null, false), () -> false));
            assertThrows(CancellationException.class, () -> service.sign(request(input, output, identity, null, true), () -> true));
            AtomicInteger calls = new AtomicInteger();
            assertThrows(CancellationException.class, () -> service.sign(request(input, output, identity, null, true), () -> calls.incrementAndGet() > 3));
            var outside = new PdfSigningService.Stamp(0, 580, 10, 260, "", null, false);
            assertThrows(IllegalArgumentException.class, () -> service.sign(request(input, output, identity, outside, true), () -> false));
            var badPage = new PdfSigningService.Stamp(8, 10, 10, 260, "", null, false);
            assertThrows(IllegalArgumentException.class, () -> service.sign(request(input, output, identity, badPage, true), () -> false));
            assertEquals("keep this output", Files.readString(output));
            assertThrows(Exception.class, () -> service.sign(request(input, input, identity, null, true), () -> false));
            assertThrows(Exception.class, () -> service.sign(request(input, p12, identity, null, true, p12), () -> false));
            assertThrows(Exception.class, () -> service.sign(request(input, directory.resolve("absent/out.pdf"), identity, null, false), () -> false));
            Path corrupt = directory.resolve("broken.pdf"); Files.writeString(corrupt, "not a pdf");
            assertThrows(Exception.class, () -> service.sign(request(corrupt, output, identity, null, true), () -> false));
            assertEquals("keep this output", Files.readString(output));
            assertArrayEquals(original, Files.readAllBytes(input));
            try (var files = Files.list(directory)) {
                assertFalse(files.anyMatch(path -> path.getFileName().toString().startsWith(".pki-sign-")));
            }
            var longText = new PdfSigningService.Stamp(0, 10, 10, 260, "texto ".repeat(900) + "\nlinha\n".repeat(100), null, false);
            service.sign(request(input, output, identity, longText, true), () -> false);
            verify(output, 1);
        } finally {
            identities.forEach(SigningIdentity::close);
        }
    }

    @Test
    void rejectsExpiredFutureAndNonSigningCertificates() throws Exception {
        Path input = pdf(0);
        for (int scenario = 0; scenario < 3; scenario++) {
            Instant start = Instant.now().minusSeconds(3600), end = Instant.now().plusSeconds(3600);
            if (scenario == 0) end = Instant.now().minusSeconds(600);
            if (scenario == 1) start = Instant.now().plusSeconds(600);
            var cert = certificate(rsa, "CN=Invalid", false, scenario == 2 ? KeyUsage.keyEncipherment : KeyUsage.digitalSignature, start, end);
            Path p12 = directory.resolve("invalid-" + scenario + ".p12");
            writeP12(p12, Map.of("invalid", rsa), Map.of("invalid", cert));
            var loaded = identities(p12);
            try {
                assertThrows(IllegalArgumentException.class,
                        () -> service.sign(request(input, directory.resolve("rejected.pdf"), loaded.get(0), null, false), () -> false));
                assertFalse(Files.exists(directory.resolve("rejected.pdf")));
            } finally {
                loaded.forEach(SigningIdentity::close);
            }
        }
    }

    @Test
    void rejectsEncryptionCertificationAndFieldLocks() throws Exception {
        var identities = identities(p12());
        try {
            for (int scenario = 0; scenario < 4; scenario++) {
                Path input = pdf(0), restricted = directory.resolve("restricted-" + scenario + ".pdf");
                try (PDDocument doc = Loader.loadPDF(input.toFile())) {
                    if (scenario == 0) {
                        doc.protect(new StandardProtectionPolicy("owner", "", new AccessPermission()));
                    } else if (scenario == 1) {
                        COSDictionary perms = new COSDictionary(); perms.setItem(COSName.DOCMDP, new COSDictionary());
                        doc.getDocumentCatalog().getCOSObject().setItem(COSName.PERMS, perms);
                    } else {
                        PDAcroForm form = new PDAcroForm(doc); doc.getDocumentCatalog().setAcroForm(form);
                        var field = new PDTextField(form); field.setPartialName("locked");
                        if (scenario == 2) {
                            field.setReadOnly(true);
                        } else {
                            field.getCOSObject().setItem(COSName.getPDFName("Lock"), new COSDictionary());
                        }
                        form.getFields().add(field);
                    }
                    doc.save(restricted.toFile());
                }
                assertThrows(Exception.class, () -> service.preview(restricted, 0, 1, () -> false));
                assertThrows(Exception.class, () -> service.sign(request(restricted, directory.resolve("rejected.pdf"), identities.get(0), null, false), () -> false));
            }
        } finally {
            identities.forEach(SigningIdentity::close);
        }
    }

    @Test
    void imageDecodingAndPreviewKeepResourceLimitsAndPageSelection() throws Exception {
        Path input = pdf(90);
        assertEquals(2, service.preview(input, 1, 1, () -> false).pageCount());
        assertThrows(IllegalArgumentException.class, () -> service.preview(input, 2, 1, () -> false));
        assertThrows(CancellationException.class, () -> service.preview(input, 0, 1, () -> true));
        for (String format : List.of("png", "jpg")) {
            Path image = directory.resolve("image." + format);
            ImageIO.write(new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB), format, image.toFile());
            assertEquals(40, PdfSigningService.loadImage(image).getWidth());
        }
        Path broken = directory.resolve("broken.png"); Files.writeString(broken, "not an image");
        assertThrows(Exception.class, () -> PdfSigningService.loadImage(broken));
    }

}
