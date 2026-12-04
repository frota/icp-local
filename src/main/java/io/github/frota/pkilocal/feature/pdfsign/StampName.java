package io.github.frota.pkilocal.feature.pdfsign;

import io.github.frota.pkilocal.feature.icpbrasil.IcpCertificateNames;

import java.security.cert.X509Certificate;
import java.util.regex.Pattern;

import static io.github.frota.pkilocal.ui.Messages.text;

record StampName(String name, String civilName, String document) {

    private static final Pattern DOCUMENT = Pattern.compile(
            "[0-9]{11}|[0-9]{3}\\.[0-9]{3}\\.[0-9]{3}-[0-9]{2}|[A-Z0-9]{12}[0-9]{2}"
                    + "|[A-Z0-9]{2}\\.[A-Z0-9]{3}\\.[A-Z0-9]{3}/[A-Z0-9]{4}-[0-9]{2}", Pattern.CASE_INSENSITIVE);

    static StampName from(X509Certificate certificate) {
        if (certificate == null)
            return new StampName(text("pdf.stamp.holder"), "", "");
        return from(PdfSigningService.holder(certificate), IcpCertificateNames.socialName(certificate));
    }

    static StampName from(String commonName, String socialName) {
        String name = commonName.strip();
        String document = "";
        int separator = name.lastIndexOf(':');
        if (separator > 0) {
            String suffix = name.substring(separator + 1).strip();
            if (DOCUMENT.matcher(suffix).matches()) {
                document = suffix;
                name = name.substring(0, separator).stripTrailing();
            }
        }
        return socialName.isEmpty() ? new StampName(name, "", document) : new StampName(socialName, name, document);
    }

    String display(boolean showDocument) {
        return showDocument && !document.isEmpty() ? name + ":" + document : name;
    }
}
