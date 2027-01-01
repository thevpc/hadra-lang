package net.hl.ide.hl4nb.editor.semantic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.text.Document;
import javax.swing.text.JTextComponent;

import net.hl.compiler.core.HCompletion;
import net.hl.ide.hl4nb.HadraLanguageSingleton;
import net.hl.ide.hl4nb.editor.parser.HLnbParserResult;
import net.hl.ide.hl4nb.project.HLnbProjectState;
import net.thevpc.jeep.JCompletionProposal;
import net.thevpc.jeep.JCompilationUnit;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.modules.csl.api.CodeCompletionContext;
import org.netbeans.modules.csl.api.CodeCompletionHandler;
import org.netbeans.modules.csl.api.CodeCompletionResult;
import org.netbeans.modules.csl.api.CompletionProposal;
import org.netbeans.modules.csl.api.ElementHandle;
import org.netbeans.modules.csl.api.ParameterInfo;
import org.netbeans.modules.csl.spi.DefaultCompletionResult;
import org.netbeans.modules.csl.spi.ParserResult;
import org.openide.filesystems.FileObject;

/**
 * Combines the compiler's AST completion with a tolerant lexical/index engine.
 * All compiler failures are contained so typing always produces a usable list.
 */
public class HLnbCodeCompletionHandler implements CodeCompletionHandler {

    private static final Logger LOG = Logger.getLogger(HLnbCodeCompletionHandler.class.getName());

    public HLnbCodeCompletionHandler() {
    }

    @Override
    public CodeCompletionResult complete(CodeCompletionContext completionContext) {
        ParserResult genericResult = completionContext.getParserResult();
        if (!(genericResult instanceof HLnbParserResult)) {
            return CodeCompletionResult.NONE;
        }
        HLnbParserResult parserResult = (HLnbParserResult) genericResult;
        String text = parserResult.getSourceText();
        int caret = completionContext.getCaretOffset();
        caret = Math.max(0, Math.min(caret, text.length()));
        int localPrefixStart = caret;
        while (localPrefixStart > 0
                && HLnbSymbolScanner.isIdentifierPart(text.charAt(localPrefixStart - 1))) {
            localPrefixStart--;
        }
        String prefix = text.substring(localPrefixStart, caret);

        FileObject fileObject = null;
        String standaloneId = "<memory>";
        try {
            if (parserResult.snapshot() != null) {
                fileObject = parserResult.snapshot().getSource().getFileObject();
                if (fileObject == null) {
                    standaloneId = String.valueOf(parserResult.snapshot().getSource());
                } else {
                    standaloneId = fileObject.getPath();
                }
            }
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Unable to resolve completion source", ex);
        }
        Project ownerProject = fileObject == null ? null : FileOwnerQuery.getOwner(fileObject);
        HLnbProjectState state = ownerProject != null
                ? HadraLanguageSingleton.getProjectState(ownerProject)
                : HadraLanguageSingleton.getStandaloneState(standaloneId);

        JCompilationUnit compilationUnit = null;
        try {
            compilationUnit = parserResult.getCompilationUnit();
        } catch (Throwable ignored) {
            // invalidated parse result: lexical completion still works
        }

        Map<String, CompletionProposal> proposals = new LinkedHashMap<>();
        Set<String> seenNames = new HashSet<>();
        synchronized (state.lock()) {
            try {
                state.ensureSdk();
                if (ownerProject != null) {
                    state.indexProjectSources(ownerProject);
                }
                state.indexCurrentSource(compilationUnit);

                // 1. tolerant lexical + index completion
                for (HLnbCompletionItem item : HLnbCompletionEngine.complete(text, caret, state)) {
                    HLnbCompletionItemProposal proposal = new HLnbCompletionItemProposal(item, fileObject);
                    String key = item.kind + "|" + item.insertPrefix + "|" + item.lhs;
                    proposals.putIfAbsent(key, proposal);
                    seenNames.add(item.kind + "|" + item.insertPrefix + "|" + item.name);
                }

                // 2. compiler AST completion (adds richer context when available)
                if (compilationUnit != null && compilationUnit.getAst() != null) {
                    try {
                        HCompletion completion = new HCompletion(state.projectContext());
                        completion.setCompilationUnit(compilationUnit);
                        int compiledCaret = parserResult.toCompiledOffset(caret);
                        java.util.function.IntUnaryOperator toOriginal = parserResult.hasSourceMapping()
                                ? parserResult::toOriginalOffset : offset -> offset;
                        for (JCompletionProposal proposal : completion.findProposals(compiledCaret, 0)) {
                            if (proposal == null || proposal.name() == null) {
                                continue;
                            }
                            if (!prefix.isEmpty() && !proposal.name().startsWith(prefix)
                                    && (proposal.insertPrefix() == null
                                    || !proposal.insertPrefix().startsWith(prefix))) {
                                continue;
                            }
                            HLnbCompletionProposalBase wrapped = new HLnbCompletionProposalBase(proposal, toOriginal);
                            String nameKey = wrapped.getKind() + "|" + wrapped.getInsertPrefix()
                                    + "|" + wrapped.getName();
                            if (!seenNames.add(nameKey)) {
                                continue;
                            }
                            String key = wrapped.getKind() + "|" + wrapped.getInsertPrefix()
                                    + "|" + wrapped.getSortText();
                            proposals.putIfAbsent(key, wrapped);
                        }
                    } catch (Throwable ex) {
                        LOG.log(Level.FINE, "Compiler completion failed; keeping lexical results", ex);
                    }
                }
            } catch (Throwable ex) {
                LOG.log(Level.WARNING, "HadraLang completion failed", ex);
            }
        }
        List<CompletionProposal> list = new ArrayList<>(proposals.values());
        return new DefaultCompletionResult(list, false);
    }

