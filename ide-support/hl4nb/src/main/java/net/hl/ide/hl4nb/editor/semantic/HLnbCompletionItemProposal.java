package net.hl.ide.hl4nb.editor.semantic;

import org.netbeans.modules.csl.api.ElementHandle;
import org.netbeans.modules.csl.api.ElementKind;
import org.netbeans.modules.csl.api.HtmlFormatter;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.csl.spi.DefaultCompletionProposal;
import org.netbeans.modules.csl.spi.ParserResult;
import org.openide.filesystems.FileObject;

/**
 * NetBeans wrapper around a lexical/index completion item.
 */
class HLnbCompletionItemProposal extends DefaultCompletionProposal {

    private final HLnbCompletionItem item;
    private final FileObject fileObject;

    HLnbCompletionItemProposal(HLnbCompletionItem item, FileObject fileObject) {
        this.item = item;
        this.fileObject = fileObject;
    }

    @Override
    public String getName() {
        return item.name;
    }

    @Override
    public int getAnchorOffset() {
        return Math.max(0, item.anchorOffset);
    }

    @Override
    public String getInsertPrefix() {
        return item.insertPrefix;
    }

    @Override
    public String getSortText() {
        return item.sortText;
    }

    @Override
    public ElementKind getKind() {
        return elementKind(item.kind);
    }

    @Override
    public ElementHandle getElement() {
        int start = Math.max(0, item.anchorOffset);
        int end = start + Math.max(1, item.name.length());
        return new HLnbElementHandle(item.name, item.rhs, getKind(), fileObject,
                new OffsetRange(start, end), item.description);
    }

    @Override
    public String getLhsHtml(HtmlFormatter formatter) {
        formatter.name(getKind(), true);
        formatter.appendText(item.lhs);
        formatter.name(getKind(), false);
        return formatter.getText();
    }

    @Override
    public String getRhsHtml(HtmlFormatter formatter) {
        if (item.rhs == null || item.rhs.isEmpty()) {
            return null;
        }
        formatter.type(true);
        formatter.appendText(item.rhs);
        formatter.type(false);
        return formatter.getText();
    }

    private static ElementKind elementKind(HLnbCompletionItem.Kind kind) {
        if (kind == null) {
            return ElementKind.OTHER;
        }
        switch (kind) {
            case CLASS:
                return ElementKind.CLASS;
            case INTERFACE:
                return ElementKind.INTERFACE;
            case METHOD:
                return ElementKind.METHOD;
            case CONSTRUCTOR:
                return ElementKind.CONSTRUCTOR;
            case FIELD:
                return ElementKind.FIELD;
            case VARIABLE:
                return ElementKind.VARIABLE;
            case PARAMETER:
                return ElementKind.PARAMETER;
            case KEYWORD:
                return ElementKind.KEYWORD;
            case MODULE:
                return ElementKind.MODULE;
            case PACKAGE:
                return ElementKind.PACKAGE;
            default:
                return ElementKind.OTHER;
        }
    }
}
