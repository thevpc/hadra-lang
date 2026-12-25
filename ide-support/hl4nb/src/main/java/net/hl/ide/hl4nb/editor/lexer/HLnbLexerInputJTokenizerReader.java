package net.hl.ide.hl4nb.editor.lexer;

import net.thevpc.jeep.JTokenizerReader;
import org.netbeans.spi.lexer.LexerInput;

/**
 * Adapts NetBeans' incremental LexerInput to Jeep's pull reader, recording the
 * characters read for the current token. This lets the lexer guarantee forward
 * progress even if the third-party tokenizer throws or returns a zero-width
 * token.
 */
public class HLnbLexerInputJTokenizerReader implements JTokenizerReader {

    private final LexerInput input;
    private final StringBuilder current = new StringBuilder();

    public HLnbLexerInputJTokenizerReader(LexerInput input) {
        this.input = input;
    }

    @Override
    public int read() {
        int c = input.read();
        if (c != LexerInput.EOF) {
            current.append((char) c);
        }
        return c;
    }

    @Override
    public void unread(char c) {
        input.backup(1);
        if (current.length() > 0) {
            current.setLength(current.length() - 1);
        }
    }

    @Override
    public void unread(char[] c) {
        int n = c == null ? 0 : c.length;
        if (n == 0) {
            return;
        }
        input.backup(n);
        current.setLength(Math.max(0, current.length() - n));
    }

    void startToken() {
        current.setLength(0);
    }

    int currentLength() {
        return current.length();
    }

    String currentText() {
        return current.toString();
    }

    boolean hasMoreInput() {
        // Peek one character without making it part of the current token.
        int c = input.read();
        if (c == LexerInput.EOF) {
            return false;
        }
        input.backup(1);
        return true;
    }
}
