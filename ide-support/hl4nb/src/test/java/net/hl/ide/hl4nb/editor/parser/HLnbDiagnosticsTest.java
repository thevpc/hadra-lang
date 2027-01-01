package net.hl.ide.hl4nb.editor.parser;

import java.util.logging.Level;
import net.thevpc.jeep.JToken;
import net.thevpc.jeep.log.JSourceMessage;
import org.junit.jupiter.api.Test;
import org.netbeans.modules.csl.api.Error;
import org.netbeans.modules.csl.api.Severity;
import static org.junit.jupiter.api.Assertions.*;

public class HLnbDiagnosticsTest {

    @Test
    public void severityMappingMatchesNetBeansLevels() {
        assertEquals(Severity.ERROR, HLnbDiagnostics.severityFor(Level.SEVERE));
        assertEquals(Severity.WARNING, HLnbDiagnostics.severityFor(Level.WARNING));
        assertEquals(Severity.INFO, HLnbDiagnostics.severityFor(Level.INFO));
        assertNull(HLnbDiagnostics.severityFor(Level.FINE));
        assertNull(HLnbDiagnostics.severityFor(null));
    }

    @Test
    public void offsetsAreClampedAndInvalidTokenIsLineError() {
        JToken token = new JToken();
        token.startCharacterNumber = 8;
        token.endCharacterNumber = 50;
        JSourceMessage message = JSourceMessage.error("E1", "group", token, "bad token");
        Error error = HLnbDiagnostics.toError(message, null, 10, 0);
        assertNotNull(error);
        assertEquals(Severity.ERROR, error.getSeverity());
        assertEquals(8, error.getStartPosition());
        assertEquals(10, error.getEndPosition());
        assertFalse(error.isLineError());

        JToken noOffsets = new JToken();
        noOffsets.startCharacterNumber = -1;
        noOffsets.endCharacterNumber = -1;
        Error lineError = HLnbDiagnostics.toError(
                JSourceMessage.warning("W1", "group", noOffsets, "line warning"), null, 10, 1);
        assertNotNull(lineError);
        assertEquals(Severity.WARNING, lineError.getSeverity());
        assertTrue(lineError.isLineError());
        assertEquals(0, lineError.getStartPosition());
        assertEquals(0, lineError.getEndPosition());
    }

    @Test
    public void diagnosticOffsetsCanBeMappedBackToEditorText() {
        JToken token = new JToken();
        token.startCharacterNumber = 8;
        token.endCharacterNumber = 11;
        JSourceMessage message = JSourceMessage.error("E2", "group", token, "bad token");
        Error error = HLnbDiagnostics.toError(message, null, 20, 0, offset -> offset - 2);
        assertNotNull(error);
        assertEquals(6, error.getStartPosition());
        assertEquals(9, error.getEndPosition());
    }

    @Test
    public void offsetsAreNeverNegative() {
        assertEquals(0, HLnbDiagnostics.clamp(-5, 100));
        assertEquals(0, HLnbDiagnostics.clamp(-5, 0));
        assertEquals(7, HLnbDiagnostics.clamp(7, 100));
        assertEquals(100, HLnbDiagnostics.clamp(500, 100));
    }
}
