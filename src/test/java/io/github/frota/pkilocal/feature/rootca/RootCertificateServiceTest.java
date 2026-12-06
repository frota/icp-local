package io.github.frota.pkilocal.feature.rootca;

import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.X509CertificateHolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.security.interfaces.*;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RootCertificateServiceTest {

    static RootRequest request(RootProfile profile) {
        return new RootRequest("Raiz de teste", "AC Raiz, Teste + São Paulo", "br", "ICP-Local", "Laboratório", Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2046-01-01T00:00:00Z"), profile, List.of("https://example.com/root.crl", "http://example.org/backup.crl"), "2.16.76.1.1.0",
                "https://example.com/cps.pdf");
    }

    @ParameterizedTest
    @EnumSource(RootProfile.class)
    void generatesVerifiableRootWithRequestedExtensions(RootProfile profile) throws Exception {
        var request = request(profile);
        var material = new RootCertificateService().generate(request);
        var cert = material.certificate();
        assertEquals(cert.getSubjectX500Principal(), cert.getIssuerX500Principal());
        cert.verify(cert.getPublicKey(), RootCertificateService.PROVIDER);
        assertEquals(3, cert.getVersion());
        assertEquals(request.notBefore(), cert.getNotBefore().toInstant());
        assertEquals(request.notAfter(), cert.getNotAfter().toInstant());
        assertTrue(cert.getSerialNumber().signum() > 0);
        assertTrue(cert.getSerialNumber().toByteArray().length <= 20);
        assertTrue(cert.getSubjectX500Principal().getName().contains("São Paulo"));
        assertEquals(Integer.MAX_VALUE, cert.getBasicConstraints());
        assertEquals(Set.of("2.5.29.19", "2.5.29.15"), cert.getCriticalExtensionOIDs());
        assertTrue(cert.getKeyUsage()[5]);
        assertTrue(cert.getKeyUsage()[6]);
        assertFalse(cert.getKeyUsage()[0]);
        assertEquals(switch (profile) {
            case RSA_4096 -> "1.2.840.113549.1.1.13";
            case EC_512 -> "1.2.840.10045.4.3.4";
            case ML_DSA_87 -> "2.16.840.1.101.3.4.3.19";
        }, cert.getSigAlgOID());
        if (profile == RootProfile.RSA_4096) {
            assertEquals(4096, ((RSAPublicKey) cert.getPublicKey()).getModulus().bitLength());
        } else if (profile == RootProfile.EC_512) {
            assertNamedBrainpool(cert);
            var keyInfo = PrivateKeyInfo.getInstance(material.keys().getPrivate().getEncoded());
            assertEquals(new ASN1ObjectIdentifier("1.3.36.3.3.2.8.1.1.13"), keyInfo.getPrivateKeyAlgorithm().getParameters());
        }
        if (profile == RootProfile.ML_DSA_87) {
            assertEquals("ML-DSA-87", cert.getPublicKey().getAlgorithm());
            var publicInfo = SubjectPublicKeyInfo.getInstance(cert.getPublicKey().getEncoded());
            assertEquals("2.16.840.1.101.3.4.3.19", publicInfo.getAlgorithm().getAlgorithm().getId());
            assertNull(publicInfo.getAlgorithm().getParameters());
            assertEquals("2.16.840.1.101.3.4.3.19", PrivateKeyInfo.getInstance(material.keys().getPrivate().getEncoded())
                    .getPrivateKeyAlgorithm().getAlgorithm().getId());
        }
        var crls = CRLDistPoint.getInstance(ASN1OctetString.getInstance(cert.getExtensionValue("2.5.29.31")).getOctets());
        assertEquals(2, crls.getDistributionPoints().length);
        assertEquals(request.crlUrls().get(0),
                GeneralNames.getInstance(crls.getDistributionPoints()[0].getDistributionPoint().getName()).getNames()[0].getName().toString());
        var policies = CertificatePolicies.getInstance(ASN1OctetString.getInstance(cert.getExtensionValue("2.5.29.32")).getOctets());
        assertEquals(request.policyOid(), policies.getPolicyInformation()[0].getPolicyIdentifier().getId());
        assertEquals(request.cpsUrl(),
                PolicyQualifierInfo.getInstance(policies.getPolicyInformation()[0].getPolicyQualifiers().getObjectAt(0)).getQualifier().toString());
        byte[] ski = SubjectKeyIdentifier.getInstance(ASN1OctetString.getInstance(cert.getExtensionValue("2.5.29.14")).getOctets()).getKeyIdentifier();
        byte[] aki = AuthorityKeyIdentifier.getInstance(ASN1OctetString.getInstance(cert.getExtensionValue("2.5.29.35")).getOctets()).getKeyIdentifier();
        assertArrayEquals(ski, aki);
    }

    static void assertNamedBrainpool(X509Certificate certificate) throws Exception {
        assertEquals(512, ((ECPublicKey) certificate.getPublicKey()).getParams().getCurve().getField().getFieldSize());
        var info = new X509CertificateHolder(certificate.getEncoded()).getSubjectPublicKeyInfo();
        var parameters = info.getAlgorithm().getParameters().toASN1Primitive();
        assertEquals(new ASN1ObjectIdentifier("1.3.36.3.3.2.8.1.1.13"), parameters);
    }

    @Test
    void omitsOptionalExtensionsAndAcceptsPolicyWithoutCps() throws Exception {
        var r = request(RootProfile.EC_512);
        var noPolicy = new RootRequest(r.name(), r.commonName(), "BR", "", "", r.notBefore(), r.notAfter(), r.profile(), List.of(), "", "");
        var service = new RootCertificateService();
        var cert = service.generate(noPolicy).certificate();
        assertNull(cert.getExtensionValue("2.5.29.31"));
        assertNull(cert.getExtensionValue("2.5.29.32"));
        var onlyPolicy = new RootRequest(r.name(), r.commonName(), "BR", "", "", r.notBefore(), r.notAfter(), r.profile(), List.of(), r.policyOid(), "");
        assertNotNull(service.generate(onlyPolicy).certificate().getExtensionValue("2.5.29.32"));
    }

}
