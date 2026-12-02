package io.github.frota.pkilocal.feature.icpbrasil;

import io.github.frota.pkilocal.feature.website.WebsiteIssuerService;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;

import java.net.URI;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Public input only; passwords are transferred separately to the worker.
 */
public record IcpRequest(String name, HolderType holder, CertificateType type, String holderName, String socialName, String document,
                         LocalDate birthDate, String responsibleName, String responsibleCpf, LocalDate responsibleBirthDate, String email,
                         Instant notBefore, Instant notAfter, IcpProfile profile, WebsiteIssuerService.Reference issuer,
                         String policyOid, String cpsUrl, List<String> crlUrls, String caIssuersUrl, String ocspUrl) {

    public IcpRequest {
        name = required(name, "name");
        if (holder == null || type == null || (holder == HolderType.CPF && type.seal()))
            throw invalid("type");
        holderName = required(holderName, "holderName");
        socialName = holder == HolderType.CPF ? clean(socialName) : "";
        if (!socialName.isEmpty())
            socialName = required(socialName, "socialName");
        document = BrazilianDocument.normalize(document, holder);
        email = type.seal() ? "" : clean(email);
        if (!email.isEmpty() && (!email.matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?") || email.length() > 254))
            throw invalid("email");
        if (holder == HolderType.CPF) {
            validateBirth(birthDate, "birthDate");
        } else {
            birthDate = null;
        }
        if (holder == HolderType.CNPJ && !type.seal()) {
            responsibleName = required(responsibleName, "responsibleName");
            try {
                responsibleCpf = BrazilianDocument.normalize(responsibleCpf, HolderType.CPF);
            } catch (IllegalArgumentException ex) {
                throw invalid("responsibleCpf");
            }
            validateBirth(responsibleBirthDate, "responsibleBirthDate");
        } else {
            responsibleName = "";
            responsibleCpf = "";
            responsibleBirthDate = null;
        }
        if (notBefore != null)
            notBefore = notBefore.truncatedTo(ChronoUnit.SECONDS);
        if (notAfter != null)
            notAfter = notAfter.truncatedTo(ChronoUnit.SECONDS);
        if (notBefore == null || notAfter == null || !notAfter.isAfter(notBefore)
                || notBefore.atOffset(ZoneOffset.UTC).getYear() < 1950 || notAfter.atOffset(ZoneOffset.UTC).getYear() > 9999
                || notAfter.isAfter(notBefore.atOffset(ZoneOffset.UTC).plusYears(type.maximumYears()).toInstant()))
            throw invalid("validity");
        if (profile == null)
            throw invalid("profile");
        if (issuer == null || issuer.type() == null || issuer.id() == null)
            throw invalid("issuer");
        policyOid = clean(policyOid);
        if (policyOid.isEmpty())
            policyOid = type.defaultPolicy();
        try {
            var oid = new ASN1ObjectIdentifier(policyOid);
            if (!oid.on(new ASN1ObjectIdentifier(type.policyArc())))
                throw invalid("policy");
        } catch (IllegalArgumentException ex) {
            throw invalid("policy");
        }
        cpsUrl = url(cpsUrl, "cps");
        caIssuersUrl = url(caIssuersUrl, "caIssuers");
        ocspUrl = url(ocspUrl, "ocsp");
        crlUrls = crlUrls == null ? List.of() : crlUrls.stream().map(s -> url(s, "crl")).filter(s -> !s.isEmpty()).distinct().toList();
    }

    public IcpRequest(String name, HolderType holder, CertificateType type, String holderName, String document,
                      LocalDate birthDate, String responsibleName, String responsibleCpf, LocalDate responsibleBirthDate, String email,
                      Instant notBefore, Instant notAfter, IcpProfile profile, WebsiteIssuerService.Reference issuer,
                      String policyOid, String cpsUrl, List<String> crlUrls, String caIssuersUrl, String ocspUrl) {
        this(name, holder, type, holderName, "", document, birthDate, responsibleName, responsibleCpf, responsibleBirthDate,
            email, notBefore, notAfter, profile, issuer, policyOid, cpsUrl, crlUrls, caIssuersUrl, ocspUrl);
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    public static String required(String value, String field) {
        String result = clean(value);
        if (result.isEmpty() || result.length() > 255 || result.chars().anyMatch(Character::isISOControl))
            throw invalid(field);
        return result;
    }

    private static void validateBirth(LocalDate date, String field) {
        if (date == null || date.getYear() < 1900 || date.isAfter(LocalDate.now()))
            throw invalid(field);
    }

    private static String url(String value, String field) {
        value = clean(value);
        if (value.isEmpty())
            return value;
        try {
            URI uri = new URI(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || !value.equals(uri.toASCIIString()))
                throw invalid(field);
        } catch (java.net.URISyntaxException ex) {
            throw invalid(field);
        }
        return value;
    }

    public static IllegalArgumentException invalid(String field) {
        return new IllegalArgumentException("icp.validation." + field);
    }

}
