package net.hl.ide.hl4nb.editor.lexer;

import java.util.logging.Level;
import java.util.logging.Logger;
import net.thevpc.jeep.JToken;
import net.thevpc.jeep.JTokenizer;
import org.netbeans.api.lexer.Token;
import org.netbeans.spi.lexer.Lexer;
import org.netbeans.spi.lexer.LexerInput;
import org.netbeans.spi.lexer.LexerRestartInfo;

/**
 * NetBeans lexer adapter. It never returns a zero-length token and always covers
 * the complete input, even when the underlying tokenizer reports an error.
 */
public class HLnbLexer implements Lexer<HLnbToken> {

    private static final Logger LOG = Logger.getLogger(HLnbLexer.class.getName());

    private final LexerRestartInfo<HLnbToken> info;
    private final HLnbLexerInputJTokenizerReader reader;
    private final HLnbLanguageHierarchy hierarchy;
    private final JTokenizer jTokenizer;
    private boolean failed;
    private boolean errorLogged;

    public HLnbLexer(LexerRestartInfo<HLnbToken> info, HLnbLanguageHierarchy hierarchy) {
        this.info = info;
        this.hierarchy = hierarchy;
        this.reader = new HLnbLexerInputJTokenizerReader(info.input());
        JTokenizer tokenizer = null;
        try {
            tokenizer = hierarchy.tokenizer(reader);
        } catch (Throwable ex) {
            failed = true;
            logFailure(ex);
        }
        this.jTokenizer = tokenizer;
    }

    @Override
    public Token<HLnbToken> nextToken() {
        if (failed || jTokenizer == null) {
            return nextErrorToken();
        }
        reader.startToken();
        JToken token;
        try {
            token = jTokenizer.next();
        } catch (Throwable ex) {
            failed = true;
            logFailure(ex);
            if (reader.currentLength() > 0) {
                return info.tokenFactory().createToken(hierarchy.getErrorToken());
            }
            return nextErrorToken();
        }

        if (token == null || token.isEOF()) {
            if (reader.currentLength() > 0) {
                // The tokenizer stopped after consuming characters. Do not lose them.
                return info.tokenFactory().createToken(hierarchy.getErrorToken());
            }
            return null;
        }
        if (reader.currentLength() == 0) {
            // Defensive: ensure every token advances the LexerInput.
            int c = reader.read();
            if (c == LexerInput.EOF) {
                return null;
            }
            return info.tokenFactory().createToken(hierarchy.getErrorToken());
        }
        HLnbToken id = hierarchy.getToken(token);
        if ("identifier".equals(id.primaryCategory()) && "type".equals(reader.currentText())
                && reader.nextIsBlankThenWordStart()) {
            id = hierarchy.getContextKeywordToken();
        }
        return info.tokenFactory().createToken(id);
    }

    private Token<HLnbToken> nextErrorToken() {
        reader.startToken();
        int c = reader.read();
        if (c == LexerInput.EOF) {
            return null;
        }
        return info.tokenFactory().createToken(hierarchy.getErrorToken());
    }

    private void logFailure(Throwable ex) {
        if (!errorLogged) {
            errorLogged = true;
            LOG.log(Level.WARNING, "HadraLang lexer failed, highlighting rest of file as error", ex);
        }
    }

    @Override
    public Object state() {
        // Returning null makes NetBeans re-lex from the start of the document
        // after edits. It is less incremental than a tokenizer snapshot, but it
        // is always correct for nested interpolated strings and error recovery.
        return null;
    }

    @Override
    public void release() {
    }
}
