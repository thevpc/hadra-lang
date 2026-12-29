package net.hl.ide.hl4nb.editor.lexer;

import java.io.StringReader;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import net.hl.compiler.core.HTokenId;
import net.hl.compiler.core.HTokenTTypes;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.thevpc.jeep.JToken;
import net.thevpc.jeep.JTokenConfigBuilder;
import net.thevpc.jeep.JTokenType;
import net.thevpc.jeep.JTokenizer;
import net.thevpc.jeep.JTokenizerReader;
import net.thevpc.jeep.JTokens;
import net.thevpc.jeep.core.tokens.JTokenDef;
import net.thevpc.jeep.impl.tokens.DefaultJTokenizerReader;
import org.netbeans.api.lexer.Language;
import org.netbeans.spi.lexer.LanguageHierarchy;
import org.netbeans.spi.lexer.Lexer;
import org.netbeans.spi.lexer.LexerRestartInfo;

/**
 * Maps the Jeep/HadraLang tokenizer vocabulary to NetBeans token categories.
 *
 * The previous implementation used the token image as a key for a handful of
 * fake "special words" (string, Int, Complex, ...). That re-classified ordinary
 * identifiers and even changed their token ordinal. All real identifiers are
 * now left untouched and every token definition (including interpolated string
 * states) is mapped explicitly.
 */
public class HLnbLanguageHierarchy extends LanguageHierarchy<HLnbToken> {

    private static final Logger LOG = Logger.getLogger(HLnbLanguageHierarchy.class.getName());

    public static final String MIME_TYPE = "text/x-hl";
    public static final int DEFAULT_TOKEN_ID = 0;
    /**
     * Token id used for characters the underlying tokenizer failed to consume.
     * It is deliberately outside the range used by Jeep definitions.
     */
    static final int ERROR_TOKEN_ID = 1_000_000;
    /**
     * Token id for contextual words such as {@code type}: they are plain identifiers for the
     * tokenizer (not reserved), but are highlighted as keywords when used as a declaration head.
     */
    static final int CONTEXT_KEYWORD_ID = 1_000_001;

    private static final Language<HLnbToken> LANGUAGE = new HLnbLanguageHierarchy().language();

    private final Map<Integer, HLnbToken> tokens = new LinkedHashMap<>();
    private final Map<Integer, HLnbToken> tokensByOrdinal = new HashMap<>();
    private final HLnbToken defaultToken;
    private final HLnbToken errorToken;
    private final HLnbToken contextKeywordToken;
    private final java.util.List<HLnbToken> tokenIds;

    public static Language<HLnbToken> getLanguage() {
        return LANGUAGE;
    }

    public HLnbLanguageHierarchy() {
        // Always reserve a safe fallback token.
        defaultToken = new HLnbToken(DEFAULT_TOKEN_ID, "default", "DEFAULT");
        tokens.put(DEFAULT_TOKEN_ID, defaultToken);
        tokensByOrdinal.put(DEFAULT_TOKEN_ID, defaultToken);

        JTokenizer template = tokenizerTemplate();
        if (template != null) {
            for (JTokenDef def : template.getTokenDefinitions()) {
                if (def == null || def.id == HTokenId.EOF) {
                    continue;
                }
                // The same id can occur in several lexer states (e.g. IDENTIFIER
                // in normal and interpolated-string states). Keep the first one.
                if (tokensByOrdinal.containsKey(def.id)) {
                    continue;
                }
                HLnbToken token = new HLnbToken(def.id, categoryFor(def), def.idName);
                tokens.put(def.id, token);
                tokensByOrdinal.put(def.id, token);
            }
        }
        errorToken = new HLnbToken(ERROR_TOKEN_ID, "errors", "ERROR");
        tokensByOrdinal.put(ERROR_TOKEN_ID, errorToken);
        contextKeywordToken = new HLnbToken(CONTEXT_KEYWORD_ID, "keyword", "CONTEXT_KEYWORD");
        tokensByOrdinal.put(CONTEXT_KEYWORD_ID, contextKeywordToken);
        tokenIds = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(tokensByOrdinal.values()));
    }

    private static String categoryFor(JTokenDef def) {
        switch (def.ttype) {
            case JTokenType.TT_WHITESPACE:
                return "whitespace";
            case JTokenType.TT_LINE_COMMENTS:
            case JTokenType.TT_BLOCK_COMMENTS:
                return "comment";
            case JTokenType.TT_NUMBER:
                return "number";
            case JTokenType.TT_KEYWORD:
                return "keyword";
            case JTokenType.TT_IDENTIFIER:
            case JTokenType.TT_DOLLAR_VAR:
                return "identifier";
            case JTokenType.TT_OPERATOR:
                return "operator";
            case JTokenType.TT_SEPARATOR:
            case JTokenType.TT_GROUP_SEPARATOR:
                return "separator";
            case JTokenType.TT_STRING:
            case JTokenType.TT_TEMPORAL:
            case JTokenType.TT_REGEX:
            case JTokenType.TT_STRING_INTERP:
                return "string";
            case JTokenType.TT_ERROR:
                return "errors";
            case HTokenTTypes.TT_SUPERSCRIPT:
                return "operator";
            default:
                // Some literal/group tokens are identified by id rather than a
                // dedicated ttype in older Jeep versions.
                if (def.id == HTokenId.LEFT_CURLY_BRACKET
                        || def.id == HTokenId.STRING_INTERP_DOLLAR_START
                        || def.id == HTokenId.STRING_INTERP_DOLLAR_END) {
                    return "separator";
                }
                return "default";
        }
    }

    public JTokenizer tokenizerTemplate() {
        try {
            return tokenizer(new DefaultJTokenizerReader(new StringReader("")));
        } catch (Throwable ex) {
            LOG.log(Level.WARNING, "Unable to create HadraLang tokenizer template", ex);
            return null;
        }
    }

    public JTokenizer tokenizer(JTokenizerReader reader) {
        JTokens tokens = HadraLanguageSingleton.HADRA_LANGUAGE.tokens();
        return tokens.of(reader, new JTokenConfigBuilder(tokens.config()));
    }

    @Override
    protected Collection<HLnbToken> createTokenIds() {
        return tokenIds;
    }

    @Override
    protected Lexer<HLnbToken> createLexer(LexerRestartInfo<HLnbToken> lri) {
        return new HLnbLexer(lri, this);
    }

    @Override
    protected String mimeType() {
        return MIME_TYPE;
    }

    /** Returns the token id for a token produced by the Hadra tokenizer. */
    public HLnbToken getToken(JToken token) {
        if (token == null) {
            return defaultToken;
        }
        if (token.isError()) {
            return errorToken;
        }
        int id = token.def != null ? token.def.id : token.id();
        return getToken(id);
    }

    public HLnbToken getToken(int id) {
        HLnbToken token = tokensByOrdinal.get(id);
        return token == null ? defaultToken : token;
    }

    public HLnbToken getContextKeywordToken() {
        return contextKeywordToken;
    }

    public HLnbToken getErrorToken() {
        return errorToken;
    }

    public HLnbToken getDefaultToken() {
        return defaultToken;
    }
}
