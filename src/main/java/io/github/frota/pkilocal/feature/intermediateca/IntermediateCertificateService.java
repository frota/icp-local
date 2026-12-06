package io.github.frota.pkilocal.feature.intermediateca;

import io.github.frota.pkilocal.crypto.SignatureAlgorithms;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jcajce.spec.MLDSAParameterSpec;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.StringWriter;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.Date;

public final class IntermediateCertificateService {

    // Explicit provider: Brainpool must not depend on the host JDK's curve support.
    public static final Provider PROVIDER = new BouncyCastleProvider();

    public record Material(KeyPair keys, X509Certificate certificate, X509Certificate issuer) {

    }

    public Material generate(IntermediateRequest request, io.github.frota.pkilocal.feature.rootca.RootRepository.Issuer issuer) throws Exception {
        validateValidity(request, issuer.certificate());
        SecureRandom random = new SecureRandom();
        KeyPairGenerator generator = KeyPairGenerator.getInstance(request.profile().keyAlgorithm(), PROVIDER);
        switch (request.profile()) {
            case RSA_2048 -> generator.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4), random);
            case EC_384 -> generator.initialize(new ECGenParameterSpec("secp384r1"), random);
            case ML_DSA_65 -> generator.initialize(MLDSAParameterSpec.ml_dsa_65, random);
        }
        KeyPair keys = generator.generateKeyPair();
        var name = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.C, request.country());
        if (!request.organization().isEmpty())
            name.addRDN(BCStyle.O, request.organization());
        if (!request.organizationalUnit().isEmpty())
            name.addRDN(BCStyle.OU, request.organizationalUnit());
        var subject = name.addRDN(BCStyle.CN, request.commonName()).build();
        var builder = new JcaX509v3CertificateBuilder(org.bouncycastle.asn1.x500.X500Name.getInstance(issuer.certificate().getSubjectX500Principal().getEncoded()), new BigInteger(159, random).setBit(158), Date.from(request.notBefore()),
                Date.from(request.notAfter()), subject, keys.getPublic());
        var extensions = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(0)); // new BasicConstraints(0) for pathLenConstraint = 0
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        builder.addExtension(Extension.subjectKeyIdentifier, false, extensions.createSubjectKeyIdentifier(keys.getPublic()));
        builder.addExtension(Extension.authorityKeyIdentifier, false, extensions.createAuthorityKeyIdentifier(issuer.certificate()));
        if (!request.crlUrls().isEmpty()) {
            DistributionPoint[] points = request.crlUrls().stream()
                    .map(url -> new DistributionPoint(new DistributionPointName(new GeneralNames(new GeneralName(GeneralName.uniformResourceIdentifier, url))),
                            null, null))
                    .toArray(DistributionPoint[]::new);
            builder.addExtension(Extension.cRLDistributionPoints, false, new CRLDistPoint(points));
        }
        if (!request.policyOid().isEmpty()) {
            var oid = new ASN1ObjectIdentifier(request.policyOid());
            PolicyInformation policy = request.cpsUrl().isEmpty() ? new PolicyInformation(oid)
                    : new PolicyInformation(oid, new DERSequence(new PolicyQualifierInfo(request.cpsUrl())));
            builder.addExtension(Extension.certificatePolicies, false, new CertificatePolicies(policy));
        }
        var signer = new JcaContentSignerBuilder(signature(issuer.certificate())).setProvider(PROVIDER).build(issuer.privateKey());
        X509Certificate certificate = new JcaX509CertificateConverter().setProvider(PROVIDER).getCertificate(builder.build(signer));
        certificate.verify(issuer.certificate().getPublicKey(), PROVIDER);
        return new Material(keys, certificate, issuer.certificate());
    }

    public static String signature(X509Certificate issuer) {
        try {
            return SignatureAlgorithms.forKey(issuer.getPublicKey(), "SHA384withECDSA");
        } catch (IllegalArgumentException ex) {
            throw IntermediateRequest.invalid("issuer");
        }
    }

    public static java.time.Instant maximum(java.time.Instant start, X509Certificate issuer) {
        var tenYears = start.atOffset(java.time.ZoneOffset.UTC).plusYears(10).toInstant();
        return tenYears.isBefore(issuer.getNotAfter().toInstant()) ? tenYears : issuer.getNotAfter().toInstant();
    }

    public static void validateValidity(IntermediateRequest request, X509Certificate issuer) throws Exception {
        issuer.checkValidity();
        if (issuer.getBasicConstraints() < 1 || issuer.getKeyUsage() == null || !issuer.getKeyUsage()[5])
            throw IntermediateRequest.invalid("issuer");
        if (request.notBefore().isBefore(issuer.getNotBefore().toInstant()) || request.notAfter().isAfter(maximum(request.notBefore(), issuer)))
            throw IntermediateRequest.invalid("validity");
    }

    public static String pem(X509Certificate certificate) throws java.io.IOException {
        StringWriter output = new StringWriter();
        try (var writer = new org.bouncycastle.openssl.jcajce.JcaPEMWriter(output)) {
            writer.writeObject(certificate);
        }
        return output.toString();
    }

}
