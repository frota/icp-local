package io.github.frota.pkilocal.feature.icpbrasil;

public enum IcpProfile {

    EC_256("EC Brainpool P256r1 (256 bits)", "EC"), RSA_2048("RSA 2048", "RSA");
    private final String label, algorithm;

    IcpProfile(String label, String algorithm) {
        this.label = label;
        this.algorithm = algorithm;
    }

    public String keyAlgorithm() {
        return algorithm;
    }

    @Override
    public String toString() {
        return label;
    }

}
