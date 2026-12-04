package io.github.frota.pkilocal.feature.pdfsign;

import io.github.frota.pkilocal.feature.rootca.RootCertificateService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.*;
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.util.Matrix;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1String;
import org.bouncycastle.asn1.cms.CMSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cms.*;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

public final class PdfSigningService {

    /** Coordinates are in points from the visible, rotated page's upper-left corner. Page is zero based. */
    public record Stamp(int page, float x, float y, float width, String extra, BufferedImage image, boolean showDocument) {
        public Stamp {
            extra = extra == null ? "" : extra;
        }

        public float height() {
            return width / StampRenderer.ASPECT_RATIO;
        }
    }

    public record Request(Path input, Path output, SigningIdentity identity, Stamp stamp, Instant signingTime,
                          boolean replaceExisting, List<Path> protectedFiles) {
        public Request {
            Objects.requireNonNull(input);
            Objects.requireNonNull(output);
            Objects.requireNonNull(identity);
            Objects.requireNonNull(signingTime);
            protectedFiles = List.copyOf(protectedFiles);
        }
    }

    public record PagePreview(BufferedImage image, int pageCount, float width, float height) {
    }

    public PagePreview preview(Path input, int page, float scale, BooleanSupplier cancelled) throws Exception {
        checkCancelled(cancelled);
        try (PDDocument doc = open(input)) {
            validateDocument(doc);
            if (page < 0 || page >= doc.getNumberOfPages())
                throw new IllegalArgumentException("pdf.error.page");
            PDPage pdPage = doc.getPage(page);
            float width = visibleWidth(pdPage), height = visibleHeight(pdPage);
            if (!Float.isFinite(scale) || scale <= 0 || width <= 0 || height <= 0)
                throw new IllegalArgumentException("pdf.error.page");
            float boundedScale = Math.min(scale, (float) Math.sqrt(8_000_000d / ((double) width * height)));
            PDFRenderer renderer = new PDFRenderer(doc);
            renderer.setSubsamplingAllowed(true);
            BufferedImage image = renderer.renderImage(page, boundedScale);
            checkCancelled(cancelled);
            return new PagePreview(image, doc.getNumberOfPages(), width, height);
        }
    }

