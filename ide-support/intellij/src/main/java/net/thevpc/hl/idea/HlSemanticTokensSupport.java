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

    @Override
    public List<String> getTokenTypes() {
        List<String> result = new ArrayList<>(super.getTokenTypes());
        for (String extra : List.of("boolean", "null", "separator", "annotation", "attribute")) {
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
                    return DefaultLanguageHighlighterColors.METADATA;
                case "struct":
                    return DefaultLanguageHighlighterColors.PREDEFINED_SYMBOL;
                default:
                    break;
            }
        }
        return super.getTextAttributesKey(tokenType, modifiers);
    }
}
