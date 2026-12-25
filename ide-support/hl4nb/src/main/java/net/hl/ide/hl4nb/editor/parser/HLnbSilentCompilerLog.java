package net.hl.ide.hl4nb.editor.parser;

import net.thevpc.jeep.DefaultJCompilerLog;
import net.thevpc.jeep.log.JSourceMessage;

/**
 * Compiler log suitable for IDE parsing.
 *
 * The build tool's default log writes every diagnostic through a Nuts session.
 * That is fine on the command line but inside NetBeans there is no Nuts
 * workspace, so the first syntax error used to throw
 * {@code NDetachedEmptyOptionalException} while the parser was merely trying to
 * report it. Diagnostics are still collected by the super class; only printing
 * is suppressed.
 */
public class HLnbSilentCompilerLog extends DefaultJCompilerLog {

    @Override
    public void printlnMessage(JSourceMessage jSourceMessage) {
        // intentionally empty: diagnostics are surfaced through ParserResult
    }

    @Override
    public void printFooter() {
        // intentionally empty
    }
}
