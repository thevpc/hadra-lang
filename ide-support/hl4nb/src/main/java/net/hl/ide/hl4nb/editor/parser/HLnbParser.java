package net.hl.ide.hl4nb.editor.parser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.event.ChangeListener;
import net.hl.compiler.parser.HDialectV1;
import net.hl.compiler.stages.HStage01Parser;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.hl.ide.hl4nb.run.HLnbRunSupport;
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

    /** The source text as the compiler sees it and the map back to the editor text. */
    public static final class PreparedSource {
        public final String compiledText;
        public final HDialectV1.MappedText mapping;
        public final boolean v1;

        PreparedSource(String compiledText, HDialectV1.MappedText mapping, boolean v1) {
            this.compiledText = compiledText == null ? "" : compiledText;
            this.mapping = mapping == null ? HDialectV1.MappedText.identity(this.compiledText) : mapping;
            this.v1 = v1;
        }
    }

    /**
     * Standard Dialect v1 is rewritten by the same front end the compiler and
     * the LSP server use. A file is v1 when it starts with a v1 header or
     * lives next to a {@code module.hl} descriptor.
     */
    public static PreparedSource prepareSource(String text, java.nio.file.Path physicalPath) {
        String source = text == null ? "" : text;
        boolean v1 = HDialectV1.isV1(source)
                || (physicalPath != null && HLnbRunSupport.findModuleDescriptor(physicalPath) != null);
        if (!v1) {
            return new PreparedSource(source, HDialectV1.MappedText.identity(source), false);
        }
        try {
            List<HDialectV1.MappedText> maps = new ArrayList<>();
            List<String> prepared = HStage01Parser.preprocessSourceTexts(
                    Collections.singletonList(source), maps, true);
            String compiled = prepared.isEmpty() ? source : prepared.get(0);
            HDialectV1.MappedText mapping = maps.isEmpty() ? HDialectV1.MappedText.identity(source) : maps.get(0);
            return new PreparedSource(compiled, mapping, true);
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Standard Dialect v1 preprocessing failed in the NetBeans parser", ex);
            return new PreparedSource(source, HDialectV1.MappedText.identity(source), true);
        }
    }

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
        java.nio.file.Path physicalPath = null;
        try {
            org.openide.filesystems.FileObject fileObject = snapshot.getSource().getFileObject();
            if (fileObject != null) {
                sourceName = fileObject.getPath();
                java.io.File physical = org.openide.filesystems.FileUtil.toFile(fileObject);
                if (physical != null) {
                    physicalPath = physical.toPath();
                }
            } else {
                sourceName = String.valueOf(snapshot.getSource());
            }
        } catch (Throwable ignored) {
            // keep fallback source name
        }

        PreparedSource prepared = prepareSource(text, physicalPath);
        JContext context = null;
        HLnbSilentCompilerLog log = new HLnbSilentCompilerLog();
        JCompilationUnit compilationUnit = null;
        Throwable failure = null;
        try {
            context = HadraLanguageSingleton.HADRA_LANGUAGE.newContext();
            context.log(log);
            compilationUnit = new DefaultJCompilationUnit(
                    JTextSourceFactory.fromString(prepared.compiledText, sourceName), context);
        } catch (Throwable ex) {
            failure = ex;
            LOG.log(Level.WARNING, "HadraLang parse failed for " + sourceName, ex);
        }
        this.result = new HLnbParserResult(snapshot, context, compilationUnit, log, failure, text,
                prepared.mapping, prepared.v1);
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
