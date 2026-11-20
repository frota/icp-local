package io.github.frota.pkilocal.feature.intermediateca;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** Contains public input only. Passwords are passed separately and never retained here. */
public record IntermediateRequest(String name, String commonName, String country, String organization, String organizationalUnit, Instant notBefore, Instant notAfter,
        IntermediateProfile profile, List<String> crlUrls, String policyOid, String cpsUrl, java.util.UUID issuerId) {

    public IntermediateRequest {
        if (issuerId == null) throw invalid("issuer");
        name = required(name, "name");
        commonName = required(commonName, "cn");
        country = required(country, "country").toUpperCase(Locale.ROOT);
        if (!country.matches("[A-Z]{2}"))
            throw invalid("country");
        organization = clean(organization);
        organizationalUnit = clean(organizationalUnit);
        if (organization.length() > 255 || organization.chars().anyMatch(Character::isISOControl))
            throw invalid("organization");
        if (organizationalUnit.length() > 255 || organizationalUnit.chars().anyMatch(Character::isISOControl))
            throw invalid("unit");
        // X.509 validity has second precision; reject intervals that disappear on encoding.
        if (notBefore != null)
            notBefore = notBefore.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        if (notAfter != null)
            notAfter = notAfter.truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        if (notBefore == null || notAfter == null || !notAfter.isAfter(notBefore))
            throw invalid("validity");
        if (notBefore.atOffset(java.time.ZoneOffset.UTC).getYear() < 1950 || notAfter.atOffset(java.time.ZoneOffset.UTC).getYear() > 9999)
            throw invalid("validity");
        if (profile == null)
            throw invalid("profile");
        crlUrls = crlUrls == null ? List.of() : crlUrls.stream().map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
        for (String url : crlUrls)
            validateUrl(url, "crl");
        policyOid = clean(policyOid);
        cpsUrl = clean(cpsUrl);
        if (!policyOid.isEmpty()) {
            try {
                new ASN1ObjectIdentifier(policyOid);
            } catch (IllegalArgumentException ex) {
                throw invalid("policy");
            }
        }
        if (!cpsUrl.isEmpty()) {
            validateUrl(cpsUrl, "cps");
            if (policyOid.isEmpty())
                throw invalid("policy");
        }
    }

    public static IllegalArgumentException invalid(String field) {
        return new IllegalArgumentException("intermediate.validation." + field);
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static String required(String value, String field) {
        String result = clean(value);
        if (result.isEmpty() || result.length() > 255 || result.chars().anyMatch(Character::isISOControl))
            throw invalid(field);
        return result;
    }

    private static void validateUrl(String value, String field) {
        try {
            URI uri = new URI(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getFragment() != null || !value.equals(uri.toASCIIString()))
                throw invalid(field);
        } catch (java.net.URISyntaxException ex) {
            throw invalid(field);
        }
    }

}