    public static BufferedImage loadImage(Path path) throws IOException {
        // Inspect dimensions before decoding; reject oversized or unsupported images consistently.
        try (var input = ImageIO.createImageInputStream(path.toFile())) {
            if (input == null)
                throw new IOException("pdf.error.image");
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext())
                throw new IOException("pdf.error.image");
            var reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName();
                if (!(format.equalsIgnoreCase("png") || format.equalsIgnoreCase("jpeg"))
                        || (long) reader.getWidth(0) * reader.getHeight(0) > 20_000_000L)
                    throw new IOException("pdf.error.image");
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    public void sign(Request request, BooleanSupplier cancelled) throws Exception {
        checkCancelled(cancelled);
        Path output = request.output().toAbsolutePath().normalize();
        validateDestination(request, output);
        validateIdentity(request.identity(), request.signingTime());
        Path temporary = Files.createTempFile(output.getParent(), ".pki-sign-", ".pdf");
        try {
            try (PDDocument doc = open(request.input());
                 SignatureOptions options = new SignatureOptions();
                 OutputStream out = Files.newOutputStream(temporary)) {
                validateDocument(doc);
                PDSignature signature = new PDSignature();
                signature.setFilter(PDSignature.FILTER_ADOBE_PPKLITE);
                signature.setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED);
                signature.setName(holder(request.identity().certificate()));
                GregorianCalendar date = new GregorianCalendar();
                date.setTime(Date.from(request.signingTime()));
                signature.setSignDate(date);
                // Reserve enough room for long chains without fixing the signature's actual length.
                options.setPreferredSignatureSize(65536);
                Stamp stamp = request.stamp();
                if (stamp != null) {
                    if (stamp.page() < 0 || stamp.page() >= doc.getNumberOfPages())
                        throw new IllegalArgumentException("pdf.error.page");
                    options.setPage(stamp.page());
                }
                doc.addSignature(signature, options);
                if (stamp != null)
                    addAppearance(doc, signature, stamp, request.identity(), request.signingTime());
                checkCancelled(cancelled);
                ExternalSigningSupport external = doc.saveIncrementalForExternalSigning(out);
                try (InputStream content = external.getContent()) {
                    external.setSignature(cms(content, request.identity(), cancelled));
                }
                checkCancelled(cancelled);
            }
            checkCancelled(cancelled);
            validateDestination(request, output);
            // Without replacement, plain move guarantees an output created meanwhile is never overwritten.
            if (!request.replaceExisting()) {
                Files.move(temporary, output);
            } else {
                try {
                    Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static PDDocument open(Path path) throws IOException {
        try {
            return Loader.loadPDF(path.toFile());
        } catch (org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException ex) {
            throw new IOException("pdf.error.encrypted", ex);
        }
    }

    static void validateIdentity(SigningIdentity identity, Instant at) throws Exception {
        X509Certificate certificate = identity.certificate();
        try {
            certificate.checkValidity(Date.from(at));
        } catch (java.security.cert.CertificateException ex) {
            throw new IllegalArgumentException("pdf.error.validity", ex);
        }
        boolean[] usage = certificate.getKeyUsage();
        if (usage != null && !((usage.length > 0 && usage[0]) || (usage.length > 1 && usage[1])))
            throw new IllegalArgumentException("pdf.error.keyUsage");
        if (!Set.of("RSA", "EC", "ECDSA").contains(certificate.getPublicKey().getAlgorithm()))
            throw new IllegalArgumentException("pdf.error.algorithm");
    }

    private static void validateDestination(Request request, Path output) throws IOException {
        List<Path> protectedPaths = new ArrayList<>(request.protectedFiles());
        protectedPaths.add(request.input());
        for (Path source : protectedPaths) {
            if (output.equals(source.toAbsolutePath().normalize()) || (Files.exists(output) && Files.isSameFile(output, source)))
                throw new IOException("pdf.error.destination");
        }
        if (Files.exists(output) && !request.replaceExisting())
            throw new FileAlreadyExistsException(output.toString());
    }

    private static void validateDocument(PDDocument doc) throws IOException {
        if (doc.isEncrypted())
            throw new IOException("pdf.error.encrypted");
        if (doc.getNumberOfPages() == 0)
            throw new IOException("pdf.error.page");
        COSDictionary catalog = doc.getDocumentCatalog().getCOSObject();
        COSDictionary perms = catalog.getCOSDictionary(COSName.PERMS);
        if (perms != null && perms.containsKey(COSName.DOCMDP))
            throw new IOException("pdf.error.locked");
        for (PDSignature signature : doc.getSignatureDictionaries()) {
            COSArray references = signature.getCOSObject().getCOSArray(COSName.REFERENCE);
            if (references != null) {
                for (int i = 0; i < references.size(); i++) {
                    if (references.getObject(i) instanceof COSDictionary ref) {
                        String method = ref.getNameAsString(COSName.TRANSFORM_METHOD);
                        if ("DocMDP".equals(method) || "FieldMDP".equals(method))
                            throw new IOException("pdf.error.locked");
                    }
                }
            }
        }
        var form = doc.getDocumentCatalog().getAcroForm(null);
        if (form != null) {
            for (var field : form.getFieldTree()) {
                if (field.getCOSObject().containsKey(COSName.getPDFName("Lock")) || field.isReadOnly())
                    throw new IOException("pdf.error.locked");
            }
        }
    }

    public static String holder(X509Certificate certificate) {
        var names = X500Name.getInstance(certificate.getSubjectX500Principal().getEncoded()).getRDNs(BCStyle.CN);
        if (names.length == 0)
            return certificate.getSubjectX500Principal().getName();
        var value = names[0].getFirst().getValue();
        return value instanceof ASN1String name ? name.getString() : IETFUtils.valueToString(value);
    }

    static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new CancellationException();
    }

    private static byte[] cms(InputStream content, SigningIdentity identity, BooleanSupplier cancelled) throws Exception {
        CMSSignedDataGenerator generator = new CMSSignedDataGenerator();
        var digests = new JcaDigestCalculatorProviderBuilder().setProvider(RootCertificateService.PROVIDER).build();
        generator.addSignerInfoGenerator(new JcaSignerInfoGeneratorBuilder(digests).build(identity.newSigner(), identity.certificate()));
        generator.addCertificates(new JcaCertStore(identity.chain()));
        CMSTypedData data = new CMSTypedData() {
            @Override
            public ASN1ObjectIdentifier getContentType() {
                return CMSObjectIdentifiers.data;
            }

            @Override
            public Object getContent() {
                return content;
            }

            @Override
            public void write(OutputStream out) throws IOException {
                byte[] buffer = new byte[32768];
                int count;
                while ((count = content.read(buffer)) != -1) {
                    checkCancelled(cancelled);
                    out.write(buffer, 0, count);
                }
            }
        };
        return generator.generate(data, false).getEncoded();
    }

    private static float visibleWidth(PDPage page) {
        return page.getRotation() % 180 == 0 ? page.getCropBox().getWidth() : page.getCropBox().getHeight();
    }

    private static float visibleHeight(PDPage page) {
        return page.getRotation() % 180 == 0 ? page.getCropBox().getHeight() : page.getCropBox().getWidth();
    }

    private static void addAppearance(PDDocument doc, PDSignature signature, Stamp stamp, SigningIdentity identity, Instant time) throws IOException {
        PDPage page = doc.getPage(stamp.page());
        if (!Float.isFinite(stamp.x()) || !Float.isFinite(stamp.y()) || stamp.x() < 0 || stamp.y() < 0
                || !Float.isFinite(stamp.width()) || stamp.width() <= 0
                || stamp.x() + stamp.width() > visibleWidth(page) + .01f || stamp.y() + stamp.height() > visibleHeight(page) + .01f)
            throw new IllegalArgumentException("pdf.error.stampBounds");
        BufferedImage raster = StampRenderer.render(StampName.from(identity.certificate()), stamp.showDocument(), time, stamp.extra(), stamp.image());
        PDRectangle crop = page.getCropBox();
        float x = stamp.x(), y = stamp.y(), w = stamp.width(), h = stamp.height();
        int rotation = Math.floorMod(page.getRotation(), 360);
        PDRectangle rect = switch (rotation) {
            case 90 -> new PDRectangle(crop.getLowerLeftX() + y, crop.getLowerLeftY() + x, h, w);
            case 180 -> new PDRectangle(crop.getUpperRightX() - x - w, crop.getLowerLeftY() + y, w, h);
            case 270 -> new PDRectangle(crop.getUpperRightX() - y - h, crop.getUpperRightY() - x - w, h, w);
            default -> new PDRectangle(crop.getLowerLeftX() + x, crop.getUpperRightY() - y - h, w, h);
        };
        PDAppearanceStream appearance = new PDAppearanceStream(doc);
        appearance.setResources(new PDResources());
        appearance.setBBox(new PDRectangle(rect.getWidth(), rect.getHeight()));
        try (var stream = new PDPageContentStream(doc, appearance)) {
            Matrix matrix = switch (rotation) {
                case 90 -> new Matrix(0, 1, -1, 0, h, 0);
                case 180 -> new Matrix(-1, 0, 0, -1, w, h);
                case 270 -> new Matrix(0, -1, 1, 0, 0, w);
                default -> new Matrix();
            };
            stream.transform(matrix);
            var image = LosslessFactory.createFromImage(doc, raster);
            image.setInterpolate(true);
            stream.drawImage(image, 0, 0, w, h);
        }
        var form = doc.getDocumentCatalog().getAcroForm(null);
        for (var field : form.getFieldTree()) {
            if (field instanceof PDSignatureField sf && sf.getSignature() != null
                    && sf.getSignature().getCOSObject() == signature.getCOSObject()) {
                var widget = sf.getWidgets().get(0);
                widget.setRectangle(rect);
                widget.setPage(page);
                widget.setPrinted(true);
                var dictionary = new PDAppearanceDictionary();
                dictionary.setNormalAppearance(appearance);
                widget.setAppearance(dictionary);
                widget.getCOSObject().setNeedToBeUpdated(true);
                sf.getCOSObject().setNeedToBeUpdated(true);
                page.getCOSObject().setNeedToBeUpdated(true);
                return;
            }
        }
        throw new IOException("pdf.error.appearance");
    }

}
