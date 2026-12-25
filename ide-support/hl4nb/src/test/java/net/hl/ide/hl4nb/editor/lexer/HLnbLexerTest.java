package net.hl.ide.hl4nb.editor.lexer;

import org.junit.jupiter.api.Test;
import org.netbeans.api.lexer.Token;
import org.netbeans.api.lexer.TokenHierarchy;
import org.netbeans.api.lexer.TokenSequence;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbLexerTest {

    @Test
    public void lexerProducesContiguousTokensCoveringTheWholeInput() {
        String text = ""
                + "package com.example:demo#1.0;\n"
                + "fun void main(String[] args) {\n"
                + "  int x = 12;\n"
                + "  String s = $\"hello ${x}!\";\n"
                + "  // comment\n"
                + "  println(s);\n"
                + "}\n"
                + "/* unclosed comment";
        TokenHierarchy<CharSequence> hierarchy = TokenHierarchy.create(text,
                HLnbLanguageHierarchy.getLanguage());
        @SuppressWarnings("unchecked")
        TokenSequence<HLnbToken> sequence = (TokenSequence<HLnbToken>) hierarchy.tokenSequence();
        assertNotNull(sequence);
        int expectedOffset = 0;
        int tokens = 0;
        while (sequence.moveNext()) {
            Token<HLnbToken> token = sequence.token();
            assertEquals(expectedOffset, sequence.offset(), "gap/overlap before token " + token.text());
            assertTrue(token.length() > 0, "zero-length token " + token);
            expectedOffset += token.length();
            tokens++;
        }
        assertEquals(text.length(), expectedOffset);
        assertTrue(tokens > 10);
    }

    @Test
    public void lexerStillCoversInputAfterMalformedTokens() {
        String text = "int x = ;\n\"unterminated\n@@@ $$$";
        TokenHierarchy<CharSequence> hierarchy = TokenHierarchy.create(text,
                HLnbLanguageHierarchy.getLanguage());
        @SuppressWarnings("unchecked")
        TokenSequence<HLnbToken> sequence = (TokenSequence<HLnbToken>) hierarchy.tokenSequence();
        assertNotNull(sequence);
        int covered = 0;
        while (sequence.moveNext()) {
            assertTrue(sequence.token().length() > 0);
            covered += sequence.token().length();
        }
        assertEquals(text.length(), covered);
    }
}
