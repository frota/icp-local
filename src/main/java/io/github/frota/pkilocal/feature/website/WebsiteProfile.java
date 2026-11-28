package io.github.frota.pkilocal.feature.website;

public enum WebsiteProfile {

    EC_256  ("EC P-256 (256 bits)", "EC"),
    RSA_2048("RSA 2048",            "RSA");

    private final String label, algorithm;

    WebsiteProfile(String label, String algorithm) {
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
