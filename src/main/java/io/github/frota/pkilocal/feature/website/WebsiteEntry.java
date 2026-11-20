package io.github.frota.pkilocal.feature.website;

import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.UUID;

public record WebsiteEntry(UUID id, String name, Instant created, X509Certificate certificate, String problem) {

    public boolean damaged() {
        return certificate == null;
    }

}
