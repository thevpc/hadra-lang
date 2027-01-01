package net.hl.ide.hl4nb.editor.semantic;

import net.thevpc.jeep.JCompletionProposal;
import net.thevpc.jeep.JToken;
import net.thevpc.jeep.JTokensString;
import net.hl.compiler.core.HCompletionProposals;
import org.netbeans.modules.csl.api.ElementHandle;
import org.netbeans.modules.csl.api.ElementKind;
import org.netbeans.modules.csl.api.HtmlFormatter;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.csl.spi.DefaultCompletionProposal;
import org.netbeans.modules.csl.spi.ParserResult;

class HLnbCompletionProposalBase extends DefaultCompletionProposal {

    private final JCompletionProposal proposal;
    private final java.util.function.IntUnaryOperator toOriginal;

    public HLnbCompletionProposalBase(JCompletionProposal proposal) {
        this(proposal, offset -> offset);
    }

    public HLnbCompletionProposalBase(JCompletionProposal proposal,
            java.util.function.IntUnaryOperator toOriginal) {
        this.proposal = proposal;
        this.toOriginal = toOriginal == null ? offset -> offset : toOriginal;
    }

    @Override
    public String getName() {
        return proposal.name();
    }

    @Override
    public int getAnchorOffset() {
        return Math.max(0, toOriginal.applyAsInt(proposal.insertOffset()));
    }

    @Override
    public String getInsertPrefix() {
        return proposal.insertPrefix();
    }

    @Override
    public String getSortText() {
        String sort = proposal.sortText();
        return sort == null ? getName() : sort;
    }

    @Override
    public ElementHandle getElement() {
        ElementKind kind = getKind();
        int start = Math.max(0, toOriginal.applyAsInt(proposal.insertOffset()));
        int len = getName() == null ? 0 : getName().length();
        String doc = proposal.getLhsHtml() == null ? getName() : proposal.getLhsHtml().toString();
        return new HLnbElementHandle(getName(), null, kind, null,
                new OffsetRange(start, start + len), doc);
    }

    @Override
    public String getLhsHtml(HtmlFormatter formatter) {
        String formatted = format(proposal.getLhsHtml(), formatter);
        return formatted == null || formatted.isEmpty() ? getName() : formatted;
    }

    @Override
    public String getRhsHtml(HtmlFormatter formatter) {
        return format(proposal.getRhsHtml(), formatter);
    }

    private String format(JTokensString s, HtmlFormatter formatter) {
        if (s == null) {
            return null;
        }
        for (JToken token : s) {
            ElementKind kind = elementKindFor(token.catId);
            formatter.name(kind, true);
            formatter.appendText(token.image);
            formatter.name(kind, false);
        }
        return formatter.getText();
    }

    static ElementKind elementKindFor(int catId) {
        switch (catId) {
            case HCompletionProposals.CAT_CLASS:
                return ElementKind.CLASS;
            case HCompletionProposals.CAT_METHOD:
                return ElementKind.METHOD;
            case HCompletionProposals.CAT_CONSTRUCTOR:
                return ElementKind.CONSTRUCTOR;
            case HCompletionProposals.CAT_FIELD:
                return ElementKind.FIELD;
            case HCompletionProposals.CAT_KEYWORD:
                return ElementKind.KEYWORD;
            case HCompletionProposals.CAT_MODULE:
                return ElementKind.MODULE;
            case HCompletionProposals.CAT_PACKAGE:
                return ElementKind.PACKAGE;
            case HCompletionProposals.CAT_VARIABLE:
                return ElementKind.VARIABLE;
            case HCompletionProposals.CAT_PARAMETER:
                return ElementKind.PARAMETER;
            case HCompletionProposals.CAT_SEPARATOR:
                return ElementKind.GLOBAL;
            default:
                return ElementKind.GLOBAL;
        }
    }

    @Override
    public ElementKind getKind() {
        return elementKindFor(proposal.category());
    }
}
