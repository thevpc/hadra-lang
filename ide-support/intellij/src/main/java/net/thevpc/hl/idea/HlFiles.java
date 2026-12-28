package net.thevpc.hl.idea;

import java.util.Locale;

/**
 * HadraLang file helpers shared by the IntelliJ LSP provider and descriptor.
 */
public final class HlFiles {

    private HlFiles() {
    }

    public static boolean isSupportedFileName(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".hl");
    }

    public static String languageIdForFileName(String fileName) {
        return isSupportedFileName(fileName) ? "hl" : "plaintext";
    }
}
