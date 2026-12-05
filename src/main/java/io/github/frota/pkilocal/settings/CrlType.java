package io.github.frota.pkilocal.settings;

import java.util.List;

/** Independent CRL preferences for each certificate form. */
public enum CrlType {
    ROOT_CA("http://example.com/crlDistributionPointUri.crl"),
    INTERMEDIATE_CA("http://example.com/crlDistributionPointUri.crl"),
    WEBSITE("http://example.com/example.crl"),
    ICP_CPF("http://icp-brasil.example.com.br/repositorio/lcr/example/LatestCRL.crl",
            "http://icp-brasil2.example.com.br/repositorio/lcr/example/LatestCRL.crl"),
    ICP_CNPJ("http://icp-brasil.example.com.br/ac-example/lcr-ac-example.crl",
            "http://icp-brasil2.example.com.br/ac-example/lcr-ac-example.crl");

    private final List<String> defaults;

    CrlType(String... defaults) {
        this.defaults = List.of(defaults);
    }

    public List<String> defaults() {
        return defaults;
    }
}
