package net.hl.ide.hl4nb.editor.parser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

import net.thevpc.jeep.JCompilationUnit;
import net.thevpc.jeep.JCompilerLog;
import net.thevpc.jeep.JContext;
import net.thevpc.jeep.log.JSourceMessage;
import org.netbeans.modules.csl.api.Error;
import org.netbeans.modules.csl.api.Severity;
import org.netbeans.modules.csl.spi.DefaultError;
import org.netbeans.modules.csl.spi.ParserResult;
import org.netbeans.modules.parsing.api.Snapshot;

/**
 * Immutable result of one parse. Never exposes mutable parser state and never
 * throws while building diagnostics.
 */
public class HLnbParserResult extends ParserResult {

    private volatile boolean valid = true;
    private final JContext hcontext;
    private final JCompilationUnit compilationUnit;
    private final List<Error> errors;
    private final String sourceText;

    public HLnbParserResult(Snapshot snapshot, JContext hcontext, JCompilationUnit compilationUnit,
            JCompilerLog log, Throwable failure, String sourceText) {
        super(snapshot);
        this.hcontext = hcontext;
        this.compilationUnit = compilationUnit;
        this.sourceText = sourceText == null ? "" : sourceText;

        List<Error> found = new ArrayList<>();
        if (log != null) {
            try {
                int index = 0;
                for (JSourceMessage message : log) {
                    try {
                        Error error = HLnbDiagnostics.toError(message,
                                snapshot == null ? null : safeFileObject(snapshot),
                                this.sourceText.length(), index++);
                        if (error != null) {
                            found.add(error);
                        }
                    } catch (Throwable ignored) {
                        // A single malformed message must not hide the rest.
                    }
                }
            } catch (Throwable ignored) {
                // log iteration failure: keep whatever we have
            }
        }
        if (failure != null) {
            String text = failure.getMessage();
            if (text == null || text.isEmpty()) {
                text = failure.getClass().getName();
            }
            String description = "HadraLang parser failure: " + text;
            found.add(DefaultError.createDefaultError(
                    "HL_INTERNAL_ERROR",
                    "HadraLang parser failure",
                    description,
                    snapshot == null ? null : safeFileObject(snapshot),
                    0,
                    0,
                    true,
                    Severity.ERROR));
        }
        this.errors = Collections.unmodifiableList(found);
    }

    private static org.openide.filesystems.FileObject safeFileObject(Snapshot snapshot) {
        try {
            return snapshot.getSource().getFileObject();
        } catch (Throwable ex) {
            return null;
        }
    }

    @Override
    public List<? extends Error> getDiagnostics() {
        return errors;
    }

    public JContext getHcontext() throws org.netbeans.modules.parsing.spi.ParseException {
        if (!valid) {
            throw new org.netbeans.modules.parsing.spi.ParseException();
        }
        return hcontext;
    }

    public JCompilationUnit getCompilationUnit() throws org.netbeans.modules.parsing.spi.ParseException {
        if (!valid) {
            throw new org.netbeans.modules.parsing.spi.ParseException();
        }
        return compilationUnit;
    }

    /** Returns the text of the snapshot, or an empty string. */
    public String getSourceText() {
        return sourceText;
    }

    /** Returns the original snapshot without throwing. */
    public Snapshot snapshot() {
        return getSnapshot();
    }

    @Override
    protected void invalidate() {
        valid = false;
    }
}