    @Override
    public String document(ParserResult info, ElementHandle element) {
        if (element instanceof HLnbElementHandle) {
            String documentation = ((HLnbElementHandle) element).getDocumentation();
            if (documentation == null || documentation.trim().isEmpty()) {
                return null;
            }
            return "<html><body><pre>" + escapeHtml(documentation) + "</pre></body></html>";
        }
        return null;
    }

    private static String escapeHtml(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    @Override
    public ElementHandle resolveLink(String link, ElementHandle originalHandle) {
        return originalHandle;
    }

    @Override
    public String getPrefix(ParserResult info, int caretOffset, boolean upToOffset) {
        if (!(info instanceof HLnbParserResult)) {
            return null;
        }
        String text = ((HLnbParserResult) info).getSourceText();
        int offset = Math.max(0, Math.min(caretOffset, text.length()));
        int start = offset;
        while (start > 0 && HLnbSymbolScanner.isIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        if (upToOffset) {
            return text.substring(start, offset);
        }
        int end = offset;
        while (end < text.length() && HLnbSymbolScanner.isIdentifierPart(text.charAt(end))) {
            end++;
        }
        return text.substring(start, end);
    }

    @Override
    public QueryType getAutoQuery(JTextComponent component, String typedText) {
        if (typedText == null || typedText.isEmpty()) {
            return QueryType.NONE;
        }
        char c = typedText.charAt(0);
        if (c == '.') {
            return QueryType.COMPLETION;
        }
        return QueryType.NONE;
    }

    @Override
    public String resolveTemplateVariable(String variable, ParserResult info, int caretOffset,
            String name, Map parameters) {
        return null;
    }

    @Override
    public Set<String> getApplicableTemplates(Document d, int selectionBegin, int selectionEnd) {
        return Collections.emptySet();
    }

    @Override
    public ParameterInfo parameters(ParserResult info, int caretOffset, CompletionProposal proposal) {
        return ParameterInfo.NONE;
    }
}
