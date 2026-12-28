package net.thevpc.hl.idea;

import javax.swing.Icon;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.fileTypes.PlainTextLanguage;

/**
 * Plain-text file type for HadraLang. There is no native IntelliJ PSI parser;
 * syntax awareness comes from the HadraLang LSP server.
 */
public final class HlFileType extends LanguageFileType {

    public static final HlFileType INSTANCE = new HlFileType();

    private HlFileType() {
        super(PlainTextLanguage.INSTANCE);
    }

    @Override
    public String getName() {
        return "HadraLang";
    }

    @Override
    public String getDescription() {
        return "HadraLang source file";
    }

    @Override
    public String getDefaultExtension() {
        return "hl";
    }

    @Override
    public Icon getIcon() {
        return AllIcons.FileTypes.Text;
    }
}
