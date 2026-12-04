package io.github.frota.pkilocal.feature.icpbrasil;

import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.OtherName;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;

public final class IcpCertificateNames {

    private IcpCertificateNames() {
    }

    public static String socialName(X509Certificate certificate) {
        byte[] extension = certificate.getExtensionValue(Extension.subjectAlternativeName.getId());
        if (extension == null)
            return "";
        try {
            var names = GeneralNames.getInstance(ASN1OctetString.getInstance(extension).getOctets());
            for (var name : names.getNames()) {
                if (name.getTagNo() != GeneralName.otherName)
                    continue;
                var other = OtherName.getInstance(name.getName());
                if (IcpCertificateService.SOCIAL_NAME_OID.equals(other.getTypeID())) {
                    byte[] value = ASN1OctetString.getInstance(other.getValue()).getOctets();
                    String decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(value)).toString().strip();
                    return decoded.chars().anyMatch(Character::isISOControl) ? "" : decoded;
                }
            }
        } catch (IllegalArgumentException | IllegalStateException | CharacterCodingException ex) {
            return "";
        }
        return "";
    }
}
