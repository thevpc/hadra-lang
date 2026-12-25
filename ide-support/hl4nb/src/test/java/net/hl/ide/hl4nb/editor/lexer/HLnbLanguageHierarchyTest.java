package net.hl.ide.hl4nb.editor.lexer;

import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import net.thevpc.jeep.JToken;
import net.thevpc.jeep.JTokenConfigBuilder;
import net.thevpc.jeep.JTokenizer;
import net.thevpc.jeep.JTokens;
import net.thevpc.jeep.impl.tokens.DefaultJTokenizerReader;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbLanguageHierarchyTest {

    private HLnbLanguageHierarchy hierarchy() {
        return new HLnbLanguageHierarchy();
    }

    private JTokenizer tokenizer(String text) {
        JTokens tokens = HadraLanguageSingleton.HADRA_LANGUAGE.tokens();
        return tokens.of(new DefaultJTokenizerReader(new StringReader(text)),
                new JTokenConfigBuilder(tokens.config()));
    }

    @Test
    public void realIdentifiersKeepIdentifierCategoryAndOrdinal() {
        HLnbLanguageHierarchy hierarchy = hierarchy();
        JTokenizer tokenizer = tokenizer("Int complex Complex matrix Matrix vector Vector x");
        Map<String, HLnbToken> byImage = new HashMap<>();
        JToken token;
        while (!(token = tokenizer.next()).isEOF()) {
            if (token.isWhiteSpace()) {
                continue;
            }
            byImage.put(token.image, hierarchy.getToken(token));
        }
        for (String image : new String[]{"Int", "complex", "Complex", "matrix", "Matrix", "vector", "Vector", "x"}) {
            HLnbToken hl = byImage.get(image);
            assertNotNull(hl, image);
            assertEquals("identifier", hl.primaryCategory(), image);
            assertEquals(1, hl.ordinal(), image);
        }
    }

    @Test
    public void mainTokenCategoriesAreMapped() {
        HLnbLanguageHierarchy hierarchy = hierarchy();
        JTokenizer tokenizer = tokenizer("int x = 12; // c\n\"s\" println(x);");
        Map<String, String> categoryByImage = new HashMap<>();
        JToken token;
        while (!(token = tokenizer.next()).isEOF()) {
            if (token.isWhiteSpace()) {
                continue;
            }
            categoryByImage.put(token.image, hierarchy.getToken(token).primaryCategory());
        }
        assertEquals("keyword", categoryByImage.get("int"));
        assertEquals("identifier", categoryByImage.get("x"));
        assertEquals("operator", categoryByImage.get("="));
        assertEquals("number", categoryByImage.get("12"));
        assertEquals("separator", categoryByImage.get(";"));
        assertEquals("string", categoryByImage.get("\"s\""));
        assertTrue(categoryByImage.get("// c\n").contains("comment"),
                String.valueOf(categoryByImage.get("// c\n")));
    }

    @Test
    public void unknownTokenFallsBackToDefault() {
        HLnbLanguageHierarchy hierarchy = hierarchy();
        assertEquals("default", hierarchy.getToken(-123456).primaryCategory());
        assertEquals("errors", hierarchy.getErrorToken().primaryCategory());
    }
}
