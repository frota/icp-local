package io.github.frota.pkilocal.feature.icpbrasil;

import static io.github.frota.pkilocal.ui.Messages.text;

public enum CertificateType {

    A1("1", 1), A3("3", 5), SE_S("201", 1), SE_H("202", 5);
    private final String arc;
    private final int years;

    CertificateType(String arc, int years) {
        this.arc = arc;
        this.years = years;
    }

    public boolean seal() {
        return this == SE_S || this == SE_H;
    }

    public boolean simulatedHardware() {
        return this == A3 || this == SE_H;
    }

    public int maximumYears() {
        return years;
    }

    public String policyArc() {
        return "2.16.76.1.2." + arc;
    }

    public String defaultPolicy() {
        return policyArc() + ".0";
    }

    public String label() {
        return name().replace('_', '-');
    }

    @Override
    public String toString() {
        return text("icp.type." + name());
    }

}
