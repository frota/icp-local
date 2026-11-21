package io.github.frota.pkilocal.feature.icpbrasil;

import java.util.Locale;

/**
 * Normalizes presentation separators only; never discards unknown characters or leading zeroes.
 */
public final class BrazilianDocument {

    private BrazilianDocument() {
    }

    public static String normalize(String input, HolderType holder) {
        String value = input == null ? "" : input.strip().toUpperCase(Locale.ROOT).replaceAll("[. /-]", "");
        int base = holder == HolderType.CPF ? 9 : 12;
        if (!value.matches(holder == HolderType.CPF ? "[0-9]{11}" : "[A-Z0-9]{12}[0-9]{2}")
            || value.chars().distinct().count() == 1)
            throw IcpRequest.invalid("document");
        if (digit(value.substring(0, base), holder) != value.charAt(base) - '0'
            || digit(value.substring(0, base + 1), holder) != value.charAt(base + 1) - '0')
            throw IcpRequest.invalid("document");
        return value;
    }

    private static int digit(String base, HolderType holder) {
        int sum = 0, weight = 2;
        for (int i = base.length() - 1; i >= 0; i--) {
            sum += (base.charAt(i) - 48) * weight++;
            if (holder == HolderType.CNPJ && weight > 9)
                weight = 2;
        }
        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }

}
