package net.hl.ide.hl4nb.editor.parser;

import java.util.logging.Level;
import net.thevpc.jeep.log.JSourceMessage;
import net.thevpc.jeep.source.JTextSourceToken;
import org.netbeans.modules.csl.api.Error;
import org.netbeans.modules.csl.api.Severity;
import org.netbeans.modules.csl.spi.DefaultError;
import org.openide.filesystems.FileObject;

/**
 * Converts Jeep source messages into NetBeans errors. All offsets are clamped
 * to the current snapshot so a malformed/third-party token can never produce an
 * invalid highlight range.
 */
public final class HLnbDiagnostics {

    private HLnbDiagnostics() {
    }

    public static Severity severityFor(Level level) {
        if (level == null) {
            return null;
        }
        int value = level.intValue();
        if (value >= Level.SEVERE.intValue()) {
            return Severity.ERROR;
        }
        if (value >= Level.WARNING.intValue()) {
            return Severity.WARNING;
        }
        if (value >= Level.INFO.intValue()) {
            return Severity.INFO;
        }
        return null;
    }

    public static Error toError(JSourceMessage message, FileObject file, int textLength, int index) {
        return toError(message, file, textLength, index, offset -> offset);
    }

    public static Error toError(JSourceMessage message, FileObject file, int textLength, int index,
            java.util.function.IntUnaryOperator toOriginal) {
        Severity severity = severityFor(message == null ? null : message.getLevel());
        if (severity == null) {
            return null;
        }
        String description = safeText(message);
        String displayName = firstLine(description);
        if (displayName.length() > 160) {
            displayName = displayName.substring(0, 157) + "...";
        }
        if (displayName.isEmpty()) {
            displayName = "HadraLang diagnostic";
        }
        String id = message == null ? null : message.getId();
        if (id == null || id.isEmpty()) {
            id = "HL_DIAGNOSTIC";
        }

        JTextSourceToken token = message == null ? null : message.getToken();
        long rawStart = token == null ? -1 : token.getStartCharacterNumber();
        long rawEnd = token == null ? -1 : token.getEndCharacterNumber();
        if (rawStart >= 0 && toOriginal != null) {
            rawStart = toOriginal.applyAsInt((int) rawStart);
        }
        if (rawEnd >= 0 && toOriginal != null) {
            rawEnd = toOriginal.applyAsInt((int) rawEnd);
        }
        boolean lineError = rawStart < 0 || rawEnd < 0;
        int start;
        int end;
        if (lineError) {
            start = 0;
            end = 0;
        } else {
            start = clamp(rawStart, textLength);
            end = clamp(rawEnd, textLength);
            if (end < start) {
                end = start;
            }
            if (end == start && start < textLength) {
                end = start + 1;
            }
        }
        String key = id + ":" + start + ":" + end + ":" + index;
        return DefaultError.createDefaultError(key, displayName, description, file, start, end, lineError, severity);
    }

    public static int clamp(long offset, int textLength) {
        if (offset <= 0) {
            return 0;
        }
        int max = Math.max(0, textLength);
        return offset >= max ? max : (int) offset;
    }

    public static String safeText(JSourceMessage message) {
        if (message == null) {
            return "Unknown HadraLang diagnostic";
        }
        try {
            String text = message.getMessage() == null ? null : message.getMessage().getText();
            if (text != null && !text.trim().isEmpty()) {
                return text;
            }
        } catch (Throwable ignored) {
            // fall through to toString
        }
        try {
            String text = message.toString(false);
            if (text != null && !text.trim().isEmpty()) {
                return text;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return "Unknown HadraLang diagnostic";
    }

    private static String firstLine(String text) {
        if (text == null) {
            return "";
        }
        int nl = text.indexOf('\n');
        String first = nl >= 0 ? text.substring(0, nl) : text;
        return first.trim();
    }
}
