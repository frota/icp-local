package io.github.frota.pkilocal.feature.intermediateca;

public enum IntermediateProfile {

    RSA_2048("RSA 2048", "RSA"),
    EC_384("EC P-384 (384 bits, curva nomeada)", "EC"),
    ML_DSA_65("ML-DSA-65 (pós-quântico)", "ML-DSA");

    private final String label;
    private final String keyAlgorithm;

    IntermediateProfile(String label, String keyAlgorithm) {
        this.label = label;
        this.keyAlgorithm = keyAlgorithm;
    }

    public String keyAlgorithm() {
        return keyAlgorithm;
    }

    @Override
    public String toString() {
        return label;
    }

}
