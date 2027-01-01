package net.thevpc.hl.idea;

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.customization.LspSemanticTokensSupport;
import com.intellij.psi.PsiFile;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps HadraLang semantic token categories to IntelliJ text attributes.
 */
public final class HlSemanticTokensSupport extends LspSemanticTokensSupport {

    /** Every token type advertised by the HadraLang LSP server legend. */
    private static final List<String> HADRA_TOKEN_TYPES = List.of(
            "namespace", "type", "class", "enum", "interface", "struct", "typeParameter",
            "parameter", "variable", "property", "enumMember", "event", "function", "method",
            "macro", "keyword", "modifier", "comment", "string", "number", "regexp", "operator",
            "decorator", "annotation", "separator", "boolean", "null", "heading", "link",
            "emphasis", "strong", "markup", "tag", "attribute"
    );

    @Override
    public List<String> getTokenTypes() {
        List<String> result = new ArrayList<>(super.getTokenTypes());
        for (String extra : HADRA_TOKEN_TYPES) {
            if (!result.contains(extra)) {
                result.add(extra);
            }
        }
        return result;
    }

    @Override
    public boolean shouldAskServerForSemanticTokens(PsiFile psiFile) {
        if (psiFile == null) {
            return false;
        }
        VirtualFile file = psiFile.getVirtualFile();
        return file != null && HlFiles.isSupportedFileName(file.getName());
    }

    @Override
    public TextAttributesKey getTextAttributesKey(String tokenType, List<String> modifiers) {
        if (tokenType != null) {
            switch (tokenType) {
                case "boolean":
                    return DefaultLanguageHighlighterColors.CONSTANT;
                case "null":
                    return DefaultLanguageHighlighterColors.KEYWORD;
                case "separator":
                    return DefaultLanguageHighlighterColors.OPERATION_SIGN;
                case "annotation":
                case "decorator":
                case "attribute":
                    return DefaultLanguageHighlighterColors.METADATA;
                case "struct":
                    return DefaultLanguageHighlighterColors.PREDEFINED_SYMBOL;
                case "tag":
                    return DefaultLanguageHighlighterColors.KEYWORD;
                case "heading":
                case "link":
                case "emphasis":
                case "strong":
                case "markup":
                    return DefaultLanguageHighlighterColors.STRING;
                default:
                    break;
            }
        }
        return super.getTextAttributesKey(tokenType, modifiers);
    }
}
