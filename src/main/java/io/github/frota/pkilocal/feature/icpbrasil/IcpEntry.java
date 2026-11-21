package io.github.frota.pkilocal.feature.icpbrasil;

import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.UUID;

public record IcpEntry(UUID id, String name, Instant created, X509Certificate certificate, CertificateType type, String problem) {

    public boolean damaged() {
        return certificate == null;
    }

}
