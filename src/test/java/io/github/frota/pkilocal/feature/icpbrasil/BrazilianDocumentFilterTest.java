package io.github.frota.pkilocal.feature.icpbrasil;

import org.junit.jupiter.api.Test;

import javax.swing.text.BadLocationException;
import javax.swing.text.PlainDocument;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BrazilianDocumentFilterTest {

    @Test
    void cpfNormalizesPastePreservesLeadingZeroesAndLimitsTyping() throws Exception {
        var document = document(HolderType.CPF);
        document.insertString(0, " 012.345.678-90 ", null);
        assertText("01234567890", document);
        document.insertString(document.getLength(), "1", null);
        assertText("01234567890", document);
        document.replace(0, document.getLength(), "123456789012", null);
        assertText("01234567890", document);
    }

    @Test
    void invalidCharactersRejectTheEntireEdit() throws Exception {
        for (HolderType holder : HolderType.values()) {
            var document = document(holder);
            document.insertString(0, "123", null);
            for (String input : List.of("4!5", "é", "ß", "１２", "٤", "\t", "\n", "_", "@")) {
                document.replace(0, 1, input, null);
                assertText("123", document);
                document.insertString(1, input, null);
                assertText("123", document);
            }
        }
        var cpf = document(HolderType.CPF);
        cpf.insertString(0, "123", null);
        cpf.replace(0, 1, "a", null);
        assertText("123", cpf);
    }

    @Test
    void cnpjAcceptsNumericAndAlphanumericPaste() throws Exception {
        var document = document(HolderType.CNPJ);
        document.insertString(0, "04.252.011/0001-10", null);
        assertText("04252011000110", document);
        document.replace(0, document.getLength(), "12.abc.345/01de-35", null);
        assertText("12ABC34501DE35", document);
        document.insertString(document.getLength(), "6", null);
        assertText("12ABC34501DE35", document);
        document.replace(0, document.getLength(), "12ABC34501DE356", null);
        assertText("12ABC34501DE35", document);
    }

    @Test
    void cnpjRequiresNumericCheckDigitPositionsDuringTypingAndMiddleEdits() throws Exception {
        var document = document(HolderType.CNPJ);
        document.insertString(0, "12abc34501de", null);
        assertText("12ABC34501DE", document);
        document.insertString(12, "a", null);
        assertText("12ABC34501DE", document);
        document.insertString(12, "3", null);
        document.insertString(13, "b", null);
        assertText("12ABC34501DE3", document);
        document.insertString(13, "5", null);
        document.replace(12, 1, "a", null);
        assertText("12ABC34501DE35", document);
        document.remove(13, 1);
        document.insertString(0, "1", null);
        assertText("12ABC34501DE3", document);
    }

    @Test
    void selectionReplacementDeletionAndClearingRemainAvailable() throws Exception {
        for (HolderType holder : HolderType.values()) {
            var document = document(holder);
            document.insertString(0, "01234567890", null);
            document.replace(3, 3, "999", null);
            assertText("01299967890", document);
            document.remove(3, 3);
            assertText("01267890", document);
            document.insertString(3, "345", null);
            assertText("01234567890", document);
            document.replace(0, document.getLength(), null, null);
            assertText("", document);
            document.insertString(0, "0", null);
            document.remove(0, 1);
            assertText("", document);
        }
    }

    private static PlainDocument document(HolderType holder) {
        var document = new PlainDocument();
        document.setDocumentFilter(new BrazilianDocumentFilter(holder));
        return document;
    }

    private static void assertText(String expected, PlainDocument document) throws BadLocationException {
        assertEquals(expected, document.getText(0, document.getLength()));
    }

}
