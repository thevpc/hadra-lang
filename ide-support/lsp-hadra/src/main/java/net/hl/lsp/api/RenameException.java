package net.hl.lsp.api;

/**
 * A rename that is refused on purpose (name clash, symbol not renamable...).
 * The message starts with a stable {@code HL-E-RENAME-*} code.
 */
public final class RenameException extends RuntimeException {

    private final String code;

    public RenameException(String code, String message) {
        super(code + ": " + message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
