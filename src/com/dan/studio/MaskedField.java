package com.dan.studio;

import java.util.Arrays;

import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;

import com.dan.ftextfield.FTextfield;

/**
 * Ein Feld für Passwörter im Aussehen der übrigen Felder: Es zeigt Punkte, die Zeichen stehen getrennt davon und lassen
 * sich weder kopieren noch ausschneiden.
 */
final class MaskedField extends FTextfield {

    private static final long serialVersionUID = 1L;
    private static final char DOT = '\u2022';

    private final transient StringBuilder secret = new StringBuilder();

    MaskedField() {
        ((AbstractDocument) getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String text, AttributeSet a) throws BadLocationException {
                replace(fb, offset, 0, text, a);
            }

            @Override
            public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
                secret.delete(offset, offset + length);
                fb.remove(offset, length);
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet a) throws BadLocationException {
                String t = text == null ? "" : text;
                secret.replace(offset, offset + length, t);
                char[] dots = new char[t.length()];
                Arrays.fill(dots, DOT);
                fb.replace(offset, length, new String(dots), a);
            }
        });
    }

    /** Die eingegebenen Zeichen; das Feld gehört danach dem Aufrufer. */
    char[] getPassword() {
        char[] out = new char[secret.length()];
        secret.getChars(0, out.length, out, 0);
        return out;
    }

    @Override
    public void copy() {
        // Ein Passwort verlässt das Feld nicht
    }

    @Override
    public void cut() {
        // Ein Passwort verlässt das Feld nicht
    }
}
