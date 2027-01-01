package net.hl.compiler.parser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lossless concrete-syntax document (SPEC §4, §10, §19): the original text is partitioned into tokens and trivia with spans,
 * lines and columns. Concatenating every token text reproduces the input byte-for-byte, including comments, whitespace,
 * text blocks and constructs the compiler does not know yet (which stay opaque punctuation tokens). Incremental edits
 * create a new document from the edited text while every untouched span stays identical.
 */
public final class HLosslessCST {
    private HLosslessCST() {
    }

    public enum Kind {
        TRIVIA, COMMENT, IDENTIFIER, NUMBER, STRING, CHARACTER, PUNCTUATION
    }

    public static final class Token {
        public final Kind kind;
        public final String text;
        public final int start;
        public final int end;
        public final int line;
        public final int column;

        Token(Kind kind, String text, int start, int line, int column) {
            this.kind = kind;
            this.text = text;
            this.start = start;
            this.end = start + text.length();
            this.line = line;
            this.column = column;
        }

        @Override
        public String toString() {
            return kind + "(" + line + ":" + column + ")[" + start + "," + end + "]=" + text;
        }
    }

    public static final class Document {
        private final String text;
        private final List<Token> tokens;

        Document(String text, List<Token> tokens) {
            this.text = text;
            this.tokens = Collections.unmodifiableList(tokens);
        }

        public String text() {
            return text;
        }

        public List<Token> tokens() {
            return tokens;
        }

        /** byte-exact reconstruction from the token stream */
        public String toText() {
            StringBuilder sb = new StringBuilder(text.length());
            for (Token t : tokens) {
                sb.append(t.text);
            }
            return sb.toString();
        }

        /** replace [start, end) and return a reparsed document; all spans outside the edit keep their offsets when lengths do not shift */
        public Document edit(int start, int end, String replacement) {
            if (start < 0 || end < start || end > text.length()) {
                throw new IndexOutOfBoundsException("invalid edit [" + start + "," + end + ") for length " + text.length());
            }
            String r = replacement == null ? "" : replacement;
            return parse(text.substring(0, start) + r + text.substring(end));
        }

        public Token tokenAt(int offset) {
            for (Token t : tokens) {
                if (offset >= t.start && offset < t.end) {
                    return t;
                }
            }
            return null;
        }
    }

    public static Document parse(String source) {
        String s = source == null ? "" : source;
        List<Token> out = new ArrayList<>();
        int i = 0;
        int line = 1;
        int col = 1;
        int n = s.length();
        while (i < n) {
            int start = i;
            int startLine = line;
            int startCol = col;
            char c = s.charAt(i);
            Kind kind;
            if (Character.isWhitespace(c)) {
                kind = Kind.TRIVIA;
                while (i < n && Character.isWhitespace(s.charAt(i))) {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                kind = Kind.COMMENT;
                i += 2;
                while (i < n && s.charAt(i) != '\n' && s.charAt(i) != '\r') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                kind = Kind.COMMENT;
                i += 2;
                while (i + 1 < n && !(s.charAt(i) == '*' && s.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
            } else if (c == '"' && s.startsWith("\"\"\"", i)) {
                kind = Kind.STRING;
                i += 3;
                while (i < n && !s.startsWith("\"\"\"", i)) {
                    if (s.charAt(i) == '\\' && i + 1 < n) {
                        i++;
                    }
                    i++;
                }
                i = Math.min(n, i + 3);
            } else if (c == '"') {
                kind = Kind.STRING;
                i++;
                while (i < n) {
                    char d = s.charAt(i++);
                    if (d == '\\' && i < n) {
                        i++;
                    } else if (d == '"') {
                        break;
                    }
                }
            } else if (c == '\'') {
                kind = Kind.CHARACTER;
                i++;
                while (i < n) {
                    char d = s.charAt(i++);
                    if (d == '\\' && i < n) {
                        i++;
                    } else if (d == '\'') {
                        break;
                    }
                }
            } else if (Character.isJavaIdentifierStart(c) || c == '_') {
                kind = Kind.IDENTIFIER;
                i++;
                while (i < n && Character.isJavaIdentifierPart(s.charAt(i))) {
                    i++;
                }
            } else if (Character.isDigit(c)) {
                kind = Kind.NUMBER;
                i++;
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) {
                    i++;
                }
            } else {
                kind = Kind.PUNCTUATION;
                i += Character.isHighSurrogate(c) && i + 1 < n && Character.isLowSurrogate(s.charAt(i + 1)) ? 2 : 1;
            }
            String tokenText = s.substring(start, i);
            out.add(new Token(kind, tokenText, start, startLine, startCol));
            for (int k = 0; k < tokenText.length(); k++) {
                char d = tokenText.charAt(k);
                if (d == '\n') {
                    line++;
                    col = 1;
                } else if (d != '\r') {
                    col++;
                }
            }
        }
        return new Document(s, out);
    }
}
