package io.github.frota.pkilocal.feature.website;

import java.net.IDN;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.bouncycastle.util.IPAddress;

/** Public input only; secrets are transferred separately to the worker. */
public record WebsiteRequest(String name, String commonName, List<String> dnsNames, List<String> ipAddresses,
        Instant notBefore, Instant notAfter, WebsiteProfile profile, WebsiteIssuerService.Reference issuer, List<String> crlUrls) {

    public WebsiteRequest(String name, String commonName, List<String> dnsNames, List<String> ipAddresses,
            Instant notBefore, Instant notAfter, WebsiteProfile profile, WebsiteIssuerService.Reference issuer) {
        this(name, commonName, dnsNames, ipAddresses, notBefore, notAfter, profile, issuer, List.of());
    }

    public WebsiteRequest {
        crlUrls = crlUrls == null ? List.of() : crlUrls.stream().map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
        for (String url : crlUrls) {
            try {
                java.net.URI uri = new java.net.URI(url);
                if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                        || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || !url.equals(uri.toASCIIString()))
                    throw invalid("crl");
            } catch (java.net.URISyntaxException ex) {
                throw invalid("crl");
            }
        }
        name = validName(name);
        commonName = clean(commonName);
        if (commonName.isEmpty())
            throw invalid("cn");
        try {
            commonName = isIp(commonName) ? ip(commonName) : dns(commonName);
        } catch (IllegalArgumentException ex) {
            throw invalid("cn");
        }
        LinkedHashSet<String> dns = new LinkedHashSet<>(), ips = new LinkedHashSet<>();
        if (isIp(commonName)) {
            ips.add(commonName);
        } else {
            dns.add(commonName);
        }
        if (dnsNames != null)
            for (String value : dnsNames)
                if (!clean(value).isEmpty())
                    dns.add(dns(value));
        if (ipAddresses != null)
            for (String value : ipAddresses)
                if (!clean(value).isEmpty())
                    ips.add(ip(value));
        dnsNames = List.copyOf(dns); ipAddresses = List.copyOf(ips);
        if (notBefore != null)
            notBefore = notBefore.truncatedTo(ChronoUnit.SECONDS);
        if (notAfter != null)
            notAfter = notAfter.truncatedTo(ChronoUnit.SECONDS);
        if (notBefore == null || notAfter == null || !notAfter.isAfter(notBefore)
                || notBefore.atOffset(ZoneOffset.UTC).getYear() < 1950 || notAfter.atOffset(ZoneOffset.UTC).getYear() > 9999)
            throw invalid("validity");
        if (profile == null)
            throw invalid("profile");
        if (issuer == null || issuer.type() == null || issuer.id() == null)
            throw invalid("issuer");
    }

    public static String validName(String value) {
        String result = clean(value);
        if (result.isEmpty() || result.length() > 255 || result.chars().anyMatch(Character::isISOControl)) throw invalid("name");
        return result;
    }

    static String dns(String value) {
        String result = clean(value);
        boolean wildcard = result.startsWith("*.");
        if (wildcard)
            result = result.substring(2);

        try {
            result = IDN.toASCII(result, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ex) {
            throw invalid("dns");
        }

        if (result.endsWith(".")) result = result.substring(0, result.length() - 1);
        if (result.isEmpty() || result.length() + (wildcard ? 2 : 0) > 253 || isIp(result)
                || result.matches("[0-9.]+")) throw invalid("dns");
        for (String label : result.split("\\.", -1))
            if (!label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) throw invalid("dns");
        return wildcard ? "*." + result : result;
    }

    static boolean isIp(String value) {
        return IPAddress.isValid(value);
    }

    static String ip(String value) {
        String result = clean(value);
        if (!isIp(result) || result.contains("%")) throw invalid("ip");
        // Parse numeric literals with BC; no DNS lookup, even for malformed input.
        var encoded = new org.bouncycastle.asn1.x509.GeneralName(org.bouncycastle.asn1.x509.GeneralName.iPAddress, result);
        byte[] bytes = org.bouncycastle.asn1.ASN1OctetString.getInstance(encoded.getName()).getOctets();
        try {
            return java.net.InetAddress.getByAddress(bytes).getHostAddress();
        } catch (java.net.UnknownHostException ex) {
            throw invalid("ip");
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    public static IllegalArgumentException invalid(String field) {
        return new IllegalArgumentException("website.validation." + field);
    }

}
