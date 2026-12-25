package net.hl.ide.hl4nb.editor.parser;

import net.hl.compiler.core.HadraLanguage;
import net.thevpc.jeep.DefaultJCompilationUnit;
import net.thevpc.jeep.JContext;
import net.thevpc.jeep.source.JTextSourceFactory;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbSilentCompilerLogTest {

    @Test
    public void syntaxErrorsAreCollectedWithoutRequiringANutsWorkspace() {
        JContext context = HadraLanguage.getSingleton().newContext();
        HLnbSilentCompilerLog log = new HLnbSilentCompilerLog();
        context.log(log);
        DefaultJCompilationUnit unit = new DefaultJCompilationUnit(
                JTextSourceFactory.fromString("int x=4;\nlen(\n", "test.hl"), context);
        assertNotNull(unit.getAst());
        // The old HCompilerLog printed via NSession.of() and threw here.
        assertTrue(log.getErrorCount() > 0 || log.getWarningCount() > 0);
    }

    @Test
    public void validSourceHasNoErrors() {
        JContext context = HadraLanguage.getSingleton().newContext();
        HLnbSilentCompilerLog log = new HLnbSilentCompilerLog();
        context.log(log);
        new DefaultJCompilationUnit(
                JTextSourceFactory.fromString("fun void main(String[] args) {\n println(\"ok\");\n}\n",
                        "test.hl"), context);
        assertEquals(0, log.getErrorCount());
    }
}
