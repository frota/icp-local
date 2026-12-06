package io.github.frota.pkilocal.crypto;

import java.security.PublicKey;

/** Selects signatures from the signing key, independently of its certificate's own signature. */
public final class SignatureAlgorithms {

    private SignatureAlgorithms() {
    }

    public static String forKey(PublicKey key, String ecSignature) {
        return switch (key.getAlgorithm()) {
            case "RSA" -> "SHA256withRSA";
            case "EC", "ECDSA" -> ecSignature;
            case "ML-DSA-65" -> "ML-DSA-65";
            case "ML-DSA-87" -> "ML-DSA-87";
            default -> throw new IllegalArgumentException("Unsupported signing key algorithm: " + key.getAlgorithm());
        };
    }

}
