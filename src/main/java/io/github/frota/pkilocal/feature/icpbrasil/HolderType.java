package io.github.frota.pkilocal.feature.icpbrasil;

public enum HolderType {

    CPF, CNPJ;

    public String directory() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public CertificateType[] types() {
        return this == CPF ? new CertificateType[]{
            CertificateType.A1, CertificateType.A3
        } : CertificateType.values();
    }

}
