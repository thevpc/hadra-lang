package net.hl.ide.hl4nb.editor.semantic;

import net.hl.compiler.ast.*;
import net.hl.compiler.utils.HNodeUtils;
import net.hl.ide.hl4nb.editor.parser.HLnbParserResult;
import net.thevpc.jeep.JNode;
import net.thevpc.jeep.JNodeVisitor;
import net.thevpc.jeep.JToken;
import org.netbeans.modules.csl.api.ColoringAttributes;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.csl.api.SemanticAnalyzer;
import org.netbeans.modules.parsing.spi.Scheduler;
import org.netbeans.modules.parsing.spi.SchedulerEvent;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Conservative semantic highlighting for declarations. It only publishes a
 * fully built immutable map and is safe with incomplete ASTs.
 */
public class HLnbSemanticAnalyzer extends SemanticAnalyzer<HLnbParserResult> {

    private static final Logger LOG = Logger.getLogger(HLnbSemanticAnalyzer.class.getName());

    private volatile Map<OffsetRange, Set<ColoringAttributes>> semanticHighlights
            = Collections.emptyMap();
    private volatile boolean cancelled;

    public HLnbSemanticAnalyzer() {
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Map getHighlights() {
        return semanticHighlights;
    }

    @Override
    public void run(HLnbParserResult result, SchedulerEvent event) {
        cancelled = false;
        Map<OffsetRange, Set<ColoringAttributes>> highlights = new HashMap<>();
        try {
            if (result == null || result.getCompilationUnit() == null) {
                semanticHighlights = Collections.emptyMap();
                return;
            }
            JNode node = result.getCompilationUnit().getAst();
            if (node == null) {
                semanticHighlights = Collections.emptyMap();
                return;
            }
            node.visit(new JNodeVisitor() {
                @Override
                public void startVisit(JNode node) {
                    if (cancelled) {
                        throw new CancellationException();
                    }
                    if (node == null) {
                        return;
                    }
                    if (node instanceof HNDeclareType) {
                        highlightType((HNDeclareType) node, highlights);
                    } else if (node instanceof HNDeclareInvokable) {
                        highlightInvokable((HNDeclareInvokable) node, highlights);
                    } else if (node instanceof HNDeclareIdentifier) {
                        highlightIdentifier((HNDeclareIdentifier) node, highlights);
                    }
                }
            });
            Map<OffsetRange, Set<ColoringAttributes>> mapped = highlights;
            if (result.hasSourceMapping()) {
                Map<OffsetRange, Set<ColoringAttributes>> remapped = new HashMap<>();
                for (Map.Entry<OffsetRange, Set<ColoringAttributes>> entry : highlights.entrySet()) {
                    int start = result.toOriginalOffset(entry.getKey().getStart());
                    int end = result.toOriginalOffset(entry.getKey().getEnd());
                    if (end > start) {
                        remapped.put(new OffsetRange(start, end), entry.getValue());
                    }
                }
                mapped = remapped;
            }
            semanticHighlights = Collections.unmodifiableMap(mapped);
        } catch (CancellationException ex) {
            // cancelled by a newer editor event; keep the previous result
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Semantic analysis failed", ex);
            semanticHighlights = Collections.emptyMap();
        }
    }

    private static void highlightType(HNDeclareType node,
            Map<OffsetRange, Set<ColoringAttributes>> highlights) {
        Set<ColoringAttributes> coloring = new HashSet<>();
        coloring.add(ColoringAttributes.CLASS);
        coloring.add(ColoringAttributes.DECLARATION);
        if (HNAnnotationList.isStatic(node.getAnnotations())) {
            coloring.add(ColoringAttributes.STATIC);
        }
        if (HNAnnotationList.isPublic(node.getAnnotations())) {
            coloring.add(ColoringAttributes.PUBLIC);
        }
        if (HNAnnotationList.isPrivate(node.getAnnotations())) {
            coloring.add(ColoringAttributes.PRIVATE);
        }
        if (HNAnnotationList.isProtected(node.getAnnotations())) {
            coloring.add(ColoringAttributes.PROTECTED);
        }
        putToken(highlights, node.getNameToken(), coloring);
    }

    private static void highlightInvokable(HNDeclareInvokable node,
            Map<OffsetRange, Set<ColoringAttributes>> highlights) {
        Set<ColoringAttributes> coloring = new HashSet<>();
        coloring.add(ColoringAttributes.DECLARATION);
        if (node.isConstructor() || "constructor".equals(node.getName())) {
            coloring.add(ColoringAttributes.CONSTRUCTOR);
        } else {
            coloring.add(ColoringAttributes.METHOD);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "static")) {
            coloring.add(ColoringAttributes.STATIC);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "public")) {
            coloring.add(ColoringAttributes.PUBLIC);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "private")) {
            coloring.add(ColoringAttributes.PRIVATE);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "protected")) {
            coloring.add(ColoringAttributes.PROTECTED);
        }
        putToken(highlights, node.getNameToken(), coloring);
    }

    private static void highlightIdentifier(HNDeclareIdentifier node,
            Map<OffsetRange, Set<ColoringAttributes>> highlights) {
        Set<ColoringAttributes> coloring = new HashSet<>();
        coloring.add(ColoringAttributes.DECLARATION);
        if (node.getSyntacticType() == null
                || node.getSyntacticType() == HNDeclareIdentifier.SyntacticType.FIELD) {
            coloring.add(ColoringAttributes.FIELD);
        } else {
            coloring.add(ColoringAttributes.LOCAL_VARIABLE_DECLARATION);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "static")) {
            coloring.add(ColoringAttributes.STATIC);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "public")) {
            coloring.add(ColoringAttributes.PUBLIC);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "private")) {
            coloring.add(ColoringAttributes.PRIVATE);
        }
        if (HNodeUtils.isModifierAnnotation(node.getAnnotations(), "protected")) {
            coloring.add(ColoringAttributes.PROTECTED);
        }
        HNDeclareTokenIdentifier[] flattened = HNodeUtils.flatten(node.getIdentifierToken());
        if (flattened != null) {
            for (HNDeclareTokenIdentifier item : flattened) {
                if (item != null) {
                    putToken(highlights, item.getToken(), coloring);
                }
            }
        }
    }

    private static void putToken(Map<OffsetRange, Set<ColoringAttributes>> highlights,
            JToken token, Set<ColoringAttributes> coloring) {
        if (token == null || coloring.isEmpty()) {
            return;
        }
        int start = token.getStartCharacterNumber();
        int end = token.getEndCharacterNumber();
        if (start < 0 || end < 0 || end <= start) {
            return;
        }
        highlights.put(new OffsetRange(start, end), Collections.unmodifiableSet(new HashSet<>(coloring)));
    }

    @Override
    public int getPriority() {
        return 100;
    }

    @Override
    public Class<? extends Scheduler> getSchedulerClass() {
        return Scheduler.EDITOR_SENSITIVE_TASK_SCHEDULER;
    }

    @Override
    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
