package net.hl.lsp.api;

import java.util.Objects;

public record Diagnostic(Range range, DiagnosticSeverity severity, String code, String source, String message) {

    public Diagnostic {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
    }

    public static Diagnostic error(Range range, String code, String message) {
        return new Diagnostic(range, DiagnosticSeverity.ERROR, code, "hadra-lang", message);
    }

    public static Diagnostic warning(Range range, String code, String message) {
        return new Diagnostic(range, DiagnosticSeverity.WARNING, code, "hadra-lang", message);
    }

    public static Diagnostic info(Range range, String code, String message) {
        return new Diagnostic(range, DiagnosticSeverity.INFORMATION, code, "hadra-lang", message);
    }

    public static Diagnostic hint(Range range, String code, String message) {
        return new Diagnostic(range, DiagnosticSeverity.HINT, code, "hadra-lang", message);
    }
}
