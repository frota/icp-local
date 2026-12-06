package io.github.frota.pkilocal.feature.rootca;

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

public final class RootCertificateService {

    // Explicit provider: Brainpool must not depend on the host JDK's curve support.
    public static final Provider PROVIDER = new BouncyCastleProvider();

    public record Material(KeyPair keys, X509Certificate certificate) {

    }

    public Material generate(RootRequest request) throws Exception {
        SecureRandom random = new SecureRandom();
        KeyPairGenerator generator = KeyPairGenerator.getInstance(request.profile().keyAlgorithm(), PROVIDER);
        switch (request.profile()) {
            case RSA_4096 -> generator.initialize(new RSAKeyGenParameterSpec(4096, RSAKeyGenParameterSpec.F4), random);
            case EC_512 -> generator.initialize(new ECGenParameterSpec("brainpoolP512r1"), random);
            case ML_DSA_87 -> generator.initialize(MLDSAParameterSpec.ml_dsa_87, random);
        }
        KeyPair keys = generator.generateKeyPair();
        var name = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.C, request.country());
        if (!request.organization().isEmpty())
            name.addRDN(BCStyle.O, request.organization());
        if (!request.organizationalUnit().isEmpty())
            name.addRDN(BCStyle.OU, request.organizationalUnit());
        var subject = name.addRDN(BCStyle.CN, request.commonName()).build();
        var builder = new JcaX509v3CertificateBuilder(subject, new BigInteger(159, random).setBit(158), Date.from(request.notBefore()),
                Date.from(request.notAfter()), subject, keys.getPublic());
        var extensions = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        builder.addExtension(Extension.subjectKeyIdentifier, false, extensions.createSubjectKeyIdentifier(keys.getPublic()));
        builder.addExtension(Extension.authorityKeyIdentifier, false, extensions.createAuthorityKeyIdentifier(keys.getPublic()));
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
        var signer = new JcaContentSignerBuilder(request.profile().signature()).setProvider(PROVIDER).build(keys.getPrivate());
        X509Certificate certificate = new JcaX509CertificateConverter().setProvider(PROVIDER).getCertificate(builder.build(signer));
        certificate.verify(keys.getPublic(), PROVIDER);
        return new Material(keys, certificate);
    }

    public static String pem(X509Certificate certificate) throws java.io.IOException {
        StringWriter output = new StringWriter();
        try (var writer = new org.bouncycastle.openssl.jcajce.JcaPEMWriter(output)) {
            writer.writeObject(certificate);
        }
        return output.toString();
    }

}
