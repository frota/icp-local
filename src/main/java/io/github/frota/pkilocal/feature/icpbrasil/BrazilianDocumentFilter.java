package io.github.frota.pkilocal.feature.icpbrasil;

import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Restricts partial input; check digits are validated when the request is submitted.
 */
final class BrazilianDocumentFilter extends DocumentFilter {

    private final Pattern allowed;

    BrazilianDocumentFilter(HolderType holder) {
        allowed = Pattern.compile(holder == HolderType.CPF ? "[0-9]{0,11}" : "[A-Z0-9]{0,12}[0-9]{0,2}");
    }

    @Override
    public void insertString(FilterBypass bypass, int offset, String text, AttributeSet attributes) throws BadLocationException {
        replace(bypass, offset, 0, text, attributes);
    }

    @Override
    public void replace(FilterBypass bypass, int offset, int length, String text, AttributeSet attributes) throws BadLocationException {
        String normalized = text == null ? "" : text.replaceAll("[. /-]", "");
        // Check ASCII before uppercasing so Unicode letters cannot turn into accepted ASCII characters
        if (!normalized.matches("[A-Za-z0-9]*"))
            return;

        normalized = normalized.toUpperCase(Locale.ROOT);
        String current = bypass.getDocument().getText(0, bypass.getDocument().getLength());
        String candidate = current.substring(0, offset) + normalized + current.substring(offset + length);
        if (allowed.matcher(candidate).matches())
            bypass.replace(offset, length, normalized, attributes);
    }

}
