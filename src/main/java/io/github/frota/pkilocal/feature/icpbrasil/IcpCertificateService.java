package io.github.frota.pkilocal.feature.icpbrasil;

import io.github.frota.pkilocal.feature.website.WebsiteIssuerService;
import io.github.frota.pkilocal.feature.website.WebsiteCertificateService;
import org.bouncycastle.asn1.*;
import org.bouncycastle.asn1.x500.*;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.jcajce.*;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class IcpCertificateService {

    public static final Provider PROVIDER = WebsiteCertificateService.PROVIDER;
    static final ASN1ObjectIdentifier SOCIAL_NAME_OID = new ASN1ObjectIdentifier("2.16.76.1.4.3");

    public record Material(KeyPair keys, X509Certificate certificate, List<X509Certificate> issuers) {

        public Material {
            issuers = List.copyOf(issuers);
        }

    }

    public Material generate(IcpRequest request, WebsiteIssuerService.Material issuer) throws Exception {
        validateValidity(request, issuer.chain());
        WebsiteIssuerService.verifyKey(issuer.privateKey(), issuer.certificate());
        SecureRandom random = new SecureRandom();
        KeyPairGenerator generator = KeyPairGenerator.getInstance(request.profile().keyAlgorithm(), PROVIDER);
        if (request.profile() == IcpProfile.EC_256) {
            generator.initialize(new ECGenParameterSpec("brainpoolP256r1"), random);
        } else {
            generator.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4), random);
        }
        KeyPair keys = generator.generateKeyPair();
        var subject = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.C, "BR").addRDN(BCStyle.O, "ICP-Brasil");
        if (request.type().seal()) {
            subject.addRDN(BCStyle.SERIALNUMBER, new DERPrintableString(request.document()));
        } else {
            subject.addRDN(BCStyle.OU, (request.holder() == HolderType.CPF ? "e-CPF " : "e-CNPJ ") + request.type().label());
        }
        subject.addRDN(BCStyle.CN, request.holderName() + (request.type().seal() ? "" : ":" + request.document()));
        var builder = new JcaX509v3CertificateBuilder(X500Name.getInstance(issuer.certificate().getSubjectX500Principal().getEncoded()),
            new BigInteger(159, random).setBit(158), Date.from(request.notBefore()), Date.from(request.notAfter()), subject.build(), keys.getPublic());
        var extensions = new JcaX509ExtensionUtils();
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        int usage = KeyUsage.digitalSignature;
        if (!request.type().seal())
            usage |= KeyUsage.nonRepudiation | (request.profile() == IcpProfile.RSA_2048 ? KeyUsage.keyEncipherment : 0);
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(usage));
        builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(request.type().seal()
            ? new KeyPurposeId[]{
                KeyPurposeId.id_kp_clientAuth
            } : new KeyPurposeId[]{
                KeyPurposeId.id_kp_clientAuth, KeyPurposeId.id_kp_emailProtection
            }));
        builder.addExtension(Extension.subjectKeyIdentifier, false, extensions.createSubjectKeyIdentifier(keys.getPublic()));
        builder.addExtension(Extension.authorityKeyIdentifier, false, extensions.createAuthorityKeyIdentifier(issuer.certificate()));
        List<GeneralName> names = new ArrayList<>();
        if (request.holder() == HolderType.CPF) {
            names.add(other("1", personal(request.birthDate(), request.document())));
            names.add(other("5", "0".repeat(19) + " ".repeat(22)));
            names.add(other("6", "0".repeat(12)));
            if (!request.socialName().isEmpty())
                names.add(other(SOCIAL_NAME_OID, request.socialName()));
        } else {
            names.add(other("3", request.document()));
            if (!request.type().seal()) {
                names.add(other("2", request.responsibleName()));
                names.add(other("4", personal(request.responsibleBirthDate(), request.responsibleCpf())));
                names.add(other("7", "0".repeat(12)));
                names.add(other("8", request.holderName()));
            }
        }
        if (!request.email().isEmpty())
            names.add(new GeneralName(GeneralName.rfc822Name, request.email()));
        builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(names.toArray(GeneralName[]::new)));
        var oid = new ASN1ObjectIdentifier(request.policyOid());
        PolicyInformation policy = request.cpsUrl().isEmpty() ? new PolicyInformation(oid)
            : new PolicyInformation(oid, new DERSequence(new PolicyQualifierInfo(request.cpsUrl())));
        builder.addExtension(Extension.certificatePolicies, false, new CertificatePolicies(policy));
        if (!request.crlUrls().isEmpty()) {
            var points = request.crlUrls().stream().map(url -> new DistributionPoint(new DistributionPointName(
                new GeneralNames(new GeneralName(GeneralName.uniformResourceIdentifier, url))), null, null)).toArray(DistributionPoint[]::new);
            builder.addExtension(Extension.cRLDistributionPoints, false, new CRLDistPoint(points));
        }
        List<AccessDescription> access = new ArrayList<>();
        if (!request.caIssuersUrl().isEmpty())
            access.add(new AccessDescription(AccessDescription.id_ad_caIssuers, new GeneralName(GeneralName.uniformResourceIdentifier,
                request.caIssuersUrl())));
        if (!request.ocspUrl().isEmpty())
            access.add(new AccessDescription(AccessDescription.id_ad_ocsp, new GeneralName(GeneralName.uniformResourceIdentifier, request.ocspUrl())));
        if (!access.isEmpty())
            builder.addExtension(Extension.authorityInfoAccess, false, new AuthorityInformationAccess(access.toArray(AccessDescription[]::new)));
        var signer = new JcaContentSignerBuilder(signature(issuer.certificate())).setProvider(PROVIDER).build(issuer.privateKey());
        var certificate = new JcaX509CertificateConverter().setProvider(PROVIDER).getCertificate(builder.build(signer));
        certificate.verify(issuer.certificate().getPublicKey(), PROVIDER);
        return new Material(keys, certificate, issuer.chain());
    }

    private static GeneralName other(String suffix, String value) {
        return other(new ASN1ObjectIdentifier("2.16.76.1.3." + suffix), value);
    }

    private static GeneralName other(ASN1ObjectIdentifier oid, String value) {
        return new GeneralName(GeneralName.otherName, new OtherName(oid, new DEROctetString(value.getBytes(StandardCharsets.UTF_8))));
    }

    private static String personal(LocalDate birth, String cpf) {
        // Birth(8), CPF(11), NIS(11), RG(15), issuing authority/UF(10).
        return birth.format(DateTimeFormatter.ofPattern("ddMMyyyy")) + cpf + "0".repeat(26) + " ".repeat(10);
    }

    public static String signature(X509Certificate issuer) {
        return WebsiteCertificateService.signature(issuer);
    }

    public static Instant maximum(Instant start, CertificateType type, List<X509Certificate> chain) {
        Instant result = start.atOffset(ZoneOffset.UTC).plusYears(type.maximumYears()).toInstant();
        for (var certificate : chain)
            if (certificate.getNotAfter().toInstant().isBefore(result))
                result = certificate.getNotAfter().toInstant();
        return result;
    }

    public static void validateValidity(IcpRequest request, List<X509Certificate> chain) throws Exception {
        WebsiteIssuerService.validateChain(chain, true);
        if (request.notAfter().isAfter(maximum(request.notBefore(), request.type(), chain)))
            throw IcpRequest.invalid("validity");
        for (var certificate : chain)
            if (request.notBefore().isBefore(certificate.getNotBefore().toInstant()))
                throw IcpRequest.invalid("validity");
    }

    public static String pem(X509Certificate certificate) throws java.io.IOException {
        return WebsiteCertificateService.pem(certificate);
    }

}
