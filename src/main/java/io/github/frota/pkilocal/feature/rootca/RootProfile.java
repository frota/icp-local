package io.github.frota.pkilocal.feature.rootca;

public enum RootProfile {

    RSA_4096("RSA 4096 / SHA-512 com RSA", "RSA", "SHA512withRSA"),
    EC_512("EC Brainpool P512r1 (512 bits, curva nomeada) / ECDSA com SHA-512", "EC", "SHA512withECDSA"),
    ML_DSA_87("ML-DSA-87 (pós-quântico)", "ML-DSA", "ML-DSA-87");

    private final String label;
    private final String keyAlgorithm;
    private final String signature;

    RootProfile(String label, String keyAlgorithm, String signature) {
        this.label = label;
        this.keyAlgorithm = keyAlgorithm;
        this.signature = signature;
    }

    public String keyAlgorithm() {
        return keyAlgorithm;
    }

    public String signature() {
        return signature;
    }

    @Override
    public String toString() {
        return label;
    }

}
