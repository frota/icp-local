package io.github.frota.pkilocal.feature.website;

import io.github.frota.pkilocal.crypto.SignatureAlgorithms;

import io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.jcajce.*;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.*;
import java.time.*;
import java.util.*;

public final class WebsiteCertificateService {

    public static final Provider PROVIDER = IntermediateCertificateService.PROVIDER;

    public record Material(KeyPair keys, X509Certificate certificate, List<X509Certificate> issuers) {
        public Material {
            issuers = List.copyOf(issuers);
        }
    }

    public Material generate(WebsiteRequest request, WebsiteIssuerService.Material issuer) throws Exception {
        validateValidity(request, issuer.chain());
        WebsiteIssuerService.verifyKey(issuer.privateKey(), issuer.certificate());
        SecureRandom random = new SecureRandom();
        KeyPairGenerator generator = KeyPairGenerator.getInstance(request.profile().keyAlgorithm(), PROVIDER);
        if (request.profile() == WebsiteProfile.EC_256) {
            generator.initialize(new ECGenParameterSpec("secp256r1"), random);
        } else {
            generator.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4), random);
        }
        KeyPair keys = generator.generateKeyPair();
        var subject = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, request.commonName()).build();
        var builder = new JcaX509v3CertificateBuilder(X500Name.getInstance(issuer.certificate().getSubjectX500Principal().getEncoded()),
                new BigInteger(159, random).setBit(158), Date.from(request.notBefore()), Date.from(request.notAfter()), subject, keys.getPublic());
        var extensions = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature
                | (request.profile() == WebsiteProfile.RSA_2048 ? KeyUsage.keyEncipherment : 0)));
        builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
        builder.addExtension(Extension.subjectKeyIdentifier, false, extensions.createSubjectKeyIdentifier(keys.getPublic()));
        builder.addExtension(Extension.authorityKeyIdentifier, false, extensions.createAuthorityKeyIdentifier(issuer.certificate()));
        List<GeneralName> names = new ArrayList<>();
        request.dnsNames().forEach(value -> names.add(new GeneralName(GeneralName.dNSName, value)));
        request.ipAddresses().forEach(value -> names.add(new GeneralName(GeneralName.iPAddress, value)));
        builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(names.toArray(GeneralName[]::new)));
        if (!request.crlUrls().isEmpty()) {
            DistributionPoint[] points = request.crlUrls().stream()
                    .map(url -> new DistributionPoint(new DistributionPointName(new GeneralNames(new GeneralName(GeneralName.uniformResourceIdentifier, url))),
                            null, null))
                    .toArray(DistributionPoint[]::new);
            builder.addExtension(Extension.cRLDistributionPoints, false, new CRLDistPoint(points));
        }
        var signer = new JcaContentSignerBuilder(signature(issuer.certificate())).setProvider(PROVIDER).build(issuer.privateKey());
        var certificate = new JcaX509CertificateConverter().setProvider(PROVIDER).getCertificate(builder.build(signer));
        certificate.verify(issuer.certificate().getPublicKey(), PROVIDER);
        return new Material(keys, certificate, issuer.chain());
    }

    public static String signature(X509Certificate issuer) {
        try {
            return SignatureAlgorithms.forKey(issuer.getPublicKey(), "SHA256withECDSA");
        } catch (IllegalArgumentException ex) {
            throw WebsiteRequest.invalid("issuer");
        }
    }

    public static Instant maximum(Instant start, List<X509Certificate> chain) {
        Instant result = start.atOffset(ZoneOffset.UTC).plusYears(5).toInstant();
        for (var certificate : chain) if (certificate.getNotAfter().toInstant().isBefore(result)) result = certificate.getNotAfter().toInstant();
        return result;
    }

    public static void validateValidity(WebsiteRequest request, List<X509Certificate> chain) throws Exception {
        WebsiteIssuerService.validateChain(chain, true);
        if (request.notAfter().isAfter(maximum(request.notBefore(), chain))) throw WebsiteRequest.invalid("validity");
        for (var certificate : chain) if (request.notBefore().isBefore(certificate.getNotBefore().toInstant())) throw WebsiteRequest.invalid("validity");
    }

    public static String pem(X509Certificate certificate) throws java.io.IOException {
        return IntermediateCertificateService.pem(certificate);
    }

}
