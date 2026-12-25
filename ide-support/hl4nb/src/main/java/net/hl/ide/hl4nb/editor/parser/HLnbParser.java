package net.hl.ide.hl4nb.editor.parser;

import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.event.ChangeListener;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.thevpc.jeep.DefaultJCompilationUnit;
import net.thevpc.jeep.JCompilationUnit;
import net.thevpc.jeep.JContext;
import net.thevpc.jeep.source.JTextSourceFactory;
import org.netbeans.modules.csl.spi.ParserResult;
import org.netbeans.modules.parsing.api.Snapshot;
import org.netbeans.modules.parsing.api.Task;
import org.netbeans.modules.parsing.spi.Parser;
import org.netbeans.modules.parsing.spi.SourceModificationEvent;

/**
 * Runs the HadraLang parser for one snapshot. Each invocation creates a fresh
 * context and a silent compiler log, so parsing works outside a Nuts workspace
 * and cannot leak diagnostics into the next parse.
 */
public class HLnbParser extends Parser {

    private static final Logger LOG = Logger.getLogger(HLnbParser.class.getName());

    private volatile HLnbParserResult result;
    private volatile Snapshot lastSnapshot;

    @Override
    public void parse(Snapshot snapshot, Task task, SourceModificationEvent event) {
        this.lastSnapshot = snapshot;
        if (snapshot == null) {
            this.result = null;
            return;
        }
        String text;
        try {
            text = snapshot.getText().toString();
        } catch (Throwable ex) {
            text = "";
        }
        String sourceName = "<memory>";
        try {
            org.openide.filesystems.FileObject fileObject = snapshot.getSource().getFileObject();
            if (fileObject != null) {
                sourceName = fileObject.getPath();
            } else {
                sourceName = String.valueOf(snapshot.getSource());
            }
        } catch (Throwable ignored) {
            // keep fallback source name
        }

        JContext context = null;
        HLnbSilentCompilerLog log = new HLnbSilentCompilerLog();
        JCompilationUnit compilationUnit = null;
        Throwable failure = null;
        try {
            context = HadraLanguageSingleton.HADRA_LANGUAGE.newContext();
            context.log(log);
            compilationUnit = new DefaultJCompilationUnit(
                    JTextSourceFactory.fromString(text, sourceName), context);
        } catch (Throwable ex) {
            failure = ex;
            LOG.log(Level.WARNING, "HadraLang parse failed for " + sourceName, ex);
        }
        this.result = new HLnbParserResult(snapshot, context, compilationUnit, log, failure, text);
    }

    @Override
    public ParserResult getResult(Task task) {
        HLnbParserResult current = result;
        if (current == null) {
            Snapshot snapshot = lastSnapshot;
            if (snapshot == null) {
                throw new IllegalStateException("getResult() called before parse()");
            }
            current = new HLnbParserResult(snapshot, null, null, null, null, "");
            result = current;
        }
        return current;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void cancel() {
        // parsing is synchronous and bounded by the snapshot; nothing to cancel
    }

    @Override
    public void addChangeListener(ChangeListener changeListener) {
    }

    @Override
    public void removeChangeListener(ChangeListener changeListener) {
    }
}
